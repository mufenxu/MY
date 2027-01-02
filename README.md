# MY Unified Platform

Unified workspace for the WeChat miniapps, admin consoles, Android app, backend services, deployment config, and operations scripts.

New to the repository, or about to change code? Read [AGENTS.md](./AGENTS.md) for the repository map and red lines, and [docs/engineering-standards.md](./docs/engineering-standards.md) for the authoritative engineering conventions.

## Project layout

```text
MY/
|-- apps/
|   |-- admin-console/          # unified operations, security, release and disaster-recovery portal
|   |-- core-admin/             # core business admin console
|   |-- exam-admin/             # exam admin console
|   |-- official-website/       # public marketing site
|   |-- android-app/            # Android client (Kotlin + Compose)
|   |-- smart-campus-miniapp/   # smart campus WeChat miniapp
|   `-- exam-miniapp/           # exam learning WeChat miniapp
|-- services/
|   |-- platform-api/           # unified gateway and module router
|   |-- core-api/               # core business API
|   |-- exam-api/               # exam business API
|   |-- notification-service/   # WeCom notification module
|   |-- campus-service/         # campus connector service
|   `-- iot-service/            # MQTT and device service
|-- packages/
|   |-- platform-auth/          # shared platform SSO and signed service-request helpers
|   |-- platform-browser-runtime/ # shared browser runtime: SSO, timeout fetch, telemetry
|   |-- api-contract/           # API contract config: error-code registry
|   |-- notification-email/     # shared MY notification email template and brand assets
|   `-- pearl-tokens/           # pearl-glass design tokens: CSS variables, component styles, JS palette
|-- automation/ct8-automation/  # deployment templates for external automation
|-- config/                     # service registry, canonical topology, and env-variable contract (no secrets)
|-- docs/                       # architecture and operations docs
|-- examples/                   # external integration examples (not packaged into containers)
|-- infra/                      # Docker and reverse proxy config
`-- scripts/                    # workspace commands grouped by responsibility
```

Installable projects are registered once in `config/workspace-projects.json`. Install, audit and convention checks use that registry; each project keeps its own lockfile. Root npm command names remain the entry points for grouped scripts.

## Local admin console

```powershell
npm run install:console
npm run dev:console
```

Default URL: `http://127.0.0.1:5180`.

## Integrated productivity features

- Exam miniapp: a server-backed daily review queue with adaptive intervals, mastery tracking, and per-question recall feedback.
- Campus workspace: private ICS calendar subscriptions, library seat and room booking, campus card and utility bills, and configurable WeCom course reminders.
- Notification service: reusable templates, scheduled jobs, quiet-hour preferences, retry policy, and delivery audit history.
- IoT console: persisted automation rules and scenes with cooldowns, edge-trigger evaluation, and truthful command audit states.
- Management console: a cross-service task center, request-chain diagnostics, public status page, and versioned configuration approval/rollback.
- Android client: agenda and study tooling (timetable, todos, study timer, grade tracking), plus video share-link parsing. The gateway resolves metadata and direct media URLs only; the device downloads from the platform CDN, so media bytes never traverse the platform. See [docs/architecture.md](./docs/architecture.md#media-download).
- Official website: a framework-free public site whose status panel reads `/api/public/status`.

All management state remains in the owning service database. The browser only presents these server-side sources of truth.

## Quality checks

```powershell
npm run check
```

The root `check` script chains every per-project gate (consoles, website, workspace scripts, packages, release, backup, MongoDB, supply chain, topology, gateway, all services, both miniapps) with `&&`, so the first failure stops the run. CI runs the same command on Node 24. See [docs/engineering-standards.md](./docs/engineering-standards.md) for what each gate must contain.

## Housekeeping

```powershell
npm run clean               # 临时目录：.tmp-*、debug 产物、services/core-api/logs
npm run clean:all           # 再清构建产物：Android build/.gradle、前端 dist
npm run clean -- --dry-run  # 只打印会删什么
```

Only gitignored, regenerable paths are touched. `node_modules`, `.env`, `.workbuddy/memory`, `.workbuddy/artifacts` and every tracked source file are never removed. Android artifacts are rebuilt by CI, so clearing them locally costs nothing but a local `./gradlew` rebuild.

## Containers

Production keeps the public gateway separate from every business runtime and from the privileged backup runner:

| Service | Host port | Container port |
| --- | ---: | ---: |
| `platform-api` | `22100` | `22100` |
| `core-api` | internal only | `3045` |
| `exam-api` | internal only | `3110` |
| `notification-service` | internal only | `3000` |
| `backup-runner` | internal only | `22103` |
| `campus-service` | internal only | `22101` |
| `iot-service` | internal only | `22102` |
| `mongodb` | `127.0.0.1:27017` | `27017` |

```powershell
npm run compose:pull
npm run compose:up
```

Campus and IoT loopback ports are available only when `infra/docker/compose.debug.yml` is explicitly layered for local diagnostics. Independent public domains remain supported as gateway aliases and never proxy these container ports directly.

Alibaba Cloud Container Registry is the primary deployment registry:

- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:platform-api-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:core-api-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:exam-api-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:notification-service-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:backup-runner-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:campus-service-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:iot-service-latest`
- `crpi-ijf5w3rczq2vwnig.cn-beijing.personal.cr.aliyuncs.com/mufenxu/my:mongodb-7.0`

ACR registry and image release instructions are documented in [docs/aliyun-acr.md](./docs/aliyun-acr.md). Architecture boundaries are in [docs/architecture.md](./docs/architecture.md), and single-domain deployment steps are in [docs/single-domain-deployment.md](./docs/single-domain-deployment.md).

Pushes to `main` rebuild affected ACR images automatically through the GitHub Actions workflow named `Build and push Aliyun ACR images`. Run that workflow manually only for retries, full releases, or explicit target selection such as `platform,backup`.

The workflow waits for the exact commit's CI result, smoke-tests immutable SHA candidates, and only then promotes deployment tags. The admin release center can trigger builds and persists verified build artifacts; production hosts continue to update images explicitly with Compose. See [`docs/release-center.md`](docs/release-center.md).
