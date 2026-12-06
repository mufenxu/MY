import test from "node:test";
import assert from "node:assert/strict";
import {
  normalizeAutoReservationTaskInput,
  autoReservationRunPlan,
  autoReservationNextScanDelay,
  isAutoReservationDue,
  executeAutoReservationCandidates
} from "../src/lib/libroom-auto-reservation.js";

const baseInput = {
  name: "周三研讨",
  enabled: true,
  reservationDate: "2026-08-27",
  executeDate: "2026-08-25",
  executeTime: "08:30",
  candidates: [
    { areaId: 9, startTime: "09:00", endTime: "11:00" },
    { areaId: 10, startTime: "14:00", endTime: "16:00" }
  ],
  title: "个人学习",
  content: "完成课程阅读",
  mobile: "13800138000",
  open: false
};

test("normalizes an editable one-time auto-reservation task", () => {
  assert.deepEqual(
    normalizeAutoReservationTaskInput(baseInput),
    {
      name: "周三研讨",
      enabled: true,
      reservationDate: "2026-08-27",
      executeDate: "2026-08-25",
      executeTime: "08:30",
      candidates: baseInput.candidates,
      title: "个人学习",
      content: "完成课程阅读",
      mobile: "13800138000",
      open: false
    }
  );
});

test("runs at the configured execute date for a future target date", () => {
  const task = normalizeAutoReservationTaskInput(baseInput);

  assert.equal(
    isAutoReservationDue(
      task,
      new Date("2026-08-25T08:30:00+08:00")
    ),
    true
  );
  assert.equal(
    isAutoReservationDue(
      task,
      new Date("2026-08-25T08:29:59+08:00")
    ),
    false
  );
  assert.equal(
    isAutoReservationDue(
      task,
      new Date("2026-08-23T08:30:00+08:00")
    ),
    false
  );
  assert.deepEqual(
    autoReservationRunPlan(task, new Date("2026-08-25T08:30:00+08:00")),
    {
      due: true,
      state: "ready",
      reason: null,
      targetDate: "2026-08-27",
      executeDate: "2026-08-25",
      executeTime: "08:30",
      nextRunAt: null,
      runKey: "2026-08-27:2026-08-25T08:30"
    }
  );
});

test("schedules the next scan exactly at the configured Beijing run minute", () => {
  const task = normalizeAutoReservationTaskInput({
    ...baseInput,
    reservationDate: "2026-08-28",
    executeDate: "2026-08-26",
    executeTime: "07:43"
  });

  assert.equal(
    autoReservationNextScanDelay(
      [task],
      new Date("2026-08-25T23:42:58.250Z"),
      { fallbackMs: 15_000 }
    ),
    1_750
  );
  assert.equal(
    autoReservationNextScanDelay(
      [task],
      new Date("2026-08-25T23:43:00.000Z"),
      { fallbackMs: 15_000 }
    ),
    0
  );
});

test("classifies waiting, ready, invalid, and expired auto-reservation tasks", () => {
  const waitingTask = normalizeAutoReservationTaskInput({
    ...baseInput,
    reservationDate: "2026-08-28",
    executeDate: "2026-08-26",
    executeTime: "07:43"
  });

  assert.deepEqual(
    autoReservationRunPlan(waitingTask, new Date("2026-08-25T23:42:58.250Z")),
    {
      due: false,
      state: "waiting",
      reason: null,
      targetDate: "2026-08-28",
      executeDate: "2026-08-26",
      executeTime: "07:43",
      nextRunAt: "2026-08-25T23:43:00.000Z",
      runKey: "2026-08-28:2026-08-26T07:43"
    }
  );

  const readyTask = normalizeAutoReservationTaskInput(baseInput);
  assert.equal(
    autoReservationRunPlan(readyTask, new Date("2026-08-25T08:30:00+08:00")).state,
    "ready"
  );

  const invalidTask = { ...readyTask, executeDate: "2026-08-20" };
  assert.equal(
    autoReservationRunPlan(invalidTask, new Date("2026-08-24T08:30:00+08:00")).state,
    "invalid"
  );

  const expiredTask = { ...readyTask, reservationDate: "2026-08-23", executeDate: "2026-08-23" };
  const expiredPlan = autoReservationRunPlan(expiredTask, new Date("2026-08-24T08:30:00+08:00"));
  assert.equal(expiredPlan.state, "expired");
});

test("legacy tasks without execute date run when the target enters the three-day booking window", () => {
  const legacyInput = { ...baseInput };
  delete legacyInput.executeDate;
  const task = normalizeAutoReservationTaskInput(legacyInput);

  assert.equal(task.executeDate, null);
  assert.equal(isAutoReservationDue(task, new Date("2026-08-23T08:30:00+08:00")), false);
  assert.equal(isAutoReservationDue(task, new Date("2026-08-24T08:30:00+08:00")), false);
  assert.equal(isAutoReservationDue(task, new Date("2026-08-25T08:29:59+08:00")), false);
  assert.equal(isAutoReservationDue(task, new Date("2026-08-25T08:30:00+08:00")), true);
});

test("rejects execute dates outside the school booking window", () => {
  assert.throws(
    () => normalizeAutoReservationTaskInput({ ...baseInput, executeDate: "2026-08-24" }),
    { code: "AUTO_RESERVATION_EXECUTE_DATE_OUT_OF_RANGE" }
  );
  assert.throws(
    () => normalizeAutoReservationTaskInput({ ...baseInput, executeDate: "2026-08-28" }),
    { code: "AUTO_RESERVATION_EXECUTE_DATE_OUT_OF_RANGE" }
  );
});

test("moves a saved three-days-early task to the first school opening", () => {
  const task = { ...baseInput, executeDate: "2026-08-24", executeTime: "06:59" };
  const waiting = autoReservationRunPlan(task, new Date("2026-08-24T07:00:00+08:00"));
  assert.equal(waiting.due, false);
  assert.equal(waiting.nextRunAt, "2026-08-24T23:00:00.000Z");
  assert.equal(isAutoReservationDue(task, new Date("2026-08-25T07:00:00+08:00")), true);
});

test("defers a late scheduler restart to the next school opening", () => {
  const plan = autoReservationRunPlan(baseInput, new Date("2026-08-25T23:10:00+08:00"));
  assert.equal(plan.due, false);
  assert.equal(plan.nextRunAt, "2026-08-25T23:00:00.000Z");
});

test("does not run stored tasks whose execute date is outside the booking window", () => {
  assert.equal(
    isAutoReservationDue(
      { ...normalizeAutoReservationTaskInput(baseInput), executeDate: "2026-08-23" },
      new Date("2026-08-24T08:30:00+08:00")
    ),
    false
  );
});

test("retries transient candidate failures a bounded number of times", async () => {
  const task = normalizeAutoReservationTaskInput(baseInput);
  let calls = 0;

  const result = await executeAutoReservationCandidates({
    task,
    date: task.reservationDate,
    submitReservation: async () => {
      calls += 1;
      if (calls === 1) {
        const error = new Error("学校预约系统暂时不可用。");
        error.status = 502;
        throw error;
      }
      return { id: "reservation-1" };
    },
    transientRetryDelayMs: 0
  });

  assert.equal(result.status, "succeeded");
  assert.equal(calls, 2);
  assert.equal(result.attempts.length, 2);
  assert.equal(result.attempts[0].transient, true);
  assert.equal(result.attempts[0].attempt, 1);
});

test("does not retry authentication failures and pauses with an auth-required result", async () => {
  const task = normalizeAutoReservationTaskInput(baseInput);
  let calls = 0;

  const result = await executeAutoReservationCandidates({
    task,
    date: task.reservationDate,
    submitReservation: async () => {
      calls += 1;
      const error = new Error("空间预约会话已过期，请重新登录学校账号。");
      error.status = 401;
      throw error;
    },
    transientRetryDelayMs: 0
  });

  assert.equal(result.status, "auth_required");
  assert.equal(calls, 1);
  assert.equal(result.attempts.length, 1);
  assert.equal(result.attempts[0].transient, false);
});

test("tries candidates in order and continues only after a conflict", async () => {
  const attempts = [];
  const result = await executeAutoReservationCandidates({
    task: normalizeAutoReservationTaskInput(baseInput),
    date: "2026-08-24",
    submitReservation: async (candidate) => {
      attempts.push(candidate);
      if (attempts.length === 1) {
      throw Object.assign(new Error("时段已被预约"), { status: 409, details: { slotOccupied: true } });
      }
      return { id: "reservation-2" };
    }
  });

  assert.equal(result.status, "succeeded");
  assert.equal(result.candidateIndex, 1);
  assert.equal(attempts[0].areaId, 9);
  assert.equal(attempts[1].areaId, 10);
});

test("school not-open and a generic HTTP 409 never trigger another submission", async () => {
  for (const failure of [{ status: 503, code: "LIBROOM_NOT_OPEN" }, { status: 409 }]) {
    const result = await executeAutoReservationCandidates({
      task: normalizeAutoReservationTaskInput(baseInput),
      date: baseInput.reservationDate,
      transientRetryDelayMs: 0,
      submitReservation: async () => { throw Object.assign(new Error("request rejected"), failure); }
    });
    assert.equal(result.status, "failed");
    assert.equal(result.attempts.length, 1);
    assert.equal(result.attempts[0].conflict, false);
  }
});

test("never resumes during the school retry-after window or advances the candidate", async () => {
  const result = await executeAutoReservationCandidates({
    task: normalizeAutoReservationTaskInput(baseInput),
    date: baseInput.reservationDate,
    deadlineMs: Date.now() + 1_000,
    submitReservation: async () => {
      throw Object.assign(new Error("too many requests"), {
        status: 429, code: "LIBROOM_RATE_LIMITED", details: { retryAfterMs: 60_000 }
      });
    }
  });
  assert.equal(result.status, "failed");
  assert.equal(result.attempts.length, 1);
  assert.equal(result.attempts[0].retryDelayMs, undefined);
});

test("stops on a non-conflict error", async () => {
  let calls = 0;
  const result = await executeAutoReservationCandidates({
    task: normalizeAutoReservationTaskInput(baseInput),
    date: "2026-08-24",
    submitReservation: async () => {
      calls += 1;
      const error = new Error("请重新登录学校账号");
      error.status = 400;
      throw error;
    }
  });

  assert.equal(result.status, "failed");
  assert.equal(result.candidateIndex, 0);
  assert.equal(calls, 1);
});
