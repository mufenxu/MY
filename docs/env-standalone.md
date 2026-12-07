# 本地单服务运行：环境变量怎么给

**部署（Docker / 服务器）只认一个文件：仓库根目录的 `.env`，模板是根 `.env.example`。**
本文件只解决一件事：不启动整套栈、只想在本机跑某一个服务时，需要给它哪些变量。

## 为什么不再有 `services/*/.env.example`

2026-11-26 之前，每个服务目录各有一份 `.env.example`。它们用的是**容器内变量名**，而部署模板用的是**宿主机变量名**，两者并不相同（历史原因见 §11.4 的 `renames`）。结果是从服务目录的模板里抄一个变量到根 `.env`，**设了也不生效**：`campus-service` 有 15 个、`exam-api` 有 24 个这样的变量。

现在这些文件已删除。规则变成：

1. 变量名以根 `.env.example` 为准，不在根模板里的就是**代码内部变量**（有默认值、不进部署契约）。
2. 在本地跑单个服务时，直接让它读根 `.env`，不要再抄一份。

## 推荐做法：直接用根 `.env`

多数服务都支持 `node --env-file`，不需要复制文件：

```bash
# 在仓库根执行
node --env-file=.env services/exam-api/src/server.js
```

`campus-service` 与 `notification-service` 自带 dotenv，会读**当前工作目录**的 `.env`。从仓库根启动时，用 `ENV_FILE` 指过去：

```bash
ENV_FILE=../../.env npm --prefix services/notification-service run dev
```

`admin-console`（门户）自带 `.env.example`，那是**独立开发用**的另一套变量（`PLATFORM_PORT` 等只作用于单个进程），与本文件无关；要它读根配置，直接在 `apps/admin-console` 下 `cp ../../.env .env` 即可。

## 各服务的最小可用变量

下面只列「服务能启动并完成一次请求」的最小集。完整含义见根 `.env.example` 的同名注释。

| 服务 | 启动入口 | 最小变量 |
| --- | --- | --- |
| `core-api` | `server.js` / `npm start` | `CORE_JWT_SECRET`、`CORE_ENCRYPTION_KEY`、`MONGO_URI`（单机可指向 `mongodb://127.0.0.1:27017/core_app`）、`CORE_PORT`（默认 3045） |
| `exam-api` | `src/server.js` / `npm start` | `EXAM_JWT_SECRET`、`MONGODB_URI`、`EXAM_CORS_ORIGINS`、`PORT`（默认 3110）；生产环境另需 `EXAM_WECHAT_APP_ID` / `EXAM_WECHAT_APP_SECRET` |
| `campus-service` | `server.js` | `HGU_ADMIN_PASSWORD`、`HGU_APP_SESSION_SECRET`、`HGU_DATA_ENCRYPTION_KEY`、`CAMPUS_MONGODB_URI`、`PORT`（默认 22101） |
| `iot-service` | `src/index.js` | `MQTT_URL`、`IOT_ADMIN_PASSWORD`、`IOT_SESSION_SECRET`、`IOT_PORT`（默认 22102）；不启用登录时设 `IOT_AUTH_ENABLED=false` |
| `notification-service` | `src/server.js` | `WECOM_CORP_ID`、`WECOM_AGENT_ID`、`WECOM_SECRET`、`NOTIFY_API_KEY`、`NOTIFY_HISTORY_ENCRYPTION_KEY`、`NOTIFICATION_MONGODB_URI` |
| `platform-api` | `src/server.mjs` | 见根 `.env.example` 的 `PLATFORM_*` 段；`PLATFORM_EXTERNAL_SERVICES=false` 时会把 core / exam 一并加载 |

## 本地调试时的例外

- **`MONGODB_URI` / `MONGO_URI` 会回退到 `MONGODB_URI`**：`campus-service`、`iot-service` 在缺自己的库地址时会读通用的 `MONGODB_URI`。同时在本地跑多个服务时，务必显式给每个服务设置自己的库地址，否则会连到同一个库。
- **`AUTH_*`、`WX_APP_ID`、`ENCRYPTION_KEY`、`CORS_ORIGINS`** 这些旧名仍被代码接受（作为 `新名 || 旧名` 的回退），但**只在本地有意义**，不要写进部署 `.env`。新增名字一律按 §11 的规则加服务前缀。
- **本地联调网关 SSO 需额外提供 `PLATFORM_INTERNAL_AUTH_PUBLIC_KEY`**：`core-api`、`exam-api`、`campus-service`、`iot-service`、`notification-service` 单跑时若未配置该公钥，`verifyPlatformSsoRequest` 会直接返回 `null` 并回退到业务本地鉴权。
- 需要验证部署变量是否完整，用 `npm run env:check`（校验强度、占位值、跨键重复），或 `npm run compose:config`（含 compose 解析）。
