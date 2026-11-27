package com.liu.search.controller;

import com.liu.common.common.Result;
import com.liu.common.security.RequirePermission;
import com.liu.search.Service.IDocumentSearchService;
import com.liu.search.domain.DTO.DocSearchDTO;
import com.liu.search.domain.DTO.GlobalSearchDTO;
import com.liu.search.domain.VO.SearchPageVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/search")
@RequiredArgsConstructor
@RefreshScope
public class DocumentSearchController {

    private final IDocumentSearchService documentSearchService;

    /**
     * 全局检索：检索当前用户全部文档，返回文档级结果 + 高亮片段
     */
    @RequirePermission("search:global")
    @PostMapping("/global/data")
    public Result<SearchPageVO> pageSearch(@RequestBody GlobalSearchDTO dto) {
        return documentSearchService.search(dto);
    }

    /**
     * 指定知识库检索：只在该知识库内检索
     */
    @RequirePermission("search:doc")
    @PostMapping("/document/data")
    public Result<SearchPageVO> docSearch(@RequestBody DocSearchDTO dto) {
        return documentSearchService.docSearch(dto);
    }

}
