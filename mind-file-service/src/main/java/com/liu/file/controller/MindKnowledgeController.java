package com.liu.file.controller;


import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.liu.common.common.domain.ComKnowledgeVO;
import com.liu.file.Service.IKnowledgeCacheService;
import com.liu.file.Service.IMindKnowledgeService;
import com.liu.file.domain.DTO.KnowledgeDTO;
import com.liu.file.domain.Entity.Knowledge;
import com.liu.file.domain.VO.KnowledgeVO;
import com.liu.common.common.Result;
import com.liu.common.security.RequirePermission;
import com.liu.common.common.page.PageRequestDTO;
import com.liu.common.common.page.PageResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author mind-ai
 * @since 2025-11-18
 */
@RestController
@RequestMapping("/knowledge")
@RequiredArgsConstructor
@RefreshScope
public class MindKnowledgeController {
    
    private final IMindKnowledgeService mindKnowledgeService;
    
    private final IKnowledgeCacheService knowledgeCacheService;

    @RequirePermission("knowledge:add")
    @PostMapping("/add")
    public Result<Void> createKnowledge(@RequestBody KnowledgeDTO knowledgeDTO){
        mindKnowledgeService.addKnowledge(knowledgeDTO);
        return Result.success();
    }

    @RequirePermission("knowledge:view")
    @PostMapping("/page")
    public Result<PageResultVO<KnowledgeVO>> pageKnowledge(@RequestBody PageRequestDTO pageDTO){
        return mindKnowledgeService.pageSelect(pageDTO);
    }

    @RequirePermission("knowledge:delete")
    @DeleteMapping("/kbId")
    public Result<Void> deleteKnowledge(@RequestBody List<Long> kbId){
        mindKnowledgeService.deleteKnowledge(kbId);
        return Result.success();
    }

    @RequirePermission("knowledge:update")
    @PostMapping("/update")
    public Result<Void> updateKnowledge(@RequestBody KnowledgeDTO knowledgeDTO){
        mindKnowledgeService.updateKnowledge(knowledgeDTO);
        return Result.success();
    }

    @RequirePermission("knowledge:view")
    @GetMapping("/count")
    public Result<Long> countKnowledgeNum(){
        return mindKnowledgeService.countKnowledgeNum();
    }

    /**
     * 微服务暴露接口
     */
    @PostMapping("/list")
    public List<ComKnowledgeVO> list(@RequestBody List<Long> kbId){
        List<KnowledgeVO> knowledgeList = knowledgeCacheService.getKnowledgeList(kbId);
        return knowledgeList.stream()
                .map(knowledgeVO -> BeanUtil.copyProperties(knowledgeVO, ComKnowledgeVO.class)).collect(Collectors.toList());
    }

}