package com.liu.search.domain.VO;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 检索分页结果。
 *
 * <p>刻意不直接复用 {@code PageResultVO}：检索有两个容易混淆的“数量”——
 * {@code total} 是命中的<b>文档数</b>（文档级去重后的真实条数），
 * {@code fragmentTotal} 是命中的<b>切片数</b>（同一文档可能有很多片段），
 * 两者必须分开返回，前端不能再把相关度或片段数当成文档条数展示。</p>
 */
@Data
public class SearchPageVO {

    private Integer pageNum;

    private Integer pageSize;

    /** 命中的文档数（去重后，用于分页） */
    private Long total;

    private Integer totalPages;

    private List<SearchResultVO> list = new ArrayList<>();

    private Boolean hasPrevious;

    private Boolean hasNext;

    /** 命中的内容切片数（不代表文档数） */
    private Long fragmentTotal;

    /** Elasticsearch 查询耗时（毫秒） */
    private Long tookMs;

    public static SearchPageVO empty(Integer pageNum, Integer pageSize) {
        SearchPageVO vo = new SearchPageVO();
        vo.setPageNum(pageNum);
        vo.setPageSize(pageSize);
        vo.setTotal(0L);
        vo.setFragmentTotal(0L);
        vo.setTookMs(0L);
        vo.setTotalPages(0);
        vo.setHasPrevious(false);
        vo.setHasNext(false);
        return vo;
    }

    public static SearchPageVO of(Integer pageNum, Integer pageSize, Long total,
                                  Long fragmentTotal, Long tookMs, List<SearchResultVO> list) {
        SearchPageVO vo = new SearchPageVO();
        vo.setPageNum(pageNum);
        vo.setPageSize(pageSize);
        vo.setTotal(total == null ? 0L : total);
        vo.setFragmentTotal(fragmentTotal == null ? 0L : fragmentTotal);
        vo.setTookMs(tookMs == null ? 0L : tookMs);
        vo.setList(list == null ? new ArrayList<>() : list);
        int totalPages = (pageSize == null || pageSize == 0 || vo.getTotal() == 0)
                ? 0 : (int) Math.ceil((double) vo.getTotal() / pageSize);
        vo.setTotalPages(totalPages);
        vo.setHasPrevious(pageNum != null && pageNum > 1);
        vo.setHasNext(pageNum != null && pageNum < totalPages);
        return vo;
    }
}
