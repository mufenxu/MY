# Android 应用发布与自动更新规范

本文档定义 MY Control Android 客户端（`cn.pxyb.mycontrol`）的版本号、更新清单契约、安全校验、客户端自动检查策略与长期运维规程。文档与代码冲突时以代码为准并同步更新本文档。

## 1. 版本号与 `versionCode` 编码规范

- 语义化版本格式固定为 `MAJOR.MINOR.PATCH`，其中 `MINOR` 与 `PATCH` 取值范围为 `0..999`。
- `versionCode` 由语义化版本确定性换算（见 `scripts/release/android-release.mjs` 与 `AppUpdateManifest.kt`）：
  $$\text{versionCode} = \text{MAJOR} \times 1{,}000{,}000 + \text{MINOR} \times 1{,}000 + \text{PATCH}$$
- Git 发布标签固定为 `android-v<MAJOR.MINOR.PATCH>`，安装包文件名固定为 `my-control-<MAJOR.MINOR.PATCH>.apk`。
- `versionCode` 必须严格单调递增；客户端通过本地 `highest_seen_version` 强制防回滚。

## 2. 更新清单（`latest.json`）契约

### 2.1 分发地址与容灾顺序

客户端按固定顺序尝试拉取，并显式附加 `Cache-Control: no-cache` 避免命中陈旧缓存：

1. 主源（七牛 CDN）：`https://7n.pxyb.cn/android/latest.json`
2. 备用源（GitHub Releases）：`https://github.com/mufenxu/MY/releases/latest/download/latest.json`

APK 下载同理优先走清单内 `apkUrl`（七牛 CDN），失败后自动回退 `fallbackApkUrl`（GitHub Releases）。

### 2.2 Schema 字段定义

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `manifestVersion` | 是 | 固定为 `1` |
| `packageName` | 是 | 固定为 `cn.pxyb.mycontrol` |
| `versionName` | 是 | 语义化版本号（如 `1.2.0`） |
| `versionCode` | 是 | 必须与 `versionName` 换算值完全一致 |
| `tag` | 是 | 固定为 `android-v<versionName>` |
| `apkUrl` | 是 | 主下载源 HTTPS 地址 |
| `fallbackApkUrl` | 否 | 备用下载源 HTTPS 地址 |
| `sha256` | 是 | APK 文件 64 位小写十六进制 SHA-256 |
| `apkSize` | 是 | APK 精确字节数（正整数） |
| `releaseUrl` | 是 | GitHub Release 页面 HTTPS 地址 |
| `publishedAt` | 是 | ISO-8601 UTC 发布/续签时间 |
| `expiresAt` | 是 | ISO-8601 UTC 过期时间，固定不超过 `publishedAt + 90 天` |
| `minSupportedVersionCode` | 否 | 可选最低兼容 `versionCode`（`1..versionCode`）。未启用强制更新时**省略该字段**，以保持向后兼容 |
| `notes` | 是 | 更新说明文本 |
| `signedPayload` / `signatureAlgorithm` / `signature` | 是 | 由 `scripts/release/SignAndroidManifest.java` 使用 Release 签名私钥生成的签名信封 |

### 2.3 安全校验规则

客户端收到 `latest.json` 后执行以下强校验，任意一项不通过即拒绝并尝试备用源：

1. **签名校验**：使用已安装应用自身的签名证书公钥，验证 `MY-ANDROID-UPDATE-V1\n` + `signedPayload` 的 `SHA256withRSA` / `SHA256withECDSA` 签名，并仅信任 `signedPayload` 内部解码后的 JSON。
2. **有效期校验**：`publishedAt <= now + 5 分钟`、`expiresAt > now` 且 `expiresAt - publishedAt <= 90 天`。
3. **防回滚校验**：清单 `versionCode >= max(BuildConfig.VERSION_CODE, highest_seen_version)`。
4. **APK 产物校验**：下载完成后（或复用缓存前）依次校验文件大小、SHA-256、包名、`versionCode` 及签名证书集合与当前已安装应用完全一致。

## 3. 客户端自动检查与提示规范

策略逻辑集中在 `ui/feature/updates/AppUpdatePrompt.kt` 与 `update/AppUpdateManager.kt`：

### 3.1 自动检查触发时机与节流

- **构建限制**：仅 Release 包（`!BuildConfig.DEBUG`）启用自动检查与覆盖安装；Debug 包跳过自动检查。
- **解耦登录态**：开屏动画结束后，在主界面（`app`）和登录页（`login`）均会触发自动检查，避免认证协议变更时旧版卡在登录页无法升级；开屏（`loading`）和锁屏（`locked`）阶段不打扰用户。
- **前台节流（12 小时）**：启动完成或应用切回前台时，仅当距上次成功检查满 **12 小时**（`AUTO_UPDATE_CHECK_INTERVAL_MS`）才静默发起请求；若正在检查、下载或安装则跳过。
- **失败退避与弱网补检**：常规场景下检查失败有 **15 分钟**退避期（`FAILED_UPDATE_CHECK_RETRY_MS`）；当系统回调网络恢复可用（`onNetworkAvailable`）时，若尚未成功检查过或上次检查失败，则绕过退避立即静默补检。
- **手动检查**：用户在「关于与更新」主动点击检查更新时不受节流与冷却限制。

### 3.2 弹窗冷却与强制更新

- **普通软更新（默认）**：
  - 用户点击「稍后再说」或关闭弹窗后，本地持久化记录该 `versionCode` 及时间戳，**24 小时内**（`DISMISSED_UPDATE_PROMPT_COOLDOWN_MS`）不再针对同一版本自动弹窗；
  - 一旦发布更高版本、冷却期满 24 小时、或用户手动检查，会重新展示；
  - 若下载或安装进行中点击「后台继续」，不记入推迟冷却。
- **强制更新（按需启用）**：
  - 仅当清单携带 `minSupportedVersionCode` 且满足 `installedVersionCode < minSupportedVersionCode` 且远端 `versionCode > installedVersionCode` 时生效；
  - 强更弹窗无视「稍后再说」冷却，隐藏关闭按钮、禁用返回键、遮罩点击和下拉关闭，仅提供升级与失败重试入口，直至完成安装；
  - 仅在登录/认证协议破坏性变更、严重安全漏洞或不可兼容的数据结构升级时启用，通过 `.github/workflows/android-release.yml` 手动触发并填写 `min_supported_version`。

### 3.3 本地安装包复用与清理

- 发起更新下载前，若应用缓存目录（`cacheDir/updates/my-control-<versionName>.apk`）已存在同版本 APK 且通过完整 SHA-256 与签名校验，直接复用并唤起系统安装器，避免重复消耗流量。
- 安装完成后，`AppUpdateCleanupReceiver`（监听 `ACTION_MY_PACKAGE_REPLACED`）与应用启动清理任务会自动删除过期缓存及超时 `.part` 临时文件。

## 4. 长期运维规范

### 4.1 90 天清单有效期与自动续签

因为客户端强校验清单有效期不超过 90 天，若项目稳定运行超过 90 天未发布新版，既有 `latest.json` 会过期导致无法检查更新。

- `.github/workflows/android-manifest-refresh.yml` 每月 1 日和 16 日（UTC 03:00）自动巡检最新正式版的 `latest.json`；
- 当距离 `expiresAt` 剩余不足 **35 天**（约发布后第 55~60 天）时，自动执行 `node scripts/release/android-release.mjs refresh-manifest` 刷新 `publishedAt`/`expiresAt`，并用同一 Release Keystore 重签后同步回 GitHub Release 与七牛 CDN（含 CDN 缓存刷新与探活校验）；
- 必要时也可在 GitHub Actions 手动勾选 `force` 立即续签。

### 4.2 紧急回滚预案

**禁止**通过把 `latest.json` 改回旧版本号来回滚：已检查过新版本的客户端已写入 `highest_seen_version`，会直接拦截旧清单并报错。

正确回滚流程：

1. 在 `main` 分支通过 `git revert` 回退问题提交（或合入紧急修复）；
2. 触发 `.github/workflows/android-release.yml` 发布一个**更高版本号**（如 `1.2.1` → `1.2.2`）的正式包；
3. 若问题版本存在严重缺陷且需要尽快替代，在手动触发构建时将 `min_supported_version` 设为新修复版本号。
