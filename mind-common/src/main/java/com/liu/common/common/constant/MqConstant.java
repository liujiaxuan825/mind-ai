package com.liu.common.common.constant;

public class MqConstant {
    public static final String EXCHANGE_DOCUMENT_PARSE_ES_MILVUS = "exchange.doc.parse.es.milvus";
    public static final String EXCHANGE_DOCUMENT_PARSE_DLX = "exchange.doc.parse.es.milvus.dlx";
    public static final String EXCHANGE_DOCUMENT_SAVE_DLX = "exchange.doc.save.dlx";
    public static final String EXCHANGE_DOCUMENT_ES_MILVUS_OSS_DELETE = "exchange.doc.es.milvus.oss.delete";
    public static final String EXCHANGE_DOCUMENT_ES_MILVUS_OSS_DELETE_DLX = "exchange.doc.es.milvus.oss.delete.dlx";
    public static final String EXCHANGE_DOCUMENT_REDIS_CACHE_DELETE = "exchange.doc.redis.cache.delete";


    public static final String QUEUE_DOCUMENT_PARSE = "queue.doc.parse";
    public static final String QUEUE_DOCUMENT_SAVE = "queue.doc.save";
    public static final String QUEUE_DOCUMENT_MILVUS = "queue.doc.milvus";

    public static final String QUEUE_DOCUMENT_OSS_DELETE = "queue.doc.oss.delete";
    public static final String QUEUE_DOCUMENT_ES_DELETE = "queue.doc.es.delete";
    public static final String QUEUE_DOCUMENT_MILVUS_DELETE = "queue.doc.milvus.delete";
    public static final String QUEUE_DOCUMENT_REDIS_CACHE_DELETE = "queue.doc.redis.cache.delete";

    public static final String QUEUE_DOCUMENT_PARSE_DLX = "queue.doc.parse.dlx";
    public static final String QUEUE_DOCUMENT_SAVE_DLX = "queue.doc.save.dlx";

    public static final String QUEUE_DOCUMENT_OSS_DELETE_DLX = "queue.doc.oss.delete.dlx";
    public static final String QUEUE_DOCUMENT_ES_DELETE_DLX = "queue.doc.es.delete.dlx";
    public static final String QUEUE_DOCUMENT_MILVUS_DELETE_DLX = "queue.doc.milvus.delete.dlx";





    public static final String ROUT_KEY_DOCUMENT_PARSE = "key.doc.parse";
    public static final String ROUT_KEY_DOCUMENT_SAVE = "key.doc.save";
    public static final String ROUT_KEY_DOCUMENT_MILVUS = "key.doc.milvus";

    public static final String ROUT_KEY_DOCUMENT_OSS_DELETE = "key.doc.oss.delete";
    public static final String ROUT_KEY_DOCUMENT_ES_DELETE = "key.doc.es.delete";
    public static final String ROUT_KEY_DOCUMENT_MILVUS_DELETE = "key.doc.milvus.delete";
    public static final String ROUT_KEY_DOCUMENT_REDIS_CACHE_DELETE = "key.doc.redis.cache.delete";

    public static final String ROUT_KEY_DOCUMENT_PARSE_DLX = "key.doc.parse.dlx";
    public static final String ROUT_KEY_DOCUMENT_SAVE_DLX = "key.doc.save.dlx";

    public static final String ROUT_KEY_DOCUMENT_OSS_DELETE_DLX = "key.doc.oss.delete.dlx";
    public static final String ROUT_KEY_DOCUMENT_ES_DELETE_DLX = "key.doc.es.delete.dlx";
    public static final String ROUT_KEY_DOCUMENT_MILVUS_DELETE_DLX = "key.doc.milvus.delete.dlx";

    // ====================== 解析交给 Python 微服务（异构链路） ======================
    /** 解析任务交换机：Java 生产，Python 消费 */
    public static final String EXCHANGE_DOCUMENT_PARSE_PY = "exchange.doc.parse.py";
    public static final String QUEUE_DOCUMENT_PARSE_PY = "queue.doc.parse.py";
    public static final String ROUT_KEY_DOCUMENT_PARSE_PY = "key.doc.parse.py";

    public static final String EXCHANGE_DOCUMENT_PARSE_PY_DLX = "exchange.doc.parse.py.dlx";
    public static final String QUEUE_DOCUMENT_PARSE_PY_DLX = "queue.doc.parse.py.dlx";
    public static final String ROUT_KEY_DOCUMENT_PARSE_PY_DLX = "key.doc.parse.py.dlx";










}
