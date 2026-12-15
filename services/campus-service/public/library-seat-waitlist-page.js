"use strict";

// 图书馆座位：候补预约页签（持续监听释放座位并立即自动预约）。
// 与安卓端「候补预约」共用 /api/campus/library-seat/waitlists；网页的「自动预约任务」
// 走 /auto-tasks，两套数据物理隔离，不要互相引用。
// 挂载点由 reservation-hub.js 提供：#resvSeatWaitlistListen。
(function initLibrarySeatWaitlistPage() {
  const api = window.HguCampusApi;
  const mount = document.querySelector("#resvSeatWaitlistListen");
  if (typeof api !== "function" || !mount) return;

  if (!document.querySelector("link[data-library-seat-waitlist-page]")) {
    const stylesheet = document.createElement("link");
    stylesheet.rel = "stylesheet";
    stylesheet.href = "./library-seat-waitlist-page.css?v=20261215-seat-standby-v1";
    stylesheet.dataset.librarySeatWaitlistPage = "1";
    document.head.append(stylesheet);
  }

  const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (char) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[char]));
  const pad2 = (value) => String(value).padStart(2, "0");
  const minuteText = (minutes) => `${pad2(Math.floor(Number(minutes) / 60))}:${pad2(Number(minutes) % 60)}`;
  const weekdayText = (value) => {
    const parsed = new Date(`${value}T12:00:00+08:00`);
    if (!value || Number.isNaN(parsed.getTime())) return "";
    return new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", weekday: "short" }).format(parsed);
  };
  const localDate = (offset = 0) => new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Shanghai", year: "numeric", month: "2-digit", day: "2-digit"
  }).format(new Date(Date.now() + offset * 86400000));

  const SCHOOL_HINT = '学校账号未连接或已过期，请先到 <a href="#campus">一卡通</a> 页面连接学校账号。';

  function errorText(error) {
    if (!error) return "操作失败。";
    if (error.code === "SCHOOL_ACCOUNT_REQUIRED") return SCHOOL_HINT;
    return esc(error.message || "操作失败。");
  }

  function setStatus(node, message, tone = "") {
    if (!node) return;
    node.innerHTML = message;
    node.dataset.tone = tone;
  }

  // 候补时段开放 08:00 - 21:30，单次最长 4 小时（与安卓端、服务端校验一致）。
  const WINDOW_START = 8 * 60;
  const WINDOW_END = 21 * 60 + 30;
  const MAX_DURATION = 240;
  const SECOND_FLOOR = /^(?:第)?(?:二|2)(?:层|楼)$|^(?:2F|F2)$/i;

  function startOptions() {
    const options = [];
    for (let minute = WINDOW_START; minute <= WINDOW_END - 15; minute += 15) options.push(minute);
    return options;
  }

  function endOptions(startMinute) {
    const start = Number(startMinute);
    const last = Math.min(start + MAX_DURATION, WINDOW_END);
    const options = [];
    for (let minute = start + 15; minute <= last; minute += 15) options.push(minute);
    return options;
  }

  const shared = { overview: null, venues: [], dates: [] };

  async function ensureOverview() {
    if (shared.overview) return shared.overview;
    const overview = await api("/api/campus/library-seat/overview");
    shared.overview = overview;
    shared.venues = Array.isArray(overview?.venues) ? overview.venues : [];
    const schoolDates = (Array.isArray(overview?.dates) ? overview.dates : []).filter((item) => /^\d{4}-\d{2}-\d{2}$/.test(item));
    // 学校 21:55 才放次日号，日期列表与查询 / 自动任务保持一致。
    shared.dates = [...new Set([...schoolDates, localDate(0), localDate(1)])].sort();
    return overview;
  }

  mount.innerHTML = `
    <section class="resv-panel">
      <div class="resv-panel-head">
        <div><h3>新建候补任务</h3><p>座位被占时自动监听释放座位并立即预约；与安卓端候补预约共用同一批任务。</p></div>
      </div>
      <form id="seatStandbyForm" class="resv-fields is-waitlist">
        <label class="resv-field"><span>场馆</span><select id="seatStandbyVenue" required></select></label>
        <label class="resv-field"><span>楼层</span><select id="seatStandbyFloor" required></select></label>
        <label class="resv-field"><span>预约日期</span><select id="seatStandbyDate" required></select></label>
        <label class="resv-field"><span>开始时间</span><select id="seatStandbyStart" required></select></label>
        <label class="resv-field"><span>结束时间</span><select id="seatStandbyEnd" required></select></label>
        <div class="resv-field"><span>选座方式</span>
          <div class="resv-switch is-small seat-waitlist-mode" role="group" aria-label="选座方式">
            <button type="button" data-standby-mode="range" class="is-active" aria-pressed="true">座位范围</button>
            <button type="button" data-standby-mode="specified" aria-pressed="false">指定 1-45 号座位</button>
          </div>
        </div>
        <div id="seatStandbyRange" class="seat-waitlist-span">
          <div class="seat-waitlist-range">
            <label class="resv-field"><span>最小座位号</span><input id="seatStandbyMin" type="number" min="1" max="999" value="1" inputmode="numeric"></label>
            <label class="resv-field"><span>最大座位号</span><input id="seatStandbyMax" type="number" min="1" max="999" value="45" inputmode="numeric"></label>
          </div>
          <p id="seatStandbyRangeHint" class="resv-muted seat-waitlist-note"></p>
        </div>
        <div id="seatStandbyPick" class="seat-waitlist-pick seat-waitlist-span" hidden>
          <p id="seatStandbyPickSummary" class="resv-muted seat-waitlist-note"></p>
          <div id="seatStandbySeatMap" class="seat-waitlist-seatmap" role="group" aria-label="二层 1-45 号座位"></div>
        </div>
        <p class="resv-open-hint seat-waitlist-span">开启后由服务端持续监听：所选范围一旦释放座位会立即预约，并发送 App 消息与企业微信提醒（需已连接学校账号）。</p>
        <div class="resv-actions is-waitlist-actions">
          <span class="resv-muted seat-waitlist-submit-hint">任务会运行到预约成功、时段结束或被手动停止为止。</span>
          <button id="seatStandbySubmit" type="submit">开启候补监听</button>
        </div>
      </form>
      <p id="seatStandbyStatus" class="resv-status" role="status" aria-live="polite"></p>
    </section>
    <section class="resv-panel">
      <div class="resv-panel-head">
        <div><h3>我的候补任务</h3><p>开启后由服务端持续监听，成功即自动结束；停止或删除后不会自动提交预约。</p></div>
        <button id="seatStandbyReload" class="ghost" type="button">刷新</button>
      </div>
      <div id="seatStandbyList" class="resv-list"><div class="resv-empty">打开本页签后自动加载。</div></div>
      <p id="seatStandbyListStatus" class="resv-status" role="status" aria-live="polite"></p>
    </section>`;

  const s = {
    form: mount.querySelector("#seatStandbyForm"),
    venue: mount.querySelector("#seatStandbyVenue"), floor: mount.querySelector("#seatStandbyFloor"),
    date: mount.querySelector("#seatStandbyDate"), start: mount.querySelector("#seatStandbyStart"),
    end: mount.querySelector("#seatStandbyEnd"),
    rangeBox: mount.querySelector("#seatStandbyRange"), min: mount.querySelector("#seatStandbyMin"),
    max: mount.querySelector("#seatStandbyMax"), rangeHint: mount.querySelector("#seatStandbyRangeHint"),
    pickBox: mount.querySelector("#seatStandbyPick"), pickSummary: mount.querySelector("#seatStandbyPickSummary"),
    seatMap: mount.querySelector("#seatStandbySeatMap"),
    submit: mount.querySelector("#seatStandbySubmit"), status: mount.querySelector("#seatStandbyStatus"),
    reload: mount.querySelector("#seatStandbyReload"), list: mount.querySelector("#seatStandbyList"),
    listStatus: mount.querySelector("#seatStandbyListStatus")
  };

  const state = {
    loaded: false, loading: false, creating: false, busyTaskId: "",
    tasks: [], date: "", startMinute: 540, endMinute: 660,
    mode: "range", selectedLabels: new Set(), floorSeats: [], floorSeatsLoading: false
  };
  let resetVersion = 0;
  let seatMapRequest = 0;

  function currentVenue() {
    return shared.venues.find((item) => String(item.id) === String(s.venue.value)) || null;
  }

  function secondFloorOf(venue) {
    const floors = Array.isArray(venue?.floors) ? venue.floors : [];
    return floors.find((floor) => SECOND_FLOOR.test(String(floor?.name || "").trim())) || null;
  }

  function currentFloor() {
    const venue = currentVenue();
    const floors = Array.isArray(venue?.floors) ? venue.floors : [];
    return floors.find((floor) => String(floor.id) === String(s.floor.value)) || null;
  }

  function syncSubmitEnabled() {
    s.submit.disabled = state.creating || !shared.venues.length;
  }

  function fillFloorSelect(preferredId = "") {
    const venue = currentVenue();
    const floors = Array.isArray(venue?.floors) ? venue.floors : [];
    if (!floors.length) {
      s.floor.innerHTML = '<option value="">该场馆没有楼层信息</option>';
      return;
    }
    s.floor.innerHTML = floors.map((floor) => `<option value="${esc(floor.id)}">${esc(floor.name)}</option>`).join("");
    const target = floors.find((floor) => String(floor.id) === String(preferredId)) || secondFloorOf(venue) || floors[0];
    s.floor.value = String(target?.id || "");
  }

  function fillEndOptions(preferredEnd = null) {
    const options = endOptions(state.startMinute);
    const preferred = Number(preferredEnd);
    const fallback = options.includes(state.startMinute + 120) ? state.startMinute + 120 : options.at(-1);
    state.endMinute = options.includes(preferred) ? preferred : fallback;
    s.end.innerHTML = options.map((minute) => `<option value="${minute}"${minute === state.endMinute ? " selected" : ""}>${minuteText(minute)}</option>`).join("");
    s.end.value = String(state.endMinute);
  }

  function syncRangeHint() {
    const floor = currentFloor();
    const min = String(s.min.value || "").trim() || "?";
    const max = String(s.max.value || "").trim() || "?";
    s.rangeHint.textContent = `候补座位范围：${floor?.name || "所选楼层"} ${min}-${max} 号座位（含两端），范围内释放座位时立即预约。`;
  }

  function renderPickSummary() {
    const floor = secondFloorOf(currentVenue()) || currentFloor();
    const labels = [...state.selectedLabels].sort((a, b) => a - b);
    const free = state.floorSeats.filter((seat) => seat && seat.isFree).length;
    const parts = [`${floor?.name || "二层"} · 共 45 个座位`];
    parts.push(state.floorSeatsLoading ? "正在查询实时状态..." : state.floorSeats.length ? `当前空闲 ${free} 个` : "暂未取到实时状态，仍可按号选择");
    parts.push(labels.length ? `已选 ${labels.length} 个：${labels.join("、")}` : "未选择座位");
    s.pickSummary.textContent = parts.join(" · ");
  }

  function seatStateClass(seat) {
    if (!seat) return "is-unknown";
    if (seat.isFree) return "is-free";
    return String(seat.status || "").toUpperCase() === "IN_USE" ? "is-used" : "is-locked";
  }

  function seatStateText(seat) {
    if (!seat) return "状态未知";
    if (seat.isFree) return "空闲";
    return seat.statusText || "不可预约";
  }

  function renderSeatMap() {
    if (state.mode !== "specified") return;
    const byLabel = new Map();
    state.floorSeats.forEach((seat) => {
      const label = Number(seat?.label);
      if (Number.isInteger(label) && label >= 1 && label <= 45 && !byLabel.has(label)) byLabel.set(label, seat);
    });
    const rows = [];
    for (let row = 0; row < 9; row += 1) {
      if (row === 3 || row === 6) rows.push('<div class="seat-waitlist-wall" aria-hidden="true"></div>');
      const cells = [];
      for (let col = 0; col < 5; col += 1) {
        const label = row * 5 + col + 1;
        const seat = byLabel.get(label);
        const selected = state.selectedLabels.has(label);
        const stateText = seatStateText(seat);
        cells.push(`<button type="button" class="seat-waitlist-seat ${seatStateClass(seat)}${selected ? " is-selected" : ""}" data-standby-seat="${label}" aria-pressed="${selected}" title="${label} 号 · ${esc(stateText)}" aria-label="${label} 号，${esc(stateText)}${selected ? "，已选择" : ""}">${label}</button>`);
      }
      rows.push(`<div class="seat-waitlist-row">${cells.join("")}</div>`);
    }
    s.seatMap.innerHTML = rows.join("");
    renderPickSummary();
  }

  function renderMode() {
    const specified = state.mode === "specified";
    s.rangeBox.hidden = specified;
    s.pickBox.hidden = !specified;
    s.floor.disabled = specified;
    mount.querySelectorAll("[data-standby-mode]").forEach((button) => {
      const active = button.dataset.standbyMode === state.mode;
      button.classList.toggle("is-active", active);
      button.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncRangeHint();
    if (specified) renderSeatMap();
  }

  async function loadFloorSeats() {
    const venue = currentVenue();
    const floor = secondFloorOf(venue);
    if (!venue || !floor || !/^\d{4}-\d{2}-\d{2}$/.test(state.date)) return;
    const request = ++seatMapRequest;
    const version = resetVersion;
    state.floorSeatsLoading = true;
    state.floorSeats = [];
    renderSeatMap();
    try {
      const areaQuery = new URLSearchParams({
        venueId: String(venue.id), floorId: String(floor.id), date: state.date,
        startMinute: String(state.startMinute), endMinute: String(state.endMinute),
        pageSize: "50", currentPage: "1"
      });
      const payload = await api(`/api/campus/library-seat/areas?${areaQuery.toString()}`);
      if (request !== seatMapRequest || version !== resetVersion) return;
      const areas = (Array.isArray(payload) ? payload : Array.isArray(payload?.areas) ? payload.areas : [])
        .filter((area) => area && area.id);
      const lists = await Promise.all(areas.map((area) => {
        const seatQuery = new URLSearchParams({
          roomId: String(area.id), date: state.date, startMinute: String(state.startMinute),
          endMinute: String(state.endMinute), amPm: "0"
        });
        return api(`/api/campus/library-seat/seats?${seatQuery.toString()}`).catch(() => []);
      }));
      if (request !== seatMapRequest || version !== resetVersion) return;
      state.floorSeats = lists
        .flatMap((list) => (Array.isArray(list) ? list : []))
        .filter((seat) => { const label = Number(seat?.label); return Number.isInteger(label) && label >= 1 && label <= 45; })
        .sort((a, b) => Number(a.label) - Number(b.label));
      state.floorSeatsLoading = false;
      renderSeatMap();
    } catch (error) {
      if (request !== seatMapRequest || version !== resetVersion) return;
      state.floorSeatsLoading = false;
      state.floorSeats = [];
      renderSeatMap();
      setStatus(s.status, `二层座位状态查询失败：${errorText(error)} 仍可按座位号直接选择。`, "warning");
    }
  }

  function changeMode(mode) {
    if (mode === state.mode) {
      if (mode === "specified") void loadFloorSeats();
      return;
    }
    if (mode === "specified") {
      const floor = secondFloorOf(currentVenue());
      if (!floor) {
        setStatus(s.status, "未找到图书馆二层楼层，无法使用指定 1-45 号座位。", "error");
        return;
      }
      state.mode = "specified";
      state.selectedLabels = new Set();
      s.floor.value = String(floor.id);
      setStatus(s.status, "");
      renderMode();
      void loadFloorSeats();
      return;
    }
    state.mode = "range";
    renderMode();
  }

  function seatScopeText(task) {
    const labels = Array.isArray(task?.seatLabels)
      ? task.seatLabels.map(Number).filter((label) => Number.isInteger(label)).sort((a, b) => a - b)
      : [];
    if (labels.length) return `指定 ${labels.join("、")} 号座位`;
    const min = Number.isInteger(task?.minLabel) ? task.minLabel : 1;
    const max = Number.isInteger(task?.maxLabel) ? task.maxLabel : 45;
    return `${min}-${max} 号座位`;
  }

  function waitlistTimeText(task) {
    if (!Number.isInteger(task?.startMinute) || !Number.isInteger(task?.endMinute)) return "";
    return `${minuteText(task.startMinute)} - ${minuteText(task.endMinute)}`;
  }

  function taskListening(task) {
    return Boolean(task?.enabled) && (task?.status || "listening") === "listening";
  }

  function taskTone(task) {
    if (task.status === "success") return "is-ok";
    if (task.status === "failed" || task.status === "expired") return "is-bad";
    return taskListening(task) ? "is-info" : "";
  }

  function renderTasks() {
    if (!state.tasks.length) {
      s.list.innerHTML = '<div class="resv-empty">还没有候补任务，选好日期、时段与座位范围后在上方开启监听。</div>';
      return;
    }
    s.list.innerHTML = state.tasks.map((task) => {
      const listening = taskListening(task);
      const disabled = state.busyTaskId === String(task.id) ? " disabled" : "";
      const title = [task.venueName, task.floorName, seatScopeText(task)].filter(Boolean).join(" · ");
      const timeText = [task.date ? `${task.date}（${weekdayText(task.date)}）` : "", waitlistTimeText(task)].filter(Boolean).join(" ");
      const successLine = task.status === "success" && task.lastSeatLabel
        ? `<p class="resv-item-meta">已预约：${esc([task.lastAreaName, `${task.lastSeatLabel} 号座位`].filter(Boolean).join(" · "))}</p>`
        : "";
      const messageLine = task.lastMessage ? `<p class="resv-item-meta">最近结果：${esc(task.lastMessage)}</p>` : "";
      const stopButton = listening
        ? `<button class="ghost" type="button" data-standby-stop="${esc(task.id)}"${disabled}>停止监听</button>`
        : ["stopped", "failed"].includes(task.status)
          ? `<button type="button" data-standby-resume="${esc(task.id)}"${disabled}>重新开启</button>`
          : "";
      return `<article class="resv-item" data-standby-task="${esc(task.id)}">
        <div class="resv-item-head"><span class="resv-item-title">${esc(title)}</span><span class="resv-badge ${taskTone(task)}">${esc(task.statusText || task.status || "监听中")}</span></div>
        <p class="resv-item-meta">${esc(timeText || "—")}</p>
        ${successLine}${messageLine}
        <div class="resv-item-actions">${stopButton}<button class="ghost" type="button" data-standby-delete="${esc(task.id)}"${disabled}>删除</button></div>
      </article>`;
    }).join("");
  }

  async function loadTasks() {
    const version = resetVersion;
    try {
      const rows = await api("/api/campus/library-seat/waitlists");
      if (version !== resetVersion) return;
      state.tasks = Array.isArray(rows) ? rows : [];
      renderTasks();
    } catch (error) {
      if (version !== resetVersion) return;
      s.list.innerHTML = `<div class="resv-empty">${errorText(error)}</div>`;
    }
  }

  async function runTaskAction(kind, id) {
    if (state.busyTaskId) return;
    const task = state.tasks.find((item) => String(item.id) === String(id));
    if (!task) return;
    const scope = seatScopeText(task);
    const when = `${task.date || ""} ${waitlistTimeText(task)}`.trim();
    if (kind === "delete") {
      if (!window.confirm(`确定删除 ${when}、${scope} 的候补监听吗？删除后需要重新配置。`)) return;
    } else if (kind === "stop") {
      if (!window.confirm(`停止候补监听？\n\n将停止 ${when}、${scope} 的候补监听，停止期间不会自动提交预约。`)) return;
    } else if (kind === "resume") {
      if (!window.confirm(`重新开启候补监听？\n\n将恢复监听 ${when}、${scope}。`)) return;
    }
    state.busyTaskId = String(id);
    renderTasks();
    setStatus(s.listStatus, kind === "delete" ? "正在删除候补任务..." : "正在更新候补任务...");
    try {
      if (kind === "delete") {
        await api(`/api/campus/library-seat/waitlists/${encodeURIComponent(id)}`, { method: "DELETE" });
      } else {
        await api(`/api/campus/library-seat/waitlists/${encodeURIComponent(id)}`, { method: "PUT", body: { enabled: kind === "resume" } });
      }
      state.busyTaskId = "";
      setStatus(s.listStatus, kind === "delete" ? "候补任务已删除。" : kind === "stop" ? "已停止候补监听。" : "候补监听已重新开启。", "ok");
      await loadTasks();
    } catch (error) {
      state.busyTaskId = "";
      renderTasks();
      setStatus(s.listStatus, errorText(error), "error");
    }
  }

  function fillSelects() {
    s.venue.innerHTML = shared.venues.length
      ? shared.venues.map((venue) => `<option value="${esc(venue.id)}">${esc(venue.name)}</option>`).join("")
      : '<option value="">暂无可选场馆</option>';
    s.date.innerHTML = shared.dates.map((date) => `<option value="${esc(date)}">${esc(date)}（${esc(weekdayText(date))}）</option>`).join("");
    s.start.innerHTML = startOptions().map((minute) => `<option value="${minute}"${minute === state.startMinute ? " selected" : ""}>${minuteText(minute)}</option>`).join("");
    state.date = shared.dates[0] || localDate(0);
    state.mode = "range";
    state.selectedLabels = new Set();
    s.venue.value = shared.venues[0]?.id || "";
    s.date.value = state.date;
    s.start.value = String(state.startMinute);
    fillFloorSelect();
    fillEndOptions(state.startMinute + 120);
    renderMode();
    syncSubmitEnabled();
  }

  mount.querySelectorAll("[data-standby-mode]").forEach((button) => {
    button.addEventListener("click", () => changeMode(button.dataset.standbyMode === "specified" ? "specified" : "range"));
  });

  s.seatMap.addEventListener("click", (event) => {
    const button = event.target.closest?.("[data-standby-seat]");
    if (!button) return;
    const label = Number(button.dataset.standbySeat);
    if (!Number.isInteger(label) || label < 1 || label > 45) return;
    if (state.selectedLabels.has(label)) state.selectedLabels.delete(label);
    else state.selectedLabels.add(label);
    renderSeatMap();
    setStatus(s.status, "");
  });

  s.venue.addEventListener("change", () => {
    state.selectedLabels = new Set();
    if (state.mode === "specified") {
      const floor = secondFloorOf(currentVenue());
      if (!floor) {
        state.mode = "range";
        fillFloorSelect();
        renderMode();
        setStatus(s.status, "未找到图书馆二层楼层，已切换为「座位范围」。", "warning");
        return;
      }
      fillFloorSelect(String(floor.id));
      renderMode();
      void loadFloorSeats();
      return;
    }
    fillFloorSelect();
    renderMode();
  });
  s.floor.addEventListener("change", renderMode);
  s.date.addEventListener("change", () => {
    state.date = s.date.value;
    renderMode();
    if (state.mode === "specified") void loadFloorSeats();
  });
  s.start.addEventListener("change", () => {
    state.startMinute = Number(s.start.value);
    fillEndOptions(state.endMinute);
    renderMode();
    if (state.mode === "specified") void loadFloorSeats();
  });
  s.end.addEventListener("change", () => {
    state.endMinute = Number(s.end.value);
    renderMode();
    if (state.mode === "specified") void loadFloorSeats();
  });
  s.min.addEventListener("input", () => { syncRangeHint(); setStatus(s.status, ""); });
  s.max.addEventListener("input", () => { syncRangeHint(); setStatus(s.status, ""); });

  s.list.addEventListener("click", (event) => {
    const button = event.target.closest?.("[data-standby-stop], [data-standby-resume], [data-standby-delete]");
    if (!button) return;
    if (button.dataset.standbyStop) runTaskAction("stop", button.dataset.standbyStop);
    else if (button.dataset.standbyResume) runTaskAction("resume", button.dataset.standbyResume);
    else if (button.dataset.standbyDelete) runTaskAction("delete", button.dataset.standbyDelete);
  });

  s.reload.addEventListener("click", () => {
    if (state.loaded) loadTasks();
    else init();
  });

  s.form.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (state.creating) return;
    const venue = currentVenue();
    const floor = currentFloor();
    if (!venue || !floor) {
      setStatus(s.status, "请选择场馆和楼层。", "error");
      return;
    }
    const date = s.date.value;
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
      setStatus(s.status, "请先选择预约日期。", "error");
      return;
    }
    const startMinute = Number(s.start.value);
    const endMinute = Number(s.end.value);
    if (!Number.isInteger(startMinute) || !Number.isInteger(endMinute) || endMinute <= startMinute) {
      setStatus(s.status, "请选择有效的候补时段。", "error");
      return;
    }
    if (endMinute - startMinute > MAX_DURATION) {
      setStatus(s.status, "座位候补时段不能超过 4 小时。", "error");
      return;
    }
    let minLabel = 1;
    let maxLabel = 45;
    let seatLabels = [];
    if (state.mode === "specified") {
      seatLabels = [...state.selectedLabels].sort((a, b) => a - b);
      if (!seatLabels.length) {
        setStatus(s.status, "请在 1-45 号座位图中至少选择一个座位。", "error");
        return;
      }
      if (seatLabels.some((label) => label < 1 || label > 45)) {
        setStatus(s.status, "指定座位号需在 1 至 45 之间。", "error");
        return;
      }
      minLabel = seatLabels[0];
      maxLabel = seatLabels[seatLabels.length - 1];
    } else {
      minLabel = Number(s.min.value);
      maxLabel = Number(s.max.value);
      if (!Number.isInteger(minLabel) || !Number.isInteger(maxLabel)
        || minLabel < 1 || maxLabel > 999 || minLabel > maxLabel) {
        setStatus(s.status, "座位号需为 1 至 999 的整数，且最小号不能大于最大号。", "error");
        return;
      }
    }
    const scope = state.mode === "specified" ? `指定 ${seatLabels.join("、")} 号座位` : `${minLabel}-${maxLabel} 号座位`;
    const confirmText = [
      "开启候补监听？",
      "",
      [venue.name, floor.name].filter(Boolean).join(" · "),
      `${date} ${minuteText(startMinute)} - ${minuteText(endMinute)}`,
      scope,
      "检测到范围内释放座位后会自动预约，并发送 App 消息与企业微信提醒。"
    ].join("\n");
    if (!window.confirm(confirmText)) return;
    state.creating = true;
    syncSubmitEnabled();
    s.submit.textContent = "正在开启...";
    setStatus(s.status, "正在开启候补监听...");
    try {
      await api("/api/campus/library-seat/waitlists", {
        method: "POST",
        body: {
          venueId: venue.id, floorId: floor.id, venueName: venue.name, floorName: floor.name,
          date, startMinute, endMinute, minLabel, maxLabel, seatLabels, enabled: true
        }
      });
      setStatus(s.status, "候补监听已开启，检测到释放座位将自动预约。", "ok");
      await loadTasks();
    } catch (error) {
      setStatus(s.status, errorText(error), "error");
    } finally {
      state.creating = false;
      s.submit.textContent = "开启候补监听";
      syncSubmitEnabled();
    }
  });

  async function init() {
    if (state.loaded || state.loading) return;
    state.loading = true;
    const version = resetVersion;
    s.venue.innerHTML = '<option value="">正在加载场馆...</option>';
    s.floor.innerHTML = "";
    s.date.innerHTML = "";
    s.start.innerHTML = "";
    s.end.innerHTML = "";
    setStatus(s.status, "正在读取图书馆座位配置...");
    try {
      await ensureOverview();
      if (version !== resetVersion) return;
      state.loaded = true;
      fillSelects();
      setStatus(s.status, shared.venues.length ? "" : "学校接口没有返回场馆配置。", shared.venues.length ? "" : "warning");
      await loadTasks();
    } catch (error) {
      if (version !== resetVersion) return;
      setStatus(s.status, errorText(error), "error");
    } finally {
      if (version === resetVersion) state.loading = false;
    }
  }

  document.addEventListener("resv:reset", () => {
    resetVersion += 1;
    seatMapRequest += 1;
    state.loaded = false;
    state.loading = false;
    state.creating = false;
    state.busyTaskId = "";
    state.tasks = [];
    state.mode = "range";
    state.selectedLabels = new Set();
    state.floorSeats = [];
    state.floorSeatsLoading = false;
    shared.overview = null;
    shared.venues = [];
    shared.dates = [];
    s.form.reset();
    s.venue.innerHTML = "";
    s.floor.innerHTML = "";
    s.date.innerHTML = "";
    s.start.innerHTML = "";
    s.end.innerHTML = "";
    s.min.value = "1";
    s.max.value = "45";
    s.submit.textContent = "开启候补监听";
    s.submit.disabled = false;
    s.list.innerHTML = '<div class="resv-empty">打开本页签后自动加载。</div>';
    setStatus(s.listStatus, "");
    setStatus(s.status, "");
    renderMode();
    syncSubmitEnabled();
  });
  document.addEventListener("resv:activate", (event) => {
    if (event.detail?.view !== "seat" || event.detail?.tab !== "waitlist-listen") return;
    if (state.loaded) loadTasks();
    else init();
  });
  document.addEventListener("resv:refresh", (event) => {
    if (event.detail?.view !== "seat" || event.detail?.tab !== "waitlist-listen") return;
    if (state.loaded) loadTasks();
    else init();
  });
})();
