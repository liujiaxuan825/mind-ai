package com.liu.file.mqListener;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.liu.common.common.constant.MqConstant;
import com.liu.file.Service.IMindDocumentService;
import com.liu.file.Service.Impl.MindDocumentServiceImpl;
import com.liu.file.domain.Entity.Document;
import com.liu.file.domain.enumsPack.DocumentStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
@Slf4j
public class ListenDocParse {

    private final IMindDocumentService iDocumentService;

    private final MindDocumentServiceImpl mindDocumentServiceImpl;

    @RabbitListener(queues = MqConstant.QUEUE_DOCUMENT_PARSE)
    public void listenDocParse(Document documentRecord) {
        log.info("收到文档解析消息: {}", documentRecord);
        if (documentRecord == null || documentRecord.getId() == null) {
            log.error("文档解析消息为空或缺少 documentId，拒绝消费");
            throw new AmqpRejectAndDontRequeueException("无效消息");
        }

        Document current = mindDocumentServiceImpl.getById(documentRecord.getId());
        if (current == null) {
            log.warn("文档已不存在，忽略解析消息，文档ID: {}", documentRecord.getId());
            return;
        }

        // 幂等：重复消费 / 重解析期间旧消息不重复解析
        if (current.getStatus() == DocumentStatus.PARSING
                || current.getStatus() == DocumentStatus.COMPLETED
                || current.getStatus() == DocumentStatus.FAILED) {
            log.warn("文档状态为解析中/已完成/失败，跳过，文档ID: {}, status={}",
                    current.getId(), current.getStatus());
            return;
        }

        try {
            iDocumentService.DocParse(documentRecord);
        } catch (Exception e) {
            log.error("文档解析失败，文档ID: {}", documentRecord.getId(), e);
            markFailed(current, e);
            // 解析失败通常是不可重试的（格式不支持/文件损坏），不反复 requeue 打满队列
            throw new AmqpRejectAndDontRequeueException("文档解析失败", e);
        }
    }

    private void markFailed(Document document, Exception e) {
        String reason = safeMessage(e);
        boolean updated = iDocumentService.update(new LambdaUpdateWrapper<Document>()
                .eq(Document::getId, document.getId())
                .eq(Document::getIsDeleted, 0)
                .set(Document::getStatus, DocumentStatus.FAILED)
                .set(Document::getParseErrorMessage, reason)
                .set(Document::getUpdatedTime, LocalDateTime.now()));
        if (!updated) {
            log.warn("解析失败状态落库失败，文档ID: {}", document.getId());
        }
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
        }
        String prefix = "解析失败：";
        String full = prefix + message;
        return full.length() > 500 ? full.substring(0, 500) : full;
    }
}
