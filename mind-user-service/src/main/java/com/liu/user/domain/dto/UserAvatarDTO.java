package com.liu.user.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 用户头像地址。图片先由 upload 服务上传到 OSS，再把返回的 URL 保存到用户资料。
 */
@Data
public class UserAvatarDTO {

    @NotBlank(message = "头像地址不能为空")
    @Size(max = 500, message = "头像地址过长")
    @Pattern(regexp = "^https?://.+", message = "头像地址格式不正确")
    private String avatarUrl;
}
