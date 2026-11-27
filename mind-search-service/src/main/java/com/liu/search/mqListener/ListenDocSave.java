package com.liu.search.mqListener;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.liu.common.common.constant.MqConstant;
import com.liu.common.common.domain.DocumentMqMsgDTO;
import com.liu.search.config.EsDocumentRepository;
import com.liu.search.domain.Entity.EsDocument;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class ListenDocSave {

    private static final String INDEX = "document_docs";
    private static final int CHUNK_SIZE = 300;
    private static final int CHUNK_OVERLAP = 30;
    private static final int BATCH_SIZE = 500;

    private final EsDocumentRepository esDocumentRepository;

    private final ElasticsearchOperations elasticsearchOperations;

    private final ElasticsearchClient elasticsearchClient;

    @RabbitListener(queues = MqConstant.QUEUE_DOCUMENT_SAVE)
    public void saveDocToEs(DocumentMqMsgDTO document, Channel channel, Message message) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        if (document == null || document.getId() == null) {
            log.error("文档 ES 消息为空或缺少文档ID，丢弃消息");
            channel.basicAck(tag, false);
            return;
        }
        log.info("收到解析完成的文档，开始重建 es 切片，文档id : {}", document.getId());
        try {
            String content = document.getContentText();
            if (content == null || content.isEmpty()) {
                channel.basicAck(tag, false);
                log.info("文本为空，不进行es存储");
                return;
            }

            // 重解析/重复消息：先清掉该文档的旧切片，再按确定性 id 重建。
            // 否则解析后正文变短，旧的尾部切片会残留，检索会返回已经不存在的旧内容。
            deleteExistingChunks(document.getId().toString());

            processAndSaveChunksBatch(document, content);

            // 让本次写入立即可检索，避免“解析完成刚点检索却搜不到”
            elasticsearchOperations.indexOps(EsDocument.class).refresh();
            channel.basicAck(tag, false);
            log.info("文档ES切片重建完成，id : {}", document.getId());

        } catch (Exception e) {
            channel.basicNack(tag, false, false);
            log.error("文档es存储失败", e);
        }
    }

    private void deleteExistingChunks(String documentId) throws IOException {
        var response = elasticsearchClient.deleteByQuery(d -> d
                .index(INDEX)
                .refresh(true)
                .query(q -> q.term(t -> t.field("originalDocId.keyword").value(documentId))));
        log.info("清理旧切片完成，documentId={}, deleted={}", documentId, response.deleted());
    }

    /**
     * 流式分块 + 批量保存 -> 不 OOM、不 MQ 超时。
     */
    private void processAndSaveChunksBatch(DocumentMqMsgDTO document, String content) {
        int length = content.length();
        int start = 0;
        int index = 0;

        List<EsDocument> batchList = new ArrayList<>(BATCH_SIZE);

        while (start < length) {
            int end = Math.min(start + CHUNK_SIZE, length);
            if (end < length) {
                int bestSplit = end;
                int searchFrom = Math.max(start + CHUNK_SIZE / 2, end - 100);

                for (int j = end - 1; j >= searchFrom; j--) {
                    char c = content.charAt(j);
                    if (c == '。' || c == '！' || c == '？' || c == '\n' || c == '.' || c == '!' || c == '?') {
                        bestSplit = j + 1;
                        break;
                    }
                }
                end = bestSplit;
            }

            String chunk = content.substring(start, end).trim();
            if (!chunk.isBlank()) {
                batchList.add(textToEsDoc(document, chunk, index++));
                if (batchList.size() >= BATCH_SIZE) {
                    elasticsearchOperations.save(batchList);
                    batchList.clear();
                }
            }

            start = end;

            if (start < length) {
                start = Math.max(0, start - CHUNK_OVERLAP);
            }
        }
        if (!batchList.isEmpty()) {
            elasticsearchOperations.save(batchList);
        }
    }

    private EsDocument textToEsDoc(DocumentMqMsgDTO document, String chunk, int index) {
        EsDocument esDocument = new EsDocument();
        // 确定性 id：同一文档同一序号永远覆盖同一条，避免随机 id 造成无限堆积
        esDocument.setId(document.getId() + "_" + index);
        esDocument.setChunkIndex(index);
        esDocument.setTitle(document.getName() == null ? "" : document.getName());
        esDocument.setContent(chunk);
        esDocument.setOriginalDocId(document.getId().toString());
        esDocument.setAuthor(document.getCreatedByUserId() == null ? "" : document.getCreatedByUserId().toString());
        esDocument.setKnowledgeId(document.getKnowledgeId());
        LocalDateTime created = document.getCreatedTime() == null ? LocalDateTime.now() : document.getCreatedTime();
        LocalDateTime updated = document.getUpdatedTime() == null ? created : document.getUpdatedTime();
        esDocument.setCreateTime(created.toLocalDate());
        esDocument.setUpdateTime(updated.toLocalDate());
        return esDocument;
    }
}
