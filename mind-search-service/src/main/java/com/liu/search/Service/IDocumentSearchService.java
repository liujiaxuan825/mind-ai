package com.liu.search.Service;

import com.liu.common.common.Result;
import com.liu.search.domain.DTO.DocSearchDTO;
import com.liu.search.domain.DTO.GlobalSearchDTO;
import com.liu.search.domain.VO.SearchPageVO;

public interface IDocumentSearchService {

    /**
     * 全局检索：当前用户名下全部知识库的文档
     */
    Result<SearchPageVO> search(GlobalSearchDTO dto);

    /**
     * 指定知识库检索
     */
    Result<SearchPageVO> docSearch(DocSearchDTO dto);

}
