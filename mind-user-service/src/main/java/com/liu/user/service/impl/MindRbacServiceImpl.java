package com.liu.user.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.liu.common.common.Result;
import com.liu.common.common.constant.RedisConstant;
import com.liu.common.exception.BusinessException;
import com.liu.common.security.RbacCacheService;
import com.liu.user.domain.dto.AssignMenuDTO;
import com.liu.user.domain.dto.AssignPermissionDTO;
import com.liu.user.domain.dto.AssignRoleDTO;
import com.liu.user.domain.entity.Menu;
import com.liu.user.domain.entity.Permission;
import com.liu.user.domain.entity.Role;
import com.liu.user.domain.entity.RoleMenu;
import com.liu.user.domain.entity.RolePermission;
import com.liu.user.domain.entity.User;
import com.liu.user.domain.entity.UserRole;
import com.liu.user.domain.vo.PermissionVO;
import com.liu.user.domain.vo.RoleVO;
import com.liu.common.common.domain.UserInfo;
import com.liu.user.mapper.MindMenuMapper;
import com.liu.user.mapper.MindPermissionMapper;
import com.liu.user.mapper.MindRoleMapper;
import com.liu.user.mapper.MindRoleMenuMapper;
import com.liu.user.mapper.MindRolePermissionMapper;
import com.liu.user.mapper.MindUserMapper;
import com.liu.user.mapper.MindUserRoleMapper;
import com.liu.user.service.MindRbacService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * RBAC 授权服务。
 * 授权动作本身只改关联表，改完后必须失效 Redis 中的角色/权限/菜单缓存，否则下游会继续用旧权限鉴权。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MindRbacServiceImpl implements MindRbacService {

    private final MindUserMapper mindUserMapper;
    private final MindRoleMapper mindRoleMapper;
    private final MindPermissionMapper mindPermissionMapper;
    private final MindUserRoleMapper mindUserRoleMapper;
    private final MindRolePermissionMapper mindRolePermissionMapper;
    private final MindRoleMenuMapper mindRoleMenuMapper;
    private final MindMenuMapper mindMenuMapper;
    private final RbacCacheService rbacCacheService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> assignRoles(AssignRoleDTO dto) {
        if (dto == null || dto.getUserId() == null) {
            throw new BusinessException("用户 id 不能为空");
        }
        User user = mindUserMapper.selectById(dto.getUserId());
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        List<Long> roleIds = dto.getRoleIds() == null ? List.of() : dto.getRoleIds().stream().distinct().toList();
        if (!roleIds.isEmpty()) {
            Long count = mindRoleMapper.selectCount(new LambdaQueryWrapper<Role>().in(Role::getId, roleIds));
            if (count == null || count != roleIds.size()) {
                throw new BusinessException("存在无效角色 id");
            }
        }
        mindUserRoleMapper.delete(new LambdaQueryWrapper<UserRole>().eq(UserRole::getUserId, dto.getUserId()));
        if (!CollectionUtils.isEmpty(roleIds)) {
            LocalDateTime now = LocalDateTime.now();
            List<UserRole> userRoles = roleIds.stream()
                    .map(roleId -> new UserRole(dto.getUserId(), roleId, now)).toList();
            mindUserRoleMapper.insert(userRoles);
        }

        // 角色变了：不要只删缓存。删掉后下游读不到 key 会降级放行，
        // 必须按新角色/权限立即回填，再失效菜单缓存。
        refreshUserRbacCache(dto.getUserId());
        log.info("[RBAC] 用户 {} 角色已更新为 {}，角色/权限缓存已回填", dto.getUserId(), roleIds);
        return Result.success();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> assignPermissions(AssignPermissionDTO dto) {
        if (dto == null || dto.getRoleId() == null) {
            throw new BusinessException("角色 id 不能为空");
        }
        Role role = mindRoleMapper.selectById(dto.getRoleId());
        if (role == null) {
            throw new BusinessException("角色不存在");
        }
        List<Long> permissionIds = dto.getPermissionIds() == null ? List.of() : dto.getPermissionIds().stream().distinct().toList();
        if (!permissionIds.isEmpty()) {
            Long count = mindPermissionMapper.selectCount(new LambdaQueryWrapper<Permission>().in(Permission::getId, permissionIds));
            if (count == null || count != permissionIds.size()) {
                throw new BusinessException("存在无效权限 id");
            }
        }
        mindRolePermissionMapper.delete(new LambdaQueryWrapper<RolePermission>().eq(RolePermission::getRoleId, dto.getRoleId()));
        if (!CollectionUtils.isEmpty(permissionIds)) {
            LocalDateTime now = LocalDateTime.now();
            List<RolePermission> rolePermissions = permissionIds.stream()
                    .map(permissionId -> new RolePermission(dto.getRoleId(), permissionId, now)).toList();
            mindRolePermissionMapper.insert(rolePermissions);
        }

        // 该角色的所有用户：按最新权限立即回填，避免中间出现“缓存缺失降级放行”的窗口
        List<Long> affectedUsers = mindUserRoleMapper.selectUserIdsByRoleId(dto.getRoleId());
        affectedUsers.forEach(this::refreshUserRbacCache);
        log.info("[RBAC] 角色 {} 权限已更新为 {}，受影响用户 {} 缓存已回填",
                dto.getRoleId(), permissionIds, affectedUsers);
        return Result.success();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> assignMenus(AssignMenuDTO dto) {
        if (dto == null || dto.getRoleId() == null) {
            throw new BusinessException("角色 id 不能为空");
        }
        Role role = mindRoleMapper.selectById(dto.getRoleId());
        if (role == null) {
            throw new BusinessException("角色不存在");
        }
        List<Long> menuIds = dto.getMenuIds() == null ? List.of() : dto.getMenuIds().stream().distinct().toList();
        if (!menuIds.isEmpty()) {
            Long count = mindMenuMapper.selectCount(new LambdaQueryWrapper<Menu>().in(Menu::getId, menuIds));
            if (count == null || count != menuIds.size()) {
                throw new BusinessException("存在无效菜单 id");
            }
        }
        mindRoleMenuMapper.delete(new LambdaQueryWrapper<RoleMenu>().eq(RoleMenu::getRoleId, dto.getRoleId()));
        if (!CollectionUtils.isEmpty(menuIds)) {
            LocalDateTime now = LocalDateTime.now();
            List<RoleMenu> roleMenus = menuIds.stream()
                    .map(menuId -> {
                        RoleMenu roleMenu = new RoleMenu();
                        roleMenu.setRoleId(dto.getRoleId());
                        roleMenu.setMenuId(menuId);
                        roleMenu.setCreateTime(now);
                        return roleMenu;
                    }).toList();
            mindRoleMenuMapper.insert(roleMenus);
        }

        // 菜单关系变了，只需失效受影响用户的菜单缓存
        List<Long> affectedUsers = mindUserRoleMapper.selectUserIdsByRoleId(dto.getRoleId());
        affectedUsers.forEach(rbacCacheService::evictUserMenus);
        log.info("[RBAC] 角色 {} 菜单已更新为 {}，受影响用户 {} 的菜单缓存已失效",
                dto.getRoleId(), menuIds, affectedUsers);
        return Result.success();
    }

    @Override
    public Result<List<Long>> listMenuIdsByRoleId(Long roleId) {
        if (roleId == null) {
            throw new BusinessException("角色 id 不能为空");
        }
        if (mindRoleMapper.selectById(roleId) == null) {
            throw new BusinessException("角色不存在");
        }
        List<Long> menuIds = mindRoleMenuMapper.selectMenuIdsByRoleId(roleId);
        return Result.success(menuIds == null ? Collections.emptyList() : menuIds);
    }

    @Override
    public Result<List<RoleVO>> listRolesByUserId(Long userId) {
        if (userId == null) {
            throw new BusinessException("用户 id 不能为空");
        }
        if (mindUserMapper.selectById(userId) == null) {
            throw new BusinessException("用户不存在");
        }
        List<Role> roles = mindRoleMapper.selectRolesByUserId(userId);
        return Result.success(toRoleVOList(roles));
    }

    @Override
    public Result<List<PermissionVO>> listPermissionsByRoleId(Long roleId) {
        if (roleId == null) {
            throw new BusinessException("角色 id 不能为空");
        }
        if (mindRoleMapper.selectById(roleId) == null) {
            throw new BusinessException("角色不存在");
        }
        List<Permission> permissions = mindPermissionMapper.selectByRoleId(roleId);
        return Result.success(toPermissionVOList(permissions));
    }

    @Override
    public Result<List<PermissionVO>> listMyPermissions() {
        UserInfo userInfo = (UserInfo) StpUtil.getSession().get(RedisConstant.userInfoKey);
        if (userInfo == null || userInfo.getId() == null) {
            throw new BusinessException("请先登录");
        }
        List<Permission> permissions = mindPermissionMapper.selectEnabledByUserId(userInfo.getId());
        return Result.success(toPermissionVOList(permissions));
    }

    @Override
    public Result<List<RoleVO>> listMyRoles() {
        UserInfo userInfo = (UserInfo) StpUtil.getSession().get(RedisConstant.userInfoKey);
        if (userInfo == null || userInfo.getId() == null) {
            throw new BusinessException("请先登录");
        }
        List<Role> roles = mindRoleMapper.selectRolesByUserId(userInfo.getId());
        return Result.success(toRoleVOList(roles));
    }

    /**
     * 按数据库当前状态回填某个用户的角色/权限缓存，并失效其菜单树。
     * 授权变更后调用，保证下游不会出现“key 被删 → 读不到 → 降级放行”的窗口。
     */
    private void refreshUserRbacCache(Long userId) {
        if (userId == null) {
            return;
        }
        List<String> roleCodes = mindRoleMapper.selectRolesByUserId(userId).stream()
                .filter(role -> role.getStatus() != null && role.getStatus() == 1)
                .map(Role::getRoleCode)
                .filter(code -> code != null && !code.isEmpty())
                .collect(Collectors.toList());
        List<String> permCodes = mindPermissionMapper.selectEnabledByUserId(userId).stream()
                .map(Permission::getPermCode)
                .filter(code -> code != null && !code.isEmpty())
                .collect(Collectors.toList());
        rbacCacheService.cacheUserRbac(userId, roleCodes, permCodes);
        rbacCacheService.evictUserMenus(userId);
    }

    private List<RoleVO> toRoleVOList(List<Role> roles) {
        if (roles == null) {
            return new ArrayList<>();
        }
        return roles.stream().map(role -> {
            RoleVO vo = new RoleVO();
            BeanUtils.copyProperties(role, vo);
            return vo;
        }).collect(Collectors.toList());
    }

    private List<PermissionVO> toPermissionVOList(List<Permission> permissions) {
        if (permissions == null) {
            return new ArrayList<>();
        }
        return permissions.stream().map(permission -> {
            PermissionVO vo = new PermissionVO();
            BeanUtils.copyProperties(permission, vo);
            return vo;
        }).collect(Collectors.toList());
    }
}
