package com.liu.user.config;

import cn.dev33.satoken.stp.StpInterface;
import com.liu.common.security.RbacCacheService;
import com.liu.user.domain.entity.Permission;
import com.liu.user.domain.entity.Role;
import com.liu.user.mapper.MindPermissionMapper;
import com.liu.user.mapper.MindRoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 为 Sa-Token 提供当前登录用户的角色编码、权限编码。
 * 优先读 Redis（登录时写入），缓存缺失时回源数据库并回填，避免每次注解鉴权都查库。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StpInterfaceImpl implements StpInterface {

    private final MindRoleMapper mindRoleMapper;
    private final MindPermissionMapper mindPermissionMapper;
    private final RbacCacheService rbacCacheService;

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        Long userId = Long.parseLong(loginId.toString());

        Set<String> cached = rbacCacheService.getPermissions(userId);
        // 空集合也是有效缓存（用户确实没有权限），只有 null 才代表缓存缺失需要回源。
        if (cached != null) {
            return new ArrayList<>(cached);
        }

        List<String> fromDb = loadPermissionsFromDb(userId);
        // 顺手把角色一起回填，避免下一次 hasRole 再查库
        rbacCacheService.cacheUserRbac(userId, loadRolesFromDb(userId), fromDb);
        log.info("[RBAC] 权限缓存回源, userId={}, perms={}", userId, fromDb);
        return fromDb;
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        Long userId = Long.parseLong(loginId.toString());

        Set<String> cached = rbacCacheService.getRoles(userId);
        if (cached != null) {
            return new ArrayList<>(cached);
        }

        List<String> fromDb = loadRolesFromDb(userId);
        rbacCacheService.cacheUserRbac(userId, fromDb, loadPermissionsFromDb(userId));
        log.info("[RBAC] 角色缓存回源, userId={}, roles={}", userId, fromDb);
        return fromDb;
    }

    private List<String> loadRolesFromDb(Long userId) {
        List<Role> roles = mindRoleMapper.selectRolesByUserId(userId);
        if (CollectionUtils.isEmpty(roles)) {
            return Collections.emptyList();
        }
        return roles.stream()
                .filter(role -> role.getStatus() != null && role.getStatus() == 1)
                .map(Role::getRoleCode)
                .collect(Collectors.toList());
    }

    private List<String> loadPermissionsFromDb(Long userId) {
        return mindPermissionMapper.selectEnabledByUserId(userId).stream()
                .map(Permission::getPermCode)
                .filter(code -> code != null && !code.isEmpty())
                .collect(Collectors.toList());
    }
}
