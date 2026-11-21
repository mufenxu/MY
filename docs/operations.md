# Production operations

## 主后端合并升级与回退

本次仅合并 Platform、Core、Exam 的部署进程与镜像，不迁移数据库、用户、密钥或上传文件。常驻容器由八个减为六个，Campus、IoT、Notification、MongoDB、backup-runner 保持独立。

升级前保留已有 `.env` 和数据卷，使用 `npm run backup` 备份；按原三个容器的预算及宿主机容量调整 `PLATFORM_MEMORY_LIMIT` 和 `PLATFORM_PIDS_LIMIT`，避免继续使用原网关的小配额。保留 `CORE_API_IMAGE` 与 `EXAM_API_IMAGE` 指向已验证的旧镜像，供拆分回退使用。

所有服务（含拆分回退）的 `*_CPU_LIMIT` 默认 `0`，表示不设 CPU 硬配额，由宿主机调度实际可用的 CPU。升级已有部署时，也需将 `.env` 或面板中原有的 `*_CPU_LIMIT` 改为 `0`，再重新创建容器；只更新 Compose 文件不会覆盖已有环境变量。需要手动限额时可设置正数，但单个容器的 CPU 上限必须不超过宿主机可用核数。内存与 PIDs 上限仍然保留，需按服务器容量配置；高负载时各容器会共享并竞争 CPU。

```bash
npm run compose:pull
npm run compose:up
curl --fail http://127.0.0.1:22100/api/readyz
```

首次切换和日常升级统一使用 `compose:up`：它先停止旧 Core / Exam 容器，再启动并等待合并后的服务就绪，避免同一组后台任务同时运行。原 `core_uploads`、`core_logs` 卷挂载到主容器的原目录，不删除旧容器或数据卷。切换会有短暂停机，应在维护窗口执行。

需要恢复独立进程时：

```bash
npm run compose:rollback-split
```

该命令先停止主容器，再用 `compose.split.yml` 启动旧 Core / Exam 镜像和外部代理模式的网关。回退使用相同数据库与上传卷，不需要导出导入数据；上线前应确认旧镜像仍可用。备份和恢复脚本会识别正在运行的独立业务容器，统一暂停相关写入进程。

## First deployment after the MongoDB consolidation

1. Back up the current MongoDB volume, campus `app.db`, IoT `mqttapi.db`, IoT `config.json`, and core uploads.
2. Update `.env` from `.env.example`. Generate a new replica-set key and six different URL-safe application database passwords (`MONGO_PLATFORM_*`, `MONGO_CORE_*`, `MONGO_EXAM_*`, `MONGO_CAMPUS_*`, `MONGO_IOT_*`, `MONGO_NOTIFICATION_*`), plus the dedicated `MONGO_BACKUP_*` account.
3. Pull or build the latest images, then initialize MongoDB:

```bash
docker compose --env-file .env -f infra/docker/compose.yml pull
docker compose --env-file .env -f infra/docker/compose.yml up -d mongodb mongodb-init
docker compose --env-file .env -f infra/docker/compose.yml ps
```

4. Install the one-time SQLite readers, then import legacy data when it exists. Re-running the migration is safe: it inserts missing stable IDs and never overwrites records that already exist in MongoDB.

```bash
npm run install:migration
LEGACY_CAMPUS_DB=/secure/migration/app.db \
LEGACY_IOT_DATA_DIR=/secure/migration/iot-data \
npm run migrate:sqlite
```

5. Start the complete stack and verify readiness:

```bash
npm run compose:up
curl --fail http://127.0.0.1:22100/api/readyz
curl --fail http://127.0.0.1:22100/api/campus/api/ready
curl --fail http://127.0.0.1:22100/api/iot/api/ready
```

Do not delete the SQLite files until the migrated user counts, settings, devices, API keys, history, campus sessions, and timetable caches have been checked.

## Backup and restore

统一控制中心保留 **数据灾备** 页面，但实际命令由只连接内部网络的 `backup-runner` 执行。Mongo root 不再注入 `platform-api`；执行器使用独立的 Mongo `backup`/`restore` 账号和随机 Bearer Token。生产部署时，Compose 会把 `my-platform_platform_backups` 卷只挂载到执行器：

```env
PLATFORM_RESTORE_CONFIRM_TEXT=RESTORE ALL DATA
PLATFORM_BACKUP_COMMAND_TIMEOUT_MS=1800000
PLATFORM_BACKUP_TRANSFER_TIMEOUT_MS=600000
PLATFORM_BACKUP_UPLOAD_MAX_BYTES=5368709120
PLATFORM_RESTORE_ENABLED=false
PLATFORM_RESTORE_PRE_BACKUP=true
PLATFORM_BACKUP_RUNNER_TOKEN=<至少 32 位独立随机值>
MONGO_BACKUP_PASSWORD=<独立随机密码>
```

更新镜像后重建并重启门户与执行器：

```bash
docker compose --env-file .env -f infra/docker/compose.yml build platform-api backup-runner
npm run compose:up
```

如果控制中心显示执行器不可用，先检查 `backup-runner` 健康状态和两端 Token 是否一致。执行器不发布宿主机端口，不能从公网直接调用。

网页点击“立即备份”后，`platform-api` 通过内网鉴权调用 `backup-runner`。执行器运行 `mongodump --oplog`，创建六个数据库的副本集归档并复制核心上传文件。备份清单和校验和保存在 `platform_backups` 卷中。

网页进程无法可靠停止所有独立业务容器，因此生产 Compose 默认设置 `PLATFORM_RESTORE_ENABLED=false`，控制台不执行在线恢复。恢复只在维护窗口通过下面的命令行入口执行；命令会先停止当前正在运行的全部业务容器，避免 `mongorestore --drop` 与在线写入并发。恢复数据库后，按命令输出恢复上传目录，再启动业务容器以清掉进程内缓存和长连接状态：

```bash
docker compose --env-file .env -f infra/docker/compose.yml start platform-api notification-service campus-service iot-service
```

命令行仍保留宿主机备份入口，可在服务器项目根目录创建一份本地备份：

```bash
npm run backup
```

这个命令会短暂停止业务容器，创建 MongoDB 副本集时间点归档，复制核心上传文件，然后只重启原本正在运行的服务。它会写入带校验和的备份目录，并按 `BACKUP_RETENTION_DAYS` 清理本地备份。该变量的实际默认值是 **14 天，且被硬编码上限 14 天**（见 `scripts/database/backup-mongodb.mjs` 与 `scripts/database/backup-mongodb-container.mjs`），设更大的值不会生效；它也不在 `.env.example` 中。请把备份目录同步到加密的异地存储；同一台服务器上的本地备份不等于灾备。

命令行恢复入口仍可用于服务器维护场景：

```bash
npm run restore -- /path/to/backup-directory --confirm-drop
```

该命令会校验 SHA-256，停止正在运行的全部业务容器，并使用 `mongorestore --drop --oplogReplay` 恢复数据库。它保留给低频、人工维护使用；不要通过修改生产开关绕过维护窗口。

Recommended policy:

- daily backups retained for 7 days;
- weekly backups retained for 4 weeks;
- monthly backups retained for 6 months;
- the deployed backup freshness alerting target is RPO 26 hours
  (`PLATFORM_BACKUP_RPO_HOURS` in `compose.yml` / `.env.example`).

Note: the automated local retention implemented today is a single flat window capped at 14 days
(`BACKUP_RETENTION_DAYS`). The daily/weekly/monthly tiering above is the target policy and is not
yet enforced by the backup scripts; until it is, the off-host copy is what provides the longer
retention. Keep this list and the deployed variables in sync when either changes.

## Health and metrics

- `/api/livez` checks the platform process.
- `/api/readyz` checks platform sessions plus the core and exam MongoDB runtimes.
- campus and IoT expose `/api/ready` only inside Docker; operators reach them through `/api/campus/api/ready` and `/api/iot/api/ready` on the gateway.
- `/api/metrics` exposes Prometheus metrics and requires `Authorization: Bearer $PLATFORM_METRICS_TOKEN`.

The management portal also runs a server-side health collector. It stores raw samples in `service_status_history`, hourly rollups in `service_status_rollups`, and incident state in `operations_incidents`. Browser refresh can be paused without stopping collection or alerts.

Use the management portal to configure consecutive failure/recovery thresholds and maintenance windows. Maintenance windows suppress new incidents but keep collecting evidence. Do not use maintenance windows to hide an unresolved production fault.

Alert on these initial conditions:

- readiness fails for 3 consecutive minutes;
- HTTP 5xx exceeds 1 percent for 5 minutes;
- P95 latency exceeds 2 seconds;
- disk usage exceeds 80 percent;
- MQTT remains disconnected for 5 minutes;
- no successful off-host backup exists within 26 hours.

## Incident and audit workflow

1. A service must fail the configured number of consecutive checks before an incident opens.
2. Enterprise WeChat receives the open/recovery transition when the notification integration is configured.
3. An operator can acknowledge, assign, mute, annotate, or manually close the incident.
4. Every transition is appended to the incident timeline and `operations_audit`.
5. A manually closed incident reopens on the next failed sample if the service never recovered.

Audit records intentionally contain request IDs, actor, source IP, target, outcome, and bounded non-secret metadata. They must never contain passwords, TOTP codes, tokens, backup payloads, or environment values.

## Management security

- `PLATFORM_ADMIN_ROLE` defaults to `super_admin`; use `viewer` or `operator` for lower-privilege accounts.
- `PLATFORM_REQUIRE_MFA` defaults to `true` in production. A bootstrap account without TOTP must enroll it during the first successful password login.
- `PLATFORM_ADMIN_TOTP_SECRET` remains an optional bootstrap/migration input. Runtime TOTP secrets are encrypted with `PLATFORM_AUTH_ENCRYPTION_KEY`; recovery codes are stored only as keyed hashes.
- `PLATFORM_AUTH_ENCRYPTION_KEY` cannot be replaced in place: nothing re-encrypts the stored TOTP secrets, recovery-code hashes or external-application auto-login passwords, and `npm run secrets:rotate` refuses it. Carry the key along whenever the `platform_app` database is restored onto another host. An account whose TOTP secret the configured key cannot read is rejected at the second factor (it is never treated as having none) and is named in a startup log line with `logType: auth_totp_secret_unreadable`; restore the original key, have that account sign in with a Passkey and re-bind TOTP from the security page, or use the emergency recovery below.
- Administrator accounts, active sessions, one-time Passkey challenges, and login-risk counters are stored in the isolated `platform_app` database.
- Login protection combines account/IP keyed identifiers, exponential backoff, generic credential errors, and optional adaptive Cloudflare Turnstile after the configured failure threshold.
- Passwords require at least 15 characters, use versioned scrypt parameters, and transparently upgrade legacy hashes after a successful login.
- The security page supports Passkeys, one-time recovery codes, password changes, least-privilege account roles, and remote session revocation.
- Viewer sessions cannot mutate `/apps/*` routes and cannot open the managed IoT WebSocket.
- Backup restore, image build triggers, and security-setting changes require password reauthentication and TOTP.
- The Core, Exam and IoT consoles still accept their own single-factor administrator password login unless `CORE_ADMIN_PASSWORD_LOGIN_ENABLED`, `EXAM_ADMIN_PASSWORD_LOGIN_ENABLED` or `IOT_ADMIN_PASSWORD_LOGIN_ENABLED` is set to `false` (each defaults to `true`). Before switching one off, open the matching `/apps/core/`, `/apps/exam/` or `/apps/iot/` page through the management portal and confirm it loads: once the switch is off that is the only way in, and an account whose service binding is missing gets `PLATFORM_SSO_ACCOUNT_NOT_MAPPED` there. The switch takes effect after the container is recreated and is undone the same way. Switching the IoT one off also stops accepting console sessions issued earlier; Core and Exam sessions that already exist run out on their own. WeChat and scan logins, mini-program users and API keys are not affected.

### Emergency account recovery

A `super_admin` can issue a one-time recovery grant for another account from the security page. When nobody is left who can do that (the only administrator lost the authenticator together with the recovery codes, or the TOTP secret can no longer be decrypted), issue the grant on the server instead. Run it from an interactive terminal; the link is printed there and nowhere else:

```bash
docker compose --env-file .env -f infra/docker/compose.yml exec platform-api node /app/apps/admin-console/scripts/hash-password.mjs --recover <username>
```

- The command prints a link to `/console#recover=…` that works once and expires after ten minutes. Opening it lets the account choose a new password. Completing it clears the account's TOTP secret, recovery codes and Passkeys and revokes all of its sessions, so the next sign-in enrolls TOTP again.
- The command only issues the grant; it changes nothing until the link is used. It is recorded in the audit log as `security.account_recovery_issued` with actor `local-operator`.
- It needs the platform database and a complete configuration, and refuses to run without a terminal or for an unknown or disabled account. Outside Docker, run `npm run recover -- <username>` in `apps/admin-console` with the deployment's `.env` in place.

## Release center

The release build center is read-only by default. `GH_TOKEN` enables private Actions history, while a dedicated callback token persists verified build artifacts in MongoDB. `PLATFORM_RELEASE_ACTIONS_ENABLED=true` permits guarded workflow dispatch only after callback and repository allowlist checks pass. The public platform container never receives the Docker socket and does not execute deployment commands.

Cloud builds stamp images with the source revision and build timestamp. The ACR workflow builds and smoke-tests SHA candidates before promoting mutable deployment tags. Production updates remain an explicit Compose operation performed outside the console. See [release-center.md](release-center.md) for build-center setup and the manual server update boundary.

## Release and rollback

Production continues to use the configured `latest` image tags. CI publishes them only after quality, security, CodeQL, and complete Docker smoke jobs pass. Before an update, preserve locally tagged rollback images and the current deployment files:

```bash
stamp=$(date -u +%Y%m%dT%H%M%SZ)
mkdir -p "/secure/my-platform-rollback/$stamp"
cp .env infra/docker/compose.yml "/secure/my-platform-rollback/$stamp/"
docker image tag "$(docker compose --env-file .env -f infra/docker/compose.yml images -q platform-api)" "my-platform-rollback:platform-api-$stamp"
docker image tag "$(docker compose --env-file .env -f infra/docker/compose.yml images -q campus-service)" "my-platform-rollback:campus-service-$stamp"
docker image tag "$(docker compose --env-file .env -f infra/docker/compose.yml images -q iot-service)" "my-platform-rollback:iot-service-$stamp"
```

Pull, recreate, and verify:

```bash
npm run compose:pull
npm run compose:up
curl --fail http://127.0.0.1:22100/api/readyz
```

For an ordinary post-migration release, point the three image variables at those local rollback tags and recreate the stack. Never prune images until the new deployment has passed acceptance checks.

The first SQLite-to-MongoDB consolidation is a data migration, not an ordinary image rollback. Before that release, also preserve the pre-migration Compose file, the `campus_data` and `iot_data` volumes, all SQLite files, and a MongoDB/core-uploads backup. An old SQLite image cannot run with the new read-only MongoDB Compose layout; rollback must use the complete pre-migration Compose bundle and its original volumes.
