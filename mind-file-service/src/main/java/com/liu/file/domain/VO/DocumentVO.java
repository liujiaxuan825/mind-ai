package com.liu.file.domain.VO;

import com.liu.file.domain.enumsPack.DocumentStatus;
import lombok.Data;

@Data
public class DocumentVO {

    /**
     * 唯一id
     */
    private Long id;

    /**
     * 文件名
     */
    private String name;

    /**
     * 文件大小
     */
    private Long fileSize;

    /**
     * 文件此时的状态
     */
    private DocumentStatus status;

    /**
     * 摘要，状态正确展示内容的一部分，错误是显示错误信息，其他状态不展示
     */
    private String contentText;

    /** 页数（Python 解析回填） */
    private Integer pageCount;

    /** 解析失败原因（status=FAILED 时展示） */
    private String parseErrorMessage;

}
