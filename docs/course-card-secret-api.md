# 网课次数卡密 · 接口清单

> 状态：P0 已全部落地（卡密生成/核销/下单扣减/管理端页/`/course` 站点/对账定时任务）。
> **2026-12-02 转向：`/course` 改成完全免登录。** 打开即查课，输卡密验证通过直接下单；
> 卡密是唯一凭证，不再建号、不再登录，次数从卡上按次扣。详见 §4.5、§5.4、§10.4。
> 决策前提：卡密先做**次数卡**；网站挂在**官网子路径 `/course`**；P0 **不接在线支付**，卡密线下售出。
> 依赖规范：[api-specification.md](api-specification.md)。本文所有新端点从 `/v1` 起，成功体用 `ok()`，失败体用 `fail()`。

---

## 0. P0 范围

**做：**

1. 卡密生成、导出、作废（管理端），**单卡次数在生成时设置（1–999）**
2. 卡密核销 → 账户次数额度（用户端，**仅供小程序 / 未来的账号体系，`/course` 已不再使用**）
3. 下单扣减额度，**失败自动退回**（服务层，存量接口与免登录接口共用）
4. 网站 2 个页面（查课下单 / 查询进度），**全程免登录**
5. 网关放行 `/course` 子路径

**不做：**

- 在线支付、自动发卡、退款到支付渠道
- 卡密过期自动扫描（字段留好，P0 只在下发和核销时判定）
- 代理分级、分销佣金
- 短信验证码、手机号注册（`/course` 不再需要账号）

**一个必须先接受的约束：** core-api 连的是单机 MongoDB（`server.js:233` 未配 replicaSet），**没有事务**。因此所有扣减一律走「单文档原子 `findOneAndUpdate` + 唯一索引幂等记录 + 对账补偿」，不要写「先查余额再改」。这是本文档最重要的实现前提。

---

## 1. 数据模型

新增 5 个 collection，全部落在 `core_app`（core-api 自己的库），不跨服务。

### 1.1 CardSecret（卡密）

```js
{
    codeHash:      String,   // HMAC-SHA256(pepper, 归一化后的 code)，唯一索引
    codeCipher:    String,   // encrypt(code)，仅用于「重新导出」，核销不解密
    codeSuffix:    String,   // 末 4 位，后台核对与客服排查
    batchId:       String,   // 批次
    categoryId:    String,   // 绑定的 CourseCategory._id（P0 必填）
    categoryName:  String,   // 冗余，导出与报表用
    // 一张卡包含的次数，生成批次时设置。5 次卡就是能下 5 门课。
    totalTimes:    Number,
    // 剩余可用次数。免登录站点每下单一次 -1，订单失败 +1。
    // 整卡核销（/v1 那条老路径）会一次性清零。
    remainingTimes:Number,
    // 已冻结次数：进了队列但还没结算的订单。判定「还能不能用」只看 remainingTimes。
    heldTimes:     Number,
    status:        String,   // unused | partially_used | used | void | expired
    expiresAt:     Number,   // null 表示不过期
    note:          String,
    createdBy:     String,
    createdAt:     Number,
    firstUsedBy:   String,   // null；只有整卡核销会写
    firstUsedAt:   Number,   // null
    lastUsedAt:    Number,   // 按次直扣时刷新，客服排查用
    voidedBy:      String,
    voidedAt:      Number
}
```

索引：

| 索引 | 用途 |
| --- | --- |
| `{ codeHash: 1 }` unique | 核销主键，防重复 |
| `{ batchId: 1, status: 1 }` | 批次统计 |
| `{ createdAt: -1 }` | 后台列表 |

**为什么不只存 hash：** 卡密要能重新导出（补印、发代理、客服核对）。只存 hash 等于二次导出不可能。所以 hash 用于核销、密文用于导出，两者职责分开。

### 1.2 CardSecretBatch（批次）

```js
{ batchId, name, categoryId, categoryName, totalTimes, count,
  amountCents, status: 'active' | 'voided', expiresAt, remark,
  createdBy, createdAt }
```

`batchId` 唯一。没有批次，印错、丢卡、代理私吞都无法整批处置。

### 1.3 CardRedemption（核销流水）

```js
{ userId, codeId, batchId, categoryId, times,
  idempotencyKeyHash,              // 唯一索引
  status: 'pending' | 'committed' | 'failed',
  failureCode, createdAt, committedAt }
```

### 1.4 CourseQuota（额度账户）

```js
{ userId, categoryId,
  availableTimes,  // 可用
  heldTimes,       // 已冻结（下单未结算）
  usedTimes,       // 已消耗
  updatedAt }
```

唯一索引 `{ userId: 1, categoryId: 1 }`。**不设钱包、不设余额字段**，P0 只有次数。

### 1.5 QuotaHold（下单冻结）

```js
{ userId, categoryId, batchId, times,
  status: 'pending' | 'held' | 'settled',
  orderTradeNos: [String],
  createdAt, settledAt, reconcilingAt }
```

`batchId` 唯一 —— 这是下单侧的幂等锚点。

**`userId` 有两种取值**，同一个集合同时承载两条链路：

- `web_13800138000` / 其他真实账号 id：扣 `CourseQuota`（小程序、整卡核销后的账号）
- `card:<CardSecret._id>`：扣 `CardSecret`（免登录站点直扣）

结算时按前缀分派：`services/courseQuota.settleOrder` 里 `cardQuota.isCardUserId(userId)` 决定
是动 `CourseQuota` 还是动 `CardSecret`。这样冻结幂等与结算幂等两套不变量只需要维护一份。

### 1.6 QuotaSettlement（按单结算，防重复退次）

```js
{ tradeNo, batchId, userId, outcome: 'committed' | 'released', createdAt }
```

`tradeNo` 唯一。worker 可能重试，没有这张表就会重复退次数。

---

## 2. 卡密格式

```
pxyb-XXXX-XXXX-XXXX
```

12 位 Base32（去掉 `O 0 I 1 L`），熵约 2^60。输入时统一归一化：去空白、转大写、去连字符；前缀按批次可配，默认 `pxyb`。

---

## 3. 管理端接口

全部 `verifyToken + authorize('admin', 'super_admin')`，写操作落 `logAudit`。

### 3.1 生成批次

```
POST /api/core/v1/card-secrets/batches
```

请求：

```json
{
  "name": "12 月学习通全包",
  "categoryId": "66f1c2...",
  "count": 100,
  "totalTimes": 1,
  "amountCents": 1500,
  "expiresAt": "2027-06-30T15:59:59.000Z",
  "remark": ""
}
```

约束：`count` 1–500，`totalTimes` 1–999（1 次卡 / 5 次卡 / 10 次卡都靠这个字段），`amountCents` 仅记录不参与计算。

响应 `201` + `Location: /api/core/v1/card-secrets/batches/{batchId}`：

```json
{
  "ok": true,
  "data": {
    "batchId": "...",
    "count": 100,
    "codes": ["pxyb-A3K9-...", "..."]
  }
}
```

**明文只在这一次返回**。之后要拿明文只能走导出接口（需要二次确认 + 审计）。

### 3.2 批次列表 / 详情

```
GET /api/core/v1/card-secrets/batches?page=1&limit=20&status=active
GET /api/core/v1/card-secrets/batches/:batchId
```

详情返回统计：`{ unused, used, void, expired, redeemedTimes }`。P0 是整卡入账，所以没有 `partiallyUsed`。

### 3.3 导出明文

```
GET /api/core/v1/card-secrets/batches/:batchId/export?confirm=true
```

- `confirm` 缺失返回 `400 VALIDATION_FAILED`，防误点
- `text/csv`，UTF-8 BOM（Excel 直接打开不乱码），列：`code,batchName,categoryName,totalTimes,status,expiresAt`
- 限流：**每个管理员** 5 次/小时（按 user id，不按 IP——同一办公室共用一个出口 IP，按 IP 会互相挤占）
- **必须写审计**：`action: 'CARD_SECRET_EXPORT'`，`payload` 带 `batchId / count`，不记明文

### 3.4 作废

```
POST /api/core/v1/card-secrets/batches/:batchId/void    // 整批，只作废未使用的
POST /api/core/v1/card-secrets/:codeId/void             // 单张
```

整批作废用 `updateMany({ batchId, status: 'unused' }, ...)`，返回 `{ voided: 87, skipped: 13 }`（已用掉的不动）。

### 3.5 卡密列表

```
GET /api/core/v1/card-secrets?batchId=&status=&suffix=&page=1&limit=20
```

`suffix` 支持按末 4 位搜（客服最常用的入口），实现上放宽到 1–8 位字母数字并强制大写。**列表永不返回明文**。

---

## 4. 用户端接口

> **2026-12-02 起 `/course` 不再调用本章任何端点。** 下面这套「激活建号 / 登录 / 我的次数 / 核销」
> 保留给小程序与未来的账号体系，代码与测试不删；但站点的卡密走 §4.5 的免登录验卡与 §5.4 的直扣下单，
> 两条路径在同一张卡上是互斥的（`partially_used` 的卡不能再整卡核销）。

### 4.1 首卡激活即建号

```
POST /api/core/v1/auth/card-activations
```

P0 没有独立注册流程，第一张卡就是开户动作。

请求：

```json
{
  "code": "pxyb-A3K9-XXXX-XXXX",
  "phone": "13800138000",
  "password": "********",
  "idempotencyKey": "a1b2c3d4e5f6g7h8"
}
```

`Idempotency-Key` **强制**，缺失 `400 IDEMPOTENCY_KEY_REQUIRED`。

成功 `201`：

```json
{
  "ok": true,
  "data": {
    "token": "...",
    "refreshToken": "...",
    "user": { "id": "...", "phone": "138****8000", "role": "user" },
    "quota": { "categoryId": "...", "availableTimes": 1 }
  }
}
```

行为：

1. 校验卡密（存在 / 未用 / 未过期 / 未作废）
2. `User` 以 `userId = phone` 建号，`role = 'user'`，`password = bcrypt(password)`
3. 核销卡密（流程见 §6.1）
4. 签发 token（复用 `authService` 的签发逻辑，不复制）

错误：

| HTTP | code | 场景 |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` | 手机号/密码格式不合法 |
| 404 | `CARD_SECRET_NOT_FOUND` | 卡号不存在 |
| 409 | `CARD_SECRET_USED` | 已被核销 |
| 409 | `CARD_SECRET_VOIDED` | 已作废 |
| 410 | `CARD_SECRET_EXPIRED` | 已过期 |
| 409 | `PHONE_ALREADY_REGISTERED` | 手机号已存在，引导去登录后核销 |

### 4.2 登录

```
POST /api/core/v1/auth/sessions
```

请求 `{ "phone": "...", "password": "..." }`，响应同 4.1 的 `token / refreshToken / user`。

**不要复用存量 `/api/auth/login`。** 理由：那个入口受 `CORE_ADMIN_PASSWORD_LOGIN_ENABLED` 全局开关控制，审计记的是 `LOGIN_SUCCESS`（管理员语义），而且没有角色限制。C 端登录一旦混进去，运维一关开关就会把所有网课用户踢下线。新端点内部复用 `authService` 的密码校验与锁定计数（`customerLogin` 与 `adminLogin` 共用 `completePasswordLogin`），但**只查 `role='user'` 的账号**，管理员密码走不通这条路。

**P0 不加独立开关。** 管理台那个开关存在的前提是「还有统一登录可以进」；用户端没有第二条登录路径，关掉等于整站不可用，真要停只需求下线 `/course` 入口。少一个环境变量就少一处部署漏配。

**刷新令牌复用存量 `POST /api/auth/refresh`。** 请求体带 `{ refreshToken }` 且**不带** `X-Core-Admin-Client: web` 时，该接口从 body 读令牌、不写 Cookie，返回 `{ token, refreshToken, user }`（存量 `success` 结构，不是 `ok` 包装）。前端解析时两种结构都要兼容。

### 4.3 我的额度

```
GET /api/core/v1/course-quotas
```

```json
{
  "ok": true,
  "data": [
    { "categoryId": "...", "categoryName": "学习通全包",
      "availableTimes": 2, "heldTimes": 1, "usedTimes": 3 }
  ]
}
```

只返回 `availableTimes + usedTimes + heldTimes > 0` 的分类，避免把全部 20 个分类都吐出来。**`heldTimes` 也要算进去**：有冻结中的订单但还没扣成 `usedTimes` 时，用户必须能看到「1 次正在提交中」，否则会以为额度丢了。

### 4.4 核销卡密充次数

```
POST /api/core/v1/course-quotas/redemptions
```

请求：

```json
{ "code": "pxyb-...", "idempotencyKey": "..." }
```

成功 `200`：

```json
{
  "ok": true,
  "data": { "categoryId": "...", "categoryName": "...",
            "addedTimes": 1, "availableTimes": 3 }
}
```

错误同 4.1 的卡密类错误。重复提交同一 `idempotencyKey` 时返回首次结果 + `Idempotent-Replay: true`。

**幂等键全局唯一，且必须校验归属。** 同一个键被另一个账号复用时返回 `409 CONFLICT`，绝不返回原账号的核销结果——否则拿到键的人会看到「核销成功」却没给自己加额度。

### 4.5 免登录验卡（站点在用）

```
POST /api/core/v1/card-secrets/verify
```

匿名，无需 token。**只读，不扣次、不建单。**

请求：

```json
{ "code": "pxyb-7k3m-9qxt-2whd", "categoryId": "66f1c2..." }
```

`categoryId` 可选：传了就同时校验平台是否匹配，不匹配返回 `CARD_SECRET_CATEGORY_MISMATCH`。

成功 `200`：

```json
{
  "ok": true,
  "data": {
    "categoryId": "...", "categoryName": "学习通全包",
    "totalTimes": 5, "remainingTimes": 3, "heldTimes": 1,
    "expiresAt": null, "suffix": "2WHD"
  }
}
```

错误：`CARD_SECRET_NOT_FOUND` / `_USED` / `_VOIDED` / `_EXPIRED` / `_CATEGORY_MISMATCH`（同 §4.1 表）。

**限流：按 IP 10 分钟 30 次。** 卡密熵约 59 bit，穷举不现实，这里的限流只挡脚本刷接口。

**不返回明文、不返回 `codeHash`**：前端已经持有明文，服务端再吐一遍没有意义，只会多一条泄露路径。

---

## 5. 订单接口（复用存量，但必须接额度）

网站直接调存量端点，**不新开 v1**——存量成功体本来就是为多客户端保留的。

| 方法 | 路径 | 用途 | 鉴权 |
| --- | --- | --- | --- |
| GET | `/api/core/course-category/public-active` | 免登录拉平台下拉框（只回 `_id/name/sort`） | 无（IP 限流） |
| POST | `/api/core/course-order/public-query` | 免登录查课 | 无（IP 限流） |
| POST | `/api/core/course-order/public-submit` | 免登录下单（卡密直扣） | 卡密 |
| POST | `/api/core/course-order/query` | 查课 | Bearer token |
| POST | `/api/core/course-order/submit` | 下单（账扣） | Bearer token |
| GET | `/api/core/course-order/my-orders` | 我的订单 | Bearer token |
| POST | `/api/core/course-order/refresh` | 同步单笔进度 | Bearer token |
| GET | `/api/core/course-order/public-search?q=` | 免登录查单 | 无（IP 限流） |
| POST | `/api/core/course-order/public-refresh` | 免登录刷新 | 无（IP 限流） |

**两条下单链路完全隔离**：`/submit` 必须要 token，扣 `CourseQuota`；`/public-submit` 必然无 token，
必须有 `cardCode`，扣 `CardSecret`。不给 `/submit` 开匿名口子，也不让 `/public-submit` 接受 token，
避免出现「带了 token 但扣了卡」这种谁都说不清的账。

### 5.1 额度校验必须下沉到服务层

**这是最容易埋雷的地方。** 如果只在某个新端点里加额度校验，小程序走存量 `/submit` 就能白嫖，额度体系等于没有。

所以扣减逻辑写在 `services/courseQuota.js`，由 `courseOrderController.submitOrder` 直接调用，存量与网站共用同一条路径：

```js
// submitOrder 内，batch 落库之后、订单落库之前
const hold = await courseQuota.holdForBatch({
    userId, categoryId, batchId: batch.batchId, times: courses.length
});
if (!hold.ok) {
    return fail(res, { status: 403, code: 'QUOTA_INSUFFICIENT', message: '...' });
}
```

新增错误：`403 QUOTA_INSUFFICIENT`，`message` 里带上「还差几次 / 去哪个页面买卡」。

### 5.2 失败怎么退

| 订单终态 | 额度动作 |
| --- | --- |
| `Completed` / `Processing` | commit（`heldTimes -= n`，`usedTimes += n`） |
| `Failed` | release（`heldTimes -= n`，`availableTimes += n`） |
| `ReconcilePending` / `Unknown` | **保持冻结，不释放** |

`ReconcilePending` 不释放是刻意的：上游超时但可能已经接单，先退次数会出现「课刷了、钱没扣」。等对账结束再定。

### 5.3 前端要兼容两套错误体

存量 `/course-order/*` 的错误体是 `{ code: 400, message }`（数字 code，没有 `ok/success`），新 `/v1` 端点是 `{ ok: false, code: 'STRING', error, message }`。网站的错误解析必须先判 `typeof body.code === 'string'`，否则会把 400 当成功码处理。

### 5.4 免登录查课 / 下单 / 查单

#### 查课 `POST /course-order/public-query`

请求与 `/query` 完全一致（`school / user / pass / categoryId`），区别只有两条：
不带 token、按 IP 10 分钟 40 次限流。

查课本身不扣次数，但它每次都要登录一次上游，是整条链路上最贵的一步。40 次这个数是按
「一次查课 10–20 秒」估的：卡太死会把同一个校园 NAT 后面的正常用户互相挡掉。

#### 下单 `POST /course-order/public-submit`

在 `/submit` 的字段上多一个 `cardCode`（必填，6–48 字符）：

```json
{
  "school": "宁夏大学", "user": "20231234", "pass": "***",
  "categoryId": "66f1c2...", "cardCode": "PXYB-7K3M-9QXT-2WHD",
  "courseList": [{ "id": "123", "name": "高等数学" }],
  "duration": 30,
  "idempotencyKey": "a1b2c3d4e5f6g7h8a1b2c3d4e5f6g7h8"
}
```

处理顺序（**不能调换**）：

```
1. 校验参数 → 查平台分类
2. 只读验卡（可用 / 未过期 / 平台匹配）   ← 不通过连批次都不建
3. 建/复用 CourseOrderBatch（userId = card:<cardId>）
4. holdForCard：插 QuotaHold 锚点 → 原子扣卡 → 标 held
5. 建订单（写 cardId 字段）→ 202
```

- 第 2 步失败返回对应的 `CARD_SECRET_*` / `QUOTA_INSUFFICIENT`，**不会留下空批次**。
- 第 4 步的原子条件同时带 `remainingTimes >= n` 与 `status ∈ [unused, partially_used]` 与未过期，
  并发下同一张卡的最后一次只有一个请求能抢到。
- 冻结失败会删掉 `QuotaHold` 锚点，不能标 `failed`——否则同一幂等键重放会被当成「已冻结」放行，等于白送一单。

`QUOTA_INSUFFICIENT` 在卡模式下表示**卡内次数不够本次门数**，文案要说清楚还剩几次，
不要复用账号额度那句「请先购买卡密」。

#### 查单 `GET /course-order/public-search?q=`

`q` 现在支持三种：

| 输入 | 匹配方式 | 返回 |
| --- | --- | --- |
| 卡密 | `normalizeCode` → `codeHash` → `cardId` | 这张卡下过的全部订单 + 卡摘要（`card` 字段） |
| 下单账号 | `account` 精确匹配（不区分大小写） | 该账号全部本地订单 + 源站记录 |
| 订单号 | `tradeNo` 精确匹配 | 仅这一笔 |

卡密分支额外在响应顶层返回：

```json
{
  "code": 200,
  "data": [ ... ],
  "card": { "categoryName": "学习通全包", "totalTimes": 5, "remainingTimes": 3, "heldTimes": 1, "expiresAt": null, "suffix": "2WHD" }
}
```

**卡密查不到卡时不要直接报错**，继续按订单号 / 账号往下查：纯数字学号有极小概率长得像卡密
（12 位、全在 Base32 字符集内），误判的代价不能是「用户查不到自己的单」。

返回内容全部脱敏：账号走 `maskPublicAccount`，不返回密码、不返回 `userId`。

#### 刷新 `POST /course-order/public-refresh`

沿用存量免登录刷新（`{ tradeNo }`），按 IP 10 分钟 5 次。前端对同一笔订单做 3 分钟本地冷却，
两个限制叠加，避免用户连点把上游打爆。

---

## 6. 两条关键时序

### 6.1 核销（无事务，靠状态机 + 补偿）

```
1. 归一化 code → 算 codeHash
2. 插 CardRedemption(idempotencyKeyHash 唯一, status=pending)
     11000 → 查已有记录：committed 直接返回首次结果；pending 返回 409 让客户端重试
3. 原子扣卡：
     findOneAndUpdate(
       { codeHash, remainingTimes: { $gt: 0 }, status: { $in: ['unused','partially_used'] } },
       { $inc: { remainingTimes: -1 }, $set: { firstUsedBy, firstUsedAt, status: ... } }
     )
     返回 null → 按实际状态映射 CARD_SECRET_* 错误，redemption 标 failed
4. 原子加额度：
     CourseQuota.findOneAndUpdate(
       { userId, categoryId },
       { $inc: { availableTimes: +times }, $setOnInsert: { ... } },
       { upsert: true }
     )
5. redemption 标 committed
```

第 4 步之前进程崩溃 → redemption 停在 `pending`，卡已扣、额度未加。**必须有补偿任务**：扫 `pending` 且超过 10 分钟的记录，若卡已扣则补加额度，若未扣则标 `failed`。

### 6.2 下单冻结（顺序不能反）

```
1. 建/复用 CourseOrderBatch（现有幂等逻辑不动）
2. 插 QuotaHold(batchId 唯一, status=pending)
     11000 → 说明是重放，直接走后续订单查询，不再扣额度
3. 原子冻结：
     findOneAndUpdate(
       { userId, categoryId, availableTimes: { $gte: n } },
       { $inc: { availableTimes: -n, heldTimes: n } }
     )
     null → 403 QUOTA_INSUFFICIENT，删除 hold
           （不能标 failed：同一个幂等键重试时会被当成「已冻结」放行，等于白嫖一单）
4. hold 标 held
5. 建订单，回 202
```

反过来的话（先扣额度再建 batch），幂等重放会重复扣次数。

**卡密直扣是同一套时序，只把第 3 步的被扣对象换掉**：

```js
findOneAndUpdate(
  {
    _id: cardId,
    remainingTimes: { $gte: n },
    status: { $in: ['unused', 'partially_used'] },
    $or: [{ expiresAt: null }, { expiresAt: { $gt: now } }]
  },
  { $inc: { remainingTimes: -n, heldTimes: n },
    $set: { status: 'partially_used', lastUsedAt: now } }
)
```

结算（`settleOrder`）也只需要换被动的计数器：

| outcome | 账号额度 | 卡密直扣 |
| --- | --- | --- |
| `committed` | `heldTimes-1, usedTimes+1` | `heldTimes-1` |
| `released` | `heldTimes-1, availableTimes+1` | `heldTimes-1, remainingTimes+1`，`used → partially_used` |

两条路径都带 `heldTimes >= 1` 护栏。卡模式下如果计数器对不上，结算凭据标
`applied=true` + `note='CARD_COUNTER_MISMATCH'` 留痕，不再重试——避免对账任务反复空转。

### 6.3 对账定时任务

任务 ID `course_quota_reconcile`，默认 `*/10 * * * *`。注册在 `services/cronScheduler.js` 的 `TASKS` 里，所以「后台 → 设置 → 自动任务」可以直接改 cron / 停用，也可以 `POST /api/core/v1/cron/run-now` 手动触发（`super_admin`）。

每轮扫三张表：

| 表 | 条件 | 处理 |
| --- | --- | --- |
| `CardRedemption` | `status=pending` 超过 10 分钟 | 卡已扣给本人 → 补加次数并置 `committed`；卡没扣 → 置 `failed`，让用户重试 |
| `QuotaHold` | `status=pending` 超过 10 分钟 | 批次下没有订单 → 退次数并置 `failed`；有订单 → 补成 `held` |
| `QuotaSettlement` | `applied=false` 超过 10 分钟 | 按 `orderTradeNos` 判断冻结扣没扣，补扣 + 动计数器，再置 `applied` |

前两条在卡模式下自动走 `CardSecret`：`QuotaHold.userId` 以 `card:` 开头时，
退款走 `cardQuota.refundHold`（一次退 N 次），不碰 `CourseQuota`。

第三条是这轮补上的真空：`settleOrder` 先落凭据、后动计数器，进程死在中间时凭据 `applied` 永远是 `false`，而 worker 重试会被 `tradeNo` 唯一索引挡成 `duplicate`，这笔订单的额度就再也不会结算。原注释写了「由对账任务补做」，但一直没实现。

三条安全约束：

1. **单飞**（`services/quotaReconciliation.js`）：进程内锁，定时与手动撞车时第二次直接返回 `{skipped:true}`。不加的话两轮会读到同一条 pending，把同一张卡加两次。
2. **租约抢占**：每条记录用 `reconcilingAt` 做 10 分钟租约，跨进程也只有一方能动手；进程退出后租约过期，下一轮自动接手。
3. **计数器护栏**：退款要求 `heldTimes >= times`，结算要求 `heldTimes >= 1`。条件不满足就不动额度，标 `QUOTA_COUNTER_MISMATCH` 留痕，避免把计数器减成负数。

**残留风险（明确接受）**：没有事务，「额度已动、状态没写」的毫秒窗口消不掉。核销方向重试会重复加一次——宁可多给，也不吞掉用户已付费的次数；退款与结算方向有护栏，计数器没有余量时重复执行自然落空，只有同一用户另有冻结或占用时可能重复一次。

---

## 7. 新增错误码

必须同步登记 `packages/api-contract/error-codes.json`，否则 `npm run check:contract` 失败。

| code | HTTP | 文案 |
| --- | --- | --- |
| `CARD_SECRET_NOT_FOUND` | 404 | 卡号不存在，请核对后重试。 |
| `CARD_SECRET_REQUIRED` | 403 | 请先输入卡密。 |
| `CARD_SECRET_USED` | 409 | 这张卡已经被使用过了。 |
| `CARD_SECRET_VOIDED` | 409 | 这张卡已被作废。 |
| `CARD_SECRET_EXPIRED` | 410 | 这张卡已过期。 |
| `CARD_SECRET_CATEGORY_MISMATCH` | 400 | 这张卡只能用于指定网课平台。 |
| `QUOTA_INSUFFICIENT` | 403 | 可用次数不足，请先购买卡密。 |
| `IDEMPOTENCY_KEY_REQUIRED` | 400 | 缺少幂等键。 |
| `PHONE_ALREADY_REGISTERED` | 409 | 该手机号已注册，请直接登录后核销。 |

---

## 8. 网关与前端落地

### 8.1 网关必须改一处，否则 `/course` 进不来

`services/platform-api/src/router.mjs` 原来只把 `/`、`/index.html`、`/index.css`、`/main.js`、`/website-assets/*` 分给官网，**其余全部 fallback 到控制台门户**。已改三处：

1. 分流条件追加 `/course` 与 `/course/*`（精确匹配或带斜杠前缀，`/courseware`、`/courses` 不会被误吞）
2. `createOfficialWebsiteApp` 加 `app.get(['/course', '/course/*splat'], ...)` 回 `dist/course/index.html`；老构建没有这个文件时不注册路由，回落到首页而不是 404
3. `express.static` 关掉 `redirect`，否则 `/course` 会先 301 到 `/course/` 再出页面

`docs/single-domain-deployment.md` 的路径表已加一行 `https://pxyb.cn/course`。

### 8.2 CSP 会拦内联样式

官网的 CSP 是 `style-src 'self'`（无 `'unsafe-inline'`），`createOfficialWebsiteApp` 对所有页面统一加。被拦的是：

- `<style>` 块
- HTML 里的 `style="..."`
- `element.setAttribute('style', ...)` 和 `cssText` 赋值

**不被拦的是 CSSOM 单属性赋值**，`element.style.width = '62%'` 正常生效——进度条宽度就靠它。所以 P0 前端走「原生 JS + 外部 CSS」，不引入框架、不改 CSP。要上 React 必须先给 `/course` 单独放宽 `style-src`，那是另一次决策。

`scripts/checks/check-official-website-build.mjs` 会把这条卡死：产物里出现 `<style>`、`style=`、`on*=` 或 `setAttribute('style'` 直接判失败。

### 8.3 前端产物

```
apps/official-website/course/index.html
apps/official-website/course/app.js
apps/official-website/course/styles.css
```

用 `.js` 而不是 `.ts`：官网的 `check` 是 `node --check`，仓库里没有 TS 工具链，引入 TS 要多一层编译和一份 tsconfig，收益不抵成本。

`vite.config.js` 改多页：

```js
build: {
    outDir: 'dist',
    assetsDir: 'website-assets',
    rollupOptions: { input: { main: 'index.html', course: 'course/index.html' } }
}
```

`website-assets` 已在网关放行，静态资源不用再开路径。

页面按 hash 分视图，服务端只发一个文档（`/course`、`/course#/query` 都回同一个 HTML，刷新不会 404）：

1. `#/order` 查课下单（默认页）：查课 → 勾选 → 验卡 → 提交
2. `#/query` 查询进度：卡密 / 下单账号 / 订单号三选一查询

**没有登录页、没有注册、没有「我的次数」。** 卡密验证通过后存 `localStorage`（键 `course.card.v1`），
下次打开直接带着，点「更换卡密」才清掉。缓存只是展示用，`cardVerified=false`，
提交前一定再验一次——否则用户可能拿着一张已经被别处用光的卡去提交。

**相对路径的坑（2026-12-02 踩过）**：HTML 里原来写 `./styles.css`、`./app.js`，
从 `/course`（无尾斜杠）访问时会被解析成 `/styles.css`、`/app.js`，整页无样式、脚本不执行。
现在写 `/course/styles.css`、`/course/app.js`，vite 构建时仍会正常抽成 `/website-assets/xxx-hash.css`，
两种访问方式都对。改这一行之前先想清楚浏览器怎么解析相对 URL。

免登录查单（`public-search`）已接入，卡密 / 账号 / 订单号三种入口共用同一个端点。

### 8.4 前端几条硬约定

- **两套信封**：`apiRequest` 统一归一化成 `{ ok, status, code, message, data }`，调用方只判 `res.ok`。不要在各处自己判 `body.code === 200`。
- **刷新令牌走 `/api/core/auth/refresh`**，不是 `/api/auth/refresh`——网关没有 `/api/auth` 前缀，裸路径会落到控制台门户。该端点返回存量 `{ success, token, refreshToken }` 结构，且**不带** `X-Core-Admin-Client: web` 时从 body 读令牌、不写 Cookie。
- **幂等键存 `sessionStorage`**（激活 / 核销 / 下单各一个 scope），按载荷指纹复用，成功后清除。刷新页面后重试仍是同一笔，不会重复建单。
- **列表轮询只读本地库**（5 秒一次，仅当存在 `Pending/Submitting/Refushing`）；进度百分比要打上游，单独限流到 3 分钟最多 3 单。
- **CSS 顺序有坑**：`.view` 在 `.entry` 之后定义，同权重会把 `display:grid` 盖成 flex column。入口页因此用 `.view.entry` 提权重，媒体查询里也要跟着写全。

---

## 9. 实施顺序

| 步骤 | 内容 | 依赖 | 状态 |
| --- | --- | --- | --- |
| 1 | 8 个错误码 + 6 个 model + 索引 | 无 | 已完成 |
| 2 | `utils/card-secret-code.js` + `services/cardSecret.js` | 1 | 已完成，10 个单测通过 |
| 3 | `services/courseQuota.js`（冻结/结算/释放） | 1 | 服务层已完成，待补路由 |
| 4 | 管理端 7 个端点 + core-admin 卡密页 | 2 | 已完成，7 个单测覆盖导出与参数校验 |
| 5 | 用户端 4 个路由（激活/登录/额度/核销） | 2,3 | 已完成，9 个单测覆盖建号回滚与幂等 |
| 6 | `submitOrder` 接入额度 + worker 结算钩子 | 3 | 已完成（`holdForBatch` / `markOrder` 结算 / 失败定向退次） |
| 7 | 网关分流 + 官网多页 + 4 个页面 | 5,6 | 已完成，网关 2 条新测试 + 构建门禁卡 CSP |
| 8 | 对账定时任务（核销 / 冻结 / 结算凭据） | 2,3 | 已完成，11 个单测覆盖单飞、租约与计数器护栏 |
| 9 | 站点免登录：卡密按次直扣 + `/v1/card-secrets/verify` + 查单三入口 | 3,6 | 已完成，`test/card-quota.test.js` 9 个单测 |

第 6 步是唯一会碰到存量链路的改动，必须补 `course-order-*` 现有测试，确认没有额度记录的旧订单不会被误 release。

---

## 10. 已确认的决策

1. **卡密按卡设置次数**：生成批次时填 `totalTimes`（1–999）。
2. **`Failed` 自动退次数**：worker 判定订单失败后立刻 `released`，次数回到 `remainingTimes`（卡）或 `availableTimes`（账号）。
3. **卡密绑定单一分类**：这是分类定价能成立的前提；要通用卡的话，高价课和低价课共用一张卡必然亏。
4. **2026-12-02：站点取消登录，卡密按次直扣。**
   - 用户原话：「不需要登录，直接打开就可以查课，输入卡密验证成功通过之后下单就行了。登录不需要，多此一举。」
   - 站点变成产品页形态：不建号、不设密码、不存 token，卡密就是唯一凭证。
   - 因此「整卡入账」在站点侧不再成立——没有账户，次数只能挂在卡上按次扣。
     `CardSecret.remainingTimes` 从「留给未来的字段」变成主路径，每次下单 `-1`，失败 `+1`。
   - **同一张卡两条路径互斥**：`partially_used` 的卡不能再走 `/v1/course-quotas/redemptions`
     整卡核销（`cardSecret.cardErrorOf` 会拦），避免「按次扣 + 整卡充」双花。
   - §4 那套账号接口保留但不对站点开放：小程序仍在用 `/submit` + token，删掉它会连带打断存量链路。
5. **查单三入口**：卡密、下单账号、订单号都能查，`public-search` 一个端点收口。

## 11. 仍待确认

1. **卡密有效期默认多久？** 实现里 `expiresAt` 可为空（永不过期），建议默认 180 天，在生成批次时由后台填。这个不阻塞开发。
2. **`ReconcilePending` 超过多久算死单？** 对账任务只收口额度侧的中间态（核销 / 冻结 / 结算凭据），**不动上游 `ReconcilePending` 的订单**——那类订单一直保持冻结，等 worker 问到结果。需要一个运营口径：超过 N 天没有结论，人工退款还是释放。建议 N=7。
3. **卡密在浏览器里明文保存**：`localStorage` 的 `course.card.v1` 存的是用户自己买的卡号。
   在多人的共用电脑上，后一个人打开页面会看到前一个人的卡。要不要加「关闭浏览器即忘」
   （`sessionStorage`）？现在的选择是持久化，因为用户下次回来还要用同一张卡。
