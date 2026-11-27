package com.liu.common.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * RBAC 的 Redis 缓存门面（读写两侧共用）。
 *
 * key 设计：
 * <pre>
 *   rbac:user:roles:{userId}   Set   角色编码
 *   rbac:user:perms:{userId}   Set   权限编码
 *   rbac:user:menus:{userId}   String 已按角色过滤后的菜单树 JSON
 * </pre>
 *
 * 读方法在 Redis 不可用时返回 null（调用方据此降级），key 不存在时返回空集合（表示确实没有数据）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RbacCacheService {

    public static final String KEY_USER_ROLES = "rbac:user:roles:";

    public static final String KEY_USER_PERMS = "rbac:user:perms:";

    public static final String KEY_USER_MENUS = "rbac:user:menus:";

    /**
     * 空集合占位符：区分“用户确实没有权限”和“缓存 key 不存在（Redis 重启/被清理）”。
     * 没有这个占位符时，Redis 重启后所有用户都会被当成无权限，接口直接 403。
     */
    private static final String EMPTY_MARKER = "__none__";

    /**
     * 与 Sa-Token 登录态（30 天）对齐，避免 token 还有效但 RBAC 缓存先过期。
     * 之前只有 30~40 分钟，过期后下游 RbacCheckAspect 读不到 key 会降级放行，
     * 同一账号会表现为“刚才没权限、过一会又有权限”，这是一类权限不稳定问题。
     */
    private static final long BASE_TTL_SECONDS = 30 * 24 * 60 * 60L;

    private static final long RANDOM_TTL_SECONDS = 24 * 60 * 60L;

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 登录 / 授权变更后刷新用户的角色与权限集合
     */
    public void cacheUserRbac(Long userId, Collection<String> roleCodes, Collection<String> permCodes) {
        if (userId == null) {
            return;
        }
        try {
            String roleKey = KEY_USER_ROLES + userId;
            String permKey = KEY_USER_PERMS + userId;
            stringRedisTemplate.delete(roleKey);
            stringRedisTemplate.delete(permKey);

            // 空集合也要写占位符，避免下次读取时被误判为缓存缺失
            stringRedisTemplate.opsForSet().add(
                    roleKey,
                    CollectionUtils.isEmpty(roleCodes)
                            ? new String[]{EMPTY_MARKER}
                            : roleCodes.toArray(new String[0])
            );
            stringRedisTemplate.expire(roleKey, nextTtl(), TimeUnit.SECONDS);

            stringRedisTemplate.opsForSet().add(
                    permKey,
                    CollectionUtils.isEmpty(permCodes)
                            ? new String[]{EMPTY_MARKER}
                            : permCodes.toArray(new String[0])
            );
            stringRedisTemplate.expire(permKey, nextTtl(), TimeUnit.SECONDS);
            log.debug("[RBAC] 用户 {} 角色/权限缓存刷新完成: roles={}, perms={}", userId, roleCodes, permCodes);
        } catch (Exception e) {
            log.error("[RBAC] 写入用户角色/权限缓存失败, userId={}", userId, e);
        }
    }

    public void cacheUserMenus(Long userId, String menuJson) {
        if (userId == null || menuJson == null) {
            return;
        }
        try {
            String key = KEY_USER_MENUS + userId;
            stringRedisTemplate.opsForValue().set(key, menuJson, nextTtl(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.error("[RBAC] 写入用户菜单缓存失败, userId={}", userId, e);
        }
    }

    public Set<String> getRoles(Long userId) {
        return readSet(KEY_USER_ROLES + userId);
    }

    public Set<String> getPermissions(Long userId) {
        return readSet(KEY_USER_PERMS + userId);
    }

    public String getMenusJson(Long userId) {
        if (userId == null) {
            return null;
        }
        try {
            return stringRedisTemplate.opsForValue().get(KEY_USER_MENUS + userId);
        } catch (Exception e) {
            log.warn("[RBAC] 读取用户菜单缓存失败, userId={}", userId, e);
            return null;
        }
    }

    /**
     * 用户角色/权限/菜单全部失效（分配角色、删角色等场景）
     */
    public void evictUser(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            stringRedisTemplate.delete(KEY_USER_ROLES + userId);
            stringRedisTemplate.delete(KEY_USER_PERMS + userId);
            stringRedisTemplate.delete(KEY_USER_MENUS + userId);
            log.debug("[RBAC] 用户 {} 的 RBAC 缓存已清除", userId);
        } catch (Exception e) {
            log.error("[RBAC] 清除用户缓存失败, userId={}", userId, e);
        }
    }

    public void evictUsers(Collection<Long> userIds) {
        if (CollectionUtils.isEmpty(userIds)) {
            return;
        }
        userIds.forEach(this::evictUser);
    }

    /**
     * 只失效菜单缓存（角色-菜单关系变更时使用）
     */
    public void evictUserMenus(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            stringRedisTemplate.delete(KEY_USER_MENUS + userId);
        } catch (Exception e) {
            log.error("[RBAC] 清除用户菜单缓存失败, userId={}", userId, e);
        }
    }

    private Set<String> readSet(String key) {
        try {
            // key 不存在（Redis 重启、过期、被清理）返回 null，让鉴权侧走“缓存不可用”降级，
            // 而不是把“没有读到”当成“这个用户没有任何权限”直接 403。
            if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(key))) {
                return null;
            }
            Set<String> members = stringRedisTemplate.opsForSet().members(key);
            if (members == null) {
                return null;
            }
            if (members.contains(EMPTY_MARKER)) {
                return Collections.emptySet();
            }
            return members;
        } catch (Exception e) {
            log.warn("[RBAC] 读取权限缓存失败，按降级处理, key={}", key, e);
            return null;
        }
    }

    private long nextTtl() {
        return BASE_TTL_SECONDS + ThreadLocalRandom.current().nextLong(RANDOM_TTL_SECONDS);
    }
}
