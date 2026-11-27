package com.liu.user.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liu.common.common.Result;
import com.liu.common.common.domain.UserInfo;
import com.liu.common.common.constant.RedisConstant;
import com.liu.common.exception.BusinessException;
import com.liu.common.security.RbacCacheService;
import com.liu.user.domain.entity.Menu;
import com.liu.user.domain.entity.Role;
import com.liu.user.domain.vo.MenuVO;
import com.liu.user.mapper.MindMenuMapper;
import com.liu.user.mapper.MindRoleMapper;
import com.liu.user.service.MindMenuService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 菜单服务实现。
 * 加载链路：Redis 菜单缓存 → 用户角色 → 菜单去重 → 组装两级树 → 回写 Redis。
 * 菜单过滤结果按用户维度缓存，角色-菜单关系变更时由 RbacService 统一失效。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MindMenuServiceImpl
        extends ServiceImpl<MindMenuMapper, Menu>
        implements MindMenuService {

    private final MindRoleMapper mindRoleMapper;
    private final RbacCacheService rbacCacheService;
    private final ObjectMapper objectMapper;

    @Override
    public Result<List<MenuVO>> listCurrentUserMenus() {
        // 从 Sa-Token session 里取当前用户身份（登录时已经写入）
        Object raw = StpUtil.getSession().get(RedisConstant.userInfoKey);
        if (!(raw instanceof UserInfo userInfo)) {
            throw new BusinessException("登录状态已失效，请重新登录");
        }
        return Result.success(listMenusByUserId(userInfo.getId()));
    }

    @Override
    public List<MenuVO> listMenusByUserId(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }

        // 1. 先读 Redis 中已按角色过滤好的菜单树
        String cachedJson = rbacCacheService.getMenusJson(userId);
        if (cachedJson != null) {
            try {
                List<MenuVO> cached = objectMapper.readValue(cachedJson, new TypeReference<List<MenuVO>>() {
                });
                log.debug("[动态菜单] 命中 Redis 缓存, userId={}, 菜单数={}", userId, cached.size());
                return cached;
            } catch (Exception e) {
                log.warn("[动态菜单] 菜单缓存反序列化失败，回源重建, userId={}", userId, e);
            }
        }

        // 2. 回源：查用户的启用角色
        List<Role> roles = mindRoleMapper.selectRolesByUserId(userId);
        List<Long> roleIds = roles == null ? Collections.emptyList() : roles.stream()
                .filter(r -> r.getStatus() != null && r.getStatus() == 1)
                .map(Role::getId)
                .collect(Collectors.toList());

        // 无角色 => 返回空菜单（极端情况），空结果也缓存，避免每次穿透
        if (CollectionUtils.isEmpty(roleIds)) {
            log.warn("[动态菜单] 用户 {} 未分配任何启用角色，返回空菜单", userId);
            cacheMenus(userId, Collections.emptyList());
            return Collections.emptyList();
        }

        // 3. 查去重、启用、可见的菜单
        List<Menu> allMenus = baseMapper.selectMenusByRoleIds(roleIds);
        if (CollectionUtils.isEmpty(allMenus)) {
            cacheMenus(userId, Collections.emptyList());
            return Collections.emptyList();
        }

        // 4. 转 VO 并组装两级树
        List<MenuVO> allVOs = allMenus.stream().map(this::toVO).collect(Collectors.toList());
        List<MenuVO> tree = buildTwoLevelTree(allVOs);
        cacheMenus(userId, tree);
        return tree;
    }

    @Override
    public List<MenuVO> listAllMenus() {
        List<Menu> menus = this.lambdaQuery()
                .eq(Menu::getStatus, 1)
                .orderByAsc(Menu::getParentId)
                .orderByAsc(Menu::getSortOrder)
                .orderByAsc(Menu::getId)
                .list();
        return menus.stream().map(this::toVO).collect(Collectors.toList());
    }

    // ------------------------------------------------------------------
    // 私有方法
    // ------------------------------------------------------------------

    private void cacheMenus(Long userId, List<MenuVO> menus) {
        try {
            rbacCacheService.cacheUserMenus(userId, objectMapper.writeValueAsString(menus));
        } catch (Exception e) {
            log.warn("[动态菜单] 写入菜单缓存失败, userId={}", userId, e);
        }
    }

    private MenuVO toVO(Menu menu) {
        MenuVO vo = new MenuVO();
        BeanUtils.copyProperties(menu, vo);
        return vo;
    }

    /**
     * 将扁平菜单列表组装成两级结构：顶层(parentId=0) → 其子菜单。
     * 按 menu.sortOrder 升序、id 升序已在 SQL 层保证，此处保持原序即可。
     */
    private List<MenuVO> buildTwoLevelTree(List<MenuVO> allVOs) {
        // key = parentId  value = 子菜单列表
        Map<Long, List<MenuVO>> childrenMap = new HashMap<>();
        List<MenuVO> roots = new ArrayList<>();

        for (MenuVO vo : allVOs) {
            Long parentId = vo.getParentId() == null ? 0L : vo.getParentId();
            if (parentId == 0L) {
                roots.add(vo);
            } else {
                childrenMap.computeIfAbsent(parentId, k -> new ArrayList<>()).add(vo);
            }
        }

        // 给父级目录挂 children（只挂存在子菜单的，避免返回空 children 列表的噪音）
        for (MenuVO root : roots) {
            List<MenuVO> children = childrenMap.get(root.getId());
            if (!CollectionUtils.isEmpty(children)) {
                root.setChildren(children);
            }
        }

        // 顶层按 sortOrder 升序（SQL 已按 parent+sort 排序，但根节点可能混在同批数据里，这里再兜底一次）
        roots.sort(Comparator
                .comparingInt((MenuVO m) -> m.getSortOrder() == null ? 0 : m.getSortOrder())
                .thenComparingLong(MenuVO::getId));
        return roots;
    }
}
