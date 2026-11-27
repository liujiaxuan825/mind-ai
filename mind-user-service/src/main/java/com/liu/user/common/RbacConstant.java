package com.liu.user.common;

public final class RbacConstant {

    private RbacConstant() {
    }

    /**
     * 管理员角色编码，与 mind_role.role_code 一致。
     */
    public static final String ADMIN_ROLE_CODE = "ADMIN";

    /**
     * 普通用户角色编码，新注册用户的默认角色。
     */
    public static final String USER_ROLE_CODE = "USER";
}
