package com.liu.common.common.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 文档解析任务消息（Java -> Python 解析微服务，RabbitMQ）。
 *
 * <p>跨语言契约：所有 ID 一律用字符串传递，避免 19 位雪花 ID 在 JS / 弱类型侧丢精度；
 * 时间统一使用 ISO-8601 带时区字符串（例：2026-11-26T18:30:00+08:00）。</p>
 *
 * <p>Python 侧消费后不要依赖消息头里的 __TypeId__（那是 Java 的类名），只用 body。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParseTaskDTO implements Serializable {

    /** 任务 ID，UUID（无横线），回调时原样带回，用于幂等校验 */
    private String taskId;

    /** 文档 ID（字符串形式的雪花 ID） */
    private String documentId;

    /** 所属知识库 ID */
    private String knowledgeId;

    /** 上传者用户 ID */
    private String userId;

    /** 原始文件名（含扩展名） */
    private String fileName;

    /** OSS 对象 key 或 local:// 标识，仅排查用，下载请用 downloadUrl */
    private String fileKey;

    /** 文件字节数 */
    private Long fileSize;

    /** MIME 类型，可能为空 */
    private String mimeType;

    /** 扩展名，不含点，例：pdf */
    private String fileExtension;

    /** 文件下载地址（Java 内部接口，需要带 X-Parse-Token 头） */
    private String downloadUrl;

    /** 解析结果回调地址（POST JSON） */
    private String callbackUrl;

    /** 提交时间，ISO-8601 */
    private String submittedAt;

    /** 第几次尝试，从 1 开始；重解析会重新生成任务 */
    private Integer attempt;

    /** 解析偏好：auto / text / layout / ocr，默认 auto */
    private String parserHint;
}
