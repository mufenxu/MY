import test from "node:test";
import assert from "node:assert/strict";
import { createChaoxingService, normalizeChaoxingActiveList } from "../src/services/chaoxing-service.js";

const COURSES = "/mycourse/backclazzdata";
const ACTIVITIES = "/v2/apis/active/student/activelist";

function coursePayload() {
  return {
    channelList: [{
      content: { id: "200", name: "2026 秋-高等数学", course: { data: [{ id: "100", name: "高等数学", teacherfactor: "张老师" }] } }
    }]
  };
}

function createService({ activityPayload, meta = { profile: { uid: "90001", fid: "5678", name: "测试用户", school: "河北地质大学" }, connectedAt: "2026-09-01T00:00:00.000Z" } }) {
  const requests = [];
  const service = createChaoxingService({
    repository: {
      getChaoxingSession: async () => ({ jar_json: "{}" }),
      upsertChaoxingSession: async () => {},
      getChaoxingAutoSign: async () => null,
      getReminderPreference: async () => null
    },
    sensitiveJson: {
      decode: () => ({ version: 1, meta, cookies: {}, deletedCookies: {} }),
      encode: () => "{}"
    },
    readUpstreamText: async (response) => response.text(),
    fetchImpl: async (url) => {
      requests.push(String(url));
      const body = String(url).includes(COURSES) ? coursePayload() : activityPayload;
      return new Response(JSON.stringify(body), { status: 200, headers: { "content-type": "application/json" } });
    }
  });
  return { service, requests };
}

test("normalizeChaoxingActiveList 兼容活动列表的多种返回形状", () => {
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: { activeList: [{ id: "1" }] } }), [{ id: "1" }]);
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", activeList: [{ id: "2" }] }), [{ id: "2" }]);
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: { list: [{ id: "3" }] } }), [{ id: "3" }]);
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: [{ id: "4" }] }), [{ id: "4" }]);
  assert.deepEqual(normalizeChaoxingActiveList([{ id: "5" }]), [{ id: "5" }]);
});

test("normalizeChaoxingActiveList 把无活动的空结构当成空列表", () => {
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: { activeList: [] } }), []);
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: [] }), []);
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: {} }), []);
  assert.deepEqual(normalizeChaoxingActiveList({ result: "1", data: null }), []);
  assert.deepEqual(normalizeChaoxingActiveList({ result: 1 }), []);
});

test("normalizeChaoxingActiveList 不把业务失败当成空活动", () => {
  assert.equal(normalizeChaoxingActiveList({ result: "0", data: null }), null);
  assert.equal(normalizeChaoxingActiveList({ result: "-1", data: {} }), null);
  assert.equal(normalizeChaoxingActiveList({ result: "1", data: { unexpected: true } }), null);
  assert.equal(normalizeChaoxingActiveList(null), null);
});

test("活动列表请求使用会话里保存的学校 fid", async () => {
  const { service, requests } = createService({ activityPayload: { result: "1", data: { activeList: [] } } });
  const items = await service.activities("user-1", { courseId: "100", classId: "200" });
  assert.deepEqual(items, []);
  const activityUrl = new URL(requests.find((url) => url.includes(ACTIVITIES)));
  assert.equal(activityUrl.searchParams.get("fid"), "5678");
});

test("老会话没有 fid 时回退到 0，空结构仍然返回空列表", async () => {
  const { service, requests } = createService({
    activityPayload: { result: "1", data: {} },
    meta: { profile: { uid: "90001", name: "测试用户", school: "河北地质大学" }, connectedAt: "2026-09-01T00:00:00.000Z" }
  });
  assert.deepEqual(await service.activities("user-1", { courseId: "100", classId: "200" }), []);
  const activityUrl = new URL(requests.find((url) => url.includes(ACTIVITIES)));
  assert.equal(activityUrl.searchParams.get("fid"), "0");
});

test("无法识别的结构报协议变化，不把用户踢下线", async () => {
  const { service } = createService({ activityPayload: { result: "1", data: { somethingNew: [] } } });
  await assert.rejects(
    () => service.activities("user-1", { courseId: "100", classId: "200" }),
    (error) => error.code === "CHAOXING_PROTOCOL_CHANGED" && error.status === 502
  );
});

test("上游明确提示会话失效时判定为登录过期", async () => {
  const { service } = createService({ activityPayload: { result: "0", msg: "请先登录后再操作" } });
  await assert.rejects(
    () => service.activities("user-1", { courseId: "100", classId: "200" }),
    (error) => error.code === "CHAOXING_LOGIN_REQUIRED" && error.status === 409
  );
});

test("活动主键兼容 id / activeId / activePrimaryId", async () => {
  const { service } = createService({
    activityPayload: {
      result: "1",
      data: {
        activeList: [
          { activeId: "555001", otherId: 0, status: 1, name: "普通签到", type: 2 },
          { activePrimaryId: "555002", otherId: 4, status: 1, name: "位置签到", type: 2 }
        ]
      }
    }
  });
  const items = await service.activities("user-1", { courseId: "100", classId: "200" });
  assert.deepEqual(items.map((item) => item.id), ["555001", "555002"]);
});
