package com.liu.user.service;

import com.liu.common.common.Result;
import com.liu.user.domain.dto.AssignMenuDTO;
import com.liu.user.domain.dto.AssignPermissionDTO;
import com.liu.user.domain.dto.AssignRoleDTO;
import com.liu.user.domain.vo.PermissionVO;
import com.liu.user.domain.vo.RoleVO;

import java.util.List;

public interface MindRbacService {

    Result<Void> assignRoles(AssignRoleDTO dto);

    Result<Void> assignPermissions(AssignPermissionDTO dto);

    /**
     * 角色-菜单授权（覆盖写入），并失效受影响用户的菜单缓存
     */
    Result<Void> assignMenus(AssignMenuDTO dto);

    /**
     * 查询角色已授权的菜单 id 列表
     */
    Result<List<Long>> listMenuIdsByRoleId(Long roleId);

    Result<List<RoleVO>> listRolesByUserId(Long userId);

    Result<List<PermissionVO>> listPermissionsByRoleId(Long roleId);

    Result<List<PermissionVO>> listMyPermissions();

    /**
     * 当前登录用户的角色列表（普通用户也可见，用于个人中心展示，不校验 ADMIN）
     */
    Result<List<RoleVO>> listMyRoles();
}
