# Architecture

## Deployable units

| Container | Source | Responsibility |
| --- | --- | --- |
| `platform-api` | `services/platform-api`、`services/core-api`、`services/exam-api` | 统一门户、网关、综合与考试业务 API 及管理前端；使用各模块独立数据库账号，不持有 Mongo root 凭据 |
| `notification-service` | `services/notification-service` | 企业微信通知 API |
| `backup-runner` | `scripts/database/backup-runner.mjs` | 内网限定的备份/恢复执行器，使用专用 Mongo backup/restore 账号 |
| `campus-service` | `services/campus-service` | 校园系统连接器与用户网页 |
| `iot-service` | `services/iot-service` | MQTT、设备控制、遥测和 WebSocket |
| `mongodb` | Official image | 为六个业务模块提供隔离数据库 |

默认部署为六个常驻容器，另有一次性 `mongodb-init` 初始化任务。主后端只有一个 Node 进程：网关监听 `22100`，Core 与 Exam 的 HTTP 接口分别监听该容器内的 `127.0.0.1:3045` 和 `127.0.0.1:3110`。原代理、鉴权和路径改写继续生效；各模块保留独立依赖目录、数据库连接与后台任务。主入口在模块初始化完成后才接受请求，退出时先排空请求再关闭模块。

独立 Core / Exam Dockerfile 与 `infra/docker/compose.split.yml` 仅用于拆分回退，操作见 [operations.md](operations.md)。

两个微信小程序位于 `apps/`，通过微信开发者工具或 CI 发布，不进入 Docker 镜像。

## Single-domain management plane

生产管理入口只需要一个域名，例如当前的 `https://pxyb.cn`。Nginx 只把该域名转发到 `platform-api:22100`，平台网关再按路径分发：

| Public path | Purpose | Internal target |
| --- | --- | --- |
| `/` | 统一登录与服务总览 | 管理门户 |
| `/apps/core/` | 综合业务管理后台 | 主容器 `127.0.0.1:3045` |
| `/apps/exam/` | 考试学习管理后台 | 主容器 `127.0.0.1:3110` |
| `/apps/campus/` | 校园服务工作台 | `campus-service:22101` |
| `/apps/iot/` | IoT / MQTT 管理后台 | `iot-service:22102` |
| `/api/core/` | 综合业务规范化 API 入口 | 主容器 Core 模块 |
| `/api/exam/` | 考试业务规范化 API 入口 | 主容器 Exam 模块 |
| `/api/campus/` | 校园服务规范化 API 入口 | `campus-service:22101` |
| `/api/iot/` | IoT 规范化 API 入口 | `iot-service:22102` |
| `/api/notify` | 通知发送入口；健康检查为 `/api/notify/healthz` | `notification-service:3000` |

旧业务域名和原 API 路径继续兼容，便于小程序平滑迁移和快速回滚。独立域名也必须先进入 `platform-api`，禁止绕过网关直连业务容器。

网关按 `PLATFORM_TRUST_PROXY` 解析出客户端地址，转发时用这一个地址覆盖 `X-Forwarded-For`。业务服务因此只需信任一跳（`CORE_TRUST_PROXY`、`EXAM_TRUST_PROXY` 和 IoT 的 `TRUST_PROXY` 保持 `1`，Campus 取最后一项），按 IP 的限流和审计才会落到真实来源上。不要在下游增加信任跳数，也不要让网关改回在原有列表后追加自己看到的对端地址。

## Authentication model

- 浏览器只保存中央会话 Cookie：生产环境名为 `__Host-my_platform_session`，本地开发为 `my_platform_session`；属性为 `HttpOnly`、`SameSite=Strict`，生产环境另加 `Secure`。
- 中央会话除签名校验外还必须存在于服务端会话表；主动退出会立即撤销当前会话。生产环境的会话表保存在 `platform_app` 数据库，容器重启不会让已登录的会话失效。
- `/apps/*` 由平台网关统一校验；未登录请求无法到达业务服务。
- 网关使用 Ed25519 私钥为每个内部请求签发 15 秒有效、绑定目标服务、HTTP 方法、路径和查询参数的身份票据。
- 私钥位于主容器，Core / Exam 与网关共享进程和信任边界；独立的 Campus、IoT、Notification 容器仅持有公钥。模块的数据权限仍分别校验，但合并后的模块不再具备进程隔离。
- 网关会删除所有外部传入的内部身份请求头，业务模块再独立验签，防止伪造或跨服务重放。
- 综合、考试和校园后台会将统一账号映射到各自已有管理员，原权限、数据归属和审计记录保持不变。
- 原业务登录、JWT、API Key 和小程序用户认证继续保留，仅统一网页管理面的登录。
- 三个业务后台自带的管理员账号密码登录（Core `/api/auth/login`、Exam `/api/admin/login`、IoT `/api/auth/login`）只有密码一个因素，不经过中央的二次验证和登录风控。它们各有一个部署开关（`CORE_ADMIN_PASSWORD_LOGIN_ENABLED`、`EXAM_ADMIN_PASSWORD_LOGIN_ENABLED`、`IOT_ADMIN_PASSWORD_LOGIN_ENABLED`），默认开启；关闭后该入口返回 `403 PASSWORD_LOGIN_DISABLED`，管理员只能从 `/apps/*` 进入。微信登录、扫码登录、小程序用户认证和 API Key 不受开关影响。
- `core-api` 与 `platform-api` 调用通知服务时使用短时 HMAC 签名，签名绑定调用方、方法、路径、请求体、时间戳和一次性随机数；通知服务拒绝过期或重放请求。发送接口与管理接口可分别使用 `NOTIFY_API_KEY` 与 `NOTIFY_MANAGEMENT_API_KEY`；后者留空时管理接口回退到前者，此时任何持有发送密钥的调用方都能以 `admin-console` 名义调用管理接口，启动日志会给出告警。门户侧对应 `PLATFORM_NOTIFICATION_MANAGEMENT_API_KEY`。
- `core-api` 调用 IoT 时使用 Docker DNS 与最小权限 API Key；公网域名不参与服务间调用。

## Port allocation

| Service | Host port | Container port | Exposure |
| --- | ---: | ---: | --- |
| `platform-api` | `22100` | `22100` | Loopback, behind the reverse proxy |
| Core module | none | `3045` | Main container loopback only |
| Exam module | none | `3110` | Main container loopback only |
| `notification-service` | none | `3000` | Docker networks only |
| `backup-runner` | none | `22103` | Internal Docker network only |
| `campus-service` | none | `22101` | Docker networks only |
| `iot-service` | none | `22102` | Docker networks only |
| `mongodb` | `27017` | `27017` | Loopback and Docker internal network |

需要宿主机直连 Campus/IoT 调试时，显式叠加 `infra/docker/compose.debug.yml`；调试端口仍只绑定回环地址，不属于生产拓扑。

## Image distribution

Alibaba Cloud Container Registry is the primary production image source. GitHub Container Registry remains a backup produced by CI. Production hosts pull six product images from the Beijing ACR endpoint so deployment does not depend on Docker Hub or GHCR connectivity. The one-shot `mongodb-init` service reuses the MongoDB image and does not add another image. Core and Exam changes build the shared `platform-api` image; their old image references are retained only for split rollback.

## Boundaries

- `apps/`：用户直接使用的前端和微信小程序。
- `services/`：可独立测试的后端模块和容器入口。
- `packages/`：跨服务共享的轻量基础能力，例如平台内部身份签发和 SSO 验签。
- `automation/`：不常驻服务器的 GitHub Actions 与运维任务。
- `infra/`：Docker、反向代理和部署配置。
- `config/`：不含密钥的服务注册表与 `service-topology.json` 拓扑契约。

## Data ownership

- 管理门户使用 MongoDB 数据库 `platform_app` 保存可撤销会话。
- `platform_app` 还保存服务状态历史、小时汇总、告警事件、运行设置和统一审计；这些集合只保存运维元数据，不保存其他服务的业务记录。
- `core-api` 使用 MongoDB 数据库 `core_app`。
- `exam-api` 使用 MongoDB 数据库 `exam_app`。
- `campus-service` 使用 MongoDB 数据库 `campus_app`。
- `iot-service` 使用 MongoDB 数据库 `iot_app`。
- `notification-service` 使用独立的 MongoDB 数据库 `notification_app`，保存加密的发送载荷和通知投递台账。
- 六个数据库分别使用独立的最小权限账号；初始化任务使用 root，备份执行器使用独立的 `backup`/`restore` 账号。
- Core / Exam 与网关通过容器内回环 HTTP 交互，其他服务通过 Docker 内网 HTTP API 交互；不经过公网域名，也不跨模块直接读取对方数据库。

## Feature ownership

| Capability | Canonical owner | Compatibility rule |
| --- | --- | --- |
| Unified operations, release, backup and CT8 automation UI | `admin-console` | Core `/ct8-monitor` redirects to `/console?view=automation` |
| CT8 API | `core-api` `/api/ct8/*` | `/api/github/*` is deprecated and remains only as a transition alias |
| Generic MQTT devices, relays, history and live monitoring | `iot-service` | Core `/iot-monitor` redirects to `/apps/iot/`; Core may call the IoT API but must not add another MQTT UI |
| Tuya-backed air-energy workflows | `core-api` | Remains a Core provider until an explicit data migration moves models, jobs and audit history together |
| Platform and demo exam libraries | Exam `manage` identity | The `manage` and `console` routes share domain helpers but never share account or authorization policy |
| Personal exam libraries and shared-paper copies | Exam `console` identity | Read-only share restrictions stay in the console adapter |
| Business events and domain announcements | Owning business service | Source records such as exams, tasks, incidents and published announcements remain with their domain owner |
| Cross-channel notifications and recipient inbox state | `notification-service` | New user-directed notifications use the canonical API; the service owns App inbox/read/archive state, channel delivery, preferences and audit |
| Video share-link parsing and watermark-free direct links | `platform-api` `/api/download/parse` | The gateway only resolves metadata and direct media URLs; the Android client downloads from the platform CDN itself, and the server must not relay media bytes |

New features must extend the canonical owner or call its internal API. A compatibility route may redirect or proxy temporarily, but it must not contain a second implementation of the feature.

## Media download

`GET /api/download/parse?url=` requires a platform session and is rate limited per account. It resolves the share link into per-quality direct URLs plus the request headers the CDN requires, and the Android client hands those to `DownloadManager` so the transfer never consumes platform bandwidth. Results are cached for five minutes and dropped once the underlying CDN link is about to expire.

Each quality and image also carries its real container extension and MIME type, taken from yt-dlp's `ext` or from the image URL suffix, so the saved file name and the MIME handed to `DownloadManager` cannot disagree with the actual bytes.

Besides video qualities, a Douyin result exposes the cover image and the original soundtrack as single optional assets (`coverAsset`, `music`) with their own extension, MIME type and headers. The soundtrack URL has no suffix and its bytes are an `ftypM4A` container, so it falls back to `m4a` instead of `mp3`. The Android screen can queue the cover or the soundtrack on its own, copy any direct link to the clipboard, keeps the last 12 parsed links per account, and offers to paste a share link detected on the clipboard when that setting is enabled.

Douyin is resolved by calling the public `aweme/detail` web API with a registered `ttwid` credential, because yt-dlp cannot pass Douyin signature checks. Every other platform is resolved by running the pinned `yt-dlp -J` and keeping only progressive HTTP formats; DASH/HLS-only sources are rejected instead of being merged. The optional `PLATFORM_YTDLP_PATH` and `PLATFORM_DOWNLOAD_TIMEOUT_MS` variables tune that path.
