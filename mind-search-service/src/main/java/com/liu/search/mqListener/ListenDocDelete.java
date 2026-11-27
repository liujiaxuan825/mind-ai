package com.liu.search.mqListener;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.liu.common.common.constant.MqConstant;
import com.liu.common.common.domain.DocumentMqMsgDTO;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@Slf4j
@RequiredArgsConstructor
public class ListenDocDelete {

    private static final String INDEX = "document_docs";

    private final ElasticsearchClient elasticsearchClient;

    @RabbitListener(queues = MqConstant.QUEUE_DOCUMENT_ES_DELETE)
    public void listenDocumentEs(DocumentMqMsgDTO documentRecord, Channel channel, Message message) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        if (documentRecord == null || documentRecord.getId() == null) {
            log.error("删除文档 ES 消息为空或缺少文档ID，丢弃消息");
            channel.basicAck(tag, false);
            return;
        }
        log.info("收到删除文档消息: {}", documentRecord);
        try {
            // 必须用 keyword 子字段做精确 term；originalDocId 是 text，直接 term 原文可能匹配不到
            var response = elasticsearchClient.deleteByQuery(d -> d
                    .index(INDEX)
                    .refresh(true)
                    .query(q -> q.term(t -> t.field("originalDocId.keyword")
                            .value(documentRecord.getId().toString()))));
            log.info("文档ES切片删除完成，文档id={}, deleted={}", documentRecord.getId(), response.deleted());
            channel.basicAck(tag, false);
        } catch (Exception e) {
            log.error("删除es文档失败，文档id：{}", documentRecord.getId(), e);
            channel.basicNack(tag, false, false);
        }
    }
}
