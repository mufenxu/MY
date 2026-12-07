# Engineering Standards

工程规范总纲。本文件是**唯一权威事实来源**：当其它文档（README、AGENTS.md、注释）与本文件冲突时，以本文件为准；当本文件与代码冲突时，**以代码为准并修正本文件**。

规范的目标不是"统一风格"本身，而是：让改动可预测、让门禁可复现、让新人（含 AI 助手）不需要靠猜。

---

## 1. 仓库边界

| 目录 | 职责 | 不做什么 |
| --- | --- | --- |
| `apps/` | 用户直接使用的前端：3 个管理台、官网、2 个微信小程序、Android 应用 | 不放可复用的后端逻辑 |
| `services/` | 可独立测试的后端模块与容器入口 | 不直接读写其它服务的数据库 |
| `packages/` | 跨服务共享的轻量基础能力（平台身份签发、浏览器运行时） | 不依赖任何 `services/` 或 `apps/` 代码 |
| `automation/` | 不常驻服务器的任务（CT8 自动化） | 不进入生产容器 |
| `config/` | 不含密钥的服务注册表与拓扑契约 | **严禁**写入任何密钥或账号 |
| `docs/` | 架构、运维、发布与工程规范 | — |
| `infra/` | Docker、反向代理、部署配置 | — |
| `scripts/` | 工作区维护与 CI 辅助脚本 | 不放业务逻辑 |

架构与服务所有权的细节见 [architecture.md](architecture.md)；部署与故障处置见 [operations.md](operations.md)。

**功能归属规则**：新功能必须扩展规范所有者或调用其内部 API。兼容路由可以临时重定向或代理，但**不得包含该功能的第二份实现**。所有者清单见 [architecture.md](architecture.md) 的 *Feature ownership*。

---

## 2. Node 与包管理

- 运行时基线 **Node.js ≥ 20.11**（根 `package.json` 的 `engines`）。这个下限不是随手写的：`scripts/` 中有多个脚本使用 `import.meta.dirname`（需 ≥ 20.11），`check-official-website-build.mjs` 使用 `fs.readdirSync(dir, { recursive: true })`（需 ≥ 20.1）。CI 实际只测 **Node 24**，且**没有** Node 版本矩阵，所以低于 20.11 的组合从未被验证。`services/*` 与 `apps/*` 中另有若干子项目声明了 `>=20.0.0`，尚未与根下限对齐。三个管理台实际还受构建工具约束：Vite 7/8 自身要求 `^20.19.0 || >=22.12.0`，所以它们的真实下限是 20.19，高于根 `engines`。
- 每个子项目**独立** `package.json` + `package-lock.json`，不使用 npm workspaces。安装入口是 `npm run install:ci`（即 `scripts/workspace/install-workspace.mjs`），它按固定顺序对每个子项目执行 `npm ci`。
- 新增可安装子项目只登记到 `config/workspace-projects.json`；安装脚本、审计脚本和结构检查共同读取该清单。根 `package.json` 保留各项目的 `check:*` 编排，结构检查保证所有项目的检查可达。
- 依赖**只提交 `package-lock.json`，不提交 `node_modules`**（已由 `.gitignore` 覆盖）。

---

## 3. 包命名与元数据

- 包名统一为 **`@my-platform/<目录名>`**，全部 `private`。例外仅有 `examples/` 下的示例工程。
- 每个子项目 `package.json` 必须满足：
  - `name` 符合上述约定；
  - `private: true`（除示例外）；
  - `description` 非空（中文即可，说明用途）；
  - 若存在入口文件，`main`/`exports` **必须指向真实存在的文件**；
  - 若目录内有自动化检查，必须提供 `check` 脚本（见 §5）。
- `package.json` 使用 **2 空格缩进**，与其它 JSON 一致。

---

## 4. 缩进与格式化（重要例外）

根 [.editorconfig](../.editorconfig) 是格式化约定的权威来源：

- 默认 **2 空格**缩进，LF 换行，UTF-8，文件末尾留空行，去行尾空格（Markdown 例外）。
- **已声明例外**：`services/core-api/**.js` 与 `services/exam-api/**.js` 使用 **4 空格**。这两个目录是真正意义上的单一风格（core-api 约 4385 行 4 空格 vs 12 行 2 空格；exam-api 约 4884 行 4 空格 vs 0 行），且 `services/exam-api/.eslintrc.json` 用 `"indent": ["error", 4]` 强制执行。

**未被声明为例外的混排区域**（如实登记，不是许可）：`apps/core-admin`、`apps/exam-admin`、`apps/admin-console`、`apps/official-website` 以及两个小程序都存在同一目录内 2 空格与 4 空格文件并存的情况（例如 `exam-admin` 约 20 个文件 4 空格、4 个文件 2 空格；`admin-console` 两者接近各半）。

规则：

- **不要把既有代码整体重排缩进**，无论哪个目录。缩进改动会淹没真正的逻辑改动，使 review 与 `git blame` 失效。
- 新增文件**一律 2 空格**。若在既有 4 空格文件内改动，**跟随该文件**已有缩进，不要顺手重排整文件。
- 若某个目录确实要长期采用 4 空格，必须在根 `.editorconfig` 中显式声明、在本文件登记，并且**该目录已是单一风格**。当前不存在这样的前端目录，因此不要为上面这些混排目录添加豁免——那会把混乱固化成标准。

**关于格式化器**：仓库**没有** Prettier 或任何格式化器，根 `package.json` 也没有 `devDependencies`。因此不存在"自动格式化"这一步；缩进只能靠 `.editorconfig`（编辑器支持）与 review。不要声称格式化已被自动校验。


---

## 5. 质量门禁

唯一入口：

```powershell
npm run check
```

它由根 `package.json` 以 `&&` 串联 18 个子检查组成，**第一步是 `check:conventions`**——一个只读的仓库约定校验器（`scripts/checks/check-workspace-conventions.mjs` + `scripts/lib/workspace-conventions.mjs`）。它把本文件的以下规则变成可执行的断言，因此规范不会悄悄漂移：

- 每个自带 `package-lock.json` 的项目都登记在 `config/workspace-projects.json`，安装、审计和结构检查读取同一清单；
- 每个这样的项目都有 `check` 脚本，且根 `check:*` 链能到达它；
- 包名符合 `@my-platform/<项目目录名>`（嵌套项目按**所属项目**目录命名，如 `apps/smart-campus-miniapp/miniprogram` → `@my-platform/smart-campus-miniapp`）；
- `private: true` 与 `description` 非空；
- `main`/`module`/`types` 若为相对路径则必须真实存在；
- `package.json` 为 2 空格缩进（除非该路径在 `.editorconfig` 中声明了 4 空格例外）；
- `config/service-topology.json` 的每个 `registryId` 都存在于两个 `config/platform.services.*.json` 中。

新增规则时改 `scripts/lib/workspace-conventions.mjs`、在 `scripts/checks/workspace-conventions.test.mjs` 补一条单测、并在本节登记，**三处同一次提交完成**。

**新增或修改任何子项目时，必须让该子项目的 `check` 保持可通过，并在根 `check` 中可达。**

子项目 `check` 的既有范式：

- **服务**：`npm run lint && node --check <入口> && npm test`（如 `notification-service`、`exam-api`）。
- **前端应用**：`npm run lint && npm test && npm run build`（如 `admin-console`）。
- **小程序**：类型检查 + 结构检查脚本 + `node --test`（如 `apps/exam-miniapp`、`apps/smart-campus-miniapp/miniprogram`）。

其它必须知道的约定：

- 测试一律使用 Node 内置测试运行器 `node --test`，断言使用 `node:assert/strict`。**不要引入 jest / mocha / vitest。**
- 服务测试文件放在 `test/`，命名 `*.test.js`；包测试为 `*.test.cjs` 或 `*.test.mjs`，与模块系统一致。
- 测试**不连接真实数据库**：使用内存替身（`MemoryDatabase`、`createMemoryNotificationStore`、`MemoryCampusRepository`、`Fake*Model`）。需要真实进程时用 `spawnSync(process.execPath, ...)` 起子进程。
- Lint 配置有两代并存：**flat config（eslint 9）是新代码的标准**（`eslint.config.js` / `eslint.config.mjs`）。`services/exam-api` 仍在用旧式 `.eslintrc.json`（eslint 8），迁移它属于待办而非当前要求。
- `services/core-api` 目前**没有** eslint 配置、依赖或 lint 脚本，因此它没有 lint 覆盖。补齐它是已知待办；在此之前不要把"lint 通过"当作 core-api 的质量证据。

CI（[ci.yml](../.github/workflows/ci.yml)）在 `main` 推送与 PR 上运行，共 6 个 job：

| job | 作用 | 触发范围 |
| --- | --- | --- |
| `quality` | `install:ci` → `check` → `audit:prod` | push 与 PR |
| `repository-security` | Trivy 扫描依赖/密钥/配置，HIGH/CRITICAL，`exit-code: 1` | push 与 PR |
| `codeql` | javascript-typescript 分析 | push 与 PR |
| `image-targets` | 按改动文件解析需要重建的镜像目标 | push 与 PR |
| `container-images` | 构建并推送 GHCR 镜像 | push 与 PR（PR 不推送） |
| `docker-smoke` | 起完整 compose 栈做冒烟（readiness、官网、IoT、会话与指标、Mongo 隔离） | **仅 PR 与手动触发** |

**关键事实**：`docker-smoke` 的条件包含 `github.event_name != 'push'`，因此 **`main` 推送时不跑完整栈冒烟**；`container-images` 的 `needs` 只含 `quality`/`repository-security`/`codeql`/`image-targets`，**不含** `docker-smoke`。也就是说 main 推送会发布 GHCR 镜像，而完整栈冒烟被跳过。真正在发布前做"精确候选镜像"冒烟的是 ACR 流水线（[aliyun-acr.yml](../.github/workflows/aliyun-acr.yml)），它先等待该 commit 的 CI 成功，再冒烟，最后才把可移动的 `*-latest` 部署标签指向已验证的候选 digest。

`.github/workflows/` 只保存本仓可执行工作流。CT8 在 `GH_OWNER/GH_REPO` 指定的独立仓库运行，本仓的 `automation/ct8-automation/templates/ssh-login.yml` 是部署模板；运行与 Secrets 配置均由目标仓库负责。

---

## 6. 模块系统与入口

三种形态在仓内并存，**新增代码按目录既有形态书写，不要跨服务统一**：

| 形态 | 子项目 |
| --- | --- |
| `"type": "module"` + ESM | `platform-api`、`campus-service`、`platform-browser-runtime`、三个管理台、官网、`ct8-automation` |
| 显式 `"type": "commonjs"` | `notification-service` |
| 无 `type` 字段（隐式 CJS） | `core-api`、`exam-api`、`iot-service`、`platform-auth` |

入口文件命名**不统一**（`server.mjs`、`server.js`、`src/server.js`、`src/index.js`），这是既成事实。因此：

- 新增服务时，`main`/`start`/`check` 三者必须指向**同一个真实存在的入口**。
- 修改入口位置时，必须同步 `package.json` 的 `main`、`start`、`check` 与 Dockerfile。

---

## 7. 后端服务约定

- **配置**：早期服务用 `require('dotenv').config()`；`exam-api`、`notification-service` 有集中配置模块；`campus-service` 自实现 `loadDotEnv`；`iot-service` 无 dotenv，另有持久化配置存储。新增服务优先采用集中配置模块，并在缺失关键环境变量时**快速失败**。
- **日志**：winston（core-api）、pino + pino-pretty（exam-api）、morgan（notification-service）、自实现 JSON logger（campus-service）、`console.*`（iot-service、platform-api）。**不要为了统一而替换既有日志库**——日志格式与现有运维检索、审计链路绑定。
- **校验**：`joi`（core-api 用 `schemas/`，exam-api 用 `src/validators/`，后者还校验 query/params 并 `stripUnknown`）、`zod`（notification-service）、其余为手写规范化。新增或改动接口时沿用所属服务的既有校验库。
- **数据层**：`core-api`、`exam-api` 用 mongoose，模型在 `models/` 或 `src/models/`；`notification-service`、`campus-service`、`iot-service` 用原生 `mongodb` 驱动 + 单一仓储模块。
- **数据库命名**：一个服务一个库，**禁止跨服务直接读对方数据库**。库名：`platform_app`、`core_app`、`exam_app`、`campus_app`、`iot_app`、`notification_app`。env 变量名仍有三类历史形态（`MONGO_URI`、`MONGODB_URI`、`CORE_MONGODB_URI`），**一律以仓库根 `.env.example` 为准**，新增变量按 §11 的前缀规则命名；各服务目录不再提供独立的 `.env.example`。
- **响应形态**：存量端点仍是五种并存（`{success}`、`{code,data,message}`、`{errcode,errmsg}`、`{ok,data}`、裸 JSON + `{error,code}`）。**失败响应（4xx/5xx）已统一**为 `{ ok:false, success:false, code, error, message, details?, requestId }`，由各服务的 `utils/respond.js` 输出；成功体保持原样，不要顺手改。新增端点与"下一次改动该端点"时按 [docs/api-specification.md](api-specification.md) 执行。

### 服务间通信（安全关键）

- 浏览器 → 网关 → 业务服务的用户身份走 **`x-my-platform-sso`**：Ed25519 签名票据、绑定目标服务/方法/路径/查询参数、默认 15 秒有效。各服务有一个 7 行的验签包装器，只有 `audience` 不同（`core`/`exam`/`campus`/`iot`/`notify`）。接入规范见 [docs/internal-auth-integration.md](internal-auth-integration.md)。
- 服务 → 服务走 **HMAC-SHA256 服务请求签名**：`x-my-service-caller`/`-nonce`/`-signature`/`-timestamp`，有效期 30 秒并校验 nonce 防重放。包括：
  - `core-api`、`campus-service` → `notification-service` 发送接口（使用 `NOTIFY_API_KEY`）；
  - `admin-console` → `notification-service` 管理接口 `/management/*`（使用 `NOTIFY_MANAGEMENT_API_KEY`，未单配时回退 `NOTIFY_API_KEY`）。
- 平台私钥只在主容器；独立容器（campus/iot/notification）**只持有公钥**。密钥轮换步骤见 [docs/auth-key-rotation.md](auth-key-rotation.md)。
- **严禁**绕过网关让公网请求直连业务容器；**严禁**在新增代码里自造第二套内部认证头。

---

## 8. 前端应用约定

控制台服务端的认证、扫码和 WebView 登录路由集中在 `apps/admin-console/src/routes/`；公共路由和受保护路由仍在原位置分别注册。客户端 `styles.css` 只声明模块导入顺序，具体样式位于 `styles/`（`base.css`、`features/auth.css`、`pearl/{layout,views,ops,responsive}.css`），其中终端适配层 `pearl/responsive.css` 必须最后导入；拆分样式时不得改变级联顺序。控制台 CSP 为 `style-src 'self'`：`index.html` 里的内联 `<style>` 与 `style` 属性不会生效（React 的 `style={{}}` 经 CSSOM 写入，不受此限）。

四个 Web 应用，**四个不同的技术栈**，且都通过 Vite 构建、都是 ESM（`"type": "module"`）：

| 应用 | 形态 | 技术栈 | Vite | 开发端口 |
| --- | --- | --- | --- | --- |
| `admin-console` | 单包内含 Express 服务端 + React 客户端 | React 19 + `lucide-react`，服务端 Express 5 + `mongodb` | 7 | 5180（API 8788） |
| `core-admin` | 纯前端 SPA | React 19 + `react-router` + Ant Design | 7 | 5174 |
| `exam-admin` | 纯前端 SPA | Vue 3 + `vue-router` + Element Plus | 8 | 5173 |
| `official-website` | 单页官网 | 无框架，手写 HTML + `main.js` | 5 | 5188 |

**保持技术栈多样是有意的现状，不要试图统一框架。** 但以下几点是强制约定：

- **无 TypeScript**：四个应用都没有 `tsconfig.json`。不要未经决策就引入 TS。
- **共享能力必须来自 `packages/`**：`core-admin`、`exam-admin` 通过 `@my-platform/platform-browser-runtime` 获取 SSO、`fetchWithTimeout`、体验上报等；`admin-console` 的服务端通过 `@my-platform/platform-auth` 的 `issueServiceRequest` 签名。**不要在应用内复制这些实现。**
- **`check` 三件套**：前端应用的 `check` 必须是 `npm run lint && npm test && npm run build`。
- **测试**放在 `test/*.test.js`，用 `node --test`。`admin-console` 提供共享测试夹具 `test-support/fetch-server.js`，新测试优先复用它。

### 已知的实质性问题（改前端前必读）

- **`exam-admin` 的 lint 只覆盖正确性，不含格式**：`eslint.config.js` 使用 `@eslint/js` 的 recommended 加 `eslint-plugin-vue` 的 `flat/essential`，并显式声明浏览器与 Node globals（`vite.config.js` 单独补 `__dirname`/`process`）。**格式类规则有意不启用**——`flat/recommended` 会带出约 5300 条 `vue/html-indent`、`vue/max-attributes-per-line` 类告警，其中 4952 条可自动修复，一旦跑 `--fix` 会重排整个代码库，与 §4 的"禁止批量重排缩进"红线冲突。`no-useless-escape` 已降级为 warning；截至 2026-11-17 lint 为 0 error、0 warning。
- **`DashboardView.vue` 是单文件巨石，拆分仍在进行**：截至 2026-11-17 为 1882 行模板 + 1828 行 script，样式已全部迁到 `src/assets/css/pearl-*.css`，文件内只剩 5 行 `@import`（拆分起点 8072 行，现 3719 行）。script 现有 18 个 `// --- xxx ---` 段标记，其中八块已抽到 `src/features/`：「Change Password」→ `account/usePasswordDialog.js`、「Exam Results」→ `exam-results/useExamResults.js`、「Feedback」→ `feedback/useFeedback.js`、「Personal Category Supervision」→ `personal-categories/usePersonalCategories.js`、「Paper Share」→ `paper-share/usePaperShares.js`、「Learning Operations」→ `learning-operations/useLearningOperations.js`、「User Assignment」→ `user-assignments/useUserAssignments.js`、「Wechat Binding」→ `wechat-binding/useWechatBinding.js`。**段名与内容仍不完全对应**：「Methods: Category Logic」（现约 106 行）与「User Management Logic」（现约 111 行）在抽取后只剩分类 CRUD 与用户 CRUD 的残余；原「Methods: Bind Logic」段名已不存在。新抽 composable 必须沿用 `src/features/exam-editor/useXxx.js` 的既有写法（参数注入依赖、返回 state/methods），不要另立目录约定。**四条约束**：① `test/frontendInvariants.test.js` 的源码正则断言会因抽取而失效——`@close="stopBindRequests"` 属模板可留在 `DashboardView`，但 `stopBindCreation[\s\S]*?bindCreateController?\.abort\(\)` 已随逻辑迁到 `useWechatBinding.js` 并在测试中改为读该文件，后续再抽同理；② 该项目**没有组件渲染测试**，拆分只能靠 `lint + test + build` 加手工冒烟，禁止一次性大改；③ 每刀先确认被抽函数在 setup 期间未被提前调用（否则 `const` 解构触发 TDZ），且被注入的依赖在**调用点之前**已声明——`renderQrcodeToElement` 就因此保留在组件内并排在调用点之前；④ 模板引用不存在的绑定**不会**在编译期报错，`build` 通过不代表拆分没漏，必须逐个核对被移动标识符的模板引用是否仍有声明；只解构模板与剩余代码真正用到的名字，其余留在 composable 内部，否则 `no-unused-vars` 判 error。**剩余三块未抽的原因**：用户 CRUD（238 行）需注入 7 个 state，且 `userSearchTimer` 由 `onBeforeUnmount` 清理（生命周期外泄，需额外暴露终止函数）、`users` 被块外 computed 读取；分类 CRUD（106 行）需注入 10 项；接收分享（62 行）会直接改写 `activeMenu`/`selectedMajorCategory`/`isExamView` 三个导航状态。这三处的注入成本已超过收益，若继续应先做依赖图再评估。
- **`src/features/` 下的 composable 已可脱离组件单测**：12 个 composable（含 `exam-editor/` 下的 `useAiAnalysis`、`useBatchImport`、`useExamDetailData`、`useQuestionEditor`）把 `message`（默认 `ElMessage`）与 `messageBox`（默认 `ElMessageBox`）作为可覆盖依赖注入，默认值即原导入，应用行为不变；`useWechatBinding` 另外把 `fetchWithTimeout` 与 `createSequentialPoller` 也改为可覆盖参数，默认取平台实现，因此该域也已纳入测试。`test/composable*.test.js` 用内存替身断言校验分支、请求参数、abort 竞态与状态回填，共 106 条用例（`npm test` 现有 146 条，截至 2026-11-17）。**三条约束**：① `ElMessage` 在 Node 里一调用就抛 `document is not defined`，所以新增 composable **不要**直接 `import { ElMessage }` 就用，一律按上述方式注入，否则该模块无法单测；② `@` 别名由 `test-support/register-alias.mjs`（经 `test` 脚本的 `--import` 加载）与 `test-support/alias-hook.mjs` 在测试运行时解析，等价于 `vite.config.js` 的 `@ → src`，候选扩展名为 `.js`/`.mjs`/`index.js`——这两个文件**必须放在 `test/` 之外**，因为 `node --test` 会把 `test/` 下任何 `.js`/`.mjs` 文件当成测试执行；③ 测试辅助里不要用 `setImmediate`（Node 专有且未登记到 `eslint.config.js` 的 globals，会触发 `no-undef`），需要冲刷微任务时用 `setTimeout(resolve, 0)`。另有一处**已按现状断言的真实缺口**：`unbindWechat` 在 HTTP 200 且 `code !== 0` 时既不提示也不刷新用户信息（全局拦截器只处理 HTTP 错误码），`composableWechatBinding.test.js` 已注明该行为，若要修复请同步更新该用例。
- **反馈流程会重复刷新未读汇总**：`loadFeedbacks` 成功后已 `await loadFeedbackSummary()`，而 `submitFeedback`/`replyFeedback`/`closeFeedback` 在调用 `loadFeedbacks` 之后又各自调一次，同一次操作会请求两次汇总接口。属既有冗余，未改动（会改变接口调用次数）；测试断言的是"至少刷新一次"，若后续去重不会误报。
- **官网采用轻量检查**：`apps/official-website/package.json` 已提供 `check`（`node --check main.js && npm run build`），根 `check:website` 再调用 `scripts/checks/check-official-website-build.mjs` 验证产物；官网当前没有独立 lint 或 test 脚本。
- **`admin-console` 的 lint 会报 29 条 react-hooks 警告**（截至 2026-11-17）（`set-state-in-effect`、`exhaustive-deps`），ESLint 对 warning 返回 0，所以门禁仍通过。这些是真实的技术债，不是误报。
- **共享视觉与主题已接入四个网页**：`packages/pearl-tokens/tokens.css` 是颜色、字体、圆角、控件尺寸及间距的唯一数据来源，`npm run generate` 自动生成 `index.js` 和四个网页的首屏主题引导脚本；包的 `check` 会先检查生成产物是否同步，再运行一致性测试。三个后台共用组件样式，Ant Design 与 Element Plus 通过各自桥接层消费共享标尺；官网沿用宣传页布局，共享品牌色、字体及 `theme.css`。**深浅主题统一走 `<html data-theme="light|dark">`**，偏好统一保存到 `my-platform-theme`，支持浅色、深色、跟随系统与跨标签页同步，首次接入迁移各应用的旧主题选择，无已有选择时默认浅色。`theme.js` 提供共享运行时，首屏引导文件由它生成，避免维护多份主题逻辑。
- **`exam-admin` 的旧样式已全部删除**：`admin*.css`、`exam-detail*.css` 四代叠加样式在珍珠化迁移后移除，编辑页与后台共用 `pearl-admin.css` + 页面专属 `pearl-exam.css`。登录页保留 `<html class="auth-standalone">` 开关（`LoginView.vue` 加/移除），用于豁免 `html/body` 固定视口等后台全局规则，不要删。
- **重复实现**：`sequentialPoller.js` 在 `core-admin` 与 `exam-admin` 各有一份且内容不同（无 SHA 相同）；`admin-console/src/client/experience.js` 把 `platform-browser-runtime` 的 `reportExperience` 与 FNV-1a 哈希整体抄了一份且已经漂移；`readCookie` 有 3 份副本；两个应用各有一套种子里生成的 SVG 头像生成器；四套 HTTP 层各自重复 `timeout = 12000`。
- **`core-admin` 与 `exam-admin` 的开发端口已分开**：`core-admin` 固定 `5174`、`exam-admin` 固定 `5173`。`core-admin` 的本地 CORS 与 refresh cookie 信任列表已包含 `5174`，新增前端端口时必须同步 `services/core-api/services/corsService.js` 与 `services/core-api/utils/refreshCookie.js`，否则本地登录会跨域失败。
- **`core-admin/README.md` 与依赖对齐**：项目名为 `core-admin`，React Router 为 8.x；依赖版本的权威来源为本项目 `package.json`。

---

## 9. 微信小程序约定

- 两个小程序：`apps/exam-miniapp`、`apps/smart-campus-miniapp`（源码根 `miniprogram/`）。**原生小程序**，不使用 Taro/uni-app。TypeScript 为主，允许按目录既有情况混用 `.js`。
- 每个小程序已有**结构不变量检查脚本**，修改时必须一并通过，它们校验的是真实约束而非风格：
  - `exam-miniapp/scripts/check-miniprogram-paths.js`：相对 import/`@import`、`usingComponents`、页面 `.json` 是否齐全，以及被禁的旧根路由。
  - `exam-miniapp/scripts/check-miniprogram-source.js`：乱码字符、**禁用 `?.` 与 `??`**、考试流程关键不变量（服务端截止时间校准、恢复策略、进度上传串行化）。
  - `exam-miniapp/scripts/check-compliance-config.js`：运营主体名称与客服邮箱不得为占位值。**发布前必须手动执行** `npm run check:compliance:trial|release`（两脚本已被文档要求，但未接入 CI）。
  - `smart-campus-miniapp/miniprogram/scripts/check-miniprogram.mjs`：非法 JSON、AST 语法、`usingComponents`、页面文件齐全、登录分包必须惰性加载、登录 logo 体积/尺寸预算、待办 outbox 与存储命名空间不变量。
- **`?.` / `??` 的差异是有意的**：exam-miniapp 全面禁用（其检查脚本会失败），smart-campus 目前在 9 个文件中有约 35 处。新增 exam-miniapp 代码时不要使用这两个语法。
- 路由必须集中在 `utils/routes.ts`（exam）或 `utils/constants.ts` 的 `ROUTES`（smart）。**新增页面必须登记并复用常量**，不要硬编码路径字符串；smart 现存 9 处硬编码属于待清理债务。
- 基础地址：exam 在 `miniprogram/config/runtime.ts`，smart 在 `miniprogram/utils/config.ts`。发布前必须替换占位运营信息。
- `project.private.config.json` 由 `.gitignore` 排除，**不得提交**。

---

## 10. Android 约定

设计规范见 [apps/android-app/AGENTS.md](../apps/android-app/AGENTS.md)（唯一的设计事实来源，含脚手架、主题表面、按钮体系、动效、无障碍红线）。

工程事实：

- 目录名 `apps/android-app`，Gradle 根项目名 `MYControl`，命名空间 `cn.pxyb.mycontrol`，模块 `:app`、`:baselineprofile`、`:core:network`、`:core:security`。
- 版本只从 `gradle/libs.versions.toml` 取。新增依赖**必须**登记到版本目录，不得在 `build.gradle.kts` 里硬编码坐标与版本。
- 单测在 `app/src/test/java/**`，命名 `*Test.kt`，JUnit 4。设备侧回归在 `app/src/androidTest/java/**`，覆盖登录、应用更新、图书馆座位预约三条主链路，`./gradlew :app:connectedDebugAndroidTest` 运行（需模拟器或真机）。
- 插桩测试**不进 CI 门禁**：CI 无设备，`connectedDebugAndroidTest` 会直接失败。新增关键交互时补 androidTest，但不要把它塞进 `npm run check`。
- 插桩测试的 `espresso-core` 必须显式锁定版本（版本目录 `testEspresso`）：Compose 测试规则传递的 3.5.0 用反射调 `InputManager.getInstance()`，该方法在 API 36 已被移除，会让所有用例报 `NoSuchMethodException`。
- CI 门禁（[android-ci.yml](../.github/workflows/android-ci.yml)）：
  先运行 `npm run check:android-design`，再运行 `./gradlew :app:testDebugUnitTest :app:compileDebugKotlin :app:lintDebug :app:assembleDebug`
- **没有** detekt / ktlint / spotless。因此 Kotlin 风格靠 review 与 `lintDebug`，不要声称"格式化已自动校验"。

---

## 11. 环境变量与密钥

环境变量分三层。**改任何一层都要按这一节的规则来**：

| 层 | 载体 | 谁读 | 是否可手改 |
| --- | --- | --- | --- |
| 运维契约层 | 根 `.env`，模板 `.env.example` | compose 与宿主机脚本 | 是，运维唯一入口 |
| 容器注入层 | `infra/docker/compose.yml` 的 `environment` | 容器内进程 | 只通过登记表声明 |
| 代码内部层 | 有默认值的 `process.env.*` 调参 | 单个服务 | 是，但不承诺向后兼容 |

`.env` 与任何 `**/.env` **绝不提交**（已在 `.gitignore`），提交的只有 `.env.example`。**严禁**把密钥、令牌、真实账号、私钥写入 `config/`、文档、注释或测试固件。各服务目录**不再**保留独立的 `.env.example`（它们用的是容器内变量名，抄进部署 `.env` 不生效）；本地单跑的最小变量集见 [env-standalone.md](env-standalone.md)。

### 11.1 命名规则（五条，新增变量必须满足）

1. **一个服务一个前缀**。前缀等于「谁读它」，不是「看起来像谁」。
2. **容器内的名字等于 `.env` 里的名字**。compose 不做改名；确需改名的必须登记在 `config/env-contract.json` 的 `renames` 并写明理由。
3. **后缀带语义与单位**，见 11.2。只写 `_TIMEOUT` 不写 `_MS` 视为不合规。
4. **禁止裸名进 `.env`**。`PORT`、`HOST`、`TRUST_PROXY`、`AUTH_*`、`CORS_ORIGINS`、`ENCRYPTION_KEY`、`DEFAULT_ADMIN_*`、`SEED_SAMPLE_DATA` 一律加前缀；容器内为兼容保留的，由 `renames` 登记。
5. **布尔只写 `true` / `false`**。禁止 `1`、`0`、`yes`、`on`；时间带 `_MS`/`_SECONDS` 等单位，容量带 `_BYTES`，比例带 `_PERCENT`。

### 11.2 在册前缀与后缀

| 前缀 | 归属 | 备注 |
| --- | --- | --- |
| `PLATFORM_` | platform-api（网关/门户/账号/备份/发布/监控/Android） | 允许带域段，如 `PLATFORM_BACKUP_*`、`PLATFORM_RELEASE_*` |
| `CORE_` | core-api | |
| `EXAM_` | exam-api | |
| `CAMPUS_` | campus-service | `HGU_` 为冻结前缀，见 11.4 |
| `IOT_` | iot-service | |
| `NOTIFY_` | notification-service | `NOTIFICATION_MONGO*` 并入本前缀 |
| `MONGO_` | MongoDB 容器 | `MONGODB_` 并入本前缀 |
| `MQTT_` | MQTT Broker | |
| `ACR_` / `GH_` / `TZ` / `BACKUP_` | 基础设施与 CI | 不加服务前缀 |

后缀白名单：`_MS` `_SECONDS` `_MINUTES` `_HOURS` `_DAYS` `_BYTES` `_PERCENT` `_ENABLED` `_URL` `_ORIGIN` `_HOSTS` `_PATH` `_SECRET` `_KEY` `_TOKEN` `_PASSWORD` `_HASH` `_THRESHOLD` `_LIMIT` `_MAX_ATTEMPTS` `_COUNT` `_SIZE`。

`_URL` 含协议；`_ORIGIN` 含协议且用于来源校验；`_HOSTS` 不含协议、用于 Host 匹配。三者不可混用。

### 11.3 模板三层与标记

`.env.example` 按「要不要动」分三层。三个标签与安卓对照表的 `EnvFill` **同名同义**，由 `check:env-contract` 双向断言，不允许各写一套：

- `[必填]` ↔ `EnvFill.Required`：部署前必须换成自己的值，保留占位值会启动失败或被 `env:check` 拒绝。
- `[按需填写]` ↔ `EnvFill.Optional`：不填能启动，但会关闭某项能力（密钥、通道、独立域名、第三方对接）。
- `[保持默认]` ↔ `EnvFill.Keep`：模板默认值即可用，属于调参与容量（超时、阈值、缓存、保留天数、资源上限）。

标记写在**变量行正上方**，两种形式都可：`# [必填] PLATFORM_PUBLIC_ORIGIN：说明` 或独占一行 `# [必填]`。**禁止写在 `KEY=` 行尾**——那会被当成变量值的一部分，也会破坏 `check:env-reference` 的正则解析。

### 11.4 契约登记表

`config/env-contract.json` 只登记**无法自动推导**的事实。改到下面任何一类，必须同步这个文件；`check:env-contract` 会断言它们与实际状态一致：

| 字段 | 用途 | 当前条数 |
| --- | --- | --- |
| `renames` | 容器名 ≠ 宿主名的例外，带 `kind`（`external` 外部镜像契约 / `legacy-host` 宿主名沿用历史 / `derived` 由别的值拼出）与 `reason` | 4 |
| `aliases` | 代码接受的第二个名字（如 `GITHUB_TOKEN` ↔ `GH_TOKEN`） | 2 |
| `templateOnly` | 模板里有、compose 不引用（如只用于 `docker login` 的 `ACR_REGISTRY`） | 1 |
| `composeDefaults` | compose 从宿主机读、但**有意不写进模板**的容量调参（拆分部署与执行器的资源上限） | 15 |
| `bareNameExceptions` | 不加前缀仍允许进 `.env` 的裸名及理由 | 2 |
| `frozenPrefixes` | 允许存在、但**新增零容忍**的存量前缀：`HGU_`、`MONGODB_`、`NOTIFICATION_MONGO`、`MX_`、`TUYA_`、`JOKER_` | 6 |

`config/env-internal-baseline.json` 是代码内部层的基线快照：191 个只由代码默认值驱动的 `process.env` 名字。它只防**增量**——新增一个未登记的名字，`check:env-contract` 立刻失败；删名字时直接删行。

### 11.5 校验矩阵（全部已接入 `npm run check`）

| 命令 | 守什么 |
| --- | --- |
| `check:env-contract` | ① 每个变量恰好一个三层标记；② 模板无重复键；③ 头部声明的层数与实际一致；④ compose 从宿主机读的每个变量都在模板或豁免表里；⑤ 模板里的每个变量都真的被 compose 引用；⑥ 容器名等于宿主名或已登记 `renames`；⑦ 代码读的每个名字都在模板/别名/基线里；⑧ 基线里没有已经没人读的死名字；⑨ 三层标记与安卓对照表一致 |
| `check:env-reference` | 模板 ↔ 安卓 `EnvReferenceCatalog.kt` 变量名一一对应 |
| `check:env-local` | 本地 `.env` 只读体检：重复键、拼写导致的独有键、密钥占位符为错误；必填缺失/为空、布尔写法、地址类型为警告；缺可选键、顺序、标记为提示。没有 `.env` 时静默跳过（CI 属正常） |
| `check:ci-env-contract` | compose 每个 `${VAR:?}` 都由 `create-ci-env.mjs` 生成 |
| `npm run env:check` | 密钥强度、占位值、跨键取值唯一性（`validate-deployment-env.mjs`） |

**新增环境变量的正确顺序**：`config/env-contract.json` 登记（若涉及改名/豁免）→ 模板加 `[标记]` 注释与 `KEY=` 行 → compose 注入 → 代码读取 → 安卓对照表 → `npm run check`。

### 11.6 改名与废弃

- 一次只改一层：先让代码同时认新旧名（`process.env.新名 || process.env.旧名`），再让 compose 直通新名，最后删旧名。
- 旧名只允许以 `新名 || 旧名` 的回退形式存在，并因此出现在 `env-internal-baseline.json` 里；回退到期删除时，同步删掉基线中的那一行（否则基线会留下一具空壳）。
- 前缀迁移（如 `HGU_` → `CAMPUS_`）会改动线上 `.env`，必须单独发版并在服务器同步，不得与功能改动混在一个提交里。

### 11.7 本地与线上 `.env`（真实值，只读约束）

`.env` 是 `.env.example` 的**实例**，不是第二份模板：键集合、顺序、段标题应与模板一致，差别只在值。它装着线上真实凭据，因此适用比模板更硬的约束。

**四条硬规矩**

- **禁止脚本改写**。仓库不提供 `env:sync` / `--fix`，任何脚本、助手、CI 都不得批量重排、批量改值或自动补键。键值等价不等于部署等价：行序与注释承载了人工判断（哪一行是有意留空、哪一行是临时覆盖），自动重写会把这个信息抹掉，而真实密钥无法从模板重建。
- **`.env` 独有键必须登记**。只在本机存在、不写进模板的键（调试开关、临时覆盖）登记到 `config/env-contract.json` 的 `localOnly`，否则 `check:env-local` 判为错误——那通常意味着拼写错误或已废弃的旧名。
- **改前备份，改后体检**。人工修改前先 `cp .env ".env.backup-$(date +%Y%m%d-%H%M%S)"`；改完跑 `npm run check:env-local`。备份文件名已被 `.gitignore` 的 `.env.*` 覆盖，不会误提交。
- **本地与线上是两份实例**，不互相同步。模板新增键后，本地和每台服务器各自按体检报告的提示人工补；报告只给键名和行号，不打印值。

**排查时的输出纪律**：贴日志、工单、截图、聊天记录一律只给变量名与行号，不给值；确需比对时看 `npm run check:env-local` 的结论，不要 `cat .env`。

**常见误判**：`*_TRUST_PROXY` 不是布尔。它是 Express 的 hop 数或代理表达式，`1` 表示信任一跳；写 `true` 会变成"信任任意代理"，属于安全降级。§11.1 的"布尔只写 true/false"只约束语义为开关的键（`*_ENABLED`、`*_LOG_HTTP_REQUESTS` 等）。

---

## 12. 脚本约定（`scripts/`）

按职责分组：`workspace/` 管理安装、审计、环境与本地清理；`checks/` 提供结构、契约、性能与冒烟检查；`release/` 管理镜像和 Android 发布；`database/` 管理备份、恢复与迁移；`security/` 管理密钥工具；`dev/` 提供本地开发入口；共享工具及规则放在 `lib/`。调用入口保留根 `package.json` 的命令名称。

- 临时文件统一由 `npm run clean`（`scripts/workspace/clean-workspace.mjs`）清理：只删 `.gitignore` 覆盖的临时目录与构建产物，`node_modules`、`.env`、`.workbuddy/memory`、`.workbuddy/artifacts` 永不删除。新增临时目录时加到该脚本的清单里，不要另写清理命令。

- Node 脚本一律 `.mjs`（根 `package.json` 无 `"type"` 字段），使用 ESM，不使用 `require(`。Android 签名保留既有 PowerShell 与 Java 工具。
- 命名 kebab-case、动词开头（`check-*`、`verify-*`、`backup-*`、`resolve-*`）。
- 失败必须产生**非零退出状态**并打印可定位的完整原因（不要只打印 `Error`）。仓内两种写法都合法且都在用：`process.exit(1)`（9 个脚本，多为校验器）与 `process.exitCode = 1`（8 个脚本，多为 async/转换脚本）。新脚本择一即可，但不要"打印了错误却返回 0"。
- 需要共享的进程级工具放在 `scripts/lib/`；已有 `scripts/lib/npm-command.mjs` 解析 npm CLI（含 Windows `npm.cmd` 回退），**不要在新脚本里再写 `process.platform === 'win32' ? 'npm.cmd' : 'npm'`**。
- 只读校验脚本**不得**修改仓库内容（`check-*` 只读，`migrate-*`/`backup-*` 才允许写入）。
- 写入密钥或备份产物的脚本必须使用 `0o600`/`0o700` 权限。

**测试登记机制（重要）**：根 `package.json` 用**显式文件名**而非 glob 列出测试文件（`node --test scripts/a.test.mjs scripts/b.test.mjs …`）。因此**新增 `*.test.mjs` 后必须手动加入根 `check:*` 脚本，否则它永远不会被执行**。当前有 11 个测试文件、22 个脚本完全没有测试，属于已知覆盖缺口而非可接受标准。

---

## 13. Git 与提交

历史提交信息质量参差（存在"修复"、"做了优化"这类无信息量的标题，也有单个提交塞入多个特性的大段落）。从本规范起：

- 标题写**做了什么**，可读的祈使句，中文即可，但必须有信息量。避免"修复"、"更新"、"优化"单独成题。
- **一个提交只做一件事**。缩进重排、依赖升级、功能改动**不要混在同一提交**。
- 正文（可选）说明**为什么**改，以及无法从 diff 看出的取舍或已知遗留。
- 不要在提交信息里粘贴大段功能清单当作正文；那属于变更日志。
- **分支**：`main`，直接推送；无 PR 强制要求，但 CI 必须通过。
- 发布与镜像推送：`main` 推送会按改动文件重建受影响的 ACR 镜像（见根 README 与 [aliyun-acr.md](aliyun-acr.md)）。

---

## 14. 已知偏差与技术债

以下为**已核实**的偏差，登记在此以免被反复当作"新发现的 bug"，也避免有人"顺手统一"而改变行为。修或不修需要单独决策。

1. **依赖大版本分裂**：express 5 与 4.22（notification-service 仍为 4）；mongoose 9 与 8；eslint 9 与 8；`express-rate-limit` 8 与 7；dotenv 17 与 16 与"不用 dotenv"。升大版本需逐个服务回归，**不要夹在其它改动里做**。
2. **分页参数的优先级相反**：`core-api/utils/pagination.js` 优先 `limit`，`exam-api/src/utils/pagination.js` 优先 `pageSize`（两者其余逐字节相同）。这是面向不同客户端的有意分歧，**两侧都已加注释锁定意图，禁止"对齐"**。
3. **同名但并非同一份实现**（2026-11-19 逐对比对）：下列文件名字相近，曾被登记为"重复实现"，实际只有前两项算得上重复，其余是各服务的不同实现，**不要为了去重而抽取**。
   - SSO 验签包装器 ×4：验签逻辑早已在 `packages/platform-auth` 的 `verifyPlatformSsoRequest`，各服务只剩 7 行、绑定各自默认 `audience` 的薄封装（`notification-service` 直接调用，没有封装）。没有可再抽的逻辑。
   - 请求 ID：同一条校验正则 `^[A-Za-z0-9._:-]{1,128}$` 在 6 处各写了一遍（core、exam、notification、iot、campus、admin-console）。但生成格式不同（core 为 `req-<时间>-<随机>`，其余为 UUID），挂载字段不同（`req.id` 与 admin-console 的 `req.requestId`），campus 不走 express。每处 3～4 行，抽取需要给 5 个 Dockerfile 加 `COPY`，得不偿失。
   - `httpShutdown.js` ×2：core 多出超时钳制（1～60 秒）与 `withDeadline`，exam 多出空 server 守卫，默认超时也不同（15 秒与 10 秒）。
   - `platformSsoAccountService.js` ×2：分别操作 `User`（按 `userId`，校验角色与状态）与 `Admin`（按 `username`），模型与判定规则都不同。
   - 通知客户端 ×2：core 用 axios、带重试、打 `/notify` 与 `/v1/notifications`；campus 用 fetch、不重试、打 `/enqueue`，并含课程提醒的业务拼装。共同部分只有对 `issueServiceRequest` 的一次调用，它已在共享包里。
   - 限流器 ×4：`express-rate-limit` 配置（core）、带 Mongo 存储的 `express-rate-limit`（exam）、自写内存中间件（iot）、自写固定窗口类（campus）。
   - 静态资源 ×2、密码哈希 ×2：core 是 Vite 产物的缓存头工具，campus 是带压缩与 ETag 的完整静态服务器；两份 scrypt 的存储格式不同（`scrypt$salt$hash` 与 `scrypt$N$r$p$salt$hash`），合并会让已存的哈希失效。
   - 分页 ×3：见第 2 条，core 与 exam 的差异是有意的；campus 是另一套只认 `pageSize` 的实现。
4. **`services/core-api` 无 lint 覆盖**（无配置、无依赖、无脚本）。
5. **`services/exam-api` 使用旧式 `.eslintrc.json` + eslint 8**。
6. **`services/iot-service` 的 `check` 不含 `test`**，由根 `check:iot` 在外部补跑。
7. **小程序**：`smart-campus-miniapp` 的 `tsconfig.json` 排除了不存在的 `scratch` 目录；其 `preloadRule` 校验因 `app.json` 无 `preloadRule` 而暂为空转；`ROUTES` 缺 `SCAN` 与热泵设置项，导致 9 处硬编码路径。
8. **前端**：`exam-admin` 已接入 `eslint-plugin-vue` 的 `flat/essential`（格式类规则有意不启用，避免批量重排），lint 现为 0 warning；`official-website` 已有轻量 `check`，无独立 lint/test；`admin-console` 29 条 react-hooks 警告长期存在；共享令牌包 `packages/pearl-tokens` 已接入三个后台且三个后台均已全量迁移；`core-admin/README.md` 已与项目名及依赖版本对齐。详见 §8。
9. **Android**：设计约束已接入 `npm run check:android-design` 与 Android CI，检查业务层原生按钮/字段/弹窗、硬编码颜色/字号和非标准垂直间距。`AppAvatar`、`AppFilterBar`、`AppMetricDashboard`、`AppGroupedCard` 均有业务调用。少量行内 `TextButton`、专用验证码输入和身份码弹窗保留；不得据此另建普通页面组件体系。具体边界与 Debug 预览见 Android `AGENTS.md`。
10. **前端 Vite 大版本四分**：5 / 7 / 7 / 8。与第 1 条同理，升级需独立评估。
11. **小程序 README 过期**：曾描述不存在的 `backend/`、`admin-web/`、`admin-server/` 等目录（已在本轮修正）。若再发现文档描述不存在的东西，按"文档服从代码"处理：改文档，不改代码。
12. **CLI 惯用法不统一**（风格问题，无行为风险）：入口守卫在 `pathToFileURL(...).href === import.meta.url` 与 `path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)` 之间分裂；参数解析有手写三种风格；失败有 `process.exit(1)` 与 `process.exitCode = 1` 两种。新脚本按 §12 任选其一即可，不必回改存量。
13. **镜像元数据已集中**：`config/image-build-targets.json` 是目标、别名、Dockerfile、上下文、标签、Compose 服务名与环境变量名的唯一来源。解析器、ACR 操作提示脚本及 ACR workflow 均读取该文件。
14. **ACR 回滚配置触发路径已对齐**：`infra/docker/compose.split.yml` 已同时登记在镜像目标图与 ACR workflow 的 `paths` 中。
15. **GHCR 发布不受完整栈冒烟约束**：`main` 推送时 `docker-smoke` 被跳过，而 `container-images` 的 `needs` 不含它，因此 GHCR 会发布未经完整栈冒烟的镜像。ACR 路径反而有精确候选冒烟——两套发布链的保证强度不同，见 §5。
16. **无自动化观测的删除决策逻辑**：`scripts/release/qiniu-android-retention.mjs` 导出决定"哪些 APK 会被删除"的函数，却既无单测也未被根 `package.json` 引用（因此连 `node --check` 都不跑）；`scripts/release/acr-image-probe.mjs` 的删除守卫同样无测试。另有 8 个脚本完全不在 `npm run check` 覆盖内。
17. **`.env.example` 与 compose/脚本的引用面曾不完全重合**（详见 §11）：compose 从宿主机读取但模板未声明的有 `GITHUB_TOKEN`、`GITHUB_REPOSITORY`、`CORE_NOTIFICATION_MAX_ATTEMPTS`、`NOTIFY_MANAGEMENT_CALLERS`（已补进模板）；脚本专用变量 `BACKUP_RETENTION_DAYS`、`PLATFORM_BLACKBOX_TARGETS`、`LEGACY_CAMPUS_DB`、`LEGACY_IOT_DATA_DIR` 仍只在脚本里读，统一登记在 `config/env-contract.json` 的 `internalBaseline`，不再要求逐条写进模板。注意 `BACKUP_RETENTION_DAYS` 代码默认且**硬上限为 14 天**，文档曾写 30 天（已修正）。
18. **CT8 执行归属已明确**：Core API 调度独立 GitHub 仓库；`automation/ct8-automation/templates/ssh-login.yml` 仅为部署模板，目标仓库维护可执行工作流及 Secrets。本仓服务目录将其登记为 `automation`，不提供常驻服务的健康检查。
19. **Dependabot 覆盖曾有两处空洞（本轮已修）**：`npm` 条目漏了 `/apps/official-website`；`docker` 条目指向根目录 `/`，而根目录没有任何 Dockerfile 或 compose 文件，导致所有 digest 固定的基础镜像从不更新。现改为列出 `/infra/docker` 与 `/infra/blackbox`。
20. **`.env.release-smoke` 曾未被 `.gitignore` 覆盖（本轮已修）**：`aliyun-acr.yml` 用 `create-ci-env.mjs` 生成该文件（含随机密钥），但当时 `.gitignore` 只忽略了 `.env` 与 `.env.ci`。现已连同 `release-artifacts.tsv`、`changed-files.txt`、`build-metadata-*.json`、`blackbox-spool.jsonl` 一并忽略。
21. **`ci.yml` 曾遗漏 `.github/workflows/android-profile.yml`（本轮已修）**：该文件已存在且仅手动触发，但不在 `paths-ignore` 中，因此修改它会触发全量 CI。
22. **另有两个网页端不在 §8 的「四个 Web 应用」之内**：校园后台 `services/campus-service/public/`（线上 `/apps/campus/`）与 IoT 后台 `services/iot-service/public/`（线上 `/apps/iot/`）是无框架、无构建步骤的手写静态页面，随各自服务发布。两者都**没有**接入共享能力：主题各自一套（校园用 `body.dark-theme` + 存储键 `hgu-theme`，IoT 用 `data-theme="light"` 的有无 + 存储键 `mqttapi_theme`），不跟随 `my-platform-theme`；SSO 跳转与登出是 `packages/platform-browser-runtime` 的手抄子集（`campus-service/public/platform-runtime.js`、`iot-service/public/js/apiClient.js`），也没有体验上报。静态资源靠 `index.html` 里手写的 `?v=` 标识版本：校园后台对带 `?v=` 的资源发一年 `immutable`，**改了文件必须同步换版本串**（2026-11-17 核查时有 6 个脚本漏改）；IoT 的 `express.static` 用默认配置（`max-age=0` + ETag），`?v=` 实际不影响缓存。接入共享主题与运行时是候选工作，需单独评估。
23. **`exam-admin` 的共享样式在三个路由的 CSS 里各有一份**：三个页面在 `<style>` 里 `@import` 珍珠令牌与 `pearl-admin.css`，会被整份内联。改成 `<script>` 模块引入可以去重，但打包器会把共享样式排到页面专属的 Element Plus 组件样式之前，同特异性的覆盖规则（`.el-tabs__item`、`.el-drawer__header` 等）会失效，2026-11-17 实测后已撤回。要去重需先调整 Element Plus 样式的加载顺序并做视觉回归。

---

## 15. 改动检查清单

提交前自问：

- [ ] `npm run check` 通过（或说明了为何无法本地运行）。
- [ ] 若改了某个子项目，它的 `check` 脚本仍存在且不被绕过。
- [ ] 若新增可安装子项目，已登记到 `config/workspace-projects.json`，且根 `check` 可达其检查。
- [ ] 若改了入口文件位置，`main`/`start`/`check`/Dockerfile 已同步。
- [ ] 若改了用户可见行为，`README.md` 或相关 `docs/` 已同步（文档服从代码）。
- [ ] 没有把缩进重排、依赖升级与功能改动混在同一提交。
- [ ] 没有提交 `.env`、密钥、`project.private.config.json`。
- [ ] 若触及上面的"已知偏差"，没有顺带"统一"掉有意的分歧。
