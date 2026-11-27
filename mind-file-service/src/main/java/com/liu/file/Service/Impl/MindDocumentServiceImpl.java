package com.liu.file.Service.Impl;

import cn.hutool.core.bean.BeanUtil;
import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.benmanes.caffeine.cache.Cache;
import com.liu.common.common.constant.RedisConstant;
import com.liu.common.common.constant.ParseConstant;
import com.liu.common.common.domain.DocumentMqMsgDTO;
import com.liu.common.common.domain.ParseResultDTO;
import com.liu.common.config.redis.StringRedisTemplateConfig;
import com.liu.file.Service.IDocumentCacheService;
import com.liu.file.config.ParseProperties;
import com.liu.file.config.PythonParseDispatcher;
import com.liu.file.config.RabbitMqSendUtil;
import com.liu.file.domain.Entity.Document;
import com.liu.file.feign.UploadFeignClient;
import com.liu.file.mapper.MindDocumentMapper;
import com.liu.file.Service.IMindDocumentService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.liu.file.domain.VO.DocumentVO;
import com.liu.file.domain.enumsPack.DocumentStatus;
import com.liu.file.Bloom.DocumentBloomFilterManager;
import com.liu.common.untils.AliyunOssUtil;
import com.liu.common.common.Result;
import com.liu.common.common.constant.MqConstant;
import com.liu.common.common.page.PageRequestDTO;
import com.liu.common.common.page.PageResultVO;
import com.liu.common.exception.BusinessException;
import com.liu.common.security.AuthContext;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author mind-ai
 * @since 2025-11-19
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MindDocumentServiceImpl extends ServiceImpl<MindDocumentMapper, Document> implements IMindDocumentService {

    private final RabbitMqSendUtil rabbitMqSendUtil;

    private final IDocumentCacheService  documentCacheService;

    private final UploadFeignClient uploadFeignClient;

    private final AliyunOssUtil aliyunOssUtil;

    private final Tika tika;

    @Lazy
    private final DocumentBloomFilterManager documentBloomFilterManager;

    private final StringRedisTemplateConfig.RedisCacheUtils redisCacheUtils;

    private final Cache<String, DocumentVO> documentCache;

    private final ParseProperties parseProperties;

    private final PythonParseDispatcher pythonParseDispatcher;

    private final org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate;


    @Override
    @SentinelResource(value = "file:addDocument", blockHandler = "addDocumentBlock")
    public Result<String> addDocument(Long klId, MultipartFile file) {
        if(klId == null){
            throw new BusinessException("知识库ID不能为空");
        }

        //直接调用统一上传文件服务
        Result<String> stringResult;
        try {
            stringResult = uploadFeignClient.uploadFile(file);
        } catch (FeignException e) {
            // Feign客户端异常
            log.error("调用上传服务失败, status:{}, message:{}", e.status(), e.getMessage(), e);
            throw new BusinessException("文件上传服务暂时不可用，请稍后重试");
        }

        if(stringResult == null || stringResult.getData() == null){
            throw new BusinessException("文档添加失败，文件上传失败");
        }
        String fileKey = stringResult.getData();

        Document documentRecord = null;
        try {
            //创建文档记录,保存到数据库
            documentRecord = createDocumentRecord(klId, file, fileKey);
        } catch (Exception e) {
            // 数据库写入失败需要回滚已经上传到 OSS 的文件，回滚失败也不能覆盖原始异常
            log.error("创建文档记录失败，准备回滚 OSS 文件, fileKey={}", fileKey, e);
            deleteDocInOss(fileKey);
            throw new BusinessException("文档记录保存失败，请稍后重试", e);
        }
        try {
            //保存到布隆过滤器
            documentBloomFilterManager.addDocumentToBloom(documentRecord.getId());
        }catch (Exception e){
            log.error("添加文档到布隆过滤器失败", e);
        }
        // 触发异步解析
        triggerDocumentParse(documentRecord);

        // 返回VO对象
        return Result.success(fileKey);
    }

    private void deleteDocInOss(String fileKey) {
        if (fileKey == null) {
            return;
        }
        try {
            aliyunOssUtil.deleteFile(fileKey);
        } catch (Exception e) {
            // 回滚失败只记录，避免把数据库异常替换成 OSS 异常
            log.error("回滚 OSS 文件失败, fileKey={}", fileKey, e);
        }
    }

    public Result<String> addDocumentBlock(Long klId, MultipartFile file, BlockException e) {
        log.error("文档添加失败，请求频率过高，请稍后重试", e);
        return Result.error("文档添加失败，请求频率过高，请稍后重试");
    }


    @Override
    public Result<PageResultVO<DocumentVO>> pageSelect(PageRequestDTO page, Long kbId) {
        if(page == null){
            throw new BusinessException("分页参数不能为空");
        }
        if(kbId == null){
            throw new BusinessException("知识库ID不能为空");
        }
                Long userId = currentUserId();
        LambdaQueryWrapper<Document> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Document::getKnowledgeId, kbId)
                .eq(Document::getCreatedByUserId, userId)
                .eq(Document::getIsDeleted, 0);
        Page<Document> pageResult = page(page.toMpPage(), lqw);
        List<DocumentVO> docList = pageResult.getRecords().stream().map(item -> BeanUtil.copyProperties(item, DocumentVO.class)).toList();
        PageResultVO<DocumentVO> result = PageResultVO.success(docList, pageResult.getTotal(), page);
        return Result.success(result);
    }


    @Override
    public Result<DocumentVO> getDocument(Long docId) {
        if (docId == null) {
            throw new BusinessException("文档ID不能为空");
        }
        DocumentVO document = documentCacheService.getDocument(docId);
        if (document == null) {
            throw new BusinessException("文档不存在或已被删除");
        }
        return Result.success(document);
    }


    @Override
    public void deleteDocument(Long docId) {
        if(docId == null){
            throw new BusinessException("文档ID不能为空");
        }
                Long userId = currentUserId();
        if(userId == null){
            throw new BusinessException("登陆过期");
        }
        //1.删除前校验
        Document document = getById(docId);
        if (document == null || document.getIsDeleted() == 1) {
            throw new BusinessException("文档不存在或已被删除");
        }

        //2.软删除DB中文档记录
        boolean deleteSuccess = doDeleteTransaction(docId);
        if (!deleteSuccess) {
            throw new BusinessException("文档删除失败");
        }

        processAfterDeleteSuccess(document, userId);

    }

    private void processAfterDeleteSuccess(Document document, Long userId) {
        Long docId = document.getId();
        //添加禁用缓存标记
        String cacheKey = RedisConstant.DOCUMENT_CACHE_DISABLE + userId + "_" + docId;
        redisCacheUtils.setWithRandomExpire(cacheKey, "1", RedisConstant.DOCUMENT_CACHE_DISABLE_TTL);
        log.info("缓存禁用标记设置成功，docId: {}", docId);

        //删除文档redis缓存
        String key = RedisConstant.DOCUMENT_ID + userId + "_" + docId;
        documentCacheService.deleteCountNum();
        redisCacheUtils.delete(key);
        log.info("文档redis缓存第一次删除成功，docId: {}", docId);

        //删除本地缓存
        documentCache.invalidate(userId + "_" + docId);

        //8.发送延迟删除消息（终极兜底方案）TODO: 目前没有延迟
        rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_REDIS_CACHE_DELETE,
                MqConstant.ROUT_KEY_DOCUMENT_REDIS_CACHE_DELETE, document, new CorrelationData(docId.toString()));

        sendDeleteIndexAndFileMsg(document);
    }

    private void sendDeleteIndexAndFileMsg(Document document) {
        //发送删除消息至es，向量数据库，oss存储
        DocumentMqMsgDTO documentMqMsgDTO = BeanUtil.copyProperties(document, DocumentMqMsgDTO.class);
        rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_ES_MILVUS_OSS_DELETE,
                MqConstant.ROUT_KEY_DOCUMENT_ES_DELETE, documentMqMsgDTO , new CorrelationData(document.getId().toString()));

        rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_ES_MILVUS_OSS_DELETE,
                MqConstant.ROUT_KEY_DOCUMENT_MILVUS_DELETE, documentMqMsgDTO , new CorrelationData(document.getId().toString()));

        rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_ES_MILVUS_OSS_DELETE,
                MqConstant.ROUT_KEY_DOCUMENT_OSS_DELETE, document.getFileKey() , new CorrelationData(document.getId().toString()));
    }


    public boolean doDeleteTransaction(Long docId) {
                Long userId = currentUserId();
        //1.软删除DB中文档记录
        LambdaUpdateWrapper<Document> lqw = new LambdaUpdateWrapper<>();
        lqw.eq(Document::getId, docId)
                .eq(Document::getIsDeleted, 0)
                .eq(Document::getCreatedByUserId, userId)
                .set(Document::getUpdatedTime, LocalDateTime.now())
                .set(Document::getIsDeleted, 1);
        boolean result = this.update(lqw);
        log.info("文档软删除结果: {}, docId: {}", result, docId);
        return result;
    }


    @Override
    public Result<Long> countDocumentNum() {
        Long num = documentCacheService.countNum();
        return Result.success(num);
    }


    //异步处理解析文件
    private void triggerDocumentParse(Document documentRecord) {
        log.info("触发文档异步解析，文档ID: {}", documentRecord.getId());
        try {
            rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_PARSE_ES_MILVUS, MqConstant.ROUT_KEY_DOCUMENT_PARSE,
                    documentRecord, new CorrelationData(documentRecord.getId().toString()));
        } catch (Exception e) {
            log.error("文档解析消息投递失败，文档ID: {}", documentRecord.getId(), e);
            updateDocumentStatus(documentRecord, DocumentStatus.FAILED, "解析任务投递失败，请稍后重试");
            invalidateDocCache(documentRecord);
            throw new BusinessException("解析任务投递失败，请稍后重试", e);
        }
    }


    //分析之后封装数据并添加至数据库
    private Document createDocumentRecord(Long klId, MultipartFile file, String fileKey) {
                Long userId = currentUserId();
        Document document = new Document();
        document.setName(file.getOriginalFilename());
        document.setFileKey(fileKey);
        document.setFileSize(file.getSize());
        document.setKnowledgeId(klId);
        document.setMimeType(file.getContentType());
        document.setFileExtension(extractFileExtension(Objects.requireNonNull(file.getOriginalFilename())));
        document.setStatus(DocumentStatus.UPLOADED);
        document.setCreatedByUserId(userId);
        document.setCreatedTime(LocalDateTime.now());
        document.setUpdatedTime(LocalDateTime.now());
        document.setIsDeleted(0);
        this.save(document);
        return document;
    }


    private String extractFileExtension(String filename) {
        int lastDotIndex = filename.lastIndexOf(".");
        return (lastDotIndex > 0) ? filename.substring(lastDotIndex + 1) : "";
    }

    @Override
    public void DocParse(Document documentRecord) {
        if (parseProperties.isPythonMode()) {
            dispatchToPython(documentRecord);
            return;
        }
        log.warn("[parse] mind.parse.mode=tika，走本地 Tika 解析（仅供对比/应急）");
        docParseWithTika(documentRecord);
    }

    /**
     * 异构链路：先把状态改成「解析中」，再把任务投递到 RabbitMQ，由 Python 解析微服务消费。
     * 结果由 Python 通过 HTTP 回调 {@code /api/document/parse/callback} 写回。
     */
    private void dispatchToPython(Document documentRecord) {
        log.info("[parse-py] 开始提交解析任务，文档ID: {}", documentRecord.getId());
        markParsing(documentRecord);
        try {
            pythonParseDispatcher.dispatch(documentRecord);
        } catch (Exception e) {
            String reason = "解析任务投递失败：" + safeErrorMessage(e);
            log.error("[parse-py] 解析任务投递失败，文档ID: {}", documentRecord.getId(), e);
            updateDocumentStatus(documentRecord, DocumentStatus.FAILED, reason);
            invalidateDocCache(documentRecord);
            throw new BusinessException("解析任务投递失败，请稍后重试", e);
        }
    }

    private String safeErrorMessage(Throwable e) {
        if (e == null) {
            return "未知错误";
        }
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }

    private void markParsing(Document documentRecord) {
        LambdaUpdateWrapper<Document> luw = new LambdaUpdateWrapper<>();
        luw.eq(Document::getId, documentRecord.getId())
                .eq(Document::getCreatedByUserId, documentRecord.getCreatedByUserId())
                .eq(Document::getIsDeleted, 0)
                .set(Document::getStatus, DocumentStatus.PARSING)
                .set(Document::getParseErrorMessage, null)
                .set(Document::getUpdatedTime, LocalDateTime.now());
        update(luw);
        documentRecord.setStatus(DocumentStatus.PARSING);
        invalidateDocCache(documentRecord);
        log.info("[parse-py] 文档状态已置为解析中，文档ID: {}", documentRecord.getId());
    }

    private void invalidateDocCache(Document documentRecord) {
        // 列表页/详情页有 Redis + Caffeine 缓存，状态变更后要让它们立刻看到「解析中」
        try {
            Long userId = documentRecord.getCreatedByUserId();
            if (userId != null) {
                redisCacheUtils.delete(RedisConstant.DOCUMENT_ID + userId + "_" + documentRecord.getId());
                documentCache.invalidate(userId + "_" + documentRecord.getId());
            }
        } catch (Exception e) {
            log.warn("[parse-py] 清理文档缓存失败，忽略: {}", e.getMessage());
        }
    }

    @Override
    public void invalidateDocumentCache(Document document) {
        invalidateDocCache(document);
    }

    /**
     * 旧链路：本地 Tika 解析。保留仅为 mode=tika 时对比/应急，默认不再走这里。
     */
    private void docParseWithTika(Document documentRecord) {
        log.info("开始解析文档(Tika)，文档ID: {}", documentRecord.getId());
        String fileKey = documentRecord.getFileKey();
        fileKey = fileKey.replaceFirst("^https?://.*?\\.aliyuncs\\.com/", "");
        Path tempFile = null;
        try {
            // 1. 下载OSS文件到临时目录
            tempFile = aliyunOssUtil.downloadToTemp(fileKey);
            log.info("文档下载完成，路径: {}", tempFile);

            // 2. 解析文本
            String content = parseFileContent(tempFile);
            if (content == null || content.isBlank()) {
                throw new BusinessException("文档未解析出有效正文，可能是扫描件或加密文件");
            }
            log.info("文档解析完成，字符数: {}", content.length());

            // 3. 提取页数
            Integer pageCount = getPageCount(tempFile, documentRecord.getMimeType());
            log.info("文档页数: {}", pageCount);

            // 4. 更新数据库
            updateDocumentContent(documentRecord, content, pageCount);

            // 5.1 把数据一同存入es当中,为全文检索做准备
            documentRecord.setContentText(content);
            documentRecord.setPageCount(pageCount);

            // 5.2 转化为common中的DocumentMqMsgDTO
            DocumentMqMsgDTO documentMqMsgDTO = BeanUtil.copyProperties(documentRecord, DocumentMqMsgDTO.class);

            rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_PARSE_ES_MILVUS, MqConstant.ROUT_KEY_DOCUMENT_SAVE,
                                documentMqMsgDTO, new CorrelationData(documentMqMsgDTO.getId().toString()));
            rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_PARSE_ES_MILVUS, MqConstant.ROUT_KEY_DOCUMENT_MILVUS,
                                documentMqMsgDTO, new CorrelationData(documentMqMsgDTO.getId().toString()));

        } catch (Exception e) {
            log.error("文档解析/es写入失败，文档ID: {}", documentRecord.getId(), e);
            updateDocumentStatus(documentRecord, DocumentStatus.FAILED, "文档解析或索引失败，请重试");
            throw new BusinessException("文档解析或索引失败，请稍后重试", e);
        } finally {
            // 5. 简化的临时文件清理（单次重试，砍掉锁定检查）
            cleanupTempFileSimple(tempFile);
        }
    }

    @Override
    public Result<String> reDocParse(Long docId) {
                Long userId = currentUserId();
        Document documentRecord = getOne(new LambdaQueryWrapper<Document>()
                .eq(Document::getCreatedByUserId, userId)
                .eq(Document::getId, docId));
        if (documentRecord == null) {
            return Result.error("文档不存在");
        }
        log.info("重新解析文档，文档ID: {}", documentRecord.getId());
        // 先回退到「已上传」并清空上次的错误信息，否则消费端会因状态已是完成/失败而直接跳过，重解析变成空操作
        update(new LambdaUpdateWrapper<Document>()
                .eq(Document::getCreatedByUserId, userId)
                .eq(Document::getId, documentRecord.getId())
                .set(Document::getStatus, DocumentStatus.UPLOADED)
                .set(Document::getParseErrorMessage, null));
        documentRecord.setStatus(DocumentStatus.UPLOADED);
        triggerDocumentParse(documentRecord);
        return Result.success("重新解析中...");
    }

    /**
     * Python 解析微服务的回调入口：写入正文、推进状态、再触发 ES/向量库更新。
     *
     * <p>幂等：同一文档重新解析会生成新 taskId，旧任务迟到的回调会被忽略；
     * 只要 Redis 任务标记还在，就必须与回调 taskId 完全一致才允许写库。</p>
     */
    @Override
    public Result<String> handleParseResult(ParseResultDTO result) {
        if (result == null || result.getDocumentId() == null || result.getDocumentId().isBlank()) {
            throw new BusinessException("回调参数不完整：documentId 不能为空");
        }
        Long docId;
        try {
            docId = Long.valueOf(result.getDocumentId());
        } catch (NumberFormatException e) {
            throw new BusinessException("回调参数非法：documentId 必须为数字字符串");
        }

        Document document = getById(docId);
        if (document == null || Integer.valueOf(1).equals(document.getIsDeleted())) {
            return Result.error("文档不存在或已删除，回调忽略");
        }

        String taskKey = ParseConstant.PARSE_TASK_KEY_PREFIX + docId;
        String timeoutKey = ParseConstant.PARSE_TIMEOUT_KEY_PREFIX + docId;
        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(timeoutKey))) {
            log.warn("[parse-py] 超时任务的迟到回调已忽略: documentId={}, taskId={}",
                    docId, result.getTaskId());
            return Result.success("解析任务已超时，迟到回调已忽略");
        }

        String pendingTaskId = stringRedisTemplate.opsForValue().get(taskKey);
        if (pendingTaskId == null || pendingTaskId.isBlank()) {
            log.warn("[parse-py] 解析任务不存在或已过期，回调忽略: documentId={}, taskId={}",
                    docId, result.getTaskId());
            return Result.success("解析任务不存在或已过期，回调忽略");
        }
        if (result.getTaskId() == null || !pendingTaskId.equals(result.getTaskId())) {
            log.warn("[parse-py] 过期任务回调已忽略: documentId={}, 期望={}, 实际={}",
                    docId, pendingTaskId, result.getTaskId());
            return Result.success("过期任务回调，已忽略");
        }

        if (!Boolean.TRUE.equals(result.getSuccess())) {
            String errMsg = buildErrorMessage(result);
            log.warn("[parse-py] 解析失败: documentId={}, taskId={}, error={}",
                    docId, result.getTaskId(), errMsg);
            updateDocumentStatus(document, DocumentStatus.FAILED, errMsg);
            invalidateDocCache(document);
        // taskKey 保留到 TTL 到期：迟到的旧任务回调仍需被拒绝，不能在这里删
            return Result.success("解析失败状态已记录");
        }

        String content = sanitizeContent(result.getContentText());
        if (content.isEmpty()) {
            updateDocumentStatus(document, DocumentStatus.FAILED, "解析结果正文为空");
            invalidateDocCache(document);
        // taskKey 保留到 TTL 到期：迟到的旧任务回调仍需被拒绝，不能在这里删
            return Result.error("解析结果正文为空，已标记为解析失败");
        }
        if (content.length() > parseProperties.getMaxContentChars()) {
            String msg = "解析正文超过上限（" + content.length() + " 字符），拒绝入库";
            log.error("[parse-py] {}", msg);
            updateDocumentStatus(document, DocumentStatus.FAILED, msg);
            invalidateDocCache(document);
        // taskKey 保留到 TTL 到期：迟到的旧任务回调仍需被拒绝，不能在这里删
            return Result.error(msg);
        }

        Integer pageCount = result.getPageCount() != null && result.getPageCount() > 0
                ? result.getPageCount()
                : estimatePageCount(content);

        LambdaUpdateWrapper<Document> luw = new LambdaUpdateWrapper<>();
        luw.eq(Document::getId, docId)
                .set(Document::getContentText, content)
                .set(Document::getPageCount, pageCount)
                .set(Document::getStatus, DocumentStatus.COMPLETED)
                .set(Document::getParseErrorMessage, null)
                .set(Document::getUpdatedTime, LocalDateTime.now());
        update(luw);

        document.setContentText(content);
        document.setPageCount(pageCount);
        document.setStatus(DocumentStatus.COMPLETED);
        invalidateDocCache(document);
        // taskKey 保留到 TTL 到期：迟到的旧任务回调仍需被拒绝，不能在这里删

        log.info("[parse-py] 解析完成: documentId={}, parser={}, chars={}, pages={}, 耗时={}ms",
                docId, result.getParser(), content.length(), pageCount, result.getDurationMs());

        sendIndexMessages(document, docId);
        return Result.success("解析结果已入库");
    }

    private String buildErrorMessage(ParseResultDTO result) {
        String code = result.getErrorCode() == null ? "PARSE_ERROR" : result.getErrorCode();
        String msg = result.getErrorMsg() == null ? "解析服务返回失败" : result.getErrorMsg();
        String full = code + ": " + msg;
        return full.length() > ParseConstant.MAX_ERROR_MSG_LENGTH
                ? full.substring(0, ParseConstant.MAX_ERROR_MSG_LENGTH)
                : full;
    }

    /**
     * 只清掉 NUL 等不可见控制字符，保留换行/制表符——Python 输出的 Markdown 结构不能被压平。
     */
    private String sanitizeContent(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.replace("\u0000", "")
                .replaceAll("[\\x01-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]", "");
        return cleaned.trim();
    }

    private void sendIndexMessages(Document document, Long docId) {
        try {
            DocumentMqMsgDTO dto = BeanUtil.copyProperties(document, DocumentMqMsgDTO.class);
            rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_PARSE_ES_MILVUS,
                    MqConstant.ROUT_KEY_DOCUMENT_SAVE, dto, new CorrelationData(docId.toString()));
            rabbitMqSendUtil.sendMsg(MqConstant.EXCHANGE_DOCUMENT_PARSE_ES_MILVUS,
                    MqConstant.ROUT_KEY_DOCUMENT_MILVUS, dto, new CorrelationData(docId.toString()));
        } catch (Exception e) {
            // 正文已入库，索引消息失败不回滚，记错误即可（列表/详情仍可看，ES 可后续重建）
            log.error("[parse-py] 发送 ES/向量库更新消息失败，文档ID: {}", docId, e);
        }
    }

    public void updateDocumentStatus(Document documentRecord, DocumentStatus status, String msg) {
        LambdaUpdateWrapper<Document> luw = new LambdaUpdateWrapper<>();
        luw.eq(Document::getCreatedByUserId, documentRecord.getCreatedByUserId())
                .eq(Document::getId, documentRecord.getId())
                .set(Document::getStatus, status)
                .set(Document::getUpdatedTime, LocalDateTime.now());
        if (msg != null && !msg.isEmpty()) {
            luw.set(Document::getParseErrorMessage, msg);
        }
        boolean updated = update(luw);
        if (!updated) {
            log.warn("文档状态更新失败: documentId={}, status={}", documentRecord.getId(), status);
        }
    }

    // ========== 核心简化：文本解析（只保留必要清洗） ==========
    private String parseFileContent(Path tempFile) {
        try {
            // 纯文本类文件直接按 UTF-8 读取：Tika 在本地存储模式下对中文短文本会返回空串
            String name = tempFile.getFileName().toString().toLowerCase();
            if (name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".csv")
                    || name.endsWith(".json") || name.endsWith(".log")) {
                return new String(Files.readAllBytes(tempFile), java.nio.charset.StandardCharsets.UTF_8)
                        .replaceAll("\\s+", " ")
                        .replaceAll("[\\x00-\\x1F\\x7F]", "")
                        .trim();
            }
            String content = tika.parseToString(tempFile);
            return content == null ? "" : content
                    .replaceAll("\\s+", " ")        // 所有空白符（换行/空格）→ 单个空格
                    .replaceAll("[\\x00-\\x1F\\x7F]", "") // 移除控制字符
                    .trim();
        } catch (IOException | TikaException e) {
            log.error("文本解析失败，file={}", tempFile, e);
            // 不能返回空串：空串会被上层当成「解析成功但内容为 0」，文档状态会错误地变成已完成
            throw new BusinessException("文档文本解析失败", e);
        }
    }

    // ========== 核心简化：页数提取（仅PDF精准，其他估算） ==========
    private Integer getPageCount(Path tempFile, String mimeType) {
        // PDF精准提取
        if ("application/pdf".equals(mimeType)) {
            try (PDDocument document = PDDocument.load(tempFile.toFile())) {
                return document.getNumberOfPages();
            } catch (Exception e) {
                log.warn("PDF页数提取失败，按内容估算", e);
            }
        }

        // 所有非PDF/提取失败的情况：按字符数估算（统一逻辑）
        try {
            String content = parseFileContent(tempFile);
            return estimatePageCount(content);
        } catch (Exception e) {
            log.warn("页数估算失败，默认1页", e);
            return 1;
        }
    }

    // 统一的页数估算逻辑（砍掉所有分支，极简）
    private Integer estimatePageCount(String content) {
        if (content == null || content.isEmpty()) return 1;
        int charCount = content.length();
        // 经验值：每页约2000字符（可根据你的文档场景调整）
        return Math.max(1, (int) Math.ceil((double) charCount / 2000));
    }


    private void updateDocumentContent(Document documentRecord, String content, Integer pageCount) {
        LambdaUpdateWrapper<Document> luw = new LambdaUpdateWrapper<>();
        luw.eq(Document::getCreatedByUserId, documentRecord.getCreatedByUserId())
                .eq(Document::getId, documentRecord.getId())
                .set(Document::getContentText, content)
                .set(Document::getPageCount, pageCount)
                .set(Document::getStatus, DocumentStatus.COMPLETED);
        update(luw);
    }

    private void cleanupTempFileSimple(Path tempFile) {
        if (tempFile == null || !Files.exists(tempFile)) return;

        try {
            Files.deleteIfExists(tempFile);
            log.debug("临时文件删除成功: {}", tempFile);
        } catch (IOException e) {
            // 单次重试
            try {
                Thread.sleep(500);
                Files.deleteIfExists(tempFile);
                log.debug("重试删除临时文件成功: {}", tempFile);
            } catch (Exception ex) {
                log.warn("临时文件删除失败，加入定时清理: {}", tempFile, ex);
                addToManualCleanupList(tempFile);
            }
        }
    }

    // ========== 兜底：定时清理（保留原有逻辑，无修改） ==========
    private void addToManualCleanupList(Path filePath) {
        try {
            Path cleanupLog = Paths.get(System.getProperty("java.io.tmpdir"), "mind_tempDoc_cleanup.log");
            Files.write(cleanupLog,
                    (filePath + " - " + LocalDateTime.now() + "\n").getBytes(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.error("记录清理日志失败", e);
        }
    }

    // 定时任务调用：批量清理过期临时文件
    public void cleanupAllTempFiles() {
        try {
            Path tempDir = Paths.get(System.getProperty("java.io.tmpdir"));
            Files.list(tempDir)
                    .filter(path -> path.getFileName().toString().startsWith("oss_temp_") ||
                            path.getFileName().toString().startsWith("doc_parse_"))
                    .filter(path -> {
                        try {
                            Instant fileTime = Files.getLastModifiedTime(path).toInstant();
                            return fileTime.isBefore(Instant.now().minus(Duration.ofHours(1)));
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .forEach(this::cleanupTempFileSimple);
        } catch (IOException e) {
            log.error("批量清理临时文件失败", e);
        }
    }
    
    /**
     * 当前登录用户（网关已校验并写入 userId 头，这里只做兜底校验）
     */
    private Long currentUserId() {
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new BusinessException("未登录或登录状态已失效");
        }
        return userId;
    }
}
