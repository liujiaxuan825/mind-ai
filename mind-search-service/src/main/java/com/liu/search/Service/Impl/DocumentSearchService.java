package com.liu.search.Service.Impl;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.InnerHitsResult;
import com.liu.common.common.Result;
import com.liu.common.common.domain.ComKnowledgeVO;
import com.liu.common.common.page.PageRequestDTO;
import com.liu.common.exception.BusinessException;
import com.liu.common.security.AuthContext;
import com.liu.search.Service.IDocumentSearchService;
import com.liu.search.domain.DTO.DocSearchDTO;
import com.liu.search.domain.DTO.GlobalSearchDTO;
import com.liu.search.domain.Entity.EsDocument;
import com.liu.search.domain.VO.SearchPageVO;
import com.liu.search.domain.VO.SearchResultVO;
import com.liu.search.feign.KnowledgeFeignClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 文档全文检索。
 *
 * <p>检索链路（文档入库 → 查询 → 展示）：
 * <ol>
 *   <li>入库：file-service 解析完成后发 MQ，search-service 先按 originalDocId 删除旧切片，
 *       再按「确定性 id = 文档id_切片序号」重建并 refresh，保证重解析不会留下旧内容；</li>
 *   <li>查询：标题短语 &gt; 正文短语 &gt; 标题/正文 best_fields &gt; phrase_prefix，
 *       标题权重更高，保证“标题命中”的文档排在前面；</li>
 *   <li>聚合：collapse(originalDocId.keyword) 一个文档一条结果，inner_hits 取高亮片段；</li>
 *   <li>计数：total 用 cardinality 聚合拿<b>去重后的文档数</b>，fragmentTotal 是切片命中数，
 *       两者分开返回，相关度 score 只用于排序，绝不冒充条数。</li>
 * </ol>
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DocumentSearchService implements IDocumentSearchService {

    private static final String INDEX = "document_docs";
    private static final String HIGHLIGHT_PRE = "<em class=\"search-highlight\">";
    private static final String HIGHLIGHT_POST = "</em>";
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_SNIPPETS = 3;
    private static final int PREVIEW_LENGTH = 120;
    private static final int MAX_FROM = 10000;

    private final ElasticsearchClient elasticsearchClient;

    private final KnowledgeFeignClient knowledgeFeignClient;

    @Override
    public Result<SearchPageVO> search(GlobalSearchDTO dto) {
        String keyword = dto == null ? null : dto.getKeyWord();
        PageRequestDTO page = dto == null ? null : dto.getPage();
        return doSearch(keyword, null, page);
    }

    @Override
    public Result<SearchPageVO> docSearch(DocSearchDTO dto) {
        if (dto == null || dto.getKnowledgeId() == null) {
            throw new BusinessException("请选择要检索的知识库");
        }
        return doSearch(dto.getKeyWord(), dto.getKnowledgeId(), dto.getPage());
    }

    private Result<SearchPageVO> doSearch(String rawKeyword, Long knowledgeId, PageRequestDTO page) {
        String keyword = normalizeKeyword(rawKeyword);
        PageRequestDTO pageDTO = normalizePage(page);
        if (keyword == null || keyword.isEmpty()) {
            return Result.success(SearchPageVO.empty(pageDTO.getPageNum(), pageDTO.getPageSize()));
        }

        String userId = AuthContext.getUserId() == null ? null : AuthContext.getUserId().toString();
        if (userId == null) {
            throw new BusinessException("请先登录");
        }

        int from = (pageDTO.getPageNum() - 1) * pageDTO.getPageSize();
        if (from >= MAX_FROM) {
            throw new BusinessException("检索结果过多，请细化关键词");
        }

        List<Query> filters = new ArrayList<>();
        filters.add(termQuery("author", userId));
        if (knowledgeId != null) {
            filters.add(termQuery("knowledgeId", knowledgeId));
        }

        BoolQuery bool = new BoolQuery.Builder()
                .must(buildKeywordQuery(keyword))
                .filter(filters)
                .build();

        SearchRequest.Builder request = new SearchRequest.Builder()
                .index(INDEX)
                .query(bool._toQuery())
                .from(from)
                .size(pageDTO.getPageSize())
                .trackTotalHits(t -> t.enabled(true))
                .sort(s -> s.score(sc -> sc.order(SortOrder.Desc)))
                // 分数相同时按文档 id 稳定排序，保证翻页不会重复/漏文档
                .sort(s -> s.field(f -> f.field("originalDocId.keyword").order(SortOrder.Asc)))
                .source(src -> src.filter(f -> f.includes(
                        "title", "content", "originalDocId", "knowledgeId")))
                // 文档维度真实条数：collapse 后 total 仍是切片数，必须用基数聚合
                .aggregations("distinct_docs", a -> a
                        .cardinality(c -> c.field("originalDocId.keyword").precisionThreshold(40000)))
                .highlight(h -> h
                        .preTags(HIGHLIGHT_PRE)
                        .postTags(HIGHLIGHT_POST)
                        .requireFieldMatch(false)
                        .fields("title", f -> f.fragmentSize(80).numberOfFragments(1)))
                .collapse(c -> c
                        .field("originalDocId.keyword")
                        .innerHits(ih -> ih
                                .name("snippets")
                                .size(MAX_SNIPPETS)
                                .highlight(h -> h
                                        .preTags(HIGHLIGHT_PRE)
                                        .postTags(HIGHLIGHT_POST)
                                        .fields("content", f -> f.fragmentSize(PREVIEW_LENGTH)
                                                .numberOfFragments(1)))));
        try {
            SearchResponse<EsDocument> response = elasticsearchClient.search(request.build(), EsDocument.class);
            long documentTotal = 0L;
            if (response.aggregations() != null && response.aggregations().containsKey("distinct_docs")) {
                documentTotal = response.aggregations().get("distinct_docs").cardinality().value();
            }
            long fragmentTotal = response.hits().total() == null
                    ? 0L : response.hits().total().value();

            List<SearchResultVO> results = response.hits().hits().stream()
                    .map(this::toResultVO)
                    .collect(Collectors.toList());
            fillKnowledgeName(results);

            // 聚合异常时宁可把 total 取成当前页条数，也不要回退成切片数（那正是“10 条”误报的来源）
            if (documentTotal <= 0 && !results.isEmpty()) {
                documentTotal = results.size();
                log.warn("distinct_docs 聚合为空，total 暂按当前页文档数返回: keyword={}", keyword);
            }

            log.info("检索完成: keyword={}, knowledgeId={}, docs={}, fragments={}, took={}ms",
                    keyword, knowledgeId, documentTotal, fragmentTotal, response.took());
            return Result.success(SearchPageVO.of(pageDTO.getPageNum(), pageDTO.getPageSize(),
                    documentTotal, fragmentTotal, response.took(), results));
        } catch (IOException e) {
            log.error("检索失败, keyword={}, knowledgeId={}", keyword, knowledgeId, e);
            throw new BusinessException("检索服务暂时不可用，请稍后重试");
        }
    }

    /**
     * 关键词查询：
     * 标题短语（权重最高）→ 正文短语 → 标题/正文 best_fields → phrase_prefix 兜底。
     * minimumShouldMatch 用 2&lt;75%：1~2 个词必须全命中，避免一个通用词把所有文档都捞进来。
     */
    private Query buildKeywordQuery(String keyword) {
        return BoolQuery.of(b -> b
                .should(s -> s.matchPhrase(m -> m.field("title").query(keyword).slop(2).boost(8f)))
                .should(s -> s.matchPhrase(m -> m.field("content").query(keyword).slop(2).boost(4f)))
                .should(s -> s.multiMatch(m -> m
                        .query(keyword)
                        .fields("title^4", "content^1")
                        .type(TextQueryType.BestFields)
                        .minimumShouldMatch("2<75%")))
                .should(s -> s.multiMatch(m -> m
                        .query(keyword)
                        .fields("title^3", "content^1")
                        .type(TextQueryType.PhrasePrefix)
                        .minimumShouldMatch("2<75%")))
                .minimumShouldMatch("1")
        )._toQuery();
    }

    private Query termQuery(String field, Object value) {
        if (value instanceof Long longValue) {
            return Query.of(q -> q.term(t -> t.field(field).value(longValue)));
        }
        return Query.of(q -> q.term(t -> t.field(field).value(String.valueOf(value))));
    }

    private SearchResultVO toResultVO(Hit<EsDocument> hit) {
        SearchResultVO vo = new SearchResultVO();
        EsDocument source = hit.source();
        if (source != null) {
            vo.setDocumentId(source.getOriginalDocId());
            vo.setDocumentName(source.getTitle());
            vo.setKnowledgeId(source.getKnowledgeId());
            vo.setContentPreview(truncate(source.getContent()));
        }
        vo.setScore(hit.score());

        List<String> titleHighlights = hit.highlight() == null ? null : hit.highlight().get("title");
        vo.setTitleHighlights(titleHighlights);

        List<String> snippets = new ArrayList<>();
        long matchedChunks = 0L;
        InnerHitsResult innerHits = hit.innerHits() == null ? null : hit.innerHits().get("snippets");
        if (innerHits != null && innerHits.hits() != null) {
            matchedChunks = innerHits.hits().total() == null ? 0L : innerHits.hits().total().value();
            for (Hit<co.elastic.clients.json.JsonData> inner : innerHits.hits().hits()) {
                if (inner.highlight() == null) {
                    continue;
                }
                List<String> lines = inner.highlight().get("content");
                if (lines != null) {
                    snippets.addAll(lines);
                }
                if (snippets.size() >= MAX_SNIPPETS) {
                    break;
                }
            }
        }
        if (snippets.size() > MAX_SNIPPETS) {
            snippets = snippets.subList(0, MAX_SNIPPETS);
        }
        vo.setContentHighlights(snippets);

        List<String> matchedFields = new ArrayList<>();
        if (titleHighlights != null && !titleHighlights.isEmpty()) {
            matchedFields.add("title");
        }
        if (!snippets.isEmpty()) {
            matchedFields.add("content");
        }
        vo.setMatchedFields(matchedFields);
        vo.setSnippetCount(snippets.size());
        vo.setMatchedChunkCount(matchedChunks);
        return vo;
    }

    /**
     * 批量补齐知识库名称，失败只记日志，不影响检索结果。
     */
    private void fillKnowledgeName(List<SearchResultVO> results) {
        List<Long> kbIds = results.stream()
                .map(SearchResultVO::getKnowledgeId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (CollectionUtils.isEmpty(kbIds)) {
            return;
        }
        try {
            List<ComKnowledgeVO> knowledgeList = knowledgeFeignClient.list(kbIds);
            Map<Long, String> nameMap = new LinkedHashMap<>();
            for (ComKnowledgeVO kb : knowledgeList) {
                if (kb != null && kb.getId() != null) {
                    nameMap.put(kb.getId(), kb.getName());
                }
            }
            results.forEach(vo -> vo.setKnowledgeName(nameMap.get(vo.getKnowledgeId())));
        } catch (Exception e) {
            log.warn("补齐知识库名称失败: {}", e.getMessage());
        }
    }

    private PageRequestDTO normalizePage(PageRequestDTO page) {
        PageRequestDTO pageDTO = page == null ? new PageRequestDTO() : page;
        int pageNum = pageDTO.getPageNum() == null || pageDTO.getPageNum() < 1 ? 1 : pageDTO.getPageNum();
        int pageSize = pageDTO.getPageSize() == null || pageDTO.getPageSize() < 1
                ? DEFAULT_PAGE_SIZE : Math.min(pageDTO.getPageSize(), MAX_PAGE_SIZE);
        pageDTO.setPageNum(pageNum);
        pageDTO.setPageSize(pageSize);
        return pageDTO;
    }

    private String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }
        String normalized = keyword.trim().replaceAll("\\s+", " ");
        return normalized.length() > 500 ? normalized.substring(0, 500) : normalized;
    }

    private String truncate(String content) {
        if (!StringUtils.hasText(content)) {
            return null;
        }
        String plain = content.replaceAll("\\s+", " ").trim();
        return plain.length() <= PREVIEW_LENGTH ? plain : plain.substring(0, PREVIEW_LENGTH) + "...";
    }
}
