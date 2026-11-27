# 权限与 Redis 排查报告

- 排查时间：2026-11-27 12:20–12:40（本机 Windows）
- 范围：前端 token → 网关认证 → 下游身份透传 → RBAC 缓存 → Redis 实际数据 → 权限请求结果
- 结论：**不是 RBAC 角色数据配错，主要是网关 token 头处理和 RBAC 缓存生命周期的问题；已修复并复测通过。**

## 1. 鉴权链路

```text
浏览器 localStorage.satoken
  → axios Authorization: Bearer <token> / SSE satoken: <token>
  → gateway AuthForwardFilter
      白名单：登录、注册、actuator、document/parse
      校验 token → loginId
      写 userId / username / token / satoken / Authorization
  → 下游 AuthHeaderInterceptor → AuthContext(ThreadLocal)
  → @SaCheckRole / @SaCheckPermission（user 服务）
    或 @RequireRole / @RequirePermission（file/search/upload）
  → Redis rbac:user:roles / perms / menus
```

## 2. Redis 实际数据（修复前抽查）

| 账号 | `rbac:user:roles` | `rbac:user:perms` | `rbac:user:menus` | 登录会话 TTL |
| --- | --- | --- | --- | --- |
| 官人 | `ADMIN` | 21 条 | 5 条（含系统管理） | 约 30 天 |
| 张三 | `USER` | 12 条业务权限 | 4 条 | 约 30 天 |
| 小紫 | `__none__` | `__none__` | `[]` | 约 30 天 |

结论：角色、权限、菜单数据本身正确；张三访问用户管理应 403，小紫访问知识库应 403，属于预期行为。

同时发现：

- RBAC 三份缓存原 TTL 只有 **30~40 分钟**，而 Sa-Token 登录态是 **30 天**。
- 下游 `RbacCheckAspect` 在 Redis key 不存在时是**降级放行**。
- 因此 token 仍有效、RBAC key 已过期时，同一账号会出现“权限时有时无”，这是权限不稳定的结构性原因。

## 3. 实际请求复现

修复前，用张三 token 请求 `/api/menu/mine`：

| 请求头 | HTTP | 业务 code | 结果 |
| --- | --- | --- | --- |
| 只带 `Authorization: Bearer` | 200 | 200 | 4 条菜单 |
| 只带 `satoken` | 200 | **401** | “登录状态已失效，请重新登录” |
| 同时带两个头 | 200 | 200 | 4 条菜单 |

原因：`AuthForwardFilter` 只把 token 写进 `satoken` / `token` 头，没有回填 `Authorization`；下游 Sa-Token 默认只认 `Authorization`，所以只带 `satoken` 的请求在下游拿不到 session。

另外，只要请求经过网关，网关日志都会出现：

```text
Could not resolve type id 'com.liu.common.common.domain.UserInfo'
```

原因：用户登录把 `UserInfo` 对象写进了 SaSession；网关没有 `mind-common` 依赖，按 SaSession 反序列化 Redis JSON 时找不到这个类，导致 username 透传失败并打印完整堆栈。

## 4. 已修复

### 4.1 网关 token 兼容

修改：

- `mind-gateway-service/src/main/java/com/liu/gateway/config/AuthForwardFilter.java`
- `mind-gateway-service/src/main/java/com/liu/gateway/config/GatewayAuthSupport.java`

内容：

1. 同时收集 `satoken`、`Authorization`、`token` 三种来源，**逐个校验，取第一个有效 token**，不再让旧 `satoken` 把新 `Authorization` 顶掉。
2. 校验通过后统一回填 `Authorization: Bearer <token>`，保证下游 Sa-Token 能读到 session。
3. 写入身份头前先移除客户端传入的 `userId` / `username` / `token` / `satoken` / `Authorization`，防止伪造身份头。
4. 用户名改为直接解析 Redis 会话 JSON 的 `dataMap.username`，不再反序列化 `UserInfo` 类，网关日志不再刷 `no such class found`。

### 4.2 RBAC 缓存生命周期

修改：

- `mind-common/src/main/java/com/liu/common/security/RbacCacheService.java`
- `mind-user-service/src/main/java/com/liu/user/service/impl/MindRbacServiceImpl.java`
- `mind-user-service/src/main/java/com/liu/user/config/StpInterfaceImpl.java`

内容：

1. RBAC TTL 从 30~40 分钟改为 **30 天 + 0~1 天随机值**，与登录态对齐，避免 token 未过期但权限缓存先消失。
2. 授权变更不再“只删缓存”，而是按数据库最新角色/权限**立即回填**，再失效菜单缓存，消除“删 key → 读不到 → 降级放行”的窗口。
3. `StpInterfaceImpl` 把 `__none__` 空集合当作有效缓存，不再把“用户确实没有权限”误判为缓存缺失而反复查库。

## 5. 修复后复测

| 用例 | 结果 |
| --- | --- |
| 官人 `Authorization` only `/api/menu/mine` | 200，5 条 |
| 官人 `satoken` only `/api/menu/mine` | 200，5 条 |
| 官人两个头同时带 | 200，5 条 |
| 有效 Authorization + 失效 satoken | 200，5 条 |
| 失效 Authorization + 有效 satoken | 200，5 条 |
| 两个 token 都无效 | 401 |
| 张三 `/api/user/list` | 403，符合 USER 角色 |
| 小紫 `/api/knowledge/count` | 403，符合无角色状态 |
| 小紫伪造 `userId=官人` 请求知识库 | 403，伪造头已被网关清除 |
| 给小紫临时分配 USER 角色 | 立即 200；恢复无角色后立即 403 |
| 网关日志 `UserInfo` 反序列化异常 | 已消失 |

修复后 Redis TTL：

- 官人 roles：约 30.57 天
- 官人 perms：约 30.23 天
- 官人 menus：约 30.31 天
- 张三 menus：约 30.45 天

## 6. 仍需注意

1. `RbacCheckAspect` 在 Redis 完全读不到 key 时仍是**降级放行**。正常 TTL 过期问题已通过 30 天 TTL + 授权后回填解决；如果 Redis 被手工局部清理或只删了 RBAC key，仍可能短暂放行。生产建议改为失败关闭，或增加 user 服务内部回源接口。
2. token 仍是 30 天有效，退出登录只注销当前 token；同一账号多次登录会在 Redis 留下多个有效 token，属于会话管理问题，不影响当前权限判断，但建议后续做单端登录/会话列表。
3. 下游 8081–8084 仍可被本机直连，直连时伪造 `userId` 头可绕过网关。生产必须只暴露网关，或给下游加内部调用签名。
