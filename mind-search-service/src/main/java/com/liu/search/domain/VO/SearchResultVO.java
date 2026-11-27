package com.liu.search.domain.VO;

import lombok.Data;

import java.util.List;

/**
 * 文档级检索结果：一个原始文档一条，附带命中的高亮片段。
 */
@Data
public class SearchResultVO {

    /**
     * 原始文档 id（切片 id 形如 {documentId}_{chunkIndex}）
     */
    private String documentId;

    /**
     * 文档名
     */
    private String documentName;

    /**
     * 所属知识库
     */
    private Long knowledgeId;

    /**
     * 知识库名称，由 file-service 补齐，取不到时为 null
     */
    private String knowledgeName;

    /**
     * 最高相关度得分
     */
    private Double score;

    /**
     * 本次实际返回给前端的正文高亮片段数（最多 3 段）。
     * 注意这只是“展示了几段”，不是关键词出现次数，也不是文档数。
     */
    private Integer snippetCount;

    /**
     * ES inner_hits 命中的切片数（同一文档可能有很多切片），仅用于内部诊断/展示“片段总数”，
     * 不能当作命中文档数。
     */
    private Long matchedChunkCount;

    /**
     * 命中字段：title / content，方便前端说明为什么这条结果相关
     */
    private List<String> matchedFields;

    /**
     * 标题高亮片段
     */
    private List<String> titleHighlights;

    /**
     * 正文高亮片段（按得分取前 N 个，默认 3）
     */
    private List<String> contentHighlights;

    /**
     * 纯文本预览，用于高亮为空时兜底展示
     */
    private String contentPreview;
}
