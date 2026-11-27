# RBAC 设计与接入说明

## 一、责任划分

| 环节 | 负责方 | 做什么 |
| --- | --- | --- |
| 认证 | gateway `AuthForwardFilter` | 兼容 `satoken` / `Authorization: Bearer` 两种传法，校验 token，解析 loginId |
| 身份透传 | gateway | 把 `userId` / `username` / `token` 写入请求头，下游只认这三个头 |
| 身份落地 | common `AuthHeaderInterceptor` | 读头写 `AuthContext`（ThreadLocal），业务层用 `AuthContext.getUserId()` |
| 权限数据 | user-service | 登录时把角色/权限集合与菜单树写入 Redis；授权变更时失效对应缓存 |
| 接口鉴权 | common `@RequirePermission` / `RbacCheckAspect` | 读 Redis 权限集合，命中放行、缺失 403；ADMIN 直接放行 |

AI 模块不接入 RBAC：既不依赖 mind-common，也不做接口级权限校验，仅从网关头里取 `userId`。

## 二、Redis key

| key | 类型 | 内容 | 失效时机 |
| --- | --- | --- | --- |
| `rbac:user:roles:{userId}` | Set | 角色编码（ADMIN / USER） | 分配角色、角色改编码/停用/删除 |
| `rbac:user:perms:{userId}` | Set | 权限编码（knowledge:delete 等） | 分配权限、权限改编码/停用/删除 |
| `rbac:user:menus:{userId}` | String | 已按角色过滤的菜单树 JSON | 角色-菜单授权、分配角色、角色删除 |

TTL：30 分钟 + 0~10 分钟随机值。缓存缺失时 `StpInterfaceImpl` 会回源数据库并回填。

## 三、权限码

| 模块 | 权限码 |
| --- | --- |
| 知识库 | `knowledge:view` `knowledge:add` `knowledge:update` `knowledge:delete` |
| 文档 | `document:view` `document:upload` `document:delete` `document:reparse` |
| 检索 | `search:global` `search:doc` |
| 上传 | `file:upload` `file:image` |
| 系统管理 | `user:manage` `role:manage` `perm:manage` `rbac:manage` `menu:manage` |

新增接口鉴权只需两步：

```java
@RequirePermission("knowledge:delete")
@DeleteMapping("/kbId")
public Result<Void> deleteKnowledge(@RequestBody List<Long> kbId) { ... }
```

1. 方法上打注解（权限码要与 `mind_permission.perm_code` 一致）
2. 在 `mind_permission` 插入该权限，并挂到对应角色（UI 走 RBAC 管理页，或直接改表）

## 四、新增/修改的接口

- `GET /menu/list`：全部启用菜单（ADMIN）
- `POST /user/rbac/assign-menus`：角色-菜单覆盖授权（ADMIN）
- `GET /user/rbac/role/{roleId}/menus`：角色已授权菜单 id（ADMIN）

## 五、部署注意事项

1. 网关是所有流量的唯一入口。下游服务直接暴露公网时，任何人都能伪造 `userId` 头，必须只在内网访问。
2. `satoken` 的 `jwt-secret-key` 要在 Nacos 里对 gateway 与 user-service 配置成同一个值；其余模块不再解析 token，只读网关头。
3. 初始化数据执行 `sql/rbac-init.sql`。若库里已有角色/菜单，只取种子部分并按实际 id 调整关联记录。
4. 登录时会刷新 RBAC 缓存；改造前已登录的用户缓存为空，会看到 403，重新登录即可。
