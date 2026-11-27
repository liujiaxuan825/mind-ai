package com.liu.common.common.constant;

/**
 * 文档解析（Python 异构服务）相关常量。
 */
public class ParseConstant {

    /** Redis：某文档当前有效任务的 taskId，用于回调幂等校验 */
    public static final String PARSE_TASK_KEY_PREFIX = "mind:parse:task:";

    /** Redis：已判定超时的文档标记，阻止超时后的迟到回调把失败状态覆盖回完成 */
    public static final String PARSE_TIMEOUT_KEY_PREFIX = "mind:parse:timeout:";

    /** 内部调用（Python -> Java）鉴权头 */
    public static final String CALLBACK_TOKEN_HEADER = "X-Parse-Token";

    /** 回调体正文上限，超出直接拒绝，避免打爆数据库字段 */
    public static final int MAX_CONTENT_CHARS = 8_000_000;

    /** 失败信息入库截断长度 */
    public static final int MAX_ERROR_MSG_LENGTH = 500;
}
