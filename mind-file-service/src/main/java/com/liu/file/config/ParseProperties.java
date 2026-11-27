package com.liu.file.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 文档解析配置。
 *
 * <p>mode=python：把解析任务投递到 RabbitMQ，由 Python 解析微服务消费并回调结果（默认）。
 * mode=tika：退回旧的本地 Tika 解析（仅供对比/应急）。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "mind.parse")
public class ParseProperties {

    /** python | tika */
    private String mode = "python";

    /** 内部接口鉴权口令，Python 回调与下载文件都要带 X-Parse-Token 头 */
    private String callbackToken = "mind-parse-token-dev";

    /** Java 对外暴露的下载/回调地址前缀（包含 context-path），例如 http://127.0.0.1:8082/api */
    private String downloadBaseUrl = "http://127.0.0.1:8082/api";

    /** 回调地址，为空则用 downloadBaseUrl + /document/parse/callback */
    private String callbackUrl = "";

    /** 任务超时秒数，超过仍未回调则标记解析失败；默认 10 分钟 */
    private long taskTimeoutSeconds = 600;

    /** 单篇正文最大字符数 */
    private int maxContentChars = 8_000_000;

    public String resolveCallbackUrl() {
        if (callbackUrl != null && !callbackUrl.isBlank()) {
            return callbackUrl;
        }
        return trimTrailingSlash(downloadBaseUrl) + "/document/parse/callback";
    }

    public String buildDownloadUrl(Long documentId) {
        return trimTrailingSlash(downloadBaseUrl) + "/document/parse/file/" + documentId;
    }

    public boolean isPythonMode() {
        return mode == null || "python".equalsIgnoreCase(mode.trim());
    }

    private String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
