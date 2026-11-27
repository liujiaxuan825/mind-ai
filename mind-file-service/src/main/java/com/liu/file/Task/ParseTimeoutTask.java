package com.liu.file.Task;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.liu.common.common.constant.ParseConstant;
import com.liu.file.Service.IMindDocumentService;
import com.liu.file.config.ParseProperties;
import com.liu.file.domain.Entity.Document;
import com.liu.file.domain.enumsPack.DocumentStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 解析看门狗：Python 服务异常/宕机时，文档会一直停在「解析中」。
 * 这里按 updatedTime 扫描超时任务，标记失败，让用户能重新解析。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ParseTimeoutTask {

    private final IMindDocumentService documentService;
    private final ParseProperties parseProperties;
    private final StringRedisTemplate stringRedisTemplate;

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void scanTimeoutTasks() {
        if (!parseProperties.isPythonMode()) {
            return;
        }
        LocalDateTime deadline = LocalDateTime.now().minusSeconds(parseProperties.getTaskTimeoutSeconds());
        List<Document> stuck;
        try {
            stuck = documentService.lambdaQuery()
                    .eq(Document::getStatus, DocumentStatus.PARSING)
                    .eq(Document::getIsDeleted, 0)
                    .lt(Document::getUpdatedTime, deadline)
                    .last("limit 50")
                    .list();
        } catch (Exception e) {
            log.error("[parse-py] 扫描超时解析任务失败", e);
            return;
        }
        if (stuck == null || stuck.isEmpty()) {
            return;
        }
        for (Document document : stuck) {
            LambdaUpdateWrapper<Document> luw = new LambdaUpdateWrapper<>();
            luw.eq(Document::getId, document.getId())
                    .eq(Document::getStatus, DocumentStatus.PARSING)
                    .eq(Document::getIsDeleted, 0)
                    .set(Document::getStatus, DocumentStatus.FAILED)
                    .set(Document::getParseErrorMessage,
                            "解析时间过长（超过 " + parseProperties.getTaskTimeoutSeconds() + " 秒），请重试")
                    .set(Document::getUpdatedTime, LocalDateTime.now());
            boolean updated = documentService.update(luw);
            if (!updated) {
                continue;
            }

            stringRedisTemplate.opsForValue().set(
                    ParseConstant.PARSE_TIMEOUT_KEY_PREFIX + document.getId(),
                    "1",
                    Duration.ofHours(1));
            documentService.invalidateDocumentCache(document);
            log.warn("[parse-py] 解析超时标记失败: documentId={}, 文件={}",
                    document.getId(), document.getName());
        }
        log.info("[parse-py] 本次共处理超时解析任务 {} 条", stuck.size());
    }
}
