# 统一认证密钥轮换运维手册

本手册汇总 MY 平台所有认证与加密密钥的分类、轮换影响以及标准操作步骤（SOP）。

> **通用红线**：
> - 严禁使用脚本批量改写线上 `.env`，修改前必须先备份 `.env` 与当前回滚镜像。
> - 严禁把任何真实密钥提交到 Git 或写入日志/工单。
> - 修改 `.env` 后务必运行 `npm run env:check` 与 `npm run compose:config` 校验无误再重建容器。

---

## 1. 密钥总览与轮换策略矩阵

| 环境变量 | 用途 | 轮换方式 | 业务影响 |
| --- | --- | --- | --- |
| `PLATFORM_EXTERNAL_AUTH_PRIVATE_KEY` / `PUBLIC_KEY` / `KEY_ID` | 外部项目 OIDC (`EdDSA`) 签名密钥 | **零停机双 `kid` 平滑轮换**（借助 `PREVIOUS_*`） | 无中断 |
| `PLATFORM_INTERNAL_AUTH_PRIVATE_KEY` / `PUBLIC_KEY` | 网关 → 内部服务 `x-my-platform-sso` 票据 | 同步更新 `.env` 并顺序重建主容器与独立服务 | 约数秒内正在进行中的内部票据需重试 |
| `NOTIFY_API_KEY` / `NOTIFY_MANAGEMENT_API_KEY` | 服务间通知调用与管理面 HMAC 签名 | 同步更新 `.env` 并重建 `notification-service` 与调用方 | 短暂窗口内重试即可恢复 |
| `PLATFORM_SESSION_SECRET` | 中央管理会话 Cookie 与原生会话签名 | 直接替换并重建 `platform-api` | **所有已登录的浏览器与 Android 会话立即失效**，需重新登录 |
| `PLATFORM_AUTH_ENCRYPTION_KEY` | 静态加密 TOTP 密钥、恢复码哈希、外部应用 `autoLogin` 密码 | **禁止原地轮换** | 替换会导致所有已加密 TOTP 与自动登录密码不可解密 |

---

## 2. 外部 OIDC 密钥轮换（零停机双 `kid` SOP）

外部项目通过 `GET /.well-known/openid-configuration` → `GET /oauth/jwks.json`（缓存 5 分钟）拉取公钥验证 ID Token，平台自身 `/oauth/userinfo` 也使用同一套密钥验签（Token 默认 TTL 5 分钟）。

### 第一阶段：发布双公钥并切换新签名密钥

1. 生成新密钥对与建议 `KEY_ID`：
   ```bash
   node scripts/security/generate-external-auth-keys.mjs
   ```
2. 备份线上 `.env` 后，手工编辑 `.env`：
   - 将**当前线上**的 `PLATFORM_EXTERNAL_AUTH_PUBLIC_KEY` 复制到 `PLATFORM_EXTERNAL_AUTH_PREVIOUS_PUBLIC_KEY`；
   - 将**当前线上**的 `PLATFORM_EXTERNAL_AUTH_KEY_ID` 复制到 `PLATFORM_EXTERNAL_AUTH_PREVIOUS_KEY_ID`；
   - 将新生成的私钥、公钥和新的 `KEY_ID`（必须与旧 `KEY_ID` 不同）写入活动变量：
     - `PLATFORM_EXTERNAL_AUTH_PRIVATE_KEY`
     - `PLATFORM_EXTERNAL_AUTH_PUBLIC_KEY`
     - `PLATFORM_EXTERNAL_AUTH_KEY_ID`
3. 重建 `platform-api`：
   ```bash
   docker compose --env-file .env -f infra/docker/compose.yml up -d platform-api
   ```
4. 验证 `/oauth/jwks.json` 已同时返回新旧两个 `kid`：
   ```bash
   curl -fsS https://pxyb.cn/oauth/jwks.json | jq '.keys[].kid'
   ```

### 第二阶段：清理旧公钥

5. 等待超过 `max(JWKS 缓存 5 分钟, PLATFORM_EXTERNAL_AUTH_TOKEN_TTL_SECONDS)`（建议至少等待 **15 分钟**），确保所有旧 Token 已过期且外部项目已刷新 JWKS。
6. 清空 `.env` 中的 `PLATFORM_EXTERNAL_AUTH_PREVIOUS_PUBLIC_KEY` 和 `PLATFORM_EXTERNAL_AUTH_PREVIOUS_KEY_ID`，再次重建 `platform-api`。
7. 验证 `/oauth/jwks.json` 仅保留新 `kid`，并抽测一个外部项目完整登录流程。

---

## 3. 内部 SSO 密钥轮换（Ed25519）

当前 `verifyInternalIdentity` 使用单公钥验签，票据 TTL 为 15 秒。轮换需在低峰期同步更新网关与所有独立业务容器：

1. 生成新密钥对：
   ```bash
   node scripts/security/generate-internal-auth-keys.mjs
   ```
2. 备份 `.env` 后，同时更新 `PLATFORM_INTERNAL_AUTH_PRIVATE_KEY` 与 `PLATFORM_INTERNAL_AUTH_PUBLIC_KEY`。
3. 一次性重建所有依赖内部票据的容器：
   ```bash
   docker compose --env-file .env -f infra/docker/compose.yml up -d platform-api campus-service iot-service notification-service
   ```
4. 验证门户分别打开 `/apps/core/`、`/apps/exam/`、`/apps/campus/`、`/apps/iot/` 以及 Android 收件箱 `/api/app/*` 均正常返回 `200`。

---

## 4. 通知服务 HMAC 密钥轮换

建议将发送密钥（`NOTIFY_API_KEY`）与管理面密钥（`NOTIFY_MANAGEMENT_API_KEY`）分离配置，避免普通业务发送方获得管理面权限。

1. 生成至少 32 字节的高熵随机密钥（可用 `openssl rand -base64 36` 或 `npm run secrets:rotate` 参考输出）。
2. 更新 `.env` 中的 `NOTIFY_API_KEY` 和/或 `NOTIFY_MANAGEMENT_API_KEY`（若门户侧配置了 `PLATFORM_NOTIFICATION_MANAGEMENT_API_KEY` 需同步保持一致）。
3. 重建 `notification-service` 与相关调用方容器：
   ```bash
   docker compose --env-file .env -f infra/docker/compose.yml up -d notification-service platform-api campus-service
   ```
4. 在统一控制台触发一次通知健康检查与测试发送，确认管理接口与业务发送均无 `401`。

---

## 5. 会话签名密钥轮换（`PLATFORM_SESSION_SECRET`）

适用场景：怀疑会话签名密钥泄露、需要强制全员立即重登。

1. 生成新的至少 32 字符高熵随机值并写入 `.env` 的 `PLATFORM_SESSION_SECRET`。
2. 重建 `platform-api`：
   ```bash
   docker compose --env-file .env -f infra/docker/compose.yml up -d platform-api
   ```
3. 所有在线的浏览器 Cookie 与 Android 原生会话会立即验签失败并要求重新认证（含 MFA）。

---

## 6. 静态加密密钥（`PLATFORM_AUTH_ENCRYPTION_KEY`）红线

- **不可原地替换**：`platform_app` 数据库中的管理员 TOTP 密钥、恢复码加盐哈希与外部应用 `autoLogin` 密码均依赖该密钥加密；`npm run secrets:rotate` 会主动拒绝轮换它。
- **跨机迁移**：将 `platform_app` 恢复到新服务器时，必须原样携带原 `PLATFORM_AUTH_ENCRYPTION_KEY`。
- **误换恢复**：若启动日志出现 `logType: auth_totp_secret_unreadable`，请立即恢复原密钥；若原密钥永久丢失，请按 [operations.md](operations.md) 的 *Emergency account recovery* 章节通过本机终端签发应急恢复链接重置账号凭据并重新绑定 TOTP。
