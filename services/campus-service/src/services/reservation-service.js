import {
  autoReservationRunPlan,
  autoReservationRunAtMs,
  LIBROOM_AUTO_RESERVATION_CLOSE_TIME,
  LIBROOM_AUTO_RESERVATION_RETRY_WINDOW_MS,
  executeAutoReservationCandidates,
  localDateForTimeZone,
  normalizeAutoReservationTaskInput
} from "../lib/libroom-auto-reservation.js";
import {
  cachedLibrarySeatToken,
  createLibrarySeatClient,
  LIBRARY_SEAT_API_BASE,
  LIBRARY_SEAT_CAS_SERVICE_URL,
  LIBRARY_SEAT_ORIGIN,
  librarySeatTokenFromOfficialUrl
} from "../lib/library-seat.js";
import { casServiceFromTicketRedirect } from "../lib/uias-cas.js";
import {
  clearLibroomLastError,
  createLibroomClient,
  exchangeLibroomMemberToken,
  LIBROOM_ORIGIN,
  libroomRequiresCasTicket,
  normalizeLibroomMyReservationRecord,
  resolveLibroomCasCallback
} from "../lib/libroom.js";
import { DAY_MS } from "../lib/academic-config.js";
import { discardUpstreamResponse } from "../lib/upstream-response.js";
import { HttpError, isUpstreamNetworkFailure } from "../lib/http.js";
import { readUpstreamFailure, recordUpstreamFailure } from "../lib/failure-cooldown.js";
import { isCookieExpired, mergeSessionJars } from "../lib/session-jar.js";
import { KeyedSerialQueue } from "../lib/keyed-serial-queue.js";
import { mapWithConcurrency } from "../lib/bounded-concurrency.js";
import {
  librarySeatWaitlistRunInput,
  librarySeatWaitlistRunPlan,
  librarySeatWaitlistTimes,
  normalizeLibrarySeatWaitlistInput,
  scanLibrarySeatWaitlist
} from "../lib/library-seat-waitlist.js";
import {
  LIBRARY_SEAT_AUTO_TASK_CANDIDATE_SWEEP_LIMIT,
  LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS,
  LIBRARY_SEAT_AUTO_TASK_RETRY_WINDOW_MS,
  LIBRARY_SEAT_AUTO_TASK_PREWARM_MS,
  librarySeatAutoTaskRunAtMs,
  librarySeatAutoTaskRunPlan,
  librarySeatAutoTaskTimeSlots,
  normalizeLibrarySeatAutoTaskInput,
  prepareLibrarySeatAutoTaskSeats,
  scanLibrarySeatAutoTask
} from "../lib/library-seat-auto-task.js";
import { normalizeHtmlText } from "../lib/academic-parsers.js";
import { randomUUID } from "node:crypto";
import { redact } from "../lib/logger.js";
import { sendCampusNotification } from "../lib/notification-client.js";

export function createReservationService({
  assertAllowedSchoolUrl,
  CAS_ORIGIN,
  casLoginRequiredMessage,
  currentUserId,
  ensureWebvpnSession,
  extractWebvpnVerifyUrl,
  fetchLibroomWithWebvpn,
  fetchWithJar,
  followRedirectsWithJar,
  getCasTicketRedirect,
  getLibroomCasLoginOptions,
  isCasLoginRequiredError,
  logger,
  loginCasService,
  looksLikeCasLoginHtml,
  markCasFailureIfNeeded,
  nowIso,
  parseJsonLike,
  readSessionJar,
  readUpstreamText,
  repository,
  requestLibroomJsonWithWebvpn,
  savedSchoolReloginCredentials,
  saveSessionJar,
}) {
  const LIBROOM_AUTO_RESERVATION_LOCK_MS = 2 * 60 * 1000;

  const LIBRARY_SEAT_WAITLIST_MAX_SCAN_ATTEMPTS = 3;

  const libroomSessionQueue = new KeyedSerialQueue();
  const preparedLibroomTasks = new Map();
  const libroomReservationQueue = new KeyedSerialQueue();

  const librarySeatSessionQueue = new KeyedSerialQueue();
  const librarySeatReservationQueue = new KeyedSerialQueue();
  const librarySeatSubmissionQueue = new KeyedSerialQueue();
  const preparedLibrarySeatTasks = new Map();

  function libroomTokenExpiry(token, capturedAt = Date.now()) {
    try {
      const payload = JSON.parse(Buffer.from(String(token).split(".")[1] || "", "base64url").toString("utf8"));
      const expiresAt = Number(payload.exp) * 1000;
      if (Number.isFinite(expiresAt) && expiresAt > capturedAt) return new Date(expiresAt).toISOString();
    } catch {
      // 非 JWT token 使用下面的短期兜底过期时间。
    }
    return new Date(capturedAt + 10 * 60 * 1000).toISOString();
  }

  function cachedLibroomToken(jar) {
    const session = jar.meta?.libroom;
    if (!session?.token || !session.expiresAt) return "";
    return Date.parse(session.expiresAt) > Date.now() + 30_000 ? String(session.token) : "";
  }

  function tagLibroomStage(error, stage) {
    if (error && typeof error === "object" && !error.libroomStage) error.libroomStage = stage;
    return error;
  }

  // `TypeError: fetch failed` 自身没有 code，真正原因在 cause 链上。换票失败
  // 80% 的场景是连不上（DNS/TCP/TLS），不记录 cause 就只能看到一个没有信息量的 message。
  function upstreamCauseFields(error) {
    const codes = [];
    let node = error?.cause;
    for (let depth = 0; node && typeof node === "object" && depth < 4; depth += 1) {
      if (node.code) codes.push(String(node.code));
      if (Array.isArray(node.errors)) {
        for (const item of node.errors.slice(0, 3)) {
          if (item?.code) codes.push(String(item.code));
        }
      }
      node = node.cause;
    }
    if (!codes.length) return {};
    return {
      causeCodes: [...new Set(codes)],
      causeHost: error?.cause?.hostname || error?.cause?.host || null
    };
  }

  function libroomFailureLog(error) {
    return {
      stage: error?.libroomStage || null,
      status: error?.status || null,
      code: error?.code || null,
      message: error?.message || null,
      ...upstreamCauseFields(error)
    };
  }

  // 会话里存的 lastError 会直接透给客户端，不能把 "fetch failed" 这种英文内部信息留下来。
  function sessionFailureText(error, fallback) {
    if (isCasLoginRequiredError(error)) return casLoginRequiredMessage(error);
    if (isUpstreamNetworkFailure(error)) return "学校系统当前无法访问，请稍后重试。";
    return error?.message || fallback;
  }

  function upstreamUrlShape(value) {
    try {
      const url = new URL(String(value || ""));
      const hashQuery = url.hash.includes("?") ? new URLSearchParams(url.hash.slice(url.hash.indexOf("?") + 1)) : null;
      return {
        origin: url.origin,
        pathname: url.pathname,
        searchKeys: [...url.searchParams.keys()],
        hashPath: url.hash ? url.hash.split("?")[0] : "",
        hashSearchKeys: hashQuery ? [...hashQuery.keys()] : []
      };
    } catch {
      return { invalid: true };
    }
  }

  async function resolveLibroomCasExchange(jar, credentials = {}) {
    let stage = "webvpn_session";
    try {
      await ensureWebvpnSession(jar, credentials);
      stage = "libroom_config";
      const casLoginOptions = await getLibroomCasLoginOptions(jar);
      stage = "cas_ticket";
      const finalUrl = await getCasTicketRedirect({ jar, ...credentials, ...casLoginOptions });
      const { ticket } = casServiceFromTicketRedirect(finalUrl);
      if (!ticket && libroomRequiresCasTicket(finalUrl)) {
        logger.warn("libroom_cas_redirect_missing_ticket", { userId: currentUserId(), redirect: upstreamUrlShape(finalUrl) });
        throw new HttpError(401, "学校预约入口未返回统一认证票据，请重新登录学校账号。", null, "LIBROOM_CAS_TICKET_REQUIRED");
      }

      stage = "libroom_callback";
      const callbackCas = await resolveLibroomCasCallback(finalUrl, {
        requestImpl: async (callbackUrl) => {
          const callback = await fetchLibroomWithWebvpn(jar, assertAllowedSchoolUrl(callbackUrl), {
            headers: {
              accept: "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8",
              referer: `${CAS_ORIGIN}/cas/login`
            }
          });
          const status = callback.response.status;
          const location = status >= 300 && status < 400 ? callback.response.headers.get("location") : "";
          if (status >= 300 && status < 400) await discardUpstreamResponse(callback.response);
          return {
            status,
            location,
            finalUrl: callback.finalUrl,
            text: callback.text
          };
        }
      });
      if (!callbackCas) throw new HttpError(502, "图书馆预约系统未返回身份转换凭据。", null, "LIBROOM_CALLBACK_CAS_REQUIRED");
      return callbackCas;
    } catch (error) {
      throw tagLibroomStage(error, stage);
    }
  }

  async function issueLibroomMemberToken(jar, credentials = {}) {
    try {
      const callbackCas = await resolveLibroomCasExchange(jar, credentials);

      const token = await exchangeLibroomMemberToken({
        cas: callbackCas,
        requestImpl: (pathname, data, options) => requestLibroomJsonWithWebvpn(jar, pathname, data, options)
      });
      const capturedAt = Date.now();
      jar.meta ||= {};
      jar.meta.libroom = {
        token,
        capturedAt: new Date(capturedAt).toISOString(),
        expiresAt: libroomTokenExpiry(token, capturedAt)
      };
      clearLibroomLastError(jar.meta);
      if (jar.meta.cas) jar.meta.cas.lastError = null;
      return token;
    } catch (error) {
      throw tagLibroomStage(error, "member_token");
    }
  }

  async function getLibroomMemberToken({ force = false } = {}) {
    return libroomSessionQueue.run(currentUserId(), async () => {
      const jar = await readSessionJar();
      if (!force) {
        const cached = cachedLibroomToken(jar);
        if (cached) return cached;
      }
      // 上游刚连不上时快速失败：并发轮询不必每个都重跑一遍完整登录 / 换票链路。
      const cooling = readUpstreamFailure(jar.meta?.libroom);
      if (cooling) throw new HttpError(cooling.status, cooling.message, { retryAfterMs: cooling.retryAfterMs }, cooling.code);
      try {
        const token = await issueLibroomMemberToken(jar);
        await saveSessionJar(jar);
        return token;
      } catch (error) {
        logger.warn("libroom_member_token_failed", { userId: currentUserId(), ...libroomFailureLog(error) });
        markCasFailureIfNeeded(jar, error);
        jar.meta ||= {};
        jar.meta.libroom = {
          lastError: sessionFailureText(error, "空间预约会话已过期，请重新登录学校账号。")
        };
        if (isUpstreamNetworkFailure(error)) {
          recordUpstreamFailure(jar.meta.libroom, {
            at: nowIso(),
            status: 502,
            code: "UPSTREAM_UNAVAILABLE",
            message: jar.meta.libroom.lastError
          });
        }
        await saveSessionJar(jar).catch(() => {});
        throw error;
      }
    });
  }

  async function getLibroomOfficialLoginUrl() {
    return libroomSessionQueue.run(currentUserId(), async () => {
      const jar = await readSessionJar();
      try {
        const callbackCas = await resolveLibroomCasExchange(jar);
        await saveSessionJar(jar);
        const officialUrl = new URL("/h5/index.html", LIBROOM_ORIGIN);
        officialUrl.hash = `#/cas/?cas=${encodeURIComponent(callbackCas)}`;
        return officialUrl.href;
      } catch (error) {
        logger.warn("libroom_official_login_failed", { userId: currentUserId(), ...libroomFailureLog(error) });
        markCasFailureIfNeeded(jar, error);
        jar.meta ||= {};
        jar.meta.libroom = {
          lastError: sessionFailureText(error, "空间预约官方入口打开失败，请重新登录学校账号。")
        };
        await saveSessionJar(jar).catch(() => {});
        throw error;
      }
    });
  }

  const LIBROOM_OFFICIAL_WEBVIEW_COOKIE_HOSTS = new Set([
    "cas.hgu.edu.cn",
    "webvpn.hgu.edu.cn",
    "libroom.hgu.edu.cn",
    "libic.hgu.edu.cn"
  ]);

  function officialWebViewCookieApplies(cookie) {
    if (!cookie || isCookieExpired(cookie)) return false;
    const domain = String(cookie.domain || "").toLowerCase();
    if (domain === "hgu.edu.cn") return !cookie.hostOnly;
    return LIBROOM_OFFICIAL_WEBVIEW_COOKIE_HOSTS.has(domain);
  }

  function serializeOfficialWebViewCookie(cookie) {
    const pieces = [`${cookie.name}=${cookie.value}`, `Path=${cookie.path || "/"}`];
    if (!cookie.hostOnly) pieces.push(`Domain=${cookie.domain}`);
    const expiresAt = Date.parse(cookie.expiresAt || "");
    if (Number.isFinite(expiresAt)) pieces.push(`Expires=${new Date(expiresAt).toUTCString()}`);
    if (cookie.secure) pieces.push("Secure");
    if (cookie.httpOnly) pieces.push("HttpOnly");
    return pieces.join("; ");
  }

  function officialWebViewCookies(jar) {
    const cookies = [];
    for (const domainCookies of Object.values(jar.cookies || {})) {
      for (const cookie of Object.values(domainCookies || {})) {
        if (!officialWebViewCookieApplies(cookie)) continue;
        cookies.push({
          url: `https://${String(cookie.domain || "").toLowerCase()}/`,
          value: serializeOfficialWebViewCookie(cookie)
        });
      }
    }
    return cookies.sort((a, b) => a.url.localeCompare(b.url));
  }

  async function getLibroomOfficialWebViewLogin() {
    return libroomSessionQueue.run(currentUserId(), async () => {
      const jar = await readSessionJar();
      try {
        const callbackCas = await resolveLibroomCasExchange(jar);
        await saveSessionJar(jar);
        const officialUrl = new URL("/h5/index.html", LIBROOM_ORIGIN);
        officialUrl.hash = `#/cas/?cas=${encodeURIComponent(callbackCas)}`;
        return {
          url: officialUrl.href,
          cookies: officialWebViewCookies(jar)
        };
      } catch (error) {
        logger.warn("libroom_official_webview_login_failed", { userId: currentUserId(), ...libroomFailureLog(error) });
        markCasFailureIfNeeded(jar, error);
        jar.meta ||= {};
        jar.meta.libroom = {
          lastError: sessionFailureText(error, "空间预约官方入口打开失败，请重新登录学校账号。")
        };
        await saveSessionJar(jar).catch(() => {});
        throw error;
      }
    });
  }

  async function requestLibrarySeatJson(jar, pathname, data = {}, { token = "", onDispatch, timeoutMs } = {}) {
    const response = await fetchWithJar(`${LIBRARY_SEAT_API_BASE}${pathname}`, {
      jar,
      onDispatch,
      timeoutMs,
      method: "POST",
      headers: {
        accept: "application/json, text/plain, */*",
        "content-type": "application/json;charset=UTF-8",
        "x-requested-with": "XMLHttpRequest",
        loginType: "PC",
        origin: LIBRARY_SEAT_ORIGIN,
        referer: `${LIBRARY_SEAT_ORIGIN}/jsq-v/`,
        ...(token ? { token } : {})
      },
      body: JSON.stringify(data || {})
    });
    const text = await readUpstreamText(response);
    let payload;
    try {
      payload = parseJsonLike(text || "{}");
    } catch {
      throw new HttpError(502, "座位预约系统返回的 JSON 结构不符合预期。", {
        endpoint: pathname,
        sample: normalizeHtmlText(text).slice(0, 200)
      });
    }
    const retryAfter = response.headers?.get("retry-after");
    const retryAfterMs = retryAfter ? Math.max(0, /^\d+(?:\.\d+)?$/.test(retryAfter)
      ? Number(retryAfter) * 1000 : Date.parse(retryAfter) - Date.now()) : 0;
    return { payload, status: response.status, ok: response.ok, retryAfterMs };
  }

  async function resolveLibrarySeatEntrance(jar, credentials = {}) {
    await ensureWebvpnSession(jar, credentials);

    // 与 SPA 系统配置（CASSSERVICE）一致：走官方“统一登录”入口换票，
    // 最终落在 https://libic.hgu.edu.cn/jsq-v/#/login?token=<JWT>，
    // token 位于 URL 片段中，SPA 从 location.href 读取后换取成员令牌。
    const loginUrl = LIBRARY_SEAT_CAS_SERVICE_URL;
    for (let attempt = 0; attempt < 5; attempt += 1) {
      const followed = await followRedirectsWithJar(loginUrl, jar, {
        method: "GET",
        headers: {
          accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
          referer: `${CAS_ORIGIN}/cas/login`
        }
      });
      const finalUrl = followed.url;
      const html = await readUpstreamText(followed.response);

      const entranceToken = librarySeatTokenFromOfficialUrl(finalUrl);
      if (entranceToken) {
        return { callbackUrl: finalUrl, entranceUrl: finalUrl, entranceToken };
      }

      const verifyUrl = extractWebvpnVerifyUrl(html, finalUrl);
      if (verifyUrl) {
        // 网关先返回 locationUrl=verify 壳页：跟随 verify 建立站点会话后重试。
        const verified = await followRedirectsWithJar(verifyUrl, jar, {
          method: "GET",
          headers: {
            accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            referer: finalUrl
          }
        });
        await discardUpstreamResponse(verified.response).catch(() => {});
        continue;
      }

      if (looksLikeCasLoginHtml(html, finalUrl)) {
        const serviceUrl = new URL(finalUrl).searchParams.get("service") || LIBRARY_SEAT_CAS_SERVICE_URL;
        const logged = await loginCasService({ jar, ...credentials, serviceUrl });
        await discardUpstreamResponse(logged.response).catch(() => {});
        continue;
      }

      break;
    }

    throw new HttpError(401, "座位预约官方入口未返回登录票据，请重新登录学校账号。", null, "LIBRARY_SEAT_CAS_TOKEN_REQUIRED");
  }

  async function issueLibrarySeatMemberToken(jar, credentials = {}) {
    try {
      const { entranceToken } = await resolveLibrarySeatEntrance(jar, credentials);
      const response = await requestLibrarySeatJson(jar, `/static/public/auth/cas/${encodeURIComponent(entranceToken)}`, {
        token: entranceToken,
        loginType: "PC"
      });
      const payload = response.payload || {};
      const token = String(
        payload?.data?.token
        || payload?.data?.accessToken
        || payload?.token
        || payload?.data?.userInfo?.token
        || ""
      ).trim();
      if (!response.ok || (payload?.code !== undefined && Number(payload.code) !== 200 && payload.status !== true) || !token) {
        // 与研讨间同理：入口票据换不出成员令牌是上游兑换失败，不是学校登录态失效。
        const upstreamText = String(payload?.message || payload?.msg || payload?.error || "").trim();
        const genericText = !upstreamText || /^(操作失败|请求失败|系统繁忙|系统异常|失败|error|failed)$/i.test(upstreamText);
        throw new HttpError(
          response.ok ? 502 : response.status,
          genericText ? "座位预约系统身份转换失败，请重新打开官方入口后重试。" : upstreamText,
          null,
          "LIBRARY_SEAT_AUTH_EXPIRED"
        );
      }
      const capturedAt = Date.now();
      jar.meta ||= {};
      jar.meta.librarySeat = {
        token,
        capturedAt: new Date(capturedAt).toISOString(),
        expiresAt: new Date(capturedAt + 10 * 60 * 1000).toISOString()
      };
      if (jar.meta.cas) jar.meta.cas.lastError = null;
      return token;
    } catch (error) {
      throw tagLibroomStage(error, "library_seat_member_token");
    }
  }

  async function getLibrarySeatMemberToken({ force = false } = {}) {
    return librarySeatSessionQueue.run(currentUserId(), async () => {
      const jar = await readSessionJar();
      if (!force) {
        const cached = cachedLibrarySeatToken(jar);
        if (cached) return cached;
      }
      const cooling = readUpstreamFailure(jar.meta?.librarySeat);
      if (cooling) throw new HttpError(cooling.status, cooling.message, { retryAfterMs: cooling.retryAfterMs }, cooling.code);
      try {
        const credentials = savedSchoolReloginCredentials(jar) || {};
        const token = await issueLibrarySeatMemberToken(jar, credentials);
        await saveSessionJar(jar);
        return token;
      } catch (error) {
        logger.warn("library_seat_member_token_failed", { userId: currentUserId(), error: libroomFailureLog(error) });
        markCasFailureIfNeeded(jar, error);
        jar.meta ||= {};
        jar.meta.librarySeat = {
          lastError: sessionFailureText(error, "座位预约会话已过期，请重新登录学校账号。")
        };
        if (isUpstreamNetworkFailure(error)) {
          recordUpstreamFailure(jar.meta.librarySeat, {
            at: nowIso(),
            status: 502,
            code: "UPSTREAM_UNAVAILABLE",
            message: jar.meta.librarySeat.lastError
          });
        }
        await saveSessionJar(jar).catch(() => {});
        throw error;
      }
    });
  }

  async function getLibrarySeatOfficialWebViewLogin() {
    return librarySeatSessionQueue.run(currentUserId(), async () => {
      const jar = await readSessionJar();
      try {
        const credentials = savedSchoolReloginCredentials(jar) || {};
        const { entranceUrl } = await resolveLibrarySeatEntrance(jar, credentials);
        await saveSessionJar(jar);
        return {
          url: entranceUrl,
          cookies: officialWebViewCookies(jar)
        };
      } catch (error) {
        logger.warn("library_seat_official_webview_login_failed", { userId: currentUserId(), error: libroomFailureLog(error) });
        markCasFailureIfNeeded(jar, error);
        jar.meta ||= {};
        jar.meta.librarySeat = {
          lastError: sessionFailureText(error, "座位预约官方入口打开失败，请重新登录学校账号。")
        };
        await saveSessionJar(jar).catch(() => {});
        throw error;
      }
    });
  }

  async function librarySeatClient({ jar: preparedJar, persistSession = true, onSubmitRequest, onSubmitResponse } = {}) {
    const jar = preparedJar || await readSessionJar();
    return createLibrarySeatClient({
      token: cachedLibrarySeatToken(jar),
      getMemberToken: () => getLibrarySeatMemberToken({ force: true }),
      requestImpl: async (pathname, data, options) => {
        const submit = pathname.includes("/make/freeBook/");
        const perform = async () => {
          const latestJar = await readSessionJar();
          Object.assign(jar, mergeSessionJars(latestJar, jar));
          const result = await requestLibrarySeatJson(jar, pathname, data, {
            ...options, onDispatch: submit ? onSubmitRequest : undefined
          });
          if (submit) onSubmitResponse?.();
          if (result?.payload?.code === undefined || Number(result.payload.code) === 200 || result.payload.status === true) {
            if (jar.meta?.librarySeat?.lastError) jar.meta.librarySeat.lastError = null;
          }
          if (persistSession) await saveSessionJar(jar);
          return result;
        };
        return submit ? librarySeatSubmissionQueue.run(currentUserId(), perform) : perform();
      }
    });
  }

  async function libroomClient({ jar: preparedJar, persistSession = true, onSubmitResponse } = {}) {
    const jar = preparedJar || await readSessionJar();
    return createLibroomClient({
      token: cachedLibroomToken(jar),
      getMemberToken: async () => {
        const token = await getLibroomMemberToken({ force: true });
        Object.assign(jar, mergeSessionJars(await readSessionJar(), jar));
        return token;
      },
      requestImpl: async (pathname, data, options) => {
        if (persistSession) {
          const latestJar = await readSessionJar();
          Object.assign(jar, mergeSessionJars(latestJar, jar));
        }
        const result = await requestLibroomJsonWithWebvpn(jar, pathname, data, options);
        if (["/v4/seminar/confirm", "/v4/seminar/submit"].includes(pathname)) onSubmitResponse?.();
        clearLibroomLastError(jar.meta);
        if (persistSession) await saveSessionJar(jar);
        return result;
      }
    });
  }

  function libroomSpaceId(value) {
    const id = Number(value);
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, "预约空间不正确。", null, "INVALID_RESERVATION_SPACE");
    return id;
  }

  function libroomDate(value) {
    const date = String(value || "").trim();
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || Number.isNaN(Date.parse(`${date}T00:00:00+08:00`))) {
      throw new HttpError(400, "预约日期格式不正确。", null, "INVALID_RESERVATION_DATE");
    }
    const today = new Intl.DateTimeFormat("en-CA", {
      timeZone: "Asia/Shanghai", year: "numeric", month: "2-digit", day: "2-digit"
    }).format(new Date());
    const delta = Math.round((Date.parse(`${date}T00:00:00+08:00`) - Date.parse(`${today}T00:00:00+08:00`)) / DAY_MS);
    if (delta < 0 || delta > 30) {
      throw new HttpError(400, "可查询今天起 30 天内的空间。", null, "RESERVATION_DATE_OUT_OF_RANGE");
    }
    return date;
  }

  function autoReservationStatusText(status) {
    if (status === "waiting") return "等待运行";
    if (status === "ready") return "待执行";
    if (status === "running") return "正在执行";
    if (status === "succeeded") return "已完成";
    if (status === "failed") return "执行失败";
    if (status === "auth_required") return "需重新登录";
    if (status === "unconfirmed") return "结果待确认";
    if (status === "stopped") return "已停止";
    if (status === "expired") return "已过期";
    if (status === "invalid") return "配置无效";
    return "已停用";
  }

  function autoReservationTaskPublic(row, now = new Date()) {
    if (!row) return null;
    const plan = autoReservationRunPlan(row, now);
    const running = row.run_status === "running"
      && row.run_lock_until
      && Date.parse(row.run_lock_until) > now.getTime();
    const status = running
      ? "running"
      : row.enabled
        ? plan.state
        : row.last_status || "disabled";
    return {
      id: row.id,
      name: row.name,
      enabled: Boolean(row.enabled),
      status,
      statusText: autoReservationStatusText(status),
      nextRunAt: status === "waiting" ? plan.nextRunAt : null,
      reservationDate: row.reservationDate || row.startDate || null,
      executeDate: row.enabled && plan.state !== "invalid" ? plan.executeDate
        : row.executeDate || row.execute_date || row.runDate || row.run_date || null,
      executeTime: row.enabled && plan.state !== "invalid" ? plan.executeTime : row.executeTime,
      candidates: Array.isArray(row.candidates) ? row.candidates : [],
      title: row.title,
      content: row.content,
      mobile: row.mobile,
      open: Boolean(row.open),
      createdAt: row.created_at || null,
      updatedAt: row.updated_at || null,
      lastRunAt: row.last_run_at || null,
      lastStatus: row.last_status || null,
      lastMessage: row.last_message || null,
      lastCandidateIndex: Number.isInteger(row.last_candidate_index) ? row.last_candidate_index : null,
      lastAttempts: Array.isArray(row.last_attempts) ? row.last_attempts : [],
      lastReservation: row.last_reservation || null,
      lastTimings: row.last_timings || null
    };
  }

  function autoReservationTaskRecord(userId, normalized, timestamp, id = randomUUID()) {
    return {
      id,
      user_id: userId,
      ...normalized,
      created_at: timestamp,
      updated_at: timestamp,
      last_run_key: null,
      run_lock_until: null,
      run_status: null,
      run_candidate_index: null,
      last_run_at: null,
      last_status: null,
      last_message: null,
      last_candidate_index: null,
      last_attempts: [],
      last_reservation: null
    };
  }

  async function saveAutoReservationTask(userId, body, existing = null) {
    const normalized = normalizeAutoReservationTaskInput(body);
    const timestamp = nowIso();
    const tasks = await repository.listAutoReservationTasks(userId);
    const duplicate = tasks.find((task) =>
      task.enabled
      && task.id !== existing?.id
      && String(task.reservationDate || task.startDate || "") === normalized.reservationDate
    );
    if (duplicate) {
      throw new HttpError(
        409,
        "该预约目标日期已有启用的自动任务，请先停用或删除后再创建。",
        null,
        "AUTO_RESERVATION_DUPLICATE_TARGET_DATE"
      );
    }
    if (!existing) {
      const row = await repository.insertAutoReservationTask(autoReservationTaskRecord(userId, normalized, timestamp));
      return autoReservationTaskPublic(row);
    }
    const scheduleChanged = [
      "reservationDate",
      "executeDate",
      "executeTime",
      "candidates", "enabled", "title", "content", "mobile", "open"
    ].some((key) => JSON.stringify(existing[key] ?? null) !== JSON.stringify(normalized[key] ?? null));
    const row = await repository.updateAutoReservationTask(
      userId,
      existing.id,
      scheduleChanged ? {
        ...normalized,
        last_run_key: null,
        run_lock_until: null,
        run_owner: null,
        run_status: null,
        run_candidate_index: null,
        last_run_started_at: null
      } : normalized,
      timestamp
    );
    return autoReservationTaskPublic(row);
  }

  async function notifyAutoReservationTask(user, task, result) {
    const targets = await librarySeatWaitlistRequestTargets(user?.id || task?.user_id);
    if (!targets.appId) return null;
    const status = String(result?.status || "failed");
    const isSuccess = status === "succeeded";
    const title = {
      succeeded: "研讨间自动预约成功",
      failed: "研讨间自动预约失败",
      auth_required: "研讨间自动预约已暂停",
      expired: "研讨间自动预约已过期",
      invalid: "研讨间自动预约配置无效"
    }[status] || "研讨间自动预约已结束";
    const targetDate = String(task?.reservationDate || task?.startDate || "");
    const runAt = String(result?.runAt || nowIso());
    const items = [
      { key: "任务", value: String(task?.name || "") },
      { key: "目标日期", value: targetDate },
      { key: "运行时间", value: `${result?.schedule?.executeDate || task?.executeDate || ""} ${result?.schedule?.executeTime || task?.executeTime || ""}`.trim() }
    ];
    if (Number.isInteger(result?.candidateIndex) && result.candidateIndex >= 0) {
      items.push({ key: "命中候选", value: `第 ${result.candidateIndex + 1} 个` });
    }
    if (!isSuccess) {
      items.push({ key: "原因", value: String(result?.message || "未返回具体原因。") });
    }
    const payload = {
      idempotencyKey: `libroom-auto-reservation-${task.id}-${status}-${runAt}`,
      audience: { users: [targets.appId] },
      channels: targets.wecomId ? ["app", "wecom"] : ["app"],
      priority: isSuccess ? "high" : "normal",
      category: "campus.libroom.auto-reservation",
      content: {
        kind: "text",
        title,
        summary: isSuccess
          ? `“${task.name}”已自动预约 ${targetDate} 的研讨间。`
          : `“${task.name}”未能完成自动预约：${result?.message || "请查看任务详情。"}`,
        blocks: [{ type: "keyValue", items }]
      },
      source: { service: "campus-service", entityType: "libroomAutoReservation", entityId: task.id },
      actions: [{ id: "open-today", label: "查看今日", deepLink: "mycontrol://open?destination=today" }],
      ...(targets.wecomId ? { wecom: { touser: targets.wecomId } } : {})
    };
    await sendCampusNotification(payload, { requestId: `libroom-auto-reservation-${randomUUID()}` });
    logger.info("libroom_auto_reservation_notified", {
      userId: user?.id,
      taskId: task.id,
      status,
      wecom: Boolean(targets.wecomId)
    });
    return payload;
  }

  function libroomTaskSignature(task) {
    return JSON.stringify([task.user_id, task.reservationDate || task.startDate, task.executeDate,
      task.executeTime, task.candidates, task.title, task.content, task.mobile, task.open]);
  }

  function prepareLibroomTaskEndpoint(prepared, areaId, options = {}) {
    const cached = prepared.endpoints.get(areaId);
    if (cached) return cached;
    const pending = prepared.client.prepareReservation(areaId, options).then((endpoint) => {
      if (prepared.endpoints.get(areaId) === pending) prepared.endpoints.set(areaId, endpoint);
      if (areaId === prepared.firstAreaId) prepared.preparedAt ||= nowIso();
      return endpoint;
    }).catch((error) => {
      if (prepared.endpoints.get(areaId) === pending) prepared.endpoints.delete(areaId);
      throw error;
    });
    prepared.endpoints.set(areaId, pending);
    return pending;
  }

  async function prepareAutoReservationTask(task, user, { allCandidates = true } = {}) {
    const signature = libroomTaskSignature(task);
    const cached = preparedLibroomTasks.get(task.id);
    let prepared = cached?.signature === signature && Date.now() - cached.createdAt < 120_000 ? cached : null;
    if (!prepared) {
      // 执行入口已抢占任务；预热入口仍需检查保存后的最新配置。
      const latest = allCandidates ? await repository.getAutoReservationTask(user.id, task.id) : task;
      if (!latest?.enabled || libroomTaskSignature(latest) !== signature) return null;
      const currentPrepared = preparedLibroomTasks.get(task.id);
      if (currentPrepared?.signature === signature && Date.now() - currentPrepared.createdAt < 120_000) {
        prepared = currentPrepared;
      } else {
        prepared = { signature, endpoints: new Map(), createdAt: Date.now(), onSubmitResponse: null,
          firstAreaId: task.candidates[0]?.areaId, preparedAt: null };
        preparedLibroomTasks.set(task.id, prepared);
        prepared.initializing = (async () => {
          prepared.jar = await readSessionJar();
          prepared.client = await libroomClient({ jar: prepared.jar, persistSession: false,
            onSubmitResponse: () => prepared.onSubmitResponse?.() });
        })().catch((error) => {
          if (preparedLibroomTasks.get(task.id) === prepared) preparedLibroomTasks.delete(task.id);
          throw error;
        });
      }
    }
    await prepared.initializing;
    // 到点只复用客户端，首选接口的临时失败由提交重试处理，避免提前终止任务。
    if (!allCandidates) return prepared;
    const areaIds = [...new Set(task.candidates.map((candidate) => candidate.areaId))];
    await mapWithConcurrency(areaIds, 2, async (areaId) => {
      try { await prepareLibroomTaskEndpoint(prepared, areaId); } catch (error) {
        logger.warn("libroom_auto_candidate_prewarm_failed", { taskId: task.id, areaId, code: error.code || null });
      }
    });
    const current = await repository.getAutoReservationTask(user.id, task.id);
    if (!current?.enabled || libroomTaskSignature(current) !== signature) {
      if (preparedLibroomTasks.get(task.id) === prepared) preparedLibroomTasks.delete(task.id);
      return null;
    }
    return prepared;
  }

  async function runAutoReservationTask(task, user, now = new Date(), { shouldStop = () => false } = {}) {
    const triggeredAt = now;
    return libroomReservationQueue.run(user.id, async () => {
    now = new Date();
    task = await repository.getAutoReservationTask(user.id, task.id);
    if (!task?.enabled || shouldStop()) return null;
    const plan = autoReservationRunPlan(task, now);
    const date = plan.targetDate;
    if (plan.state === "invalid" || plan.state === "expired") {
      const result = {
        status: plan.state,
        candidateIndex: -1,
        message: plan.reason,
        attempts: [],
        runAt: now.toISOString()
      };
      const saved = await repository.finishAutoReservationTask(user.id, task.id, result, now.toISOString(), null, task.updated_at);
      if (!saved) return null;
      await notifyAutoReservationTask(user, task, result).catch((error) => {
        logger.warn("libroom_auto_reservation_notify_failed", { taskId: task.id, error: error?.message });
      });
      logger.info("libroom_auto_reservation_completed", {
        userId: user.id,
        taskId: task.id,
        date,
        executeDate: plan.executeDate,
        status: result.status,
        candidateIndex: result.candidateIndex
      });
      return result;
    }
    if (!plan.due || !date || !plan.runKey) return null;
    const nowValue = now.toISOString();
    const owner = randomUUID();
    const claimStartedAtMs = Date.now();
    const claimed = await repository.claimAutoReservationTask(
      user.id,
      task.id,
      plan.runKey,
      nowValue,
      new Date(Date.now() + LIBROOM_AUTO_RESERVATION_LOCK_MS).toISOString(), owner, task.updated_at
    );
    if (!claimed) return null;

    let result;
    let prepared;
    const scheduledAtMs = autoReservationRunAtMs(task, now);
    const closeAtMs = Date.parse(`${localDateForTimeZone(now)}T${LIBROOM_AUTO_RESERVATION_CLOSE_TIME}:00+08:00`);
    const deadlineMs = Math.min(Date.now() + LIBROOM_AUTO_RESERVATION_RETRY_WINDOW_MS, closeAtMs);
    const timings = { scheduledAt: new Date(scheduledAtMs).toISOString(), triggeredAt: triggeredAt.toISOString(), startedAt: nowValue,
      queueDelayMs: Math.max(0, now.getTime() - triggeredAt.getTime()), claimDurationMs: Date.now() - claimStartedAtMs, preparedAt: null,
      firstRequestAt: null, firstResponseAt: null, firstRequestDelayMs: null, totalDurationMs: null };
    try {
      prepared = await prepareAutoReservationTask(claimed, user, { allCandidates: false });
      if (!prepared) return null;
      timings.preparedAt = prepared.preparedAt;
      const verifyCandidates = async (entries) => {
        const records = await prepared.client.getMyReservations({ limit: 100 });
        const matchesTime = (row, candidate) => row?.date === date
          && row.startTime === candidate.startTime && row.endTime === candidate.endTime;
        const findMatch = (normalized) => {
          for (const { candidate, candidateIndex } of entries) {
            const record = normalized.find((row) => row?.spaceId === candidate.areaId && matchesTime(row, candidate));
            if (record) return { record, candidateIndex };
          }
          return null;
        };
        const normalized = records.map((row) => normalizeLibroomMyReservationRecord(row));
        const direct = findMatch(normalized);
        if (direct || !normalized.some((row) => row && !row.spaceId
          && entries.some(({ candidate }) => matchesTime(row, candidate)))) return direct;
        const spaces = await prepared.client.listSpaces();
        return findMatch(records.map((row) => normalizeLibroomMyReservationRecord(row, { spaces })));
      };
      if (task.run_status === "running") {
        const entries = claimed.candidates.map((candidate, candidateIndex) => ({ candidate, candidateIndex }));
        const recorded = Number.isInteger(task.run_candidate_index) ? entries[task.run_candidate_index] : null;
        const confirmed = await verifyCandidates(recorded ? [recorded] : entries).catch(() => null);
        result = confirmed
          ? { status: "succeeded", candidateIndex: confirmed.candidateIndex, result: confirmed.record,
            message: "已从学校预约记录确认成功。", attempts: [] }
          : { status: "unconfirmed", candidateIndex: recorded?.candidateIndex ?? -1,
            message: "上次执行中断，暂未查到可确认的预约记录。请查看我的预约。", attempts: [] };
      } else result = await executeAutoReservationCandidates({
        task: claimed, date, shouldContinue: () => !shouldStop(),
        verifyReservation: async (candidate) => (await verifyCandidates([{ candidate }]))?.record,
        maxTransientAttempts: 5, transientRetryDelayMs: 500,
        deadlineMs,
        submitReservation: async (candidate, { candidateIndex, onDispatch, onResponse }) => {
          if (Date.now() >= deadlineMs) throw new HttpError(408, "快速尝试窗口已结束。", null, "LIBROOM_WINDOW_ENDED");
          const endpoint = await prepareLibroomTaskEndpoint(prepared, candidate.areaId, { timeoutMs: Math.max(1, deadlineMs - Date.now()) });
          timings.preparedAt ||= prepared.preparedAt;
          if (Date.now() >= deadlineMs) throw new HttpError(408, "快速尝试窗口已结束。", null, "LIBROOM_WINDOW_ENDED");
          const submission = await prepared.client.prepareSubmission(candidate, {
            now: new Date(), prepared: endpoint, timeoutMs: Math.max(1, deadlineMs - Date.now())
          });
          // 在发送前记录候选，未知结果在恢复时仅核对，避免重复预约。
          if (shouldStop() || !await repository.recordAutoReservationCandidate(user.id, task.id, candidateIndex, owner, task.updated_at)
            || shouldStop()) throw new HttpError(409, "任务已停用或修改，已停止后续提交。", null, "LIBROOM_TASK_STOPPED");
          if (Date.now() >= deadlineMs) throw new HttpError(408, "快速尝试窗口已结束。", null, "LIBROOM_WINDOW_ENDED");
          prepared.onSubmitResponse = () => { timings.firstResponseAt ||= nowIso(); onResponse(); };
          const reservation = await prepared.client.submitReservation(candidate, {
            submission, timeoutMs: Math.max(1, deadlineMs - Date.now()),
            onDispatch: () => { timings.firstRequestAt ||= nowIso(); onDispatch(); }
          });
          return reservation;
        }
      });
    } catch (error) {
      result = {
        status: [401, 403].includes(Number(error?.status)) ? "auth_required" : "failed",
        candidateIndex: -1,
        message: error.message || "自动预约执行失败。",
        attempts: []
      };
    } finally {
      if (prepared) prepared.onSubmitResponse = null;
      timings.firstRequestDelayMs = timings.firstRequestAt ? Date.parse(timings.firstRequestAt) - scheduledAtMs : null;
      timings.totalDurationMs = Date.now() - Date.parse(nowValue);
      if (prepared) await saveSessionJar(prepared.jar).catch((error) => {
        logger.warn("libroom_auto_session_save_failed", { taskId: task.id, code: error.code || null });
      });
      preparedLibroomTasks.delete(task.id);
    }
    result.timings = timings;
    result.schedule = { executeDate: plan.executeDate, executeTime: plan.executeTime };
    const saved = await repository.finishAutoReservationTask(user.id, task.id, result, nowIso(), owner, task.updated_at);
    if (!saved) return result;
    result.runAt = nowValue;
    await notifyAutoReservationTask(user, task, result).catch((error) => {
      logger.warn("libroom_auto_reservation_notify_failed", { taskId: task.id, error: error?.message });
    });
    logger.info("libroom_auto_reservation_completed", {
      userId: user.id,
      taskId: task.id,
      date,
      executeDate: plan.executeDate,
      status: result.status,
      candidateIndex: result.candidateIndex
    });
    return result;
    });
  }

  function librarySeatWaitlistStringValue(value, fallback = "") {
    if (value === undefined || value === null) return fallback;
    const text = String(value).trim();
    return text || fallback;
  }

  function librarySeatWaitlistStatusText(status) {
    const normalized = librarySeatWaitlistStringValue(status);
    if (normalized === "success") return "已预约成功";
    if (normalized === "failed") return "已停止";
    if (normalized === "stopped") return "已停止";
    if (normalized === "expired") return "时段已结束";
    return "监听中";
  }

  function librarySeatWaitlistTimeText(task) {
    const { startTime, endTime } = librarySeatWaitlistTimes(
      Number(task?.startMinute ?? task?.start_minute),
      Number(task?.endMinute ?? task?.end_minute)
    );
    return `${startTime} - ${endTime}`;
  }

  function librarySeatWaitlistPublic(row) {
    if (!row) return null;
    const status = librarySeatWaitlistStringValue(row.status) || "listening";
    return {
      id: row.id,
      enabled: Boolean(row.enabled),
      venueId: row.venue_id || null,
      venueName: row.venue_name || "",
      floorId: row.floor_id || null,
      floorName: row.floor_name || "",
      date: row.date || null,
      startMinute: Number.isInteger(row.start_minute) ? row.start_minute : null,
      endMinute: Number.isInteger(row.end_minute) ? row.end_minute : null,
      minLabel: Number.isInteger(row.min_label) ? row.min_label : 1,
      maxLabel: Number.isInteger(row.max_label) ? row.max_label : 45,
      seatLabels: Array.isArray(row.seat_labels) ? row.seat_labels : [],
      status,
      statusText: librarySeatWaitlistStatusText(status),
      lastMessage: row.last_message || null,
      lastAreaName: row.last_area_name || "",
      lastSeatLabel: row.last_seat_label || "",
      lastSeatId: row.last_seat_id || "",
      consecutiveFailures: Number.isInteger(row.consecutive_failures) ? row.consecutive_failures : 0,
      createdAt: row.created_at || null,
      updatedAt: row.updated_at || null,
      lastRunAt: row.last_run_at || null
    };
  }

  function librarySeatWaitlistRecord(userId, normalized, timestamp, targets, id = randomUUID()) {
    return {
      id,
      user_id: userId,
      venue_id: normalized.venueId,
      venue_name: normalized.venueName,
      floor_id: normalized.floorId,
      floor_name: normalized.floorName,
      date: normalized.date,
      start_minute: normalized.startMinute,
      end_minute: normalized.endMinute,
      min_label: normalized.minLabel,
      max_label: normalized.maxLabel,
      seat_labels: normalized.seatLabels,
      enabled: Boolean(normalized.enabled),
      status: "listening",
      last_message: null,
      last_area_name: "",
      last_seat_id: "",
      last_seat_label: "",
      consecutive_failures: 0,
      notify_app_id: String(targets?.appId || "").trim(),
      notify_wecom_id: String(targets?.wecomId || "").trim(),
      created_at: timestamp,
      updated_at: timestamp,
      last_run_at: null
    };
  }

  function librarySeatWaitlistWindowsOverlap(left, right) {
    if (!left || !right) return false;
    const sameDate = String(left.date) === String(right.date);
    if (!sameDate) return false;
    const leftStart = Number(left.startMinute ?? left.start_minute);
    const leftEnd = Number(left.endMinute ?? left.end_minute);
    const rightStart = Number(right.startMinute ?? right.start_minute);
    const rightEnd = Number(right.endMinute ?? right.end_minute);
    return Number.isFinite(leftStart) && Number.isFinite(leftEnd)
      && Number.isFinite(rightStart) && Number.isFinite(rightEnd)
      && leftStart < rightEnd && rightStart < leftEnd;
  }

  async function saveLibrarySeatWaitlist(userId, body, existing = null, targets = {}) {
    const normalized = normalizeLibrarySeatWaitlistInput(body);
    const timestamp = nowIso();
    if (!existing) {
      const rows = await repository.listLibrarySeatWaitlists(userId);
      const duplicate = rows.find((row) => row.enabled && librarySeatWaitlistWindowsOverlap(row, normalized));
      if (duplicate) {
        const error = new HttpError(
          409,
          "该日期时段已有正在监听的候补任务，请先停止或删除后再创建。",
          null,
          "LIBRARY_SEAT_WAITLIST_OVERLAP"
        );
        throw error;
      }
      const row = await repository.insertLibrarySeatWaitlist(librarySeatWaitlistRecord(userId, normalized, timestamp, targets));
      return librarySeatWaitlistPublic(row);
    }
    const merged = { ...existing, ...normalized };
    const rows = await repository.listLibrarySeatWaitlists(userId);
    const duplicate = rows.find((row) =>
      row.id !== existing.id && row.enabled && librarySeatWaitlistWindowsOverlap(row, merged)
    );
    if (duplicate) {
      const error = new HttpError(
        409,
        "调整后的时段与另一条正在监听的候补任务重叠。",
        null,
        "LIBRARY_SEAT_WAITLIST_OVERLAP"
      );
      throw error;
    }
    const changes = {
      venue_id: merged.venueId,
      venue_name: merged.venueName,
      floor_id: merged.floorId,
      floor_name: merged.floorName,
      date: merged.date,
      start_minute: merged.startMinute,
      end_minute: merged.endMinute,
      min_label: merged.minLabel,
      max_label: merged.maxLabel,
      seat_labels: merged.seatLabels,
      enabled: Boolean(merged.enabled)
    };
    if (!changes.enabled && existing.status === "listening") {
      changes.status = "stopped";
      changes.last_message = null;
    }
    if (changes.enabled && existing.status !== "listening") {
      changes.status = "listening";
      changes.consecutive_failures = 0;
      changes.last_message = null;
    }
    const row = await repository.updateLibrarySeatWaitlist(userId, existing.id, changes, timestamp);
    return librarySeatWaitlistPublic(row);
  }

  async function librarySeatWaitlistRequestTargets(userId, platformUserId = "") {
    const preference = await repository.getReminderPreference(userId);
    const preferenceRow = preference || {};
    return {
      appId: String(platformUserId || preferenceRow.app_recipient_id || "").trim(),
      wecomId: String(preferenceRow.recipient_id || "").trim()
    };
  }

  function librarySeatWaitlistFailureText(error) {
    const message = librarySeatWaitlistStringValue(error?.message, "座位候补检测失败。");
    const code = librarySeatWaitlistStringValue(error?.code);
    if (code === "LIBRARY_SEAT_AUTH_REQUIRED" || code === "LIBRARY_SEAT_AUTH_EXPIRED") {
      return "学校座位会话已失效，请重新登录学校账号后再次开启候补。";
    }
    return message;
  }

  async function notifyLibrarySeatWaitlist(user, task, result) {
    const appId = librarySeatWaitlistStringValue(task?.notify_app_id);
    const wecomId = librarySeatWaitlistStringValue(task?.notify_wecom_id);
    if (!appId) return null;
    const requestId = `library-seat-waitlist-${randomUUID()}`;
    const date = librarySeatWaitlistStringValue(task?.date);
    const timeText = librarySeatWaitlistTimeText(task);
    const floorName = librarySeatWaitlistStringValue(task?.floor_name);
    const kind = result?.status;
    const isSuccess = kind === "success";
    const seatLabel = librarySeatWaitlistStringValue(result?.seatLabel);
    const areaName = librarySeatWaitlistStringValue(result?.areaName);
    const items = [
      { key: "日期", value: date },
      { key: "时段", value: timeText },
      { key: "楼层", value: floorName }
    ];
    if (isSuccess) {
      items.unshift(
        { key: "座位号", value: `${seatLabel} 号` },
        { key: "阅览区", value: areaName }
      );
    }
    const payload = {
      idempotencyKey: `library-seat-waitlist-${task.id}-${kind}`,
      audience: { users: [appId] },
      channels: wecomId ? ["app", "wecom"] : ["app"],
      priority: isSuccess ? "high" : "normal",
      category: "campus.library-seat.waitlist",
      content: {
        kind: "text",
        title: isSuccess ? "座位候补预约成功" : "座位候补已停止",
        summary: isSuccess
          ? `已自动预约 ${floorName} ${seatLabel} 号座位`
          : librarySeatWaitlistStringValue(result?.message, "候补任务已停止。"),
        blocks: [{ type: "keyValue", items }]
      },
      source: { service: "campus-service", entityType: "librarySeatWaitlist", entityId: task.id },
      actions: [{
        id: "open-library-seat-reservation",
        label: "查看我的预约",
        deepLink: "mycontrol://open?destination=library-seat-reservation"
      }],
      ...(wecomId ? { wecom: { touser: wecomId } } : {})
    };
    if (!isSuccess) {
      items.push({ key: "原因", value: librarySeatWaitlistStringValue(result?.message, "检测多次失败。") });
      items.push({ key: "建议", value: "请打开座位预约重新开启候补或手动预约。" });
    }
    const sent = await sendCampusNotification(payload, { requestId });
    logger.info("library_seat_waitlist_notified", {
      userId: user?.id,
      taskId: task.id,
      kind,
      wecom: Boolean(wecomId)
    });
    return sent;
  }

  async function runLibrarySeatWaitlistTask(task, user, now = new Date()) {
    const runInput = librarySeatWaitlistRunInput(task);
    const plan = librarySeatWaitlistRunPlan(runInput, now);
    const nowValue = now.toISOString();
    if (!plan.due) {
      const result = {
        status: "expired",
        message: "候补时段已结束，未能预约成功。",
        areaName: null,
        seatId: null,
        seatLabel: null
      };
      await repository.finishLibrarySeatWaitlist(user.id, task.id, result, nowValue);
      return result;
    }
    const client = await librarySeatClient();
    const scanResult = await scanLibrarySeatWaitlist({
      task: runInput,
      client,
      now,
      maxAttemptsPerScan: LIBRARY_SEAT_WAITLIST_MAX_SCAN_ATTEMPTS
    });
    if (scanResult.status === "success") {
      const seat = scanResult.seat;
      const result = {
        status: "success",
        message: scanResult.message || "已自动预约成功。",
        areaName: seat.areaName,
        seatId: seat.seatId,
        seatLabel: seat.seatLabel
      };
      await repository.finishLibrarySeatWaitlist(user.id, task.id, result, nowValue);
      logger.info("audit_library_seat_waitlist_succeeded", {
        actorUserId: user.id,
        taskId: task.id,
        seatId: seat.seatId,
        seatLabel: seat.seatLabel,
        areaName: seat.areaName
      });
      await notifyLibrarySeatWaitlist(user, task, result).catch((error) => {
        logger.warn("library_seat_waitlist_notify_failed", { taskId: task.id, error: error?.message });
      });
      return result;
    }
    if (scanResult.status === "expired") {
      const result = {
        status: "expired",
        message: "候补时段已结束，未能预约成功。",
        areaName: null,
        seatId: null,
        seatLabel: null
      };
      await repository.finishLibrarySeatWaitlist(user.id, task.id, result, nowValue);
      return result;
    }
    // 学校明确拒绝（次数上限 / 信用 / 已有其它预约）时停止任务并告知原因，
    // 否则每 20 秒重试一次永远不会成功的请求，用户只会看到“一直候补中”。
    if (scanResult.status === "failed") {
      const result = {
        status: "failed",
        message: scanResult.message || "候补已停止。",
        areaName: null,
        seatId: null,
        seatLabel: null
      };
      await repository.finishLibrarySeatWaitlist(user.id, task.id, result, nowValue);
      logger.info("audit_library_seat_waitlist_failed", { actorUserId: user.id, taskId: task.id });
      await notifyLibrarySeatWaitlist(user, task, result).catch((error) => {
        logger.warn("library_seat_waitlist_notify_failed", { taskId: task.id, error: error?.message });
      });
      return result;
    }
    await repository.updateLibrarySeatWaitlist(user.id, task.id, {
      status: "listening",
      last_message: scanResult.message || null,
      last_run_at: nowValue,
      consecutive_failures: 0
    }, nowValue);
    return { status: "listening", message: scanResult.message || null };
  }

  /* ---------------------------------------------------------------- 座位自动预约任务 */

  function librarySeatAutoTaskStatusText(status) {
    const normalized = librarySeatWaitlistStringValue(status);
    if (normalized === "success") return "已预约成功";
    if (normalized === "partial") return "部分时段成功";
    if (normalized === "failed") return "未抢到";
    if (normalized === "stopped") return "已停用";
    if (normalized === "expired") return "已过期";
    if (normalized === "running") return "正在抢";
    if (normalized === "confirming") return "正在核对预约";
    if (normalized === "unconfirmed") return "提交结果待确认";
    return "等待执行";
  }

  function librarySeatAutoTaskPublic(row) {
    if (!row) return null;
    const status = librarySeatWaitlistStringValue(row.status) || "scheduled";
    const runAtMs = librarySeatAutoTaskRunAtMs(row);
    return {
      id: row.id,
      enabled: Boolean(row.enabled),
      venueId: row.venue_id || null,
      venueName: row.venue_name || "",
      floorId: row.floor_id || null,
      floorName: row.floor_name || "",
      date: row.date || null,
      startMinute: Number.isInteger(row.start_minute) ? row.start_minute : null,
      endMinute: Number.isInteger(row.end_minute) ? row.end_minute : null,
      timeSlots: librarySeatAutoTaskTimeSlots(row),
      slotResults: row.slot_results || [],
      minLabel: Number.isInteger(row.min_label) ? row.min_label : 1,
      maxLabel: Number.isInteger(row.max_label) ? row.max_label : 45,
      seatLabels: Array.isArray(row.seat_labels) ? row.seat_labels : [],
      preferredAreaId: row.preferred_area_id || "",
      runDate: row.run_date || null,
      runMinute: Number.isInteger(row.run_minute) ? row.run_minute : null,
      runSecond: Number.isInteger(row.run_second) ? row.run_second : 0,
      runAt: Number.isFinite(runAtMs) ? new Date(runAtMs).toISOString() : null,
      status,
      statusText: librarySeatAutoTaskStatusText(status),
      lastMessage: row.last_message || null,
      lastFailure: row.last_failure || null,
      lastAreaName: row.last_area_name || "",
      lastSeatLabel: row.last_seat_label || "",
      consecutiveFailures: Number(row.consecutive_failures) || 0,
      createdAt: row.created_at || null,
      updatedAt: row.updated_at || null,
      lastRunAt: row.last_run_at || null,
      timings: row.timings || null
    };
  }

  function librarySeatAutoTaskRecord(userId, normalized, timestamp, targets, id = randomUUID()) {
    return {
      id,
      user_id: userId,
      venue_id: normalized.venueId,
      venue_name: normalized.venueName,
      floor_id: normalized.floorId,
      floor_name: normalized.floorName,
      date: normalized.date,
      start_minute: normalized.startMinute,
      end_minute: normalized.endMinute,
      time_slots: normalized.timeSlots.length > 1 ? normalized.timeSlots : null,
      min_label: normalized.minLabel,
      max_label: normalized.maxLabel,
      seat_labels: normalized.seatLabels,
      preferred_area_id: normalized.preferredAreaId,
      run_date: normalized.runDate,
      run_minute: normalized.runMinute,
      run_second: normalized.runSecond,
      enabled: Boolean(normalized.enabled),
      status: "scheduled",
      last_message: null,
      last_area_name: "",
      last_seat_id: "",
      last_seat_label: "",
      consecutive_failures: 0,
      notify_app_id: String(targets?.appId || "").trim(),
      notify_wecom_id: String(targets?.wecomId || "").trim(),
      created_at: timestamp,
      updated_at: timestamp,
      last_run_at: null
    };
  }

  function librarySeatAutoTaskDuplicate(left, right) {
    if (!left || !right) return false;
    if (String(left.date || left.reservationDate) !== String(right.date || right.reservationDate)) return false;
    const leftRunDate = String(left.run_date ?? left.runDate ?? "");
    const rightRunDate = String(right.run_date ?? right.runDate ?? "");
    if (leftRunDate !== rightRunDate) return false;
    const leftRunMinute = Number(left.run_minute ?? left.runMinute);
    const rightRunMinute = Number(right.run_minute ?? right.runMinute);
    if (leftRunMinute !== rightRunMinute) return false;
    const leftRunSecond = Number(left.run_second ?? left.runSecond ?? 0);
    const rightRunSecond = Number(right.run_second ?? right.runSecond ?? 0);
    if (leftRunSecond !== rightRunSecond) return false;
    return librarySeatAutoTaskTimeSlots(left).some((a) => librarySeatAutoTaskTimeSlots(right)
      .some((b) => a.startMinute < b.endMinute && b.startMinute < a.endMinute));
  }

  async function saveLibrarySeatAutoTask(userId, body, existing = null, targets = {}) {
    const normalized = normalizeLibrarySeatAutoTaskInput(body);
    if (existing && normalized.enabled && (["success", "partial", "unconfirmed"].includes(existing.status)
      || existing.slot_results?.some((slot) => ["success", "confirming", "unconfirmed"].includes(slot.status)))) {
      throw new HttpError(409, "该任务已完成或提交结果待确认，请先查看我的预约。", null, "LIBRARY_SEAT_AUTO_TASK_COMPLETED");
    }
    const timestamp = nowIso();
    const rows = await repository.listLibrarySeatAutoTasks(userId);
    const duplicate = rows.find((row) => row.enabled
      && row.id !== existing?.id
      && librarySeatAutoTaskDuplicate(row, normalized));
    if (duplicate) {
      throw new HttpError(
        409,
        "该日期已有运行时间相同且预约时段重叠的任务，请调整时段或先停用原任务。",
        null,
        "LIBRARY_SEAT_AUTO_TASK_DUPLICATE"
      );
    }
    if (!existing) {
      const row = await repository.insertLibrarySeatAutoTask(
        librarySeatAutoTaskRecord(userId, normalized, timestamp, targets)
      );
      return librarySeatAutoTaskPublic(row);
    }
    const changes = {
      venue_id: normalized.venueId,
      venue_name: normalized.venueName,
      floor_id: normalized.floorId,
      floor_name: normalized.floorName,
      date: normalized.date,
      start_minute: normalized.startMinute,
      end_minute: normalized.endMinute,
      time_slots: normalized.timeSlots.length > 1 ? normalized.timeSlots : null,
      min_label: normalized.minLabel,
      max_label: normalized.maxLabel,
      seat_labels: normalized.seatLabels,
      preferred_area_id: normalized.preferredAreaId,
      run_date: normalized.runDate,
      run_minute: normalized.runMinute,
      run_second: normalized.runSecond,
      enabled: Boolean(normalized.enabled),
      run_lock_until: null,
      run_owner: null
    };
    if (!changes.enabled && existing.status !== "success") {
      changes.status = "stopped";
      changes.last_message = null;
    }
    if (changes.enabled && existing.status !== "success") {
      changes.status = "scheduled";
      changes.consecutive_failures = 0;
      changes.last_message = null;
      changes.last_failure = null;
      changes.slot_results = [];
    }
    const row = await repository.updateLibrarySeatAutoTask(userId, existing.id, changes, timestamp);
    preparedLibrarySeatTasks.delete(existing.id);
    return librarySeatAutoTaskPublic(row);
  }

  async function loadLibrarySeatAutoTaskLayout(prepared, input, taskId, userId = "") {
    if (!prepared || prepared.topology || prepared.topologyRefreshed) return prepared;
    if (prepared.layoutPromise) return prepared.layoutPromise;
    const requestId = Symbol("library-seat-layout");
    prepared.layoutRequestId = requestId;
    prepared.layoutPromise = (async () => {
      let seats;
      try {
        seats = await prepareLibrarySeatAutoTaskSeats({ task: input, client: prepared.client, topology: true });
      } catch (error) {
        // 布局只用于提前排好候选顺序；到点仍未完成时由实时空位路径接手，绝不阻塞预约。
        logger.warn("library_seat_auto_topology_prepare_failed", { taskId, code: error?.code || null,
          status: error?.status || null });
        seats = await prepareLibrarySeatAutoTaskSeats({ task: input, client: prepared.client });
      }
      if (preparedLibrarySeatTasks.get(taskId) !== prepared
        || prepared.layoutRequestId !== requestId || prepared.topologyRefreshed) return prepared;
      prepared.candidates = seats.candidates;
      prepared.topology = true;
      prepared.timings.topologyPreparedAt = new Date().toISOString();
      logger.info("library_seat_auto_topology_prepared", { taskId, userId,
        candidates: seats.candidates.length, topologyPreparedAt: prepared.timings.topologyPreparedAt });
      return prepared;
    })().finally(() => {
      if (prepared.layoutRequestId === requestId) prepared.layoutPromise = null;
    });
    return prepared.layoutPromise;
  }

  async function prepareLibrarySeatAutoTask(task, user, { topology = true } = {}) {
    const input = normalizeLibrarySeatAutoTaskInput(task);
    const fingerprint = JSON.stringify(input);
    const existing = preparedLibrarySeatTasks.get(task.id);
    if (existing?.fingerprint === fingerprint && Date.now() - existing.preparedAt < 120_000) {
      return topology ? loadLibrarySeatAutoTaskLayout(existing, input, task.id, user?.id) : existing;
    }
    for (const [id, value] of preparedLibrarySeatTasks) {
      if (Date.now() - value.preparedAt > 120_000) preparedLibrarySeatTasks.delete(id);
    }
    const jar = await readSessionJar();
    // 令牌本地兜底有效期只有 10 分钟，窗口拉长后不能要求它覆盖全程，否则每次预热
    // 都必然强制换一次令牌（多一个失败点）。运行中鉴权失败会自动换令牌重试。
    const tokenCoverageMs = Math.min(LIBRARY_SEAT_AUTO_TASK_RETRY_WINDOW_MS, 3 * 60_000);
    const minimumExpiry = Date.now() + LIBRARY_SEAT_AUTO_TASK_PREWARM_MS + tokenCoverageMs + 30_000;
    if (!cachedLibrarySeatToken(jar) || Date.parse(jar.meta.librarySeat.expiresAt) <= minimumExpiry) {
      const token = await getLibrarySeatMemberToken({ force: true });
      jar.meta ||= {};
      jar.meta.librarySeat = { token, capturedAt: new Date().toISOString(), expiresAt: libroomTokenExpiry(token) };
    }
    const timings = { scheduledAt: new Date(librarySeatAutoTaskRunAtMs(task)).toISOString(),
      preparedAt: null, topologyPreparedAt: null, claimedAt: null, startedAt: null,
      firstRequestAt: null, firstResponseAt: null, responseAt: null, attempts: 0, attemptLog: [] };
    const client = await librarySeatClient({ jar, persistSession: false, onSubmitRequest: () => {
      timings.firstRequestAt ||= new Date().toISOString();
    }, onSubmitResponse: () => {
      timings.responseAt = new Date().toISOString();
      timings.firstResponseAt ||= timings.responseAt;
    } });
    const prepared = { candidates: [], blocked: new Set(), pending: null, topology: false,
      topologyRefreshed: false, jar, client, timings, fingerprint, preparedAt: Date.now() };
    timings.preparedAt = new Date().toISOString();
    preparedLibrarySeatTasks.set(task.id, prepared);
    logger.info("library_seat_auto_task_prepared", { taskId: task.id, userId: user.id,
      preparedAt: timings.preparedAt });
    if (topology) await loadLibrarySeatAutoTaskLayout(prepared, input, task.id, user?.id);
    return prepared;
  }

  async function prepareLibrarySeatAutoTaskLayout(task, user = null) {
    const input = normalizeLibrarySeatAutoTaskInput(task);
    const fingerprint = JSON.stringify(input);
    const prepared = preparedLibrarySeatTasks.get(task.id);
    if (!prepared || prepared.fingerprint !== fingerprint) return null;
    return loadLibrarySeatAutoTaskLayout(prepared, input, task.id, user?.id);
  }

  async function claimLibrarySeatAutoTaskExecution(task, user, now = new Date()) {
    const owner = randomUUID();
    const claimedAtMs = Math.max(now.getTime(), Date.now());
    const claimedAt = new Date(claimedAtMs).toISOString();
    const lockUntil = new Date(claimedAtMs + LIBRARY_SEAT_AUTO_TASK_RETRY_WINDOW_MS + 60_000).toISOString();
    const claimed = await repository.claimLibrarySeatAutoTask(user.id, task.id, owner, claimedAt, lockUntil);
    return claimed ? { owner, task: claimed, claimedAt } : null;
  }

  async function runLibrarySeatAutoTaskSlots(task, input, prepared, shouldStop, recordFailure, recordAttemptResult, deadline) {
    const previousSuccess = (task.slot_results || []).find((slot) => slot.seatId && slot.status === "success");
    const previousSeat = previousSuccess || (task.slot_results || []).find((slot) => slot.seatId
      && ["confirming", "unconfirmed"].includes(slot.status));
    let lockedSeat = Boolean(previousSuccess);
    let candidateRejected = false;
    let seat = previousSeat ? { seatId: previousSeat.seatId, seatLabel: previousSeat.seatLabel,
      label: Number(previousSeat.seatLabel), areaName: previousSeat.areaName,
      areaId: previousSeat.areaId || input.preferredAreaId, tier: previousSeat.tier || "preferred" } : prepared.candidates[0];
    const runs = input.timeSlots.map((slot) => {
      const saved = (task.slot_results || []).find((row) => row.startMinute === slot.startMinute && row.endMinute === slot.endMinute);
      const pending = ["confirming", "unconfirmed"].includes(saved?.status);
      return { slot, nextAt: 0, lastFailure: saved?.lastFailure || null, seatUnavailable: false,
        result: saved?.status === "success" ? saved : null,
        prepared: { candidates: seat ? [seat] : [], blocked: new Set(), fixedSeat: true,
          pending: pending ? { ...seat, ...saved } : null, pendingRefused: false,
          pendingSince: pending ? Date.now() : 0, pendingCleanChecks: 0 }
      };
    });
    const slotResults = () => runs.map((run) => ({ ...run.slot, seatId: seat?.seatId || null,
      seatLabel: seat?.seatLabel || null, areaId: seat?.areaId || null, areaName: seat?.areaName || null, tier: seat?.tier || null,
      status: run.prepared.pending ? "confirming" : run.nextAt ? "retry" : "scheduled",
      message: run.prepared.pending ? "正在核对该时段预约。" : run.nextAt ? "等待下一次尝试。" : "等待提交。",
      ...run.result, lastFailure: run.lastFailure }));
    let resultsPersistedAt = 0;
    const persistSlotResults = async (force = false) => {
      if (!force && Date.now() - resultsPersistedAt < 1_000) return;
      resultsPersistedAt = Date.now();
      await repository.updateLibrarySeatAutoTask(task.user_id, task.id, { slot_results: slotResults() }, nowIso());
    };
    let lastFreshAvailabilitySignature = null;
    let repeatedAvailabilityCount = 0;
    try {
      // 每段首轮提交后再轮流重试；一个时段的退避或待确认不会独占整个窗口。
      while (Date.now() < deadline && runs.some((run) => !run.result)) {
        if (!seat) {
          if (await shouldStop()) break;
          try {
            const fresh = await prepareLibrarySeatAutoTaskSeats({ task: input, client: prepared.client, maxAreas: 10 });
            prepared.candidates = fresh.candidates;
            prepared.blocked = new Set();
            prepared.topologyRefreshed = true;
            seat = prepared.candidates[0];
            const availabilitySignature = prepared.candidates.map((candidate) => candidate.seatId).join("|");
            const repeatedAvailability = seat && availabilitySignature === lastFreshAvailabilitySignature;
            lastFreshAvailabilitySignature = availabilitySignature;
            repeatedAvailabilityCount = repeatedAvailability ? repeatedAvailabilityCount + 1 : 0;
            const repeatedDelay = repeatedAvailability
              ? Math.min(8_000, LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS * (2 ** Math.min(repeatedAvailabilityCount - 1, 4)))
              : 0;
            for (const run of runs.filter((item) => !item.result)) {
              run.prepared.candidates = seat ? [seat] : [];
              run.nextAt = seat ? Date.now() + repeatedDelay
                : Date.now() + LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS;
            }
          } catch (error) {
            for (const run of runs.filter((item) => !item.result)) {
              run.lastFailure = recordFailure(error, null, "availability", run.slot);
            }
            if (error?.status && error.status < 500 && error.status !== 429) throw error;
            for (const run of runs.filter((item) => !item.result)) {
              run.prepared.candidates = [];
              run.nextAt = Date.now() + LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS;
            }
          }
        }
        for (const run of runs) {
          if (!seat) break;
          if (run.result || run.nextAt > Date.now()) continue;
          if (await shouldStop()) break;
          const slotInput = { ...input, ...run.slot, timeSlots: [run.slot] };
          let scan;
          try {
            scan = await scanLibrarySeatAutoTask({ task: slotInput, client: prepared.client, prepared: run.prepared,
              now: new Date(), shouldStop, maxAttemptsPerScan: 1,
              onAttempt: () => { prepared.timings.attempts++; },
              onAttemptResult: (candidate, outcome) => recordAttemptResult(candidate, outcome, run.slot),
              onFailure: (error, candidate, stage) => {
                run.lastFailure = recordFailure(error, candidate, stage, run.slot);
              } });
          } catch (error) {
            run.lastFailure = recordFailure(error, seat, "submit", run.slot);
            // 学校排队/无响应属于可重试，别让一个时段把它整段判死。
            if (!error?.status || error.status >= 500 || error.status === 429) {
              run.nextAt = Date.now() + 2_000;
              continue;
            }
            scan = { status: "failed", message: error.message || "该时段预约失败。" };
          }
          if (scan.status === "success") lockedSeat = true;
          candidateRejected ||= scan.candidateRejected === true;
          run.seatUnavailable = scan.seatUnavailable === true;
          if (["success", "failed", "stopped", "expired", "inactive"].includes(scan.status)) {
            run.result = { status: run.prepared.pending ? "unconfirmed" : scan.status === "inactive" ? "stopped" : scan.status,
              message: scan.message || "该预约时段已结束。" };
          } else {
            run.nextAt = Date.now() + Math.max(LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS, Number(scan.retryAfterMs) || 0);
          }
          // 首次成功前保留候选回退；待确认请求必须先核实，不能带着未知预约换座。
          if (!lockedSeat && !runs.some((item) => item.prepared.pending)
            && (candidateRejected || runs.some((item) => item.seatUnavailable))) {
            prepared.blocked.add(seat.seatId);
            seat = prepared.candidates.find((candidate) => !prepared.blocked.has(candidate.seatId));
            candidateRejected = false;
            for (const item of runs.filter((row) => !row.result || row.seatUnavailable)) {
              item.result = null;
              item.seatUnavailable = false;
              item.prepared.candidates = seat ? [seat] : [];
              item.nextAt = seat ? 0 : Date.now() + LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS;
            }
            await persistSlotResults();
            break;
          }
          await persistSlotResults(scan.status === "confirming");
        }
        if (await shouldStop()) break;
        const pending = runs.filter((run) => !run.result);
        if (!pending.length) break;
        const delay = Math.max(1, Math.min(...pending.map((run) => run.nextAt)) - Date.now());
        await new Promise((resolve) => setTimeout(resolve, Math.min(delay, Math.max(1, deadline - Date.now()))));
      }
    } catch (error) {
      for (const run of runs.filter((item) => !item.result)) {
        run.lastFailure = recordFailure(error, seat, "run", run.slot);
      }
    }
    for (const run of runs) {
      run.result ||= run.prepared.pending
        ? { status: "unconfirmed", message: "提交结果待学校确认，请查看我的预约。" }
        : { status: "failed", message: run.lastFailure?.message || "该时段未能在本次尝试窗口内预约成功。" };
    }
    const successful = runs.filter((run) => run.result.status === "success").length;
    const unconfirmed = runs.filter((run) => run.result.status === "unconfirmed").length;
    return { status: unconfirmed ? "unconfirmed" : successful === runs.length ? "success" : successful ? "partial" : "failed",
      message: `已预约 ${successful}/${runs.length} 个时段。${unconfirmed ? `另有 ${unconfirmed} 个时段待确认，请查看我的预约。` : ""}`,
      seatId: seat?.seatId, seatLabel: seat?.seatLabel, areaName: seat?.areaName, slotResults: slotResults() };
  }

  async function runLibrarySeatAutoTask(task, user, now = new Date(), {
    shouldStop = () => false,
    preclaimed = null
  } = {}) {
    return librarySeatReservationQueue.run(user.id, async () => {
      const actualNow = new Date(Math.max(now.getTime(), Date.now()));
      const scheduledTask = preclaimed?.task || task;
      const plan = librarySeatAutoTaskRunPlan(scheduledTask, actualNow);
      if (!plan.due) {
        if (!plan.expired) return { status: "waiting", message: "还没到运行时间。" };
        const result = { status: "expired", message: "预约时段已结束，任务未执行。" };
        if (preclaimed) {
          await repository.finishLibrarySeatAutoTask(user.id, scheduledTask.id, result, actualNow.toISOString(), preclaimed.owner);
        } else {
          await repository.finishLibrarySeatAutoTask(user.id, scheduledTask.id, result, actualNow.toISOString());
        }
        return result;
      }
      let owner = preclaimed?.owner || randomUUID();
      let claimed = preclaimed?.task || null;
      if (!claimed) {
        // 没有调度器预认领时兜底到点认领；锁仍覆盖整个尝试窗口。
        claimed = await repository.claimLibrarySeatAutoTask(user.id, task.id, owner, actualNow.toISOString(),
          new Date(actualNow.getTime() + LIBRARY_SEAT_AUTO_TASK_RETRY_WINDOW_MS + 60_000).toISOString());
      }
      if (!claimed) return { status: "skipped", message: "任务已停用或正在执行。" };
      task = claimed;
      const input = normalizeLibrarySeatAutoTaskInput(task);
      const fingerprint = JSON.stringify(input);
      let prepared = preparedLibrarySeatTasks.get(task.id);
      let result;
      let lastFailure = null;
      const recordAttemptResult = (candidate, outcome, slot = input) => {
        if (!prepared || !candidate || !outcome) return;
        const timings = prepared.timings;
        timings.attemptLog ||= [];
        if (timings.attemptLog.length >= 100) timings.attemptLog.splice(0, timings.attemptLog.length - 99);
        timings.attemptLog.push({
          attempt: timings.attempts || null,
          seatId: candidate.seatId || null,
          seatLabel: candidate.seatLabel || (Number.isInteger(candidate.label) ? String(candidate.label) : null),
          tier: candidate.tier || null,
          areaName: candidate.areaName || null,
          startMinute: slot.startMinute,
          endMinute: slot.endMinute,
          status: outcome.status || null,
          durationMs: Number.isFinite(outcome.durationMs) ? outcome.durationMs : null,
          code: outcome.code || null,
          upstreamStatus: outcome.upstreamStatus || null,
          at: new Date().toISOString()
        });
      };
      const recordFailure = (error, seat, stage = "submit", slot = input) => {
        lastFailure = redact({ stage, code: error?.code || null, status: error?.status || null,
          message: error?.message || "自动预约执行失败。",
          upstreamCode: error?.details?.upstreamCode ?? null, upstreamStatus: error?.details?.upstreamStatus ?? null,
          seatId: seat?.seatId || null, seatLabel: seat?.seatLabel || null,
          areaId: seat?.areaId || null, areaName: seat?.areaName || null,
          date: input.date, startMinute: slot.startMinute, endMinute: slot.endMinute,
          attempt: prepared?.timings.attempts || 0, at: nowIso() });
        logger.warn("library_seat_auto_attempt_failed", { taskId: task.id, userId: user.id, ...lastFailure });
        return lastFailure;
      };
      try {
        const deadline = Math.min(Date.now() + LIBRARY_SEAT_AUTO_TASK_RETRY_WINDOW_MS, plan.endMs);
        // 放号高峰连「准备」都可能失败（拉不到空位/布局）。准备失败不等于没机会，
        // 在窗口内反复重试，学校一恢复就能立刻进入抢座。
        const needsPrepare = !prepared || prepared.fingerprint !== fingerprint
          || Date.now() - prepared.preparedAt > 120_000;
        if (needsPrepare) {
          prepared = null;
          while (!shouldStop() && Date.now() < deadline) {
            try {
              prepared = await prepareLibrarySeatAutoTask(task, user, { topology: false });
              break;
            } catch (error) {
              prepared = null;
              recordFailure(error, null, "prepare");
              if (error?.status && error.status < 500 && error.status !== 429) throw error;
              await new Promise((resolve) => setTimeout(resolve, Math.max(1, Math.min(2_000, deadline - Date.now()))));
            }
          }
          if (!prepared && !shouldStop()) {
            result = { status: "failed", message: lastFailure?.message
              ? `学校座位预约系统持续无响应，未能开始预约：${lastFailure.message}`
              : "学校座位预约系统持续无响应，未能开始预约。" };
          }
        }
        if (prepared) {
          prepared.timings.runEnteredAt ||= actualNow.toISOString();
          prepared.timings.claimedAt = preclaimed?.claimedAt || actualNow.toISOString();
          prepared.timings.schedulerDelayMs = Math.max(0, Date.now() - Date.parse(prepared.timings.scheduledAt));
          prepared.timings.startedAt = new Date().toISOString();
        }
        let repeatedAvailabilityCount = 0;
        let availabilityRetryDelayMs = 0;
        let lastTaskStateCheckAt = Date.now();
        const shouldStopScan = async () => {
          if (shouldStop() || Date.now() >= deadline) return true;
          // 同进程的停用/编辑由调度器立即取消；跨实例修改按两秒节流复核，避免每个座位都查库。
          if (!prepared?.timings.attempts || Date.now() - lastTaskStateCheckAt < 2_000) return false;
          lastTaskStateCheckAt = Date.now();
          const current = await repository.getLibrarySeatAutoTask(user.id, task.id);
          return !current?.enabled || current.run_owner !== owner
            || JSON.stringify(normalizeLibrarySeatAutoTaskInput(current)) !== fingerprint;
        };
        if (!result && prepared && input.timeSlots.length > 1) {
          result = await runLibrarySeatAutoTaskSlots(task, input, prepared, shouldStopScan, recordFailure,
            recordAttemptResult, deadline);
        }
        while (!result && prepared && !shouldStop() && Date.now() < deadline) {
          const scan = await scanLibrarySeatAutoTask({ task: input, client: prepared.client, prepared,
            now: new Date(), shouldStop: shouldStopScan, onAttempt: () => { prepared.timings.attempts++; },
            onAttemptResult: (candidate, outcome) => recordAttemptResult(candidate, outcome),
            onFailure: recordFailure,
            maxAttemptsPerScan: LIBRARY_SEAT_AUTO_TASK_CANDIDATE_SWEEP_LIMIT });
          if (scan.status === "success") {
            result = { status: "success", message: scan.message, areaName: scan.seat.areaName,
              seatId: scan.seat.seatId, seatLabel: scan.seat.seatLabel };
            break;
          }
          if (scan.status === "stopped") {
            if (!prepared.pending) result = scan;
            break;
          }
          if (scan.status === "failed") {
            result = { status: "failed", message: scan.message };
            break;
          }
          if (scan.status === "confirming") {
            await repository.updateLibrarySeatAutoTask(user.id, task.id,
              { status: "confirming", last_message: scan.message }, nowIso());
          }
          const preparedCandidatesExhausted = prepared.candidates.every((candidate) => prepared.blocked.has(candidate.seatId));
          let continueImmediately = false;
          if (!prepared.pending && (scan.status === "empty"
            || (scan.status === "retry" && prepared.topology && preparedCandidatesExhausted))) {
            if (await shouldStopScan()) {
              result = { status: "stopped", message: "任务已停止，已取消后续尝试。" };
              break;
            }
            try {
              const fresh = await prepareLibrarySeatAutoTaskSeats({ task: input, client: prepared.client, maxAreas: 10 });
              prepared.candidates = fresh.candidates;
              prepared.blocked = new Set();
              prepared.topology = false;
              prepared.topologyRefreshed = true;
              const availabilitySignature = fresh.candidates.map((candidate) => candidate.seatId).join("|");
              const repeatedAvailability = fresh.candidates.length > 0
                && availabilitySignature === prepared.lastFreshAvailabilitySignature;
              continueImmediately = fresh.candidates.length > 0 && !repeatedAvailability;
              prepared.lastFreshAvailabilitySignature = availabilitySignature;
              if (repeatedAvailability) {
                repeatedAvailabilityCount++;
                availabilityRetryDelayMs = Math.min(8_000,
                  LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS * (2 ** Math.min(repeatedAvailabilityCount - 1, 4)));
              } else {
                repeatedAvailabilityCount = 0;
                availabilityRetryDelayMs = 0;
              }
            } catch (error) {
              recordFailure(error, null, "availability");
              if (error?.status && error.status < 500 && error.status !== 429) throw error;
            }
          }
          if (continueImmediately && !prepared.pending) continue;
          const delay = Math.max(LIBRARY_SEAT_AUTO_TASK_RETRY_INTERVAL_MS, Number(scan.retryAfterMs) || 0,
            availabilityRetryDelayMs);
          const remaining = deadline - Date.now();
          if (delay >= remaining) break;
          await new Promise((resolve) => setTimeout(resolve, delay));
        }
        result ||= prepared?.pending
          ? { status: "unconfirmed", message: "提交结果仍待学校确认，请查看我的预约，任务已停止重复提交。" }
          : { status: shouldStop() ? "stopped" : "failed", message: shouldStop()
            ? "服务停止，任务已暂停。" : "尝试窗口内未能预约成功。" };
      } catch (error) {
        if (!lastFailure) recordFailure(error, null, prepared ? "run" : "prepare");
        result = { status: "failed", message: error.message || "自动预约执行失败。" };
        if (input.timeSlots.length > 1) {
          result.slotResults = input.timeSlots.map((slot) => {
            const saved = (task.slot_results || []).find((row) => row.startMinute === slot.startMinute && row.endMinute === slot.endMinute);
            if (saved && ["success", "confirming", "unconfirmed"].includes(saved.status)) {
              return { ...saved, status: saved.status === "confirming" ? "unconfirmed" : saved.status };
            }
            return { ...slot, status: "failed", message: result.message };
          });
          if (result.slotResults.some((slot) => slot.status === "unconfirmed")) result.status = "unconfirmed";
          else if (result.slotResults.some((slot) => slot.status === "success")) result.status = "partial";
        }
      } finally {
        if (prepared) {
          const timings = prepared.timings;
          timings.preparedLeadMs = timings.preparedAt
            ? Date.parse(timings.scheduledAt) - Date.parse(timings.preparedAt) : null;
          timings.topologyLeadMs = timings.topologyPreparedAt
            ? Date.parse(timings.scheduledAt) - Date.parse(timings.topologyPreparedAt) : null;
          timings.firstRequestDelayMs = timings.firstRequestAt
            ? Date.parse(timings.firstRequestAt) - Date.parse(timings.scheduledAt) : null;
          timings.requestDurationMs = timings.firstRequestAt && timings.firstResponseAt
            ? Date.parse(timings.firstResponseAt) - Date.parse(timings.firstRequestAt) : null;
          timings.totalDurationMs = timings.startedAt ? Date.now() - Date.parse(timings.startedAt) : null;
          if (result) result.timings = timings;
          await saveSessionJar(prepared.jar).catch((error) => logger.warn("library_seat_auto_session_save_failed",
            { taskId: task.id, code: error.code || null }));
        }
        preparedLibrarySeatTasks.delete(task.id);
      }
      result = redact({ ...result, lastFailure });
      await repository.finishLibrarySeatAutoTask(user.id, task.id, result, nowIso(), owner);
      logger.info("library_seat_auto_task_finished", { taskId: task.id, userId: user.id,
        status: result.status, message: result.message, lastFailure, timings: result.timings || null });
      return result;
    });
  }
  return {
    libroomFailureLog,
    issueLibroomMemberToken,
    getLibroomOfficialLoginUrl,
    getLibroomOfficialWebViewLogin,
    getLibrarySeatOfficialWebViewLogin,
    librarySeatClient,
    libroomClient,
    libroomSpaceId,
    libroomDate,
    autoReservationTaskPublic,
    saveAutoReservationTask,
    notifyAutoReservationTask,
    runAutoReservationTask,
    prepareAutoReservationTask,
    librarySeatWaitlistPublic,
    saveLibrarySeatWaitlist,
    librarySeatWaitlistRequestTargets,
    librarySeatWaitlistFailureText,
    notifyLibrarySeatWaitlist,
    runLibrarySeatWaitlistTask,
    librarySeatAutoTaskPublic,
    saveLibrarySeatAutoTask,
    runLibrarySeatAutoTask,
    prepareLibrarySeatAutoTask,
    prepareLibrarySeatAutoTaskLayout,
    claimLibrarySeatAutoTaskExecution
  };
}
