package com.liu.file.controller;

import com.liu.common.common.Result;
import com.liu.common.common.constant.ParseConstant;
import com.liu.common.common.domain.ParseResultDTO;
import com.liu.common.exception.BusinessException;
import com.liu.common.untils.AliyunOssUtil;
import com.liu.file.Service.IMindDocumentService;
import com.liu.file.config.ParseProperties;
import com.liu.file.domain.Entity.Document;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 面向前置 Python 解析微服务的内部接口（不属于前端业务接口，网关白名单放行但要求口令）。
 *
 * <ul>
 *   <li>GET  /api/document/parse/file/{documentId}：下载待解析原文件（流式转发，不经临时文件）</li>
 *   <li>POST /api/document/parse/callback：接收解析结果（成功写入正文 / 失败记录原因）</li>
 * </ul>
 *
 * 两者都必须带请求头 {@code X-Parse-Token}，口令来自 mind.parse.callback-token。
 */
@Slf4j
@RestController
@RequestMapping("/document/parse")
@RequiredArgsConstructor
public class DocumentParseInternalController {

    private final IMindDocumentService mindDocumentService;
    private final AliyunOssUtil aliyunOssUtil;
    private final ParseProperties parseProperties;

    /**
     * 下载原文件。Python 侧无需持有 OSS 凭证，也避免把 Bucket 暴露成公读。
     */
    @GetMapping("/file/{documentId}")
    public ResponseEntity<?> downloadFile(@PathVariable Long documentId,
                                          @RequestHeader(value = ParseConstant.CALLBACK_TOKEN_HEADER, required = false) String token) {
        if (!tokenValid(token)) {
            return unauthorized();
        }
        Document document = mindDocumentService.getById(documentId);
        if (document == null || Integer.valueOf(1).equals(document.getIsDeleted())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Result.error(404, "文档不存在或已删除"));
        }

        InputStream stream;
        try {
            stream = aliyunOssUtil.openObjectStream(document.getFileKey());
        } catch (Exception e) {
            log.error("[parse-py] 原文件读取失败，documentId={}, fileKey={}", documentId, document.getFileKey(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Result.error(500, "原文件读取失败"));
        }

        MediaType mediaType = document.getMimeType() == null || document.getMimeType().isBlank()
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(document.getMimeType());
        String encodedName = URLEncoder.encode(document.getName() == null ? "document" : document.getName(),
                StandardCharsets.UTF_8).replace("+", "%20");

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + encodedName + "\"; filename*=UTF-8''" + encodedName);
        if (document.getFileSize() != null && document.getFileSize() > 0) {
            builder.contentLength(document.getFileSize());
        }
        return builder.body(new InputStreamResource(stream));
    }

    /**
     * 接收解析结果。返回体仍是项目统一的 Result，code=200 表示已处理（含「过期任务已忽略」）。
     */
    @PostMapping("/callback")
    public ResponseEntity<Result<String>> callback(@RequestBody ParseResultDTO result,
                                                   @RequestHeader(value = ParseConstant.CALLBACK_TOKEN_HEADER, required = false) String token) {
        if (!tokenValid(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Result.error(401, "解析回调口令无效"));
        }
        try {
            Result<String> handled = mindDocumentService.handleParseResult(result);
            return ResponseEntity.ok(handled);
        } catch (BusinessException e) {
            log.warn("[parse-py] 回调参数异常: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Result.error(e.getCode(), e.getMessage()));
        } catch (Exception e) {
            log.error("[parse-py] 解析回调处理失败", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Result.error(500, "解析回调处理失败"));
        }
    }

    private boolean tokenValid(String token) {
        String expected = parseProperties.getCallbackToken();
        if (expected == null || expected.isBlank() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    private ResponseEntity<Result<String>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Result.error(401, "解析口令无效"));
    }
}
