package com.liu.common.common.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 文档解析结果回调体（Python 解析微服务 -> Java file-service，HTTP POST JSON）。
 *
 * <p>成功时 contentText 必填；失败时 success=false 且 errorCode / errorMsg 必填。
 * 回调请带上与任务消息一致的 taskId，Java 侧据此做幂等与过期校验。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParseResultDTO implements Serializable {

    /** 与 ParseTaskDTO.taskId 一致 */
    private String taskId;

    /** 文档 ID，与任务消息一致 */
    private String documentId;

    /** true=解析成功，false=解析失败 */
    private Boolean success;

    /** 解析出的正文（纯文本或 Markdown 均可，保留换行；成功时必填） */
    private String contentText;

    /** 正文有效字符数，便于 Java 侧对账；为空时 Java 自行计算 */
    private Integer charCount;

    /** 页数，可为空（Java 侧按字符数兜底估算） */
    private Integer pageCount;

    /** 实际使用的解析器，例：mineru / pymupdf / paddleocr */
    private String parser;

    /** 解析器版本 */
    private String parserVersion;

    /** 耗时毫秒 */
    private Long durationMs;

    /** 非致命告警，例如「第 3 页 OCR 失败已跳过」 */
    private List<String> warnings;

    /** 失败错误码，例：FILE_NOT_FOUND / TIMEOUT / PARSE_ERROR */
    private String errorCode;

    /** 失败原因（Java 侧截断到 500 字入库） */
    private String errorMsg;

    /** 完成时间，ISO-8601 */
    private String parsedAt;
}
