const BEIJING_OFFSET_MS = 8 * 60 * 60 * 1000;
const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
const SAFE_ID = /^[A-Za-z0-9_-]+$/;
const DEFAULT_MIN_LABEL = 1;
const DEFAULT_MAX_LABEL = 45;

export const LIBRARY_SEAT_WAITLIST_DEFAULT_MIN_LABEL = DEFAULT_MIN_LABEL;
export const LIBRARY_SEAT_WAITLIST_DEFAULT_MAX_LABEL = DEFAULT_MAX_LABEL;

function fail(message, code = "INVALID_LIBRARY_SEAT_WAITLIST") {
  const error = new Error(message);
  error.status = 400;
  error.code = code;
  throw error;
}

function stringValue(value, fallback = "") {
  if (value === undefined || value === null) return fallback;
  const text = String(value).trim();
  return text || fallback;
}

function validDate(value, label = "预约日期") {
  const date = stringValue(value);
  if (!DATE_PATTERN.test(date) || Number.isNaN(Date.parse(`${date}T00:00:00+08:00`))) {
    fail(`${label}格式不正确。`);
  }
  return date;
}

function safeId(value, label, code) {
  const id = stringValue(value);
  if (!id || !SAFE_ID.test(id)) fail(`${label}不正确。`, code);
  return id;
}

function safeName(value, label, maxLength) {
  const name = stringValue(value);
  if (!name || name.length > maxLength) fail(`${label}不能为空且不能超过 ${maxLength} 个字符。`);
  return name;
}

function minuteValue(value, label, code) {
  const minute = Number(value);
  if (!Number.isInteger(minute) || minute < 0 || minute > 1440) {
    fail(`${label}不正确。`, code);
  }
  return minute;
}

function labelValue(value, fallback, label) {
  const parsed = value === undefined || value === null || value === ""
    ? fallback
    : Number.isInteger(value) ? value : Number(value);
  if (!Number.isInteger(parsed) || parsed < 1 || parsed > 999) {
    fail(`${label}需为 1 至 999 的整数。`);
  }
  return parsed;
}

function seatLabelsValue(value) {
  if (value === undefined || value === null) return [];
  if (!Array.isArray(value)) {
    fail("指定座位号需为座位号数组。", "INVALID_LIBRARY_SEAT_WAITLIST_SEAT_LABELS");
  }
  const labels = value.map((item) => Number(item));
  if (labels.some((label) => !Number.isInteger(label) || label < 1 || label > 999) || new Set(labels).size !== labels.length) {
    fail("指定座位号需为 1 至 999 的不重复整数。", "INVALID_LIBRARY_SEAT_WAITLIST_SEAT_LABELS");
  }
  return labels.sort((a, b) => a - b);
}

export function normalizeLibrarySeatWaitlistInput(input = {}) {
  const venueId = safeId(input.venueId ?? input.venue_id, "场馆", "INVALID_LIBRARY_SEAT_WAITLIST_VENUE");
  const floorId = safeId(input.floorId ?? input.floor_id, "楼层", "INVALID_LIBRARY_SEAT_WAITLIST_FLOOR");
  const venueName = safeName(input.venueName ?? input.venue_name ?? input.venue?.name, "场馆名称", 80);
  const floorName = safeName(input.floorName ?? input.floor_name ?? input.floor?.name, "楼层名称", 80);
  const date = validDate(input.date, "预约日期");
  const startMinute = minuteValue(
    input.startMinute ?? input.start_minute ?? input.beginMinute,
    "开始时间",
    "INVALID_LIBRARY_SEAT_WAITLIST_START"
  );
  const endMinute = minuteValue(
    input.endMinute ?? input.end_minute,
    "结束时间",
    "INVALID_LIBRARY_SEAT_WAITLIST_END"
  );
  if (endMinute <= startMinute) {
    fail("候补预约结束时间必须晚于开始时间。", "INVALID_LIBRARY_SEAT_WAITLIST_TIME_RANGE");
  }
  if (endMinute - startMinute > 240) {
    fail("座位候补时段不能超过 4 小时。", "INVALID_LIBRARY_SEAT_WAITLIST_DURATION");
  }
  const minLabel = labelValue(input.minLabel ?? input.min_label ?? input.minSeatNo, DEFAULT_MIN_LABEL, "最小座位号");
  const maxLabel = labelValue(input.maxLabel ?? input.max_label ?? input.maxSeatNo, DEFAULT_MAX_LABEL, "最大座位号");
  const seatLabels = seatLabelsValue(input.seatLabels ?? input.seat_labels);
  if (minLabel > maxLabel) {
    fail("最小座位号不能大于最大座位号。", "INVALID_LIBRARY_SEAT_WAITLIST_LABEL_RANGE");
  }
  return {
    venueId,
    floorId,
    venueName,
    floorName,
    date,
    startMinute,
    endMinute,
    minLabel,
    maxLabel,
    seatLabels,
    enabled: input.enabled !== false
  };
}

export function librarySeatWaitlistRunInput(task = {}) {
  return normalizeLibrarySeatWaitlistInput(task);
}

function beijingInstantMs(date, minute) {
  const [year, month, day] = date.split("-").map(Number);
  const hour = Math.floor(minute / 60);
  const minuteOfHour = minute % 60;
  return Date.UTC(year, month - 1, day, hour, minuteOfHour, 0, 0) - BEIJING_OFFSET_MS;
}

function taskWindow(task) {
  const date = stringValue(task?.date || task?.reservationDate);
  const startMinute = Number(task?.startMinute ?? task?.start_minute ?? task?.beginMinute);
  const endMinute = Number(task?.endMinute ?? task?.end_minute);
  if (!DATE_PATTERN.test(date)) return null;
  if (!Number.isInteger(startMinute) || !Number.isInteger(endMinute)) return null;
  return {
    startMs: beijingInstantMs(date, startMinute),
    endMs: beijingInstantMs(date, endMinute)
  };
}

export function librarySeatWaitlistRunPlan(task, now = new Date()) {
  const enabled = Boolean(task?.enabled);
  const window = taskWindow(task);
  if (!enabled || !window) {
    return { due: false, active: false, expired: false, startMs: null, endMs: null };
  }
  const nowMs = now.getTime();
  return {
    due: nowMs < window.endMs,
    active: nowMs < window.endMs,
    expired: nowMs >= window.endMs,
    startMs: window.startMs,
    endMs: window.endMs
  };
}

export function librarySeatWaitlistNextScanDelay(tasks = [], now = new Date(), config = {}) {
  const fastMs = Math.max(1_000, Math.trunc(Number(config.fastMs) || 20_000));
  const mediumMs = Math.max(10_000, Math.trunc(Number(config.mediumMs) || 2 * 60_000));
  const slowMs = Math.max(60_000, Math.trunc(Number(config.slowMs) || 10 * 60_000));
  const hotWindowMs = Math.max(0, Math.trunc(Number(config.hotWindowMs) || 2 * 60 * 60 * 1000));
  const mediumWindowMs = Math.max(hotWindowMs, Math.trunc(Number(config.mediumWindowMs) || 24 * 60 * 60 * 1000));
  const nowMs = now.getTime();
  let delay = slowMs;
  const list = Array.isArray(tasks) ? tasks : [];
  for (const task of list) {
    const plan = librarySeatWaitlistRunPlan(task, now);
    if (!plan.due) continue;
    const beforeStartMs = plan.startMs - nowMs;
    const afterStartMs = nowMs - plan.startMs;
    let tier = slowMs;
    if (beforeStartMs <= hotWindowMs || (afterStartMs >= 0 && afterStartMs <= hotWindowMs)) {
      tier = fastMs;
    } else if (beforeStartMs <= mediumWindowMs || afterStartMs >= 0) {
      tier = mediumMs;
    }
    delay = Math.min(delay, tier);
  }
  return delay;
}

export function pickLibrarySeatWaitlistFreeSeat(
  seats = [],
  minLabel = DEFAULT_MIN_LABEL,
  maxLabel = DEFAULT_MAX_LABEL,
  selectedLabels = []
) {
  const rows = Array.isArray(seats) ? seats : [];
  const labels = new Set(Array.isArray(selectedLabels) ? selectedLabels : []);
  const candidates = rows.filter((seat) => {
    if (!seat || seat.isFree !== true) return false;
    const label = Number(seat.label);
    return Number.isInteger(label) && label >= minLabel && label <= maxLabel && (!labels.size || labels.has(label));
  });
  candidates.sort((a, b) => Number(a.label) - Number(b.label));
  return candidates[0] || null;
}

function areaList(payload) {
  if (Array.isArray(payload)) return payload;
  return Array.isArray(payload?.areas) ? payload.areas : [];
}

function minuteOfTime(text) {
  const match = String(text || "").match(/(?:^|\s)(\d{1,2}):(\d{2})/);
  return match ? Number(match[1]) * 60 + Number(match[2]) : null;
}

/** 学校「已预约/次数上限/信用」这类拒绝重试永远不会成功，要及时停机而不是空转。 */
function fatalRejection(error) {
  if (error?.code === "LIBRARY_SEAT_RATE_LIMITED") return false;
  return /预约次数|次数已达|已达.{0,4}上限|超出.{0,4}上限|信用|违约|黑名单|已被限制|暂停预约/.test(
    stringValue(error?.message)
  );
}

/** 学校尚未放号，属于正常等待，不是失败。 */
function notOpenYet(error) {
  if (error?.code === "LIBRARY_SEAT_NOT_OPEN") return true;
  return /未开放|尚未开放|暂未开放|未到.{0,6}(?:预约|开放)时间|不在.{0,6}预约时间/.test(stringValue(error?.message));
}

/**
 * 找「我的预约」里与该时段相关的记录。
 * 学校拒单很可能只是因为上一次提交其实已经成功（响应超时/重复提交），必须先对账。
 */
function matchReservation(rows, task) {
  const sameDate = (value) => String(value || "").slice(0, 10) === String(task.date || "");
  const active = (Array.isArray(rows) ? rows : []).filter((row) => row
    && sameDate(row.date)
    && ["RESERVE", "CHECK_IN", "LEAVE"].includes(String(row.status || "").toUpperCase()));
  const windowOf = (row) => ({ start: minuteOfTime(row.startTime), end: minuteOfTime(row.endTime) });
  const usable = active.filter((row) => {
    const { start, end } = windowOf(row);
    return start !== null && end !== null;
  });
  const covering = usable.find((row) => {
    const { start, end } = windowOf(row);
    return start <= task.startMinute && end >= task.endMinute;
  });
  if (covering) return { kind: "covering", row: covering };
  const overlapping = usable.find((row) => {
    const { start, end } = windowOf(row);
    return start < task.endMinute && end > task.startMinute;
  });
  return overlapping ? { kind: "overlap", row: overlapping } : null;
}

export async function scanLibrarySeatWaitlist({
  task,
  client,
  now = new Date(),
  maxAreasPerScan = 12,
  maxAttemptsPerScan = 3
} = {}) {
  const plan = librarySeatWaitlistRunPlan(task, now);
  if (!plan.due) return { status: plan.expired ? "expired" : "inactive" };

  const areasPayload = await client.listAreas({
    venueId: task.venueId,
    date: task.date,
    startMinute: task.startMinute,
    endMinute: task.endMinute,
    floorId: task.floorId,
    currentPage: 1,
    pageSize: 50
  });
  let allAreas = areaList(areasPayload).filter((area) => area && area.id);
  if (!allAreas.length && task.floorId) {
    // 学校对 floorId 的处理并不稳定，楼层参数查空时退回到整馆再按 floorId 客户端过滤。
    const fallbackPayload = await client.listAreas({
      venueId: task.venueId,
      date: task.date,
      startMinute: task.startMinute,
      endMinute: task.endMinute,
      currentPage: 1,
      pageSize: 50
    });
    allAreas = areaList(fallbackPayload).filter((area) => area && area.id);
  }
  // 学校返回的 seatFree 是整区聚合值，实测会出现「整层 seatFree 全是 0、但座位级接口仍是 FREE」，
  // 所以它只能用来排序，不能用来决定「要不要查座位」，否则永远停在“暂无释放座位”。
  const floorAreas = task.floorId
    ? allAreas.filter((area) => String(area.floorId || "") === String(task.floorId))
    : [];
  const candidates = (floorAreas.length ? floorAreas : allAreas)
    .slice()
    .sort((a, b) => Number(b.seatFree) - Number(a.seatFree))
    .slice(0, Math.max(1, Math.trunc(maxAreasPerScan) || 1));

  if (!candidates.length) {
    return { status: "listening", message: "所选楼层暂无可查询的阅览区，继续监听。" };
  }

  let attempts = 0;
  let lastConflictMessage = null;
  let scannedSeats = false;
  let reservationChecked = false;
  let reservationMatch = null;
  const attemptLimit = Math.max(1, Math.trunc(maxAttemptsPerScan) || 1);
  const lookupReservation = async () => {
    if (reservationChecked) return reservationMatch;
    reservationChecked = true;
    if (typeof client.getMyReservations !== "function") return null;
    try {
      reservationMatch = matchReservation(await client.getMyReservations(), task);
    } catch {
      reservationMatch = null;
    }
    return reservationMatch;
  };

  for (const area of candidates) {
    if (attempts >= attemptLimit) break;
    const seats = await client.getSeats({
      roomId: area.id,
      date: task.date,
      startMinute: task.startMinute,
      endMinute: task.endMinute,
      amPm: 0,
      refresh: true
    });
    scannedSeats = true;
    const freeSeat = pickLibrarySeatWaitlistFreeSeat(
      seats,
      task.minLabel,
      task.maxLabel,
      task.seatLabels ?? task.seat_labels
    );
    if (!freeSeat) continue;
    try {
      await client.submitReservation({
        seatId: freeSeat.id,
        date: task.date,
        startMinute: task.startMinute,
        endMinute: task.endMinute
      });
      return {
        status: "success",
        message: "已自动预约成功。",
        seat: {
          areaId: area.id,
          areaName: stringValue(area.name, "阅览区"),
          seatId: freeSeat.id,
          seatLabel: stringValue(freeSeat.label, freeSeat.id)
        }
      };
    } catch (error) {
      if (error?.status !== 409) throw error;
      attempts += 1;
      lastConflictMessage = error.message || "所选座位刚被他人预约，继续监听其他座位。";
      // 学校拒单不等于没约到：先核对「我的预约」，避免重复提交把自己卡在监听中。
      const existing = await lookupReservation();
      if (existing?.kind === "covering") {
        return {
          status: "success",
          message: "该时段已存在有效预约，无需重复提交。",
          seat: {
            areaId: area.id,
            areaName: stringValue(existing.row.roomName, stringValue(area.name, "阅览区")),
            seatId: stringValue(existing.row.seatId),
            seatLabel: stringValue(existing.row.seatLabel, stringValue(freeSeat.label, freeSeat.id))
          }
        };
      }
      if (existing?.kind === "overlap") {
        const start = stringValue(existing.row.startTime);
        const end = stringValue(existing.row.endTime);
        return {
          status: "failed",
          message: `该时段已有其它预约（${start} - ${end}），候补已停止，请到「我的预约」确认。`
        };
      }
      if (notOpenYet(error)) {
        return { status: "waiting", message: "学校尚未开放该时段预约，继续等待放号。" };
      }
      if (fatalRejection(error)) {
        return { status: "failed", message: `候补已停止：${lastConflictMessage}` };
      }
      continue;
    }
  }
  if (!scannedSeats) {
    return { status: "listening", message: "所选范围暂无可查询的座位，继续监听。" };
  }
  return {
    status: "listening",
    message: lastConflictMessage || "所选号段暂无空位，继续监听。"
  };
}

export function librarySeatWaitlistTimes(startMinute, endMinute) {
  const pad = (value) => String(value).padStart(2, "0");
  return {
    startTime: `${pad(Math.floor(startMinute / 60))}:${pad(startMinute % 60)}`,
    endTime: `${pad(Math.floor(endMinute / 60))}:${pad(endMinute % 60)}`
  };
}
