package com.liu.file.domain.enumsPack;

import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

/**
 * 文档状态枚举
 */
@Getter
public enum DocumentStatus {
    PENDING("0", "等待上传", "创建记录但文件未上传"),
    
    UPLOADED("1", "已上传", "文件已上传，等待解析"),
    
    PARSING("2", "解析中", "正在解析文档内容"),
    
    COMPLETED("3", "解析完成", "文档解析完成，内容可用"),

    FAILED("4", "解析失败", "文档解析失败");

    @EnumValue
    private final String code;
    private final String description;
    private final String detail;

    DocumentStatus(String code, String description, String detail) {
        this.code = code;
        this.description = description;
        this.detail = detail;
    }

    /**
     * 序列化口径统一成 code（"0"~"4"）：
     * 前端枚举、数据库、状态机都用这一套，之前输出 enum name（"COMPLETED"）导致前端映射不上显示「未知状态」。
     */
    @JsonValue
    public String getCode() {
        return code;
    }

    /**
     * 兼容反序列化：既能传 code（"3"），也能传枚举名（"COMPLETED"），避免老请求体/脚本失效。
     */
    @JsonCreator
    public static DocumentStatus fromJson(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        for (DocumentStatus status : values()) {
            if (status.code.equals(trimmed) || status.name().equalsIgnoreCase(trimmed)) {
                return status;
            }
        }
        return null;
    }

    public String getDescription() {
        return description;
    }

    public String getDetail() {
        return detail;
    }

    public static DocumentStatus getByCode(String code) {
        if (code == null) {
            return null;
        }
        for (DocumentStatus status : DocumentStatus.values()) {
            if (status.getCode().equals(code)) {
                return status;
            }
        }
        return null;
    }

    /**
     * 检查code是否有效
     */
    public static boolean isValid(String code) {
        return getByCode(code) != null;
    }

    /**
     * 检查状态是否可进行解析
     */
    public static boolean canParse(String code) {
        DocumentStatus status = getByCode(code);
        return (status == UPLOADED || status == FAILED);
    }

    /**
     * 检查状态是否为最终状态
     */
    public static boolean isFinal(String code) {
        DocumentStatus status = getByCode(code);
        return (status == COMPLETED || status == FAILED);
    }

    /**
     * 检查状态是否正在处理中
     */
    public static boolean isProcessing(String code) {
        DocumentStatus status = getByCode(code);
        return status == PARSING;
    }

    /**
     * 获取所有可用的状态码
     */
    public static Integer[] getAvailableCodes() {
        DocumentStatus[] values = values();
        Integer[] codes = new Integer[values.length];
        for (int i = 0; i < values.length; i++) {
            codes[i] = Integer.valueOf(values[i].getCode());
        }
        return codes;
    }

    @Override
    public String toString() {
        return this.description + "(" + this.code + ")";
    }
}