import test from "node:test";
import assert from "node:assert/strict";
import { stat } from "node:fs/promises";

const budgets = {
  "public/app.js": 162 * 1024,
  "public/academic-integrations.js": 8 * 1024,
  "public/academic-integrations.css": 8 * 1024,
  "public/admin.js": 4 * 1024,
  "public/sms-login.js": 8 * 1024,
  // 含预约中心自定义珍珠玻璃下拉组件（桌面定位浮层 + 手机端底部抽屉 + 动态观测清理）。
  "public/reservation-hub.js": 26 * 1024,
  "public/reservation-hub.css": 34 * 1024,
  "public/libroom-page.js": 21 * 1024,
  // 展开为标准缩进样式并增加珍珠玻璃卡片与手机端 6 列候选行适配。
  "public/libroom-page.css": 17 * 1024,
  "public/libroom-records-page.js": 17 * 1024,
  "public/libroom-auto-page.js": 16 * 1024,
  // 包含同座位多时段编辑与逐段预约结果展示。
  "public/library-seat-page.js": 64 * 1024,
  "public/library-seat-page.css": 17 * 1024,
  // 候补预约页签：与安卓共用 /waitlists，含二层 1-45 号座位选择网格与手机双列适配。
  "public/library-seat-waitlist-page.js": 30 * 1024,
  "public/library-seat-waitlist-page.css": 6 * 1024,
  "public/ui-refresh.css": 14 * 1024,
  // 由 packages/pearl-tokens 生成的「返回统一控制台」单组件样式，只含这一个按钮。
  "public/console-switch.css": 4 * 1024,
  "public/browser-check.js": 4 * 1024,
  "public/styles.css": 243 * 1024,
  "public/index.html": 44 * 1024,
  "public/assets/hgu-emblem.png": 50 * 1024
};

test("browser assets stay inside the agreed transfer-source budgets", async () => {
  for (const [path, maxBytes] of Object.entries(budgets)) {
    const { size } = await stat(path);
    assert.ok(size <= maxBytes, `${path} is ${size} bytes; budget is ${maxBytes} bytes`);
  }
});
