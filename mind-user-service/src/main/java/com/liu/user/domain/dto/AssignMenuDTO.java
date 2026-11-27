package com.liu.user.domain.dto;

import lombok.Data;

import java.util.List;

/**
 * 角色-菜单授权：覆盖写入，该角色最终只拥有这份菜单列表。
 */
@Data
public class AssignMenuDTO {

    private Long roleId;

    private List<Long> menuIds;
}
