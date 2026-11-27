package com.liu.common.untils;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * 阿里云OSS工具类
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnBean(OSS.class)
@Lazy
public class AliyunOssUtil {
    @Value("${aliyun.oss.endpoint}")
    private String endpoint;

    @Value("${aliyun.oss.bucket-name}")
    private String bucketName;

    @Value("${aliyun.oss.url-prefix:}")
    private String urlPrefix;

    /**
     * 本地存储模式：阿里云 OSS 不可用时（比如 AccessKey 被停用），把文件落到本机磁盘，
     * 上传/下载/删除与 OSS 走同一套接口，业务代码无需改动。返回的文件标识为 local://{objectName}
     */
    @Value("${aliyun.oss.local-mode:false}")
    private boolean localMode;

    @Value("${aliyun.oss.local-dir:${java.io.tmpdir}/mind-ai-files}")
    private String localDir;

    private final OSS ossClient;


    /**
     * 上传文件到OSS（通用方法）
     *
     * @param file Spring MVC接收的文件对象
     * @return 文件的完整访问URL
     */
    public String uploadFile(MultipartFile file) {
        // 参数校验
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }

        // 生成唯一文件名
        String originalFilename = file.getOriginalFilename();
        String fileExtension = getFileExtension(originalFilename);
        String objectName = generateFileName(fileExtension);

        return uploadFile(file, objectName);
    }

    /**
     * 上传文件到OSS（指定文件名）
     *
     * @param file       Spring MVC接收的文件对象
     * @param objectName 在OSS中存储的文件路径和名称
     * @return 文件的完整访问URL
     */
    public String uploadFile(MultipartFile file, String objectName) {
        // 参数校验
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }
        if (objectName == null || objectName.trim().isEmpty()) {
            throw new IllegalArgumentException("对象名不能为空");
        }

        if (localMode) {
            try (InputStream inputStream = file.getInputStream()) {
                Path target = localFile(objectName);
                Files.createDirectories(target.getParent());
                Files.copy(inputStream, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                log.info("[local-storage] 文件已写入本地磁盘: {} ({} bytes)", target, Files.size(target));
                return generateFileUrl(objectName);
            } catch (IOException e) {
                throw new RuntimeException("文件上传失败(本地存储): " + e.getMessage(), e);
            }
        }


        try (InputStream inputStream = file.getInputStream()) {
            // 创建上传请求
            PutObjectRequest putObjectRequest = new PutObjectRequest(bucketName, objectName, inputStream);

            // 执行上传
            ossClient.putObject(putObjectRequest);

            // 返回文件的访问URL
            return generateFileUrl(objectName);

        } catch (OSSException | ClientException | IOException e) {
            throw new RuntimeException("文件上传失败: " + e.getMessage(), e);
        }
    }

    /**
     * 删除OSS中的文件
     *
     * @param objectName 在OSS中存储的文件路径和名称
     */
    public void deleteFile(String objectName) {
        if (objectName == null || objectName.trim().isEmpty()) {
            return;
        }
        if (localMode) {
            try {
                Files.deleteIfExists(localFile(objectName));
            } catch (IOException e) {
                log.warn("[local-storage] 删除本地文件失败: {}", objectName, e);
            }
            return;
        }
        ossClient.deleteObject(bucketName, objectName);
    }

    public void deleteFiles(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return;
        }
        if (localMode) {
            keys.forEach(this::deleteFile);
            return;
        }
        DeleteObjectsRequest deleteObjectsRequest = new DeleteObjectsRequest(bucketName);
        deleteObjectsRequest.setKeys(keys);
        ossClient.deleteObjects(deleteObjectsRequest);
    }

    /**
     * 生成唯一文件名
     *
     * @param fileExtension 文件扩展名（包含点，如 ".jpg"）
     * @return 唯一文件名
     */
    private String generateFileName(String fileExtension) {
        return UUID.randomUUID().toString().replace("-", "") + fileExtension;
    }

    /**
     * 获取文件扩展名
     *
     * @param filename 原始文件名
     * @return 文件扩展名（如 ".jpg"）
     */
    private String getFileExtension(String filename) {
        if (filename == null || filename.lastIndexOf(".") == -1) {
            return ""; // 没有扩展名
        }
        return filename.substring(filename.lastIndexOf("."));
    }

    /**
     * 生成文件的完整访问URL
     *
     * @param objectName 在OSS中的文件名
     * @return 完整URL
     */
    private String generateFileUrl(String objectName) {
        if (localMode) {
            return "local://" + objectName;
        }
        if (urlPrefix != null && !urlPrefix.isEmpty()) {
            return urlPrefix + objectName;
        }
        return "https://" + bucketName + "." + endpoint + "/" + objectName;
    }

    /**
     * 把各种形态的 fileKey（local://xxx、https://bucket.oss.../xxx、裸 objectName）统一解析成本地路径
     */
    private Path localFile(String key) {
        String k = key == null ? "" : key.trim();
        if (k.startsWith("local://")) {
            k = k.substring("local://".length());
        }
        if (k.startsWith("http://") || k.startsWith("https://")) {
            int slash = k.indexOf('/', k.indexOf("//") + 2);
            k = slash >= 0 ? k.substring(slash + 1) : k;
        }
        return Paths.get(localDir).resolve(k).normalize();
    }


    /**
     * 从阿里云下载文件到服务器
     *
     * @param fileKey
     * @return path对象
     */
    public Path downloadToTemp(String fileKey) throws IOException {
        // 本地存储模式：直接复制磁盘文件
        if (localMode) {
            Path source = localFile(fileKey);
            if (!Files.exists(source)) {
                throw new IOException("本地文件不存在: " + source);
            }
            long size = Files.size(source);
            if (size > 50 * 1024 * 1024) {
                throw new IOException("文件大小超过50MB限制，当前大小: " + size + " bytes");
            }
            // 临时文件必须保留原扩展名，否则 Tika 按 ".tmp" 识别不出类型，正文会被解析成空字符串
            String suffix = source.getFileName().toString();
            int dot = suffix.lastIndexOf('.');
            suffix = dot >= 0 ? suffix.substring(dot) : ".bin";
            Path tempFile = Files.createTempFile("doc_parse_", suffix);
            Files.copy(source, tempFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            log.info("[local-storage] 文件复制完成，fileKey: {}, 大小: {} bytes", fileKey, size);
            return tempFile;
        }

        // 1. 检查文件大小（限制在50MB以内）
        long fileSize = getFileSize(fileKey);
        if (fileSize > 50 * 1024 * 1024) {
            throw new IOException("文件大小超过50MB限制，当前大小: " + fileSize + " bytes");
        }

        if (fileSize <= 0) {
            throw new IOException("文件大小异常: " + fileSize);
        }

        // 2. 在服务器临时目录创建文件（保留原扩展名，否则 Tika 识别不出类型，正文解析为空）
        String suffix = fileKey == null ? "" : fileKey;
        if (suffix.contains("?")) {
            suffix = suffix.substring(0, suffix.indexOf('?'));
        }
        int dot = suffix.lastIndexOf('.');
        suffix = dot >= 0 ? suffix.substring(dot) : ".bin";
        Path tempFile = Files.createTempFile("doc_parse_", suffix);

        try (InputStream inputStream = ossClient.getObject(bucketName, fileKey).getObjectContent();
             OutputStream outputStream = Files.newOutputStream(tempFile)) {

            // 3. 流式复制文件内容
            byte[] buffer = new byte[8192];
            int bytesRead;
            long totalBytes = 0;

            while ((bytesRead = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
                totalBytes += bytesRead;
            }

            log.info("文件下载完成，fileKey: {}, 大小: {} bytes", fileKey, totalBytes);
            return tempFile;

        } catch (Exception e) {
            // 4. 如果下载失败，清理临时文件
            Files.deleteIfExists(tempFile);
            throw new IOException("文件下载失败: " + e.getMessage(), e);
        }
    }

    /**
     * 获取文件大小
     */
    private long getFileSize(String fileKey) {
        if (localMode) {
            try {
                Path p = localFile(fileKey);
                return Files.exists(p) ? Files.size(p) : -1;
            } catch (Exception e) {
                log.error("[local-storage] 获取文件大小失败", e);
                return -1;
            }
        }
        try {
            ObjectMetadata metadata = ossClient.getObjectMetadata(bucketName, fileKey);
            return metadata.getContentLength();
        } catch (Exception e) {
            log.error("获取文件大小失败", e);
            return -1;
        }
    }

    /**
     * 初始化分块上传，返回uploadId
     * @param objectKey
     * @return uploadId
     */
    public String initiateMultipartUpload(String objectKey) {
        ensureOssMode("分片上传");
        InitiateMultipartUploadRequest request = new InitiateMultipartUploadRequest(bucketName, objectKey);
        return ossClient.initiateMultipartUpload(request).getUploadId();
    }

    /**
     * 分片上传依赖 OSS 的 multipart 接口，本地存储模式下直接给出明确提示
     */
    private void ensureOssMode(String action) {
        if (localMode) {
            throw new UnsupportedOperationException("本地存储模式不支持" + action + "，请使用普通上传 /api/upload/file");
        }
    }

    /**
     * 生成分块上传URL
     * @param objectKey
     * @param uploadId
     * @param chunkNumber
     * @return url
     */
    public String generateChunkUploadUrl(String objectKey, String uploadId, Integer chunkNumber) {
        ensureOssMode("分片上传");
        Date expiration = new Date(System.currentTimeMillis() + 3600 * 1000);
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(bucketName, objectKey, HttpMethod.PUT);
        request.setExpiration(expiration);
        request.addQueryParameter("uploadId", uploadId);
        request.addQueryParameter("chunkNumber", String.valueOf(chunkNumber));
        return ossClient.generatePresignedUrl(request).toString();
    }

    /**
     *
     * @param objectKey
     * @param uploadId
     * @return
     */
    public List<PartSummary> listUploadedParts(String objectKey, String uploadId) {
        ensureOssMode("分片上传");
        ListPartsRequest request = new ListPartsRequest(bucketName, objectKey, uploadId);
        return ossClient.listParts(request).getParts();
    }

    /**
     * 合并所有分片
     * @param objectKey
     * @param uploadId
     * @param partETags
     */
    public void completeMultipartUpload(String objectKey, String uploadId, List<PartETag> partETags) {
        ensureOssMode("分片上传");
        CompleteMultipartUploadRequest request = new CompleteMultipartUploadRequest(bucketName, objectKey, uploadId, partETags);
        ossClient.completeMultipartUpload(request);
    }

    public boolean isObjectExist(String objectKey) {
        if (localMode) {
            return objectKey != null && Files.exists(localFile(objectKey));
        }
        return ossClient.doesObjectExist(bucketName, objectKey);
    }

    /**
     * 流式读取文件内容（不落临时文件），供内部「文档下载」接口直接转发给解析服务。
     * 调用方负责关闭流。
     */
    public InputStream openObjectStream(String fileKey) throws IOException {
        if (fileKey == null || fileKey.isBlank()) {
            throw new IOException("文件标识为空");
        }
        if (localMode) {
            Path source = localFile(fileKey);
            if (!Files.exists(source)) {
                throw new IOException("本地文件不存在: " + source);
            }
            return Files.newInputStream(source);
        }
        try {
            return ossClient.getObject(bucketName, normalizeObjectKey(fileKey)).getObjectContent();
        } catch (Exception e) {
            throw new IOException("OSS 文件读取失败: " + e.getMessage(), e);
        }
    }

    /**
     * 把 local://xxx、https://bucket.oss-cn-xxx.aliyuncs.com/xxx、裸 objectName 统一成 objectName
     */
    private String normalizeObjectKey(String fileKey) {
        String k = fileKey.trim();
        if (k.startsWith("local://")) {
            k = k.substring("local://".length());
        }
        if (k.startsWith("http://") || k.startsWith("https://")) {
            int slash = k.indexOf('/', k.indexOf("//") + 2);
            k = slash >= 0 ? k.substring(slash + 1) : k;
        }
        if (k.contains("?")) {
            k = k.substring(0, k.indexOf('?'));
        }
        return k;
    }

}