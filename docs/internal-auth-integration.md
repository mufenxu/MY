# 内部服务与前端统一认证接入指南

本文面向 MY 仓库内新增或改造的**内部业务服务**与**管理前端**，规范如何接入平台网关统一身份（`x-my-platform-sso`）、服务间签名认证（`x-my-service-*`）以及浏览器运行时（`@my-platform/platform-browser-runtime`）。

> 外部独立域名项目（OAuth 2.1 + PKCE / OIDC）的接入请改读 [external-project-sso.md](external-project-sso.md)。

---

## 1. 认证模型总览

| 链路 | 协议与请求头 | 签名算法与时效 | 共享实现 |
| --- | --- | --- | --- |
| 浏览器 / App → 网关 | 中央会话 Cookie（生产 `__Host-my_platform_session`，`HttpOnly` + `SameSite=Strict` + `Secure`）+ Android DPoP | HMAC-SHA256 + MongoDB 有状态会话表（支持绝对/空闲双过期与即时撤销） | `apps/admin-console/src/auth.js` |
| 网关 → 内部业务服务 | `x-my-platform-sso` | Ed25519 非对称签名，默认 `15s` TTL（±`5s` 时钟偏移），绑定 `aud`/`method`/`pathname+search`/`role`/`reauth_exp` | `@my-platform/platform-auth` |
| 内部服务 → 内部服务 | `x-my-service-caller`、`x-my-service-timestamp`、`x-my-service-nonce`、`x-my-service-signature` | HMAC-SHA256，默认 `30s` 时间窗 + nonce 防重放 + 请求体 SHA-256 绑定 | `@my-platform/platform-auth` |

**安全红线**：
- 网关会在入口强制剥离外部传入的 `x-my-platform-sso` 与 `x-my-service-*` 头；严禁绕过网关将业务容器端口暴露至公网。
- 严禁在日志、审计记录或错误响应中打印 `x-my-platform-sso` 原始票据或 Cookie。
- 独立容器（`campus-service`、`iot-service`、`notification-service`）**只配置公钥** `PLATFORM_INTERNAL_AUTH_PUBLIC_KEY`，不得持有私钥。

---

## 2. 内部业务服务接入 `x-my-platform-sso`

### 2.1 在网关注册受管前缀与 `audience`

在 `services/platform-api/src/router.mjs` 中新增 `/apps/<service>/` 路由，通过 `authorizeManagedApp(req, res, '<service>', '/apps/<service>')` 完成：
1. 中央会话与设备证明校验；
2. 跨站写请求拦截（`Sec-Fetch-Site` + `Origin`）；
3. `viewer` 角色写操作拦截（返回 `403 PLATFORM_READ_ONLY`）；
4. 前缀剥离并签发目标 `audience: '<service>'` 的 `x-my-platform-sso` 票据。

### 2.2 在下游服务中验签

直接依赖 `@my-platform/platform-auth`，编写最小验签包装器（跟随所在服务的 CJS / ESM 形态）：

```js
const { verifyPlatformSsoRequest } = require('@my-platform/platform-auth');

function verifyPlatformRequest(req) {
  return verifyPlatformSsoRequest(req, {
    audience: '<service>',
    publicKey: process.env.PLATFORM_INTERNAL_AUTH_PUBLIC_KEY || '',
  });
}
```

校验返回 `claims` 包含以下关键字段：
- `sub`：平台管理员用户名；
- `role`：`viewer` | `operator` | `super_admin`；
- `account_id` / `local_username`：多账号模式下显式绑定的本地账号名（空字符串表示未绑定）；
- `csrf`：与当前会话绑定、按目标服务派生的 CSRF 令牌；
- `session_exp` / `reauth_exp`：中央会话过期时间与 5 分钟敏感操作二次认证截止时间（Unix 秒）。

### 2.3 账号映射与角色降权规范

- **映射优先级**：若 `claims.account_id` 存在，必须严格按 `claims.local_username` 查本地管理员；若未绑定，直接返回 `403 PLATFORM_SSO_ACCOUNT_NOT_MAPPED`，不要静默回退到其他账号。
- **角色收敛**：
  - `viewer`：仅允许安全只读方法（`GET`/`HEAD`/`OPTIONS`），业务层须二次拦截任何写操作；
  - `operator`：允许常规业务写入，但须禁止高危账号/密码/删除类管理端点；
  - `super_admin`：可执行高危操作；涉及不可逆或安全敏感端点时，必须校验 `claims.reauth_exp > Math.floor(Date.now() / 1000)`，未满足时返回 `403 REAUTH_REQUIRED` 并引导前端调用中央 `/api/auth/reauth`。
- **CSRF 约定**：网关已对 `/apps/*` 写请求执行同源校验；下游服务对验签通过的 `req.platformSso` 请求可直接跳过本地 Cookie CSRF（或要求 `x-platform-request: console` / 匹配 `claims.csrf`）。
- **独立密码登录开关**：若服务保留历史单因素管理员密码登录接口，须提供 `<SERVICE>_ADMIN_PASSWORD_LOGIN_ENABLED`（默认 `true`），关闭时返回 `403 PASSWORD_LOGIN_DISABLED`，但不影响微信/小程序/API Key 入口。

### 2.4 单元测试写法

测试禁止连接真实数据库，使用 `node --test` + `node:assert/strict` 与临时生成的 Ed25519 密钥对构造内存替身：

```js
const crypto = require('node:crypto');
const { issueInternalIdentity, PLATFORM_SSO_HEADER } = require('@my-platform/platform-auth');

const { privateKey, publicKey } = crypto.generateKeyPairSync('ed25519');
const priv = privateKey.export({ format: 'der', type: 'pkcs8' }).toString('base64url');
const pub = publicKey.export({ format: 'der', type: 'spki' }).toString('base64url');

const ticket = issueInternalIdentity({
  audience: '<service>',
  session: { sub: 'alice', role: 'operator', nonce: 'test-nonce', exp: Math.floor(Date.now() / 1000) + 3600 },
  privateKey: priv,
  method: 'GET',
  pathname: '/api/items?page=1',
});
// 将 ticket 放入请求头 [PLATFORM_SSO_HEADER] 发送至待测路由
```

---

## 3. 服务间调用接入 `x-my-service-*`

调用方通过 `issueServiceRequest` 为每次请求（含重试）重新签发一次性签名头：

```js
const { issueServiceRequest } = require('@my-platform/platform-auth');

const headers = issueServiceRequest({
  caller: 'core-api',
  secret: process.env.NOTIFY_API_KEY,
  method: 'POST',
  pathname: '/notify',
  body: serializedJsonBody,
});
```

被调用方通过 `verifyServiceRequest` 验签并挂载防重放守卫：
- 显式配置 `allowedCallers` 白名单（例如 `notification-service` 的 `NOTIFY_INTERNAL_CALLERS`，默认 `platform-api,core-api,campus-service`；管理接口 `/management/*` 仅允许 `admin-console` 且优先使用独立的 `NOTIFY_MANAGEMENT_API_KEY`）；
- 传入 `replayGuard`，在时间窗内拒绝重复 `(caller, nonce)`；
- 校验失败统一返回 `401`，不得泄露预期签名或具体哪一项校验失败。

---

## 4. 管理前端接入 `@my-platform/platform-browser-runtime`

新建独立前端应用（如 `apps/<name>`）必须复用共享包，不得在应用内手抄 SSO/超时/退出逻辑：

```js
import { createPlatformBrowserRuntime } from '@my-platform/platform-browser-runtime';

export const platformRuntime = createPlatformBrowserRuntime({
  appName: '<service>',
  clearLocalSession: () => {
    // 清理应用本地内存/存储状态
  },
});
```

接入要点：
- **自动模式识别**：访问 `/apps/<service>/*` 时 `platformRuntime.IS_PLATFORM_SSO` 自动为 `true`，`API_BASE_PATH` 为 `/apps/<service>/api`。
- **未登录跳转**：收到 `401`（或明确认证错误码）时调用 `platformRuntime.redirectToPlatformLogin()`，避免按中文文案模糊匹配 `403` 导致业务无权误跳登录页。
- **统一退出**：调用 `platformRuntime.logoutPlatformSession()` 撤销中央会话并回到门户入口。
- **敏感操作二次认证**：当后端返回 `REAUTH_REQUIRED` 时，弹窗收集密码 + TOTP（或 Passkey）提交至同源 `/api/auth/reauth`，成功后重试原业务请求。
- **体验监控**：在应用入口调用 `platformRuntime.installExperienceMonitoring()`。
