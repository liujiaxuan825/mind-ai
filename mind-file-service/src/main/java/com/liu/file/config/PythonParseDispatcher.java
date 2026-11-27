package com.liu.file.config;

import com.liu.common.common.constant.MqConstant;
import com.liu.common.common.constant.ParseConstant;
import com.liu.common.common.domain.ParseTaskDTO;
import com.liu.file.domain.Entity.Document;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 把文档解析任务投递到 Python 解析微服务（RabbitMQ）。
 *
 * <p>这里只负责「发出去」：写任务标记（Redis，供回调幂等校验）+ 发消息。
 * 解析结果由 Python 通过 HTTP 回调 {@code /api/document/parse/callback}。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PythonParseDispatcher {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final RabbitMqSendUtil rabbitMqSendUtil;
    private final ParseProperties parseProperties;
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * @return 本次任务的 taskId
     */
    public String dispatch(Document document) {
        if (document == null || document.getId() == null) {
            throw new IllegalArgumentException("文档或文档ID为空，无法提交解析任务");
        }
        String taskId = UUID.randomUUID().toString().replace("-", "");

        ParseTaskDTO task = ParseTaskDTO.builder()
                .taskId(taskId)
                .documentId(String.valueOf(document.getId()))
                .knowledgeId(document.getKnowledgeId() == null ? null : String.valueOf(document.getKnowledgeId()))
                .userId(document.getCreatedByUserId() == null ? null : String.valueOf(document.getCreatedByUserId()))
                .fileName(document.getName())
                .fileKey(document.getFileKey())
                .fileSize(document.getFileSize())
                .mimeType(document.getMimeType())
                .fileExtension(document.getFileExtension())
                .downloadUrl(parseProperties.buildDownloadUrl(document.getId()))
                .callbackUrl(parseProperties.resolveCallbackUrl())
                .submittedAt(OffsetDateTime.now(ZONE).format(ISO))
                .attempt(1)
                .parserHint("auto")
                .build();

        // 新任务开始：清除上一轮的超时标记，否则新一轮回调会被当成迟到回调拒绝
        stringRedisTemplate.delete(ParseConstant.PARSE_TIMEOUT_KEY_PREFIX + document.getId());

        // 任务标记：回调时比对，防止旧任务的结果覆盖新一轮解析
        long ttlSeconds = Math.max(60, parseProperties.getTaskTimeoutSeconds());
        stringRedisTemplate.opsForValue().set(
                ParseConstant.PARSE_TASK_KEY_PREFIX + document.getId(),
                taskId,
                Duration.ofSeconds(ttlSeconds));

        rabbitMqSendUtil.sendMsg(
                MqConstant.EXCHANGE_DOCUMENT_PARSE_PY,
                MqConstant.ROUT_KEY_DOCUMENT_PARSE_PY,
                task,
                new CorrelationData(taskId));

        log.info("[parse-py] 解析任务已投递: documentId={}, taskId={}, file={}, size={}",
                document.getId(), taskId, document.getName(), document.getFileSize());
        return taskId;
    }
}
