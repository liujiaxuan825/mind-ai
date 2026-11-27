package com.liu.file.Service.Impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.benmanes.caffeine.cache.Cache;
import com.liu.common.security.AuthContext;
import com.liu.common.untils.AliyunOssUtil;
import com.liu.file.Service.IKnowledgeCacheService;
import com.liu.file.Service.IMindDocumentService;
import com.liu.file.domain.DTO.KnowledgeDTO;
import com.liu.file.domain.Entity.Document;
import com.liu.file.domain.Entity.Knowledge;
import com.liu.file.mapper.MindKnowledgeMapper;
import com.liu.file.Service.IMindKnowledgeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.liu.file.domain.VO.KnowledgeVO;
import com.liu.file.Bloom.KnowledgeBloomFilterManager;
import com.liu.common.common.Result;
import com.liu.common.common.constant.RedisConstant;
import com.liu.common.common.page.PageRequestDTO;
import com.liu.common.common.page.PageResultVO;
import com.liu.common.config.redis.StringRedisTemplateConfig;
import com.liu.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;


/**
 * <p>
 *  知识库服务实现类
 * </p>
 *
 * @author mind-ai
 * @since 2025-11-18
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MindKnowledgeServiceImpl extends ServiceImpl<MindKnowledgeMapper, Knowledge> implements IMindKnowledgeService {

    private final IMindDocumentService  mindDocumentService;

    private final IKnowledgeCacheService iKnowledgeCacheService;

    private final StringRedisTemplateConfig.RedisCacheUtils redisCacheUtils;

    private final Cache<String, KnowledgeVO> knowledgeVOLocalCache;

    private final AliyunOssUtil aliyunOssUtil;
    @Lazy
    private final KnowledgeBloomFilterManager  knowledgeBloomFilterManager;

    @Lazy
    @Autowired
    private MindKnowledgeServiceImpl knowledgeServiceProxy;


    @Override
    public void addKnowledge(KnowledgeDTO knowledgeDTO) {
        if (knowledgeDTO == null) {
            throw new BusinessException("参数不能为空");
        }
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }
        Knowledge knowledge = new Knowledge();
        BeanUtil.copyProperties(knowledgeDTO, knowledge);
        knowledge.setUserId(userId);

        //存入数据库
        try {
            this.save(knowledge);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("知识库名称不能重复！");
        }

        //删除知识库数量的缓存
        iKnowledgeCacheService.deleteKnowledgeCountNum();

        Long id = knowledge.getId();
        //存入本地缓存， 布隆和redis
        try {
            knowledgeVOLocalCache.put(id.toString(), BeanUtil.copyProperties(knowledge, KnowledgeVO.class));
        } catch (Exception e) {
            log.error("写入本地缓存失败");
        }
        try {
            knowledgeBloomFilterManager.addKnowledgeToBloom(id);
        } catch (Exception e) {
            log.error("布隆过滤器新增ID失败");
        }

        redisCacheUtils.setWithRandomExpire(RedisConstant.KNOWLEDGE_ID + userId + "_" + id, BeanUtil.copyProperties(knowledge, KnowledgeVO.class), RedisConstant.KNOWLEDGE_ID_TTL);
    }

    /**
     * @param pageDTO
     * @return
     */
    @Override
    public Result<PageResultVO<KnowledgeVO>> pageSelect(PageRequestDTO pageDTO) {
        if (pageDTO == null) {
            throw new BusinessException("参数不能为空");
        }
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }
        LambdaQueryWrapper<Knowledge> lqw = new LambdaQueryWrapper<>();
        lqw.eq(Knowledge::getUserId, userId)
                .select(Knowledge::getId);
        //TODO: 默认mybatis-plus分页查询，后续可以优化
        Page<Knowledge> page = this.page(pageDTO.toMpPage(), lqw);
        List<Long> ids = page.getRecords().stream().map(Knowledge::getId).toList();
        List<KnowledgeVO> knowledgeList = iKnowledgeCacheService.getKnowledgeList(ids);
        // document_count 这一列历史数据没有维护（全是 0/null），列表页上的「x 个文档」直接用实时统计补齐
        for (KnowledgeVO vo : knowledgeList) {
            long docCount = mindDocumentService.count(new LambdaQueryWrapper<Document>()
                    .eq(Document::getKnowledgeId, vo.getId())
                    .eq(Document::getIsDeleted, 0));
            vo.setDocumentCount((int) docCount);
        }
        PageResultVO<KnowledgeVO> result = PageResultVO.success(knowledgeList, page.getTotal(), pageDTO);
        return Result.success(result);
    }

    @Override
    public void deleteKnowledge(List<Long> kbId) {
        if (kbId == null || kbId.isEmpty()) {
            throw new BusinessException("知识库列表不能为空");
        }
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }
        LambdaQueryWrapper<Knowledge> knowLqw = new LambdaQueryWrapper<>();
        // 只允许操作自己的知识库，避免按 id 越权删除他人数据。
        // 这里查完整实体，避免只 select 少量字段时 MyBatis 映射出空对象。
        knowLqw.in(Knowledge::getId, kbId)
                .eq(Knowledge::getUserId, userId);
        List<Knowledge> list = this.list(knowLqw);
        if(list.isEmpty()){
            throw new BusinessException("知识库不存在！");
        }
        List<Long> realDeleteIds = list.stream()
                .filter(Objects::nonNull)
                .map(Knowledge::getId)
                .filter(Objects::nonNull)
                .toList();
        knowledgeServiceProxy.deleteKnowledgeAndDocuments(realDeleteIds);
        knowledgeServiceProxy.deleteCacheKnoAndDoc(realDeleteIds, list);
    }

    @Async("commonThreadPool")
    public void deleteCacheKnoAndDoc(List<Long> kbId, List<Knowledge> list){
        //删除知识库redis缓存和本地缓存
        for (Long id : kbId) {
            iKnowledgeCacheService.deleteKnowledge(id);
            try {
                knowledgeVOLocalCache.invalidate(id.toString());
            } catch (Exception e) {
                log.error("删除知识库本地缓存失败", e);
            }
        }
        //删除知识库数量缓存
        iKnowledgeCacheService.deleteKnowledgeCountNum();
        //删除阿里云oss中知识库封面的图片
        List<String> keys = list.stream()
                .filter(knowledge -> knowledge.getCoverUrl() != null)
                .map(knowledge -> knowledge.getCoverUrl().replaceFirst("^https?://.*?\\.aliyuncs\\.com/", ""))
                .toList();
        if(keys.isEmpty()){
            return;
        }
        try {
            aliyunOssUtil.deleteFiles(keys);
        } catch (Exception e) {
            log.error("删除知识库封面图片失败", e);
        }
    }

    /**
     * 删除知识库时级联删除其中的有效文档。
     *
     * <p>空知识库直接删除；有文档时沿用单文档删除链路，确保 DB 软删除、
     * Redis/Caffeine 缓存失效以及 ES/Milvus/OSS 清理消息都不会漏掉。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteKnowledgeAndDocuments(List<Long> kbId){
        if(kbId == null || kbId.isEmpty()){
            throw new BusinessException("知识库列表不能为空");
        }
        LambdaQueryWrapper<Document> lqw = new LambdaQueryWrapper<>();
        // 只处理未删除的文档；已软删除的历史文档不参与级联，避免误判非空。
        lqw.in(Document::getKnowledgeId, kbId)
                .eq(Document::getIsDeleted, 0);
        List<Document> documents = mindDocumentService.list(lqw);
        for (Document document : documents) {
            // 单文档删除内部会做权限、缓存和 ES/Milvus/OSS 消息处理。
            mindDocumentService.deleteDocument(document.getId());
        }
        removeByIds(kbId);
    }

    @Override
    public void updateKnowledge(KnowledgeDTO knowledgeDTO) {
        if(knowledgeDTO == null){
            throw new BusinessException("参数不能为空");
        }
        if(knowledgeDTO.getId() == null){
            throw new BusinessException("知识库ID不能为空");
        }
        if(knowledgeDTO.getName() == null || knowledgeDTO.getName().isBlank()){
            throw new BusinessException("知识库名称不能为空");
        }
        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }
        Knowledge existing = knowledgeDTO.getId() == null ? null : getById(knowledgeDTO.getId());
        if (existing == null) {
            throw new BusinessException("知识库不存在");
        }
        if (!userId.equals(existing.getUserId())) {
            throw new BusinessException("无权修改他人的知识库");
        }
        Knowledge knowledge = BeanUtil.copyProperties(knowledgeDTO, Knowledge.class);
        knowledge.setUserId(userId);
        boolean success = updateById(knowledge);
        if(!success){
            throw new BusinessException("知识库更新失败，请稍后重试");
        }
        iKnowledgeCacheService.updateKnowledge(knowledge);
    }

    @Override
    public Result<Long> countKnowledgeNum() {
        Long countNum = iKnowledgeCacheService.knowledgeCountNum();
        return Result.success(countNum);
    }

}
