import { HttpError } from "./http.js";
import { createDecipheriv } from "node:crypto";

export const LIBROOM_ORIGIN = "https://libroom.hgu.edu.cn";
// CAS registers the legacy HTTP service URL; transport is upgraded to HTTPS by
// the school URL policy after CAS returns the ticket.
export const LIBROOM_SERVICE_URL = "http://libroom.hgu.edu.cn/v4/login/cas";
const LIBROOM_CONFIG_IV = "ZZWBKJ_ZHIHUAWEI";
const AUTH_ERROR_CODES = new Set([401, 403, 10001, 10002, 10003]);
export const LIBROOM_BOOKABLE_START_MINUTE = 8 * 60;
export const LIBROOM_BOOKABLE_END_MINUTE = 21 * 60 + 45;
export const LIBROOM_DEFAULT_BOOKABLE_WINDOWS = Object.freeze([{ start: "08:00", end: "21:45" }]);
const LIBROOM_FREE_WINDOW_HINT = /free|available|idle|vacant|optional|可约|可预约|空闲|剩余/iu;
const LIBROOM_BUSY_WINDOW_HINT = /reserve|reservation|reserved|order|book|booking|occupied|occupy|used|apply|appointment|record|period|times?|list|占用|已约|预约|申请|记录|时段/iu;
const LIBROOM_BUSY_EXCLUDE_HINT = /free|available|idle|vacant|open|close|rule|config|setting|可约|可预约|空闲|开放|规则|配置/iu;
const LIBROOM_TIME_FIELD_KEYS = {
  start: ["startTime", "start_time", "start", "beginTime", "begin_time", "begin", "openTime", "open_time", "startMinute", "start_minute"],
  end: ["endTime", "end_time", "end", "closeTime", "close_time", "finishTime", "finish_time", "endMinute", "end_minute"]
};

function fail(status, message, code = "LIBROOM_REQUEST_FAILED", details = null) {
  throw new HttpError(status, message, details, code);
}

function parseTime(value) {
  const match = /^(?:[01]\d|2[0-3]):[0-5]\d$/.exec(String(value || ""));
  if (!match) return null;
  const [hour, minute] = String(value).split(":").map(Number);
  return hour * 60 + minute;
}

function parseLooseTime(value) {
  if (typeof value === "number" && Number.isFinite(value)) return value >= 0 && value <= 1440 ? value : null;
  const match = /^(\d{1,2}):([0-5]\d)(?::[0-5]\d)?$/.exec(String(value || "").trim());
  if (!match) return null;
  const minutes = Number(match[1]) * 60 + Number(match[2]);
  return minutes >= 0 && minutes <= 1440 ? minutes : null;
}

function formatTime(minutes) {
  const hour = Math.floor(minutes / 60);
  const minute = minutes % 60;
  return `${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
}

function firstLooseTime(value, keys) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  for (const key of keys) {
    if (value[key] === undefined || value[key] === null) continue;
    const minutes = parseLooseTime(value[key]);
    if (minutes !== null) return minutes;
  }
  return null;
}

function normalizeTimeWindows(windows = []) {
  const normalized = windows.map((window) => {
    const start = parseLooseTime(window?.start ?? window?.startTime ?? window?.start_time);
    const end = parseLooseTime(window?.end ?? window?.endTime ?? window?.end_time);
    return start !== null && end !== null && end > start ? { start, end } : null;
  }).filter(Boolean).sort((a, b) => a.start - b.start || a.end - b.end);
  const merged = [];
  for (const window of normalized) {
    const last = merged.at(-1);
    if (last && window.start <= last.end) {
      last.end = Math.max(last.end, window.end);
    } else {
      merged.push({ ...window });
    }
  }
  return merged.map((window) => ({ start: formatTime(window.start), end: formatTime(window.end) }));
}

function parseTimestampMinute(value, { roundEnd = false } = {}) {
  const match = /(?:^|\s)(\d{1,2}):([0-5]\d)(?::([0-5]\d))?/.exec(String(value || "").trim());
  if (!match) return null;
  const minutes = Number(match[1]) * 60 + Number(match[2]);
  if (minutes < 0 || minutes > 1440) return null;
  if (roundEnd && Number(match[3] || 0) > 0) return Math.min(1440, minutes + 1);
  return minutes;
}

function minutesWindow(start, end) {
  return start !== null && end !== null && end > start ? { start: formatTime(start), end: formatTime(end) } : null;
}

function officialAxisBaseWindows(info, fallback) {
  const start = parseTimestampMinute(info?.start_timestamp)
    ?? parseLooseTime(info?.start_num ?? info?.begin_num ?? info?.start_time ?? info?.startTime);
  const end = parseTimestampMinute(info?.end_timestamp, { roundEnd: true })
    ?? parseLooseTime(info?.end_num ?? info?.end_time ?? info?.endTime);
  const window = minutesWindow(start, end);
  return window ? [window] : fallback;
}

function officialAxisBusyWindow(period) {
  const start = parseTimestampMinute(period?.begin_timestamp ?? period?.start_timestamp)
    ?? parseLooseTime(period?.begin_num ?? period?.start_num ?? period?.start_time ?? period?.begin_time ?? period?.startTime);
  const end = parseTimestampMinute(period?.end_timestamp, { roundEnd: true })
    ?? parseLooseTime(period?.end_num ?? period?.end_time ?? period?.endTime);
  return minutesWindow(start, end);
}

function isTruthyFlag(value) {
  return value === true || value === 1 || String(value).trim().toLowerCase() === "1" || String(value).trim().toLowerCase() === "true";
}

function summarizeLibroomAxisAvailability(raw, { date = "", bookableWindows = LIBROOM_DEFAULT_BOOKABLE_WINDOWS } = {}) {
  const list = Array.isArray(raw?.axis?.list) ? raw.axis.list : null;
  if (!list) return null;

  const targetDate = String(date || "").trim();
  const entry = targetDate ? list.find((item) => String(item?.date || "") === targetDate) : (list.length === 1 ? list[0] : null);
  if (!entry) {
    return {
      freeWindows: [],
      busyWindows: [],
      source: "unrecognized",
      detail: targetDate
        ? "学校接口未返回目标日期的空间占用轴，请以官网查询结果为准。"
        : "学校接口返回多个日期的空间占用轴，但未指定目标日期，请以官网查询结果为准。",
      raw
    };
  }

  const info = entry.info && typeof entry.info === "object" ? entry.info : entry;
  const baseWindows = officialAxisBaseWindows(info, bookableWindows);
  const busyWindows = isTruthyFlag(info.fully_booked)
    ? normalizeTimeWindows(baseWindows)
    : normalizeTimeWindows((Array.isArray(info.list) ? info.list : []).map(officialAxisBusyWindow).filter(Boolean));

  return {
    freeWindows: subtractBusyWindows(baseWindows, busyWindows),
    busyWindows,
    source: "official-axis",
    detail: "根据学校接口返回的目标日期占用轴计算空闲时段。",
    raw
  };
}

function isOfficialSpaceListRecord(raw) {
  return Boolean(raw && typeof raw === "object" && !Array.isArray(raw) && (
    raw.id !== undefined
    || raw.areaId !== undefined
    || raw.area_id !== undefined
    || raw.name !== undefined
    || raw.nameMerge !== undefined
  ));
}

function officialPeriodDate(period) {
  const text = String(period?.begin_timestamp ?? period?.start_timestamp ?? period?.end_timestamp ?? "").trim();
  const match = /^(\d{4}-\d{2}-\d{2})\s+/.exec(text);
  return match?.[1] || "";
}

function summarizeLibroomListAvailability(raw, { date = "", bookableWindows = LIBROOM_DEFAULT_BOOKABLE_WINDOWS } = {}) {
  const periods = Array.isArray(raw?.date) ? raw.date : null;
  if (!periods || !isOfficialSpaceListRecord(raw)) return null;

  const targetDate = String(date || "").trim();
  const periodObjects = periods.filter((period) => period && typeof period === "object" && !Array.isArray(period));
  if (periods.length > 0 && periodObjects.length === 0) return null;

  const baseWindows = officialAxisBaseWindows(raw, bookableWindows);
  const busyWindows = normalizeTimeWindows(periodObjects
    .filter((period) => {
      const periodDate = officialPeriodDate(period);
      return !targetDate || !periodDate || periodDate === targetDate;
    })
    .map(officialAxisBusyWindow)
    .filter(Boolean));

  return {
    freeWindows: subtractBusyWindows(baseWindows, busyWindows),
    busyWindows,
    source: "official-list-date",
    detail: "根据学校空间列表返回的占用时段计算空闲时段。",
    raw
  };
}

function collectAvailabilityWindows(value, path = "", result = { free: [], busy: [] }, seen = new Set()) {
  if (!value || typeof value !== "object" || seen.has(value)) return result;
  seen.add(value);
  if (Array.isArray(value)) {
    value.forEach((item, index) => collectAvailabilityWindows(item, `${path}.${index}`, result, seen));
    return result;
  }

  const start = firstLooseTime(value, LIBROOM_TIME_FIELD_KEYS.start);
  const end = firstLooseTime(value, LIBROOM_TIME_FIELD_KEYS.end);
  if (start !== null && end !== null && end > start) {
    const text = path.toLowerCase();
    const window = { start: formatTime(start), end: formatTime(end) };
    if (LIBROOM_FREE_WINDOW_HINT.test(text)) {
      result.free.push(window);
    } else if (LIBROOM_BUSY_WINDOW_HINT.test(text) && !LIBROOM_BUSY_EXCLUDE_HINT.test(text)) {
      result.busy.push(window);
    }
  }

  for (const [key, item] of Object.entries(value)) {
    collectAvailabilityWindows(item, path ? `${path}.${key}` : key, result, seen);
  }
  return result;
}

function subtractBusyWindows(baseWindows, busyWindows) {
  let free = normalizeTimeWindows(baseWindows).map((window) => ({
    start: parseLooseTime(window.start),
    end: parseLooseTime(window.end)
  }));
  for (const busy of normalizeTimeWindows(busyWindows)) {
    const busyStart = parseLooseTime(busy.start);
    const busyEnd = parseLooseTime(busy.end);
    if (busyStart === null || busyEnd === null) continue;
    free = free.flatMap((window) => {
      if (busyEnd <= window.start || busyStart >= window.end) return [window];
      return [
        busyStart > window.start ? { start: window.start, end: busyStart } : null,
        busyEnd < window.end ? { start: busyEnd, end: window.end } : null
      ].filter(Boolean);
    });
  }
  return normalizeTimeWindows(free);
}

export function summarizeLibroomAvailability(raw, { bookableWindows = LIBROOM_DEFAULT_BOOKABLE_WINDOWS, date = "" } = {}) {
  const axisAvailability = summarizeLibroomAxisAvailability(raw, { date, bookableWindows });
  if (axisAvailability) return axisAvailability;

  const listAvailability = summarizeLibroomListAvailability(raw, { date, bookableWindows });
  if (listAvailability) return listAvailability;

  const collected = collectAvailabilityWindows(raw);
  const explicitFreeWindows = normalizeTimeWindows(collected.free);
  const busyWindows = normalizeTimeWindows(collected.busy);
  if (explicitFreeWindows.length) {
    return {
      freeWindows: explicitFreeWindows,
      busyWindows,
      source: "upstream-free",
      detail: "学校接口返回了可识别的空闲时段。",
      raw
    };
  }
  if (busyWindows.length) {
    return {
      freeWindows: subtractBusyWindows(bookableWindows, busyWindows),
      busyWindows,
      source: "derived-from-busy",
      detail: "根据学校接口返回的占用时段计算空闲时段。",
      raw
    };
  }
  return {
    freeWindows: [],
    busyWindows: [],
    source: "unrecognized",
    detail: "学校接口未返回可识别的空闲或占用时段，请以官网查询结果为准。",
    raw
  };
}

// 判断目标时段是否完整空闲。改期预检可传入 excludeWindow 排除自身预约占用的时段，
// 因为该预约会在改期流程中被先取消、再重新创建。
export function libroomAvailabilityCovers(availability, { startTime, endTime, excludeWindow = null } = {}) {
  const start = parseLooseTime(startTime);
  const end = parseLooseTime(endTime);
  if (start === null || end === null || end <= start) return false;

  const toMinutes = (windows) => (Array.isArray(windows) ? windows : [])
    .map((window) => ({ start: parseLooseTime(window?.start), end: parseLooseTime(window?.end) }))
    .filter((window) => window.start !== null && window.end !== null && window.end > window.start);

  const free = toMinutes(normalizeTimeWindows(availability?.freeWindows || []));
  const busy = toMinutes(normalizeTimeWindows(availability?.busyWindows || []));
  const self = toMinutes(normalizeTimeWindows(excludeWindow ? [excludeWindow] : []));

  // 占用轴会合并相邻预约，按区间扣除自身部分，保留前后他人的占用。
  const selfBusy = busy.flatMap((window) => self.map((own) => ({
    start: Math.max(window.start, own.start),
    end: Math.min(window.end, own.end)
  }))).filter((window) => window.end > window.start);
  const blocking = toMinutes(subtractBusyWindows(busy, self))
    .some((window) => window.start < end && window.end > start);
  if (blocking) return false;

  let covered = start;
  for (const window of [...free, ...selfBusy].sort((a, b) => a.start - b.start)) {
    if (window.start > covered) break;
    covered = Math.max(covered, window.end);
    if (covered >= end) return true;
  }
  return false;
}

// 学校预约时段按 Asia/Shanghai 计算。改期会先取消原预约，因此目标时段必须尚未开始，
// 否则取消成功、重建必然被学校拒绝，用户会白白丢失原预约。
export function libroomIsFutureSlot({ date, startTime, now = new Date() } = {}) {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Shanghai",
    hourCycle: "h23",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit"
  }).formatToParts(now).reduce((accumulator, part) => ({ ...accumulator, [part.type]: part.value }), {});
  const today = `${parts.year}-${parts.month}-${parts.day}`;
  const targetDate = String(date || "").trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(targetDate)) return false;
  const start = parseLooseTime(startTime);
  if (start === null) return false;
  if (targetDate > today) return true;
  if (targetDate < today) return false;
  const nowMinutes = Number(parts.hour) * 60 + Number(parts.minute);
  return start > nowMinutes;
}

function localDate(now) {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Shanghai",
    year: "numeric",
    month: "2-digit",
    day: "2-digit"
  }).format(now);
}

function libroomConfigKey(now = new Date()) {
  const date = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Shanghai",
    year: "numeric",
    month: "2-digit",
    day: "2-digit"
  }).format(now).replaceAll("-", "");
  return `${date}${date.split("").reverse().join("")}`;
}

export function decryptLibroomConfigPayload(value, { now = new Date() } = {}) {
  const encrypted = String(value || "");
  if (!encrypted) return null;
  try {
    const decipher = createDecipheriv("aes-128-cbc", Buffer.from(libroomConfigKey(now), "utf8"), Buffer.from(LIBROOM_CONFIG_IV, "utf8"));
    const decrypted = Buffer.concat([decipher.update(encrypted, "base64"), decipher.final()]).toString("utf8");
    return JSON.parse(decrypted);
  } catch {
    return null;
  }
}

export function libroomCasLoginOptionsFromConfig(config = {}) {
  const casUrl = String(config?.cas_url || "");
  if (!casUrl) return { loginBaseUrl: `${new URL("/cas/login", "https://cas.hgu.edu.cn").href}`, serviceUrl: LIBROOM_SERVICE_URL };
  const parsed = new URL(casUrl);
  const serviceUrl = parsed.searchParams.get("service") || LIBROOM_SERVICE_URL;
  return { loginBaseUrl: parsed.href, serviceUrl };
}

function dateDelta(date, today) {
  const start = Date.parse(`${today}T00:00:00+08:00`);
  const target = Date.parse(`${date}T00:00:00+08:00`);
  return Number.isFinite(start) && Number.isFinite(target) ? Math.round((target - start) / 86_400_000) : NaN;
}

export function libroomBookingPolicy(space = {}) {
  const minPeople = Number(space.minPerson);
  const maxPeople = Number(space.maxPerson);
  if (!Number.isInteger(minPeople) || minPeople < 1 || !Number.isInteger(maxPeople) || maxPeople < minPeople) return null;
  const conference = maxPeople > 10;
  return {
    minPeople,
    maxPeople,
    minMinutes: Number(space.minTime) || 60,
    maxMinutes: Number(space.maxTime) || (maxPeople === 1 || conference ? 240 : 120),
    advanceDays: conference ? 30 : 3,
    requiresOfficial: conference || Number(space.earlierPeriods || 0) !== 0 || Number(space.readonlyTitle || 0) === 1
  };
}

export function normalizeLibroomParticipants(value = []) {
  const participants = [...new Set((Array.isArray(value) ? value : String(value).split(/[,，\s]+/))
    .map((item) => String(item).trim()).filter(Boolean))];
  if (participants.length > 24 || participants.some((id) => !/^[a-zA-Z0-9_-]{1,32}$/.test(id))) {
    fail(400, "请填写有效的参与成员学号。", "INVALID_RESERVATION_SPACE");
  }
  return participants;
}

export function normalizeReservationInput(input = {}, { now = new Date(), policy = null, preliminary = false } = {}) {
  const areaId = Number(input.areaId ?? input.area_id);
  const date = String(input.date || input.start_date || "").trim();
  const startTime = String(input.startTime || input.start_time || "").trim();
  const endTime = String(input.endTime || input.end_time || "").trim();
  const title = String(input.title || "").trim();
  const content = String(input.content || "").trim();
  const mobile = String(input.mobile || input.phone || "").trim();
  const start = parseTime(startTime);
  const end = parseTime(endTime);

  if (!Number.isInteger(areaId) || areaId <= 0) fail(400, "预约空间不正确。", "INVALID_RESERVATION_SPACE");
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || Number.isNaN(Date.parse(`${date}T00:00:00+08:00`))) {
    fail(400, "预约日期格式不正确。", "INVALID_RESERVATION_DATE");
  }
  const delta = dateDelta(date, localDate(now));
  const advanceDays = preliminary ? 30 : (policy?.advanceDays ?? 3);
  if (!Number.isInteger(delta) || delta < 0 || delta > advanceDays) {
    fail(400, `预约日期必须在未来 ${advanceDays} 天内（含今天）。`, "RESERVATION_DATE_OUT_OF_RANGE");
  }
  if (start === null || end === null || end <= start) fail(400, "预约时间不正确。", "INVALID_RESERVATION_TIME");
  if (start < LIBROOM_BOOKABLE_START_MINUTE || end > LIBROOM_BOOKABLE_END_MINUTE) {
    fail(400, "可预约时间为 08:00 至 21:45。", "RESERVATION_TIME_OUT_OF_RANGE");
  }
  const minMinutes = policy?.minMinutes ?? 60;
  const maxMinutes = policy?.maxMinutes ?? 240;
  if (end - start < minMinutes || end - start > maxMinutes) {
    const message = policy ? `该空间的预约时长需为 ${minMinutes} 至 ${maxMinutes} 分钟。` : "预约时长需为 1 至 4 小时。";
    fail(400, message, "INVALID_RESERVATION_DURATION");
  }
  if (policy?.requiresOfficial) {
    fail(400, "该空间需要在学校预约系统完成申请，请打开官方预约系统。", "INVALID_RESERVATION_SPACE");
  }
  const participants = normalizeLibroomParticipants(input.participants ?? input.team);
  if (policy && (participants.length + 1 < policy.minPeople || participants.length + 1 > policy.maxPeople)) {
    fail(400, `该空间需要 ${policy.minPeople} 至 ${policy.maxPeople} 人（含申请人）。`, "INVALID_RESERVATION_SPACE");
  }
  if (!title) fail(400, "请填写申请主题。", "RESERVATION_TITLE_REQUIRED");
  if (!content) fail(400, "请填写申请内容。", "RESERVATION_CONTENT_REQUIRED");
  if (!/^\d{11}$/.test(mobile)) fail(400, "联系电话格式不正确。", "INVALID_RESERVATION_MOBILE");

  return {
    date,
    startTime,
    endTime,
    ...(participants.length ? { participants } : {}),
    payload: {
      area_id: areaId,
      start_date: date,
      end_date: date,
      title,
      title_id: String(input.titleId || input.title_id || ""),
      content,
      open: input.open === true || input.open === 0 || input.isPublic === true || input.isPublic === 0 ? 0 : 1,
      team: "",
      mobile,
      time: [{ start_time: startTime, end_time: endTime }],
      file: input.file ?? null
    }
  };
}

function responseData(payload) {
  return payload && typeof payload.data === "object" && payload.data !== null ? payload.data : payload?.data ?? payload;
}

function upstreamMessage(payload, fallback) {
  return String(payload?.message || payload?.msg || payload?.error || fallback);
}

// 学校系统把各种失败都包成「操作失败」，直接透给用户没有信息量。
// 这类泛化文案换成能指导下一步动作的提示。
const GENERIC_UPSTREAM_MESSAGE = /^(操作失败|请求失败|系统繁忙|系统异常|失败|error|failed|error occurred)$/i;
const OCCUPIED_SLOT_MESSAGE = /(?:空间|研讨间|时段)(?:已(?:经)?被(?:预约|占用)|已占用|冲突)|已被他人(?:预约|占用)/;

function exchangeFailureMessage(payload, fallback) {
  const message = upstreamMessage(payload, "").trim();
  return message && !GENERIC_UPSTREAM_MESSAGE.test(message) ? message : fallback;
}

function firstString(value, keys, fallback = "") {
  if (!value || typeof value !== "object") return fallback;
  for (const key of keys) {
    const raw = value[key];
    if (raw === undefined || raw === null) continue;
    const text = String(raw).trim();
    if (text) return text;
  }
  return fallback;
}

function officialRecordDateTime(value) {
  const text = String(value || "").trim();
  const timestamp = /^(\d{4}-\d{2}-\d{2})\s+(\d{1,2}:[0-5]\d)(?::[0-5]\d)?$/.exec(text);
  if (timestamp) {
    const minutes = parseLooseTime(timestamp[2]);
    return { date: timestamp[1], time: minutes === null ? timestamp[2] : formatTime(minutes) };
  }
  const minutes = parseLooseTime(text);
  return { date: "", time: minutes === null ? "" : formatTime(minutes) };
}

function officialRecordShowTime(value) {
  const match = /^(\d{4}-\d{2}-\d{2})\s+(\d{1,2}:[0-5]\d)(?::[0-5]\d)?-(\d{1,2}:[0-5]\d)(?::[0-5]\d)?$/.exec(String(value || "").trim());
  if (!match) return { date: "", startTime: "", endTime: "" };
  const start = parseLooseTime(match[2]);
  const end = parseLooseTime(match[3]);
  return {
    date: match[1],
    startTime: start === null ? match[2] : formatTime(start),
    endTime: end === null ? match[3] : formatTime(end)
  };
}

function activeOfficialReservation(record, statusText) {
  const text = String(statusText || "").trim();
  if (/已使用|取消|违约|结束|过期/.test(text)) return false;
  if (/预约成功|待|生效/.test(text)) return true;
  if (record?.cancel_ok !== undefined || record?.cancelOk !== undefined) {
    return isTruthyFlag(record.cancel_ok ?? record.cancelOk);
  }
  return false;
}

// 官方 H5 对研讨间「使用中」记录给出的操作是「结束使用」而不是「取消」；状态码取自 /v4/seminar/books 的 status。
const LIBROOM_IN_PROGRESS_STATUS_CODES = new Set(["3", "11", "12", "33"]);

function officialReservationStatusCode(record) {
  return firstString(record, ["status", "status_code", "statusCode"]);
}

function officialReservationInUse(record) {
  return LIBROOM_IN_PROGRESS_STATUS_CODES.has(officialReservationStatusCode(record));
}

export function normalizeLibroomMyReservationRecord(record, { activeOnly = true, spaces = [] } = {}) {
  if (!record || typeof record !== "object" || Array.isArray(record)) return null;
  const statusText = firstString(record, ["statusText", "status_text", "status_name", "statusName", "status"]);
  const statusCode = officialReservationStatusCode(record);
  const canCancel = record.cancel_ok !== undefined || record.cancelOk !== undefined
    ? isTruthyFlag(record.cancel_ok ?? record.cancelOk)
    : activeOfficialReservation(record, statusText);
  const canEndUse = officialReservationInUse(record);
  const canReschedule = canCancel && !canEndUse;
  if (activeOnly && !canCancel && !canEndUse) return null;

  const begin = officialRecordDateTime(firstString(record, ["begin_time", "beginTime", "start_time", "startTime"]));
  const end = officialRecordDateTime(firstString(record, ["end_time", "endTime", "finish_time", "finishTime"]));
  const show = officialRecordShowTime(firstString(record, ["show_time", "showTime"]));
  const spaceName = firstString(record, ["spaceName", "nameMerge", "space_name", "areaName", "area_name", "room_name", "name"]);
  let spaceId = Number(record.area_id ?? record.areaId ?? record.space_id ?? record.spaceId ?? record.seminar_id ?? record.seminarId ?? 0);
  if ((!Number.isInteger(spaceId) || spaceId <= 0) && spaceName) {
    // 官方预约记录缺少空间 ID；只用空间列表中唯一且完全一致的完整名称补齐。
    const matchedIds = new Set(spaces
      .filter((space) => firstString(space, ["nameMerge", "spaceName", "space_name", "areaName", "area_name", "room_name", "name"]) === spaceName)
      .map((space) => Number(space.id ?? space.area_id ?? space.areaId))
      .filter((id) => Number.isInteger(id) && id > 0));
    spaceId = matchedIds.size === 1 ? [...matchedIds][0] : 0;
  }

  return {
    id: firstString(record, ["id", "order_id", "orderId", "book_id", "bookId"]),
    spaceId: Number.isInteger(spaceId) && spaceId > 0 ? spaceId : 0,
    spaceName: spaceName || "研讨间",
    date: firstString(record, ["date", "order_date", "reserve_date"], begin.date || end.date || show.date),
    startTime: begin.time || show.startTime,
    endTime: end.time || show.endTime,
    title: firstString(record, ["title", "subject"], "个人预约研讨"),
    statusText: statusText || "预约成功",
    statusCode,
    canCancel,
    canEndUse,
    canReschedule,
    createdAt: firstString(record, ["createdAt", "created_at", "create_time"])
  };
}

export function libroomCasFromCallback(value) {
  try {
    const url = new URL(String(value || ""));
    const match = url.hash.match(/[?&]cas=([^&]+)/i);
    return match ? decodeURIComponent(match[1]) : "";
  } catch {
    return "";
  }
}

export function libroomCasFromCallbackResult({ finalUrl = "", location = "", baseUrl = LIBROOM_ORIGIN } = {}) {
  const fromFinalUrl = libroomCasFromCallback(finalUrl);
  if (fromFinalUrl) return fromFinalUrl;
  if (!location) return "";
  try {
    return libroomCasFromCallback(new URL(location, baseUrl).href);
  } catch {
    return "";
  }
}

function simpleCallbackRedirect(text, baseUrl) {
  const source = String(text || "");
  const match = source.match(/location\.replace\(["']([^"']+)/)
    || source.match(/window\.location(?:\.href)?\s*=\s*["']([^"']+)/)
    || source.match(/locationUrl\s*=\s*["']([^"']+)["']/);
  if (!match) return "";
  try {
    return new URL(match[1], baseUrl).href;
  } catch {
    return "";
  }
}

export async function resolveLibroomCasCallback(startUrl, { requestImpl, maxRedirects = 6 } = {}) {
  if (typeof requestImpl !== "function") return libroomCasFromCallback(startUrl);
  let currentUrl = String(startUrl || "");
  for (let attempt = 0; attempt <= maxRedirects; attempt += 1) {
    const currentCas = libroomCasFromCallback(currentUrl);
    if (currentCas) return currentCas;
    const result = await requestImpl(currentUrl);
    const fromResult = libroomCasFromCallbackResult({
      finalUrl: result?.finalUrl || currentUrl,
      location: result?.location || "",
      baseUrl: currentUrl
    });
    if (fromResult) return fromResult;
    let location = "";
    try {
      location = result?.location ? new URL(result.location, currentUrl).href : "";
    } catch {
      location = "";
    }
    const nextUrl = location || simpleCallbackRedirect(result?.text, currentUrl);
    if (!nextUrl) return "";
    currentUrl = nextUrl;
  }
  return "";
}

export function libroomRequiresCasTicket(finalUrl) {
  return !libroomCasFromCallback(finalUrl);
}

export function clearLibroomLastError(meta = {}) {
  meta.libroom ||= {};
  meta.libroom.lastError = null;
  return meta;
}

export function createLibroomClient({
  token = "",
  getMemberToken,
  requestImpl,
  fetchImpl = fetch,
  baseUrl = LIBROOM_ORIGIN,
  timeoutMs = 15_000
} = {}) {
  let currentToken = String(token || "");

  async function defaultRequestImpl(pathname, data, { token: memberToken, onDispatch, timeoutMs: requestTimeoutMs }) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), requestTimeoutMs);
    try {
      onDispatch?.();
      const response = await fetchImpl(`${String(baseUrl).replace(/\/+$/, "")}${pathname}`, {
        method: "POST",
        headers: {
          accept: "application/json",
          "content-type": "application/json;charset=UTF-8",
          Authorization: `bearer${memberToken}`
        },
        body: JSON.stringify(data || {}),
        signal: controller.signal
      });
      const payload = await response.json().catch(() => ({}));
      const retryAfter = response.headers?.get("retry-after");
      const retryAfterMs = retryAfter ? Math.max(0, Number.isFinite(Number(retryAfter))
        ? Number(retryAfter) * 1000 : Date.parse(retryAfter) - Date.now()) : 0;
      return { payload, status: response.status, ok: response.ok, retryAfterMs };
    } finally {
      clearTimeout(timer);
    }
  }

  async function request(pathname, data = {}, { retry = true, onDispatch, timeoutMs: requestTimeoutMs = timeoutMs } = {}) {
    if (!currentToken) {
      if (typeof getMemberToken !== "function") fail(401, "空间预约会话未连接，请先登录学校账号。", "LIBROOM_AUTH_REQUIRED");
      currentToken = String(await getMemberToken() || "");
      if (!currentToken) fail(401, "空间预约会话已过期，请重新登录学校账号。", "LIBROOM_AUTH_EXPIRED");
    }
    const submitting = ["/v4/seminar/confirm", "/v4/seminar/submit"].includes(pathname);
    let dispatched = false;
    let rawResult;
    try {
      rawResult = await (requestImpl || defaultRequestImpl)(pathname, data || {}, {
        token: currentToken, baseUrl, timeoutMs: Math.min(timeoutMs, requestTimeoutMs),
        onDispatch: () => { dispatched = true; onDispatch?.(); }
      });
    } catch (error) {
      if (submitting && dispatched) error.libroomSubmissionUnknown = true;
      throw error;
    }
    const payload = rawResult && Object.hasOwn(rawResult, "payload") ? rawResult.payload : rawResult;
    const statusCode = Number(rawResult?.status || 200);
    const responseOk = rawResult?.ok !== undefined ? Boolean(rawResult.ok) : statusCode >= 200 && statusCode < 300;

    const code = Number(payload?.code);
    const authError = !responseOk && [401, 403].includes(statusCode) || AUTH_ERROR_CODES.has(code);
    if (authError && retry && typeof getMemberToken === "function") {
      currentToken = String(await getMemberToken() || "");
      if (!currentToken) fail(401, "空间预约会话已过期，请重新登录学校账号。", "LIBROOM_AUTH_EXPIRED");
      return request(pathname, data, { retry: false, onDispatch, timeoutMs: requestTimeoutMs });
    }
    if (!responseOk) {
      const message = upstreamMessage(payload, `空间预约系统返回 HTTP ${statusCode || 502}。`);
      const error = new HttpError(statusCode || 502, message, {
        retryAfterMs: Number(rawResult?.retryAfterMs) || 0,
        ...(statusCode === 409 && OCCUPIED_SLOT_MESSAGE.test(message) ? { slotOccupied: true } : {})
      }, "LIBROOM_UPSTREAM_HTTP");
      if (submitting && statusCode >= 500) error.libroomSubmissionUnknown = true;
      throw error;
    }
    if (authError) fail(401, upstreamMessage(payload, "空间预约会话已过期，请重新登录学校账号。"), "LIBROOM_AUTH_EXPIRED");
    if (payload && payload.code !== undefined && code !== 0) {
      const message = upstreamMessage(payload, "空间预约系统拒绝了请求。");
      if (/尚未开放|未开放|未到.*(?:预约|开放)|还未.*(?:预约|开放)/.test(message)) fail(503, message, "LIBROOM_NOT_OPEN", { retryAfterMs: Number(rawResult?.retryAfterMs) || 0 });
      if (/频繁|限流|太快/.test(message)) fail(429, message, "LIBROOM_RATE_LIMITED", { retryAfterMs: Number(rawResult?.retryAfterMs) || 1000 });
      if (/繁忙|稍后.*(?:再试|重试)|拥挤|(?:提交)?预约(?:请求)?人数(?:过多|太多)/.test(message)) fail(503, message, "LIBROOM_BUSY", { retryAfterMs: Number(rawResult?.retryAfterMs) || 0 });
      const status = code === 20001 || /已被|占用|已.*预约|时段.*冲突|无可用/.test(message) ? 409 : 502;
      fail(status, message, "LIBROOM_UPSTREAM_REJECTED",
        OCCUPIED_SLOT_MESSAGE.test(message) ? { slotOccupied: true } : null);
    }
    if (submitting && payload?.code === undefined) {
      const error = new HttpError(502, "学校未返回明确的预约结果，请核对我的预约。", null, "LIBROOM_SUBMISSION_UNKNOWN");
      error.libroomSubmissionUnknown = true;
      throw error;
    }
    return responseData(payload);
  }

  async function prepareReservation(areaId, options = {}) {
    const seminar = await request("/v4/seminar/seminar", { id: Number(areaId) }, { timeoutMs: options.timeoutMs });
    const detail = seminar?.detail ?? seminar?.data?.detail ?? seminar?.data ?? seminar ?? {};
    const earlierPeriods = Number(detail.earlierPeriods ?? 0);
    const endpoint = earlierPeriods === 0 ? "/v4/seminar/confirm" : "/v4/seminar/submit";
    const policy = libroomBookingPolicy(detail);
    return { areaId: Number(areaId), endpoint, ...(policy ? { policy } : {}) };
  }

  async function prepareSubmission(input, options = {}) {
    const deadline = options.timeoutMs == null ? Infinity : Date.now() + options.timeoutMs;
    const remainingTimeout = () => {
      const remaining = deadline - Date.now();
      if (remaining <= 0) fail(408, "预约准备超时，请稍后重试。", "LIBROOM_WINDOW_ENDED");
      return Number.isFinite(remaining) ? remaining : undefined;
    };
    const preliminary = normalizeReservationInput(input, { ...options, preliminary: true });
    const prepared = options.prepared?.areaId === preliminary.payload.area_id
      ? options.prepared : await prepareReservation(preliminary.payload.area_id, { timeoutMs: remainingTimeout() });
    const normalized = normalizeReservationInput(input, { ...options, policy: prepared.policy });
    if (normalized.participants?.length) {
      const members = [];
      for (const studentId of normalized.participants) {
        const member = await request("/v4/seminar/group", {
          area_id: normalized.payload.area_id,
          member_id: studentId,
          begin_time: `${normalized.date} ${normalized.startTime}`,
          finish_time: `${normalized.date} ${normalized.endTime}`
        }, { timeoutMs: remainingTimeout() });
        if (!/^[a-zA-Z0-9_-]{1,32}$/.test(String(member?.id ?? ""))) {
          fail(400, "学校未确认参与成员，请核对学号。", "INVALID_RESERVATION_SPACE");
        }
        members.push(String(member.id));
      }
      const distinct = [...new Set(members)];
      if (distinct.length !== members.length) fail(400, "参与成员不能重复。", "INVALID_RESERVATION_SPACE");
      normalized.payload.team = distinct.join(",");
    }
    return { ...normalized, endpoint: prepared.endpoint };
  }

  async function submitReservation(input, options = {}) {
    const normalized = options.submission ?? await prepareSubmission(input, options);
    return request(normalized.endpoint, normalized.payload, { onDispatch: options.onDispatch, timeoutMs: options.timeoutMs });
  }

  async function listSpaces(data = {}) {
    const requestData = {
      premises: data.premises || [],
      members: data.members || "",
      date: data.date || "",
      floor: data.floor || [],
      category: data.category || [],
      room: data.room || "",
      name: data.name || "",
      boutique: data.boutique || [],
      start_time: data.start_time || "",
      end_time: data.end_time || ""
    };
    const first = await request("/v4/seminar/list", { ...requestData, page: Number(data.page || 1) });
    if (Array.isArray(first)) return first;
    const items = Array.isArray(first?.data) ? [...first.data] : [];
    const lastPage = Math.min(20, Math.max(1, Number(first?.last_page || first?.lastPage || 1)));
    for (let page = 2; page <= lastPage; page += 1) {
      const next = await request("/v4/seminar/list", { ...requestData, page });
      if (Array.isArray(next?.data)) items.push(...next.data);
    }
    return items;
  }

  async function getMyReservations(data = {}) {
    const result = await request("/v4/seminar/books", {
      ...data,
      type: String(data.type || "1"),
      page: Number(data.page || 1),
      limit: Number(data.limit || 10)
    });
    if (Array.isArray(result)) return result;
    if (Array.isArray(result?.data)) return result.data;
    if (Array.isArray(result?.list)) return result.list;
    if (Array.isArray(result?.rows)) return result.rows;
    return [];
  }

  // 学校 H5 的「取消预约」是 POST /v4/seminar/cancel 且只提交 { id }；
  // /v4/order/cancel 未出现在官方前端，只在 /v4/seminar/cancel 返回 404 时兜底。
  async function cancelReservation(id) {
    const orderId = String(id || "").trim();
    if (!orderId) fail(400, "预约记录标识不正确。", "INVALID_RESERVATION_ID");
    try {
      return await request("/v4/seminar/cancel", { id: orderId });
    } catch (err) {
      if (!(err instanceof HttpError) || err.status !== 404) throw err;
      return request("/v4/order/cancel", { id: orderId, order_id: orderId });
    }
  }

  // 官方 H5 的「结束使用」对应 /v4/seminar/leave，与「取消预约」/v4/seminar/cancel 是两个不同动作。
  async function endReservation(id) {
    const orderId = String(id || "").trim();
    if (!orderId) fail(400, "预约记录标识不正确。", "INVALID_RESERVATION_ID");
    return request("/v4/seminar/leave", { id: orderId });
  }

  return Object.freeze({
    request,
    listSpaces,
    getMyReservations,
    cancelReservation,
    endReservation,
    getRules: () => request("/v4/index/bookingRules", {}),
    getAvailability: async ({ spaceId, date }) => {
      const raw = await request("/v4/seminar/seminar", { id: Number(spaceId), date: String(date || "") });
      return summarizeLibroomAvailability(raw, { date: String(date || "") });
    },
    prepareReservation,
    prepareSubmission,
    submitReservation
  });
}

export async function exchangeLibroomMemberToken({ cas, requestImpl, fetchImpl = fetch, baseUrl = LIBROOM_ORIGIN, timeoutMs = 15_000 } = {}) {
  const ticket = String(cas || "").trim();
  if (!ticket) fail(401, "统一身份认证票据缺失，请重新登录学校账号。", "LIBROOM_CAS_TICKET_REQUIRED");
  if (typeof requestImpl === "function") {
    const rawResult = await requestImpl("/v4/login/user", { cas: ticket }, { token: "", baseUrl, timeoutMs });
    const payload = rawResult && Object.hasOwn(rawResult, "payload") ? rawResult.payload : rawResult;
    const statusCode = Number(rawResult?.status || 200);
    const responseOk = rawResult?.ok !== undefined ? Boolean(rawResult.ok) : statusCode >= 200 && statusCode < 300;
    const token = payload?.data?.member?.token || payload?.member?.token || payload?.data?.token;
    if (!responseOk || (payload?.code !== undefined && Number(payload.code) !== 0) || !token) {
      // 票据一次性：被消费或过期时上游仍然回 HTTP 200 + code:1。这属于上游侧的
      // 兑换失败，不是学校登录态失效，所以报 502 而不是 401，避免前端把用户
      // 引导到「重新登录学校账号」（实测 CAS 会话此时是好的）。
      fail(responseOk ? 502 : statusCode, exchangeFailureMessage(payload, "图书馆预约系统身份转换失败，请重新打开官方入口后重试。"), "LIBROOM_AUTH_EXPIRED");
    }
    return String(token);
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetchImpl(`${String(baseUrl).replace(/\/+$/, "")}/v4/login/user`, {
      method: "POST",
      headers: { accept: "application/json", "content-type": "application/json;charset=UTF-8" },
      body: JSON.stringify({ cas: ticket }),
      signal: controller.signal
    });
    const payload = await response.json().catch(() => ({}));
    const token = payload?.data?.member?.token || payload?.member?.token || payload?.data?.token;
    if (!response.ok || (payload?.code !== undefined && Number(payload.code) !== 0) || !token) {
      fail(response.ok ? 502 : response.status, exchangeFailureMessage(payload, "图书馆预约系统身份转换失败，请重新打开官方入口后重试。"), "LIBROOM_AUTH_EXPIRED");
    }
    return String(token);
  } finally {
    clearTimeout(timer);
  }
}
