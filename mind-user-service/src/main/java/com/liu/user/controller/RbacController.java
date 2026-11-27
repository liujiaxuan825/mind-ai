package com.liu.user.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import com.liu.common.common.Result;
import com.liu.user.common.RbacConstant;
import com.liu.user.domain.dto.AssignMenuDTO;
import com.liu.user.domain.dto.AssignPermissionDTO;
import com.liu.user.domain.dto.AssignRoleDTO;
import com.liu.user.domain.vo.PermissionVO;
import com.liu.user.domain.vo.RoleVO;
import com.liu.user.service.MindRbacService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/user/rbac")
@RequiredArgsConstructor
public class RbacController {

    private final MindRbacService mindRbacService;

    /**
     * 给用户分配角色（覆盖写入）
     */
    @SaCheckRole(RbacConstant.ADMIN_ROLE_CODE)
    @PostMapping("/assign-roles")
    public Result<Void> assignRoles(@RequestBody AssignRoleDTO dto) {
        return mindRbacService.assignRoles(dto);
    }

    /**
     * 给角色分配权限（覆盖写入）
     */
    @SaCheckRole(RbacConstant.ADMIN_ROLE_CODE)
    @PostMapping("/assign-permissions")
    public Result<Void> assignPermissions(@RequestBody AssignPermissionDTO dto) {
        return mindRbacService.assignPermissions(dto);
    }

    /**
     * 给角色分配菜单（覆盖写入），分配后菜单过滤结果会在 Redis 中重建
     */
    @SaCheckRole(RbacConstant.ADMIN_ROLE_CODE)
    @PostMapping("/assign-menus")
    public Result<Void> assignMenus(@RequestBody AssignMenuDTO dto) {
        return mindRbacService.assignMenus(dto);
    }

    /**
     * 查询角色已授权的菜单 id
     */
    @SaCheckRole(RbacConstant.ADMIN_ROLE_CODE)
    @GetMapping("/role/{roleId}/menus")
    public Result<List<Long>> listMenuIdsByRoleId(@PathVariable Long roleId) {
        return mindRbacService.listMenuIdsByRoleId(roleId);
    }

    @SaCheckRole(RbacConstant.ADMIN_ROLE_CODE)
    @GetMapping("/user/{userId}/roles")
    public Result<List<RoleVO>> listRolesByUserId(@PathVariable Long userId) {
        return mindRbacService.listRolesByUserId(userId);
    }

    @SaCheckRole(RbacConstant.ADMIN_ROLE_CODE)
    @GetMapping("/role/{roleId}/permissions")
    public Result<List<PermissionVO>> listPermissionsByRoleId(@PathVariable Long roleId) {
        return mindRbacService.listPermissionsByRoleId(roleId);
    }

    @GetMapping("/me/permissions")
    public Result<List<PermissionVO>> listMyPermissions() {
        return mindRbacService.listMyPermissions();
    }

    /**
     * 当前登录用户的角色列表：个人中心用，普通用户也应能读到，因此不加 ADMIN 校验
     */
    @GetMapping("/me/roles")
    public Result<List<RoleVO>> listMyRoles() {
        return mindRbacService.listMyRoles();
    }
}
