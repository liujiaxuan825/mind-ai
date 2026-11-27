package com.liu.file.Service;

import com.liu.file.domain.Entity.Document;
import com.baomidou.mybatisplus.extension.service.IService;
import com.liu.file.domain.VO.DocumentVO;
import com.liu.common.common.Result;
import com.liu.common.common.domain.ParseResultDTO;
import com.liu.common.common.page.PageRequestDTO;
import com.liu.common.common.page.PageResultVO;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author mind-ai
 * @since 2025-11-19
 */
public interface IMindDocumentService extends IService<Document> {

    Result<String> addDocument(Long klId, MultipartFile file);

    Result<PageResultVO<DocumentVO>> pageSelect(PageRequestDTO page, Long kbId);

    Result<DocumentVO> getDocument(Long docId);

    void deleteDocument(Long docId);

    Result<Long> countDocumentNum();

    void DocParse(Document documentRecord);

    Result<String> reDocParse(Long docId);

    /**
     * Python 解析微服务回调：写入正文并推进文档状态
     */
    Result<String> handleParseResult(ParseResultDTO result);

    /**
     * 主动清理文档详情缓存，让状态变更（解析中/失败/完成）立即可见
     */
    void invalidateDocumentCache(Document document);
}
