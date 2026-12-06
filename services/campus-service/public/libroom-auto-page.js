"use strict";

(function initLibroomAutoPage() {
  const api = window.HguCampusApi;
  const section = document.querySelector("#resvLibroomAuto");
  if (typeof api !== "function" || !section) return;
  const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (char) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[char]));
  const date = (offset = 0) => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Shanghai", year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date(Date.now() + offset * 86400000));
  const advanceDays = 2;
  const openTime = "07:00";
  const schoolTime = () => new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Shanghai", hourCycle: "h23", hour: "2-digit", minute: "2-digit"
  }).format(new Date());
  const bookableStart = "08:00";
  const bookableEnd = "21:45";
  let spaces = [];
  let tasks = [];
  let editing = "";

  section.insertAdjacentHTML("beforeend", `<section class="libroom-panel libroom-auto-panel"><div class="libroom-auto-head"><div><h3>自动预约任务</h3><p class="libroom-auto-hint">到点按候选顺序预约，无需保持页面打开。</p></div><button id="autoCreate" type="button">新建任务</button></div><div id="autoTasks" class="libroom-auto-tasks"><p class="libroom-output">正在加载自动预约任务...</p></div><form id="autoForm" class="libroom-auto-form" hidden><div class="libroom-auto-form-head"><h4 id="autoFormTitle">新建自动预约任务</h4><button id="autoCancel" class="ghost" type="button">取消</button></div><div class="libroom-auto-grid"><label><span>任务名称</span><input id="autoName" maxlength="80" required></label><label class="libroom-switch"><input id="autoEnabled" type="checkbox" checked><span>启用任务</span></label><label><span>预约目标日期 <small id="autoDateWeekday" class="libroom-auto-weekday"></small></span><input id="autoDate" type="date" required></label><label><span>任务运行日期 <small id="autoExecuteDateWeekday" class="libroom-auto-weekday"></small></span><input id="autoExecuteDate" type="date" required></label><label><span>运行时间</span><input id="autoTime" type="time" step="60" value="07:00" required></label></div><p class="libroom-auto-form-note">支持单人学习间和 3–10 人研讨间。可提前两天预约，默认按下一次 07:00 开放安排。明确占用后尝试下一候选。</p><div class="libroom-auto-candidates-head"><h4>候选空间和时段（按顺序尝试）</h4><button id="autoAdd" class="ghost" type="button">添加候选</button></div><div id="autoCandidates" class="libroom-auto-candidates"></div><div class="libroom-auto-grid"><label><span>申请主题</span><input id="autoTitle" maxlength="80" required></label><label><span>联系电话</span><input id="autoMobile" inputmode="numeric" maxlength="11" pattern="\\d{11}" required></label><label class="libroom-wide"><span>申请内容</span><textarea id="autoContent" maxlength="500" rows="3" required></textarea></label><label class="libroom-switch"><input id="autoOpen" type="checkbox"><span>公开本次申请</span></label></div><div class="libroom-actions"><button id="autoSave" type="submit">保存任务</button></div><p id="autoStatus" class="libroom-status" role="status" aria-live="polite"></p></form></section>`);

  const n = Object.fromEntries(["tasks", "create", "form", "formTitle", "cancel", "name", "enabled", "date", "dateWeekday", "executeDate", "executeDateWeekday", "time", "candidates", "add", "title", "content", "mobile", "open", "save", "status"].map((key) => [key, section.querySelector(`#auto${key[0].toUpperCase()}${key.slice(1)}`)]));
  n.time.min = openTime;
  n.time.max = "22:59";
  const status = (message, tone = "") => { n.status.textContent = message; n.status.dataset.tone = tone; };
  const optionHtml = (id) => (id && !spaces.some((space) => space.id === Number(id)) ? '<option value="" selected>请重新选择空间</option>' : "") + spaces.map((space) => `<option value="${space.id}"${space.id === Number(id) ? " selected" : ""}>${esc(space.name)}</option>`).join("");
  const weekday = (value) => value ? new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", weekday: "short" }).format(new Date(`${value}T12:00:00+08:00`)) : "";
  const ymd = (value) => {
    const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(value || ""));
    return match ? new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3]))) : null;
  };
  const addDate = (value, offset) => {
    const parsed = ymd(value);
    return parsed ? new Date(parsed.getTime() + offset * 86400000).toISOString().slice(0, 10) : date();
  };
  const defaultExecuteDate = (targetDate) => {
    const earliest = addDate(targetDate, -advanceDays);
    return earliest > date() ? earliest : date();
  };
  const updateDateWeekday = () => { n.dateWeekday.textContent = n.date.value ? `（${weekday(n.date.value)}）` : ""; };
  const updateExecuteDateWeekday = () => { n.executeDateWeekday.textContent = n.executeDate.value ? `（${weekday(n.executeDate.value)}）` : ""; };
  const syncExecuteDateBounds = () => {
    n.executeDate.min = defaultExecuteDate(n.date.value);
    n.executeDate.max = n.date.value || "";
    updateDateWeekday();
    updateExecuteDateWeekday();
  };
  const timeMinutes = (value) => {
    const match = /^(\d{2}):([0-5]\d)$/.exec(String(value || ""));
    return match ? Number(match[1]) * 60 + Number(match[2]) : NaN;
  };

  function candidateRow(value = {}) {
    const row = document.createElement("div");
    row.className = "libroom-auto-candidate";
    row.innerHTML = `<span class="libroom-auto-order"></span><select class="auto-space" required>${optionHtml(value.areaId)}</select><input class="auto-start" type="time" min="${bookableStart}" max="${bookableEnd}" step="900" value="${esc(value.startTime || "09:00")}" required><input class="auto-end" type="time" min="${bookableStart}" max="${bookableEnd}" step="900" value="${esc(value.endTime || "11:00")}" required><button class="ghost auto-up" type="button">上移</button><button class="ghost auto-down" type="button">下移</button><button class="ghost auto-remove" type="button">删除</button><input class="auto-participants" aria-label="参与成员学号" placeholder="团队成员学号，逗号分隔" maxlength="600" value="${esc((value.participants || []).join(","))}">`;
    row.querySelector(".auto-up").onclick = () => { if (row.previousElementSibling) row.parentNode.insertBefore(row, row.previousElementSibling); order(); };
    row.querySelector(".auto-down").onclick = () => { if (row.nextElementSibling) row.parentNode.insertBefore(row.nextElementSibling, row); order(); };
    row.querySelector(".auto-remove").onclick = () => { if (n.candidates.children.length === 1) return status("至少保留一个候选空间和时段。", "error"); row.remove(); order(); };
    n.candidates.append(row); order();
  }
  function order() { [...n.candidates.children].forEach((row, index) => { row.querySelector(".libroom-auto-order").textContent = `${index + 1}.`; }); }
  function fill(task = null) {
    n.name.value = task?.name || ""; n.enabled.checked = task ? Boolean(task.enabled) : true; n.title.value = task?.title || ""; n.content.value = task?.content || ""; n.mobile.value = task?.mobile || ""; n.open.checked = Boolean(task?.open);
    n.date.value = task?.reservationDate || task?.startDate || date(advanceDays + (schoolTime() < openTime ? 0 : 1));
    const savedDate = task?.executeDate || task?.execute_date || task?.runDate || task?.run_date;
    n.executeDate.value = savedDate >= addDate(n.date.value, -advanceDays) ? savedDate : defaultExecuteDate(n.date.value);
    n.time.value = task?.executeTime || openTime;
    n.candidates.replaceChildren(); (task?.candidates?.length ? task.candidates : [{ areaId: spaces[0]?.id, startTime: "09:00", endTime: "11:00" }]).forEach(candidateRow); syncExecuteDateBounds();
  }
  function validateCandidates() {
    for (const row of n.candidates.children) {
      const startInput = row.querySelector(".auto-start");
      const endInput = row.querySelector(".auto-end");
      const start = timeMinutes(startInput.value);
      const end = timeMinutes(endInput.value);
      const policy = spaces.find((space) => space.id === Number(row.querySelector(".auto-space").value))?.policy;
      const min = policy?.minMinutes ?? 60;
      const max = policy?.maxMinutes ?? 240;
      const message = start >= timeMinutes(bookableStart) && end <= timeMinutes(bookableEnd) && end - start >= min && end - start <= max
        ? ""
        : `候选需在 ${bookableStart}–${bookableEnd} 内，时长 ${min}–${max} 分钟。`;
      startInput.setCustomValidity(message);
      endInput.setCustomValidity(message);
      if (message) return false;
    }
    return true;
  }
  function value() { return { name: n.name.value.trim(), enabled: n.enabled.checked, reservationDate: n.date.value, executeDate: n.executeDate.value, executeTime: n.time.value, candidates: [...n.candidates.children].map((row) => ({ areaId: Number(row.querySelector(".auto-space").value), startTime: row.querySelector(".auto-start").value, endTime: row.querySelector(".auto-end").value, participants: row.querySelector(".auto-participants").value.split(/[,，\s]+/).filter(Boolean) })), title: n.title.value.trim(), content: n.content.value.trim(), mobile: n.mobile.value.trim(), open: n.open.checked }; }
  function resultText(task) { return !task.lastStatus ? "尚未执行" : task.lastStatus === "succeeded" ? `最近执行成功（第 ${(task.lastCandidateIndex ?? 0) + 1} 个候选）` : `最近执行${task.lastStatus === "unconfirmed" ? "结果待确认" : task.lastStatus === "stopped" ? "已停止" : "失败"}：${task.lastMessage || "未返回具体原因"}`; }
  function executionDetails(task) {
    const attempts = Array.isArray(task.lastAttempts) ? task.lastAttempts : [];
    const timings = task.lastTimings;
    if (!attempts.length && !timings) return "";
    const milliseconds = (value) => Number.isFinite(value) ? `${Math.round(value)} 毫秒` : "未记录";
    const time = (value) => value && Number.isFinite(Date.parse(value))
      ? new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", hourCycle: "h23", hour: "2-digit", minute: "2-digit", second: "2-digit", fractionalSecondDigits: 3 }).format(new Date(value)) : "未记录";
    const labels = { LIBROOM_BUSY: "学校繁忙", LIBROOM_NOT_OPEN: "尚未开放", LIBROOM_RATE_LIMITED: "学校限流", UPSTREAM_CAPACITY_EXCEEDED: "本地请求额度已满" };
    const rows = attempts.map((attempt) => {
      const outcome = attempt.status === "succeeded" ? "成功" : attempt.uncertain ? "结果待确认"
        : attempt.conflict ? "时段冲突" : labels[attempt.code] || "失败";
      const request = attempt.requestedAt ? `提交 ${time(attempt.requestedAt)} · 响应耗时 ${milliseconds(attempt.requestDurationMs)}`
        : attempt.startedAt ? "本次未发出预约提交" : "提交时间未记录";
      return `<p>候选 ${esc((attempt.candidateIndex ?? 0) + 1)} · 第 ${esc(attempt.attempt || 1)} 次 · ${esc(outcome)}<br>${esc(request)}${attempt.retryDelayMs != null ? ` · 重试等待 ${esc(milliseconds(attempt.retryDelayMs))}` : ""}${attempt.message ? `<br>${esc(attempt.message)}` : ""}</p>`;
    }).join("");
    const summary = timings ? `<p>计划 ${esc(time(timings.scheduledAt))} · 首次提交 ${esc(time(timings.firstRequestAt))}<br>首次提交延迟 ${esc(milliseconds(timings.firstRequestDelayMs))} · 总耗时 ${esc(milliseconds(timings.totalDurationMs))}</p>` : "";
    return `<details class="libroom-auto-result"><summary>执行明细 · ${attempts.length} 次尝试</summary>${summary}${rows}</details>`;
  }
  function render() {
    if (!tasks.length) { n.tasks.innerHTML = '<p class="libroom-output">还没有自动预约任务，点击“新建任务”开始设置。</p>'; return; }
    n.tasks.innerHTML = tasks.map((task) => { const reservationDate = task.reservationDate || task.startDate || ""; const executeDate = task.executeDate || task.execute_date || task.runDate || task.run_date || ""; const executeText = executeDate ? `${executeDate}（${weekday(executeDate)}） ${task.executeTime}` : `进入可约窗口后 ${task.executeTime}`; const badge = esc(task.statusText || (task.enabled ? "待执行" : "已停用")); return `<article class="libroom-auto-task" data-id="${esc(task.id)}"><div><div class="libroom-auto-task-title"><strong>${esc(task.name)}</strong><span class="libroom-auto-badge${task.enabled ? " is-enabled" : ""}">${badge}</span></div><p>目标日期：${esc(reservationDate || "未设置")}${reservationDate ? `（${esc(weekday(reservationDate))}）` : ""} · 运行：${esc(executeText)} · 候选 ${Array.isArray(task.candidates) ? task.candidates.length : 0} 个</p><p class="libroom-auto-result">最近执行结果：${esc(resultText(task))}</p>${executionDetails(task)}</div><div class="libroom-auto-task-actions"><button class="ghost" data-action="edit">编辑</button><button class="ghost" data-action="toggle">${task.enabled ? "停用" : "启用"}</button><button class="ghost" data-action="delete">删除</button></div></article>`; }).join("");
    n.tasks.querySelectorAll("[data-action]").forEach((button) => { button.onclick = async () => { const task = tasks.find((item) => item.id === button.closest("[data-id]").dataset.id); if (!task) return; if (button.dataset.action === "edit") { editing = task.id; n.formTitle.textContent = "编辑自动预约任务"; fill(task); n.form.hidden = false; return; } try { if (button.dataset.action === "delete") { if (!window.confirm(`确定删除“${task.name}”吗？`)) return; await api(`/api/campus/libroom/auto-reservations/${encodeURIComponent(task.id)}`, { method: "DELETE" }); } else await api(`/api/campus/libroom/auto-reservations/${encodeURIComponent(task.id)}`, { method: "PUT", body: { ...task, enabled: !task.enabled } }); } catch (error) { status(error.message || "操作失败，请稍后重试。", "error"); } load(); }; });
  }
  async function load() { try { tasks = await api("/api/campus/libroom/auto-reservations"); render(); } catch (error) { n.tasks.innerHTML = `<p class="libroom-status" data-tone="error">${esc(error.message || "自动预约任务加载失败。")}</p>`; } }
  async function loadSpaces() { try { const payload = await api("/api/campus/libroom/spaces"); spaces = (Array.isArray(payload) ? payload : []).map((space) => ({ id: Number(space.id ?? space.area_id ?? space.areaId), policy: space.bookingPolicy, name: `${String(space.name ?? space.area_name ?? space.areaName ?? `空间 ${space.id}`)}（${bookableStart} - ${bookableEnd}）` })).filter((space) => space.id > 0 && !space.policy?.requiresOfficial); } catch { spaces = []; } }
  n.date.min = date(); n.executeDate.min = date(); n.date.addEventListener("input", () => { if (!editing) n.executeDate.value = defaultExecuteDate(n.date.value); syncExecuteDateBounds(); }); n.executeDate.addEventListener("input", updateExecuteDateWeekday); n.candidates.addEventListener("input", validateCandidates); n.add.onclick = () => candidateRow(); n.cancel.onclick = () => { n.form.hidden = true; status(""); }; n.create.onclick = () => { editing = ""; n.formTitle.textContent = "新建自动预约任务"; fill(); n.form.hidden = false; n.form.scrollIntoView({ behavior: "smooth", block: "start" }); }; n.form.onsubmit = async (event) => { event.preventDefault(); validateCandidates(); if (!n.form.reportValidity()) return; n.save.disabled = true; status("正在保存自动预约任务..."); try { const path = editing ? `/api/campus/libroom/auto-reservations/${encodeURIComponent(editing)}` : "/api/campus/libroom/auto-reservations"; await api(path, { method: editing ? "PUT" : "POST", body: value() }); n.form.hidden = true; status("自动预约任务已保存。", "ok"); await load(); } catch (error) { status(error.message || "自动预约任务保存失败。", "error"); } finally { n.save.disabled = false; } };
  let spacesPromise = null;
  const ensureSpaces = () => spacesPromise || (spacesPromise = loadSpaces());
  function route() { return ensureSpaces().then(load); }
  document.addEventListener("resv:activate", (event) => { if (event.detail?.view === "libroom" && event.detail?.tab === "auto") route(); });
  document.addEventListener("resv:refresh", (event) => { if (event.detail?.view === "libroom" && event.detail?.tab === "auto") { spacesPromise = null; route(); } });
  document.addEventListener("resv:reset", () => { tasks = []; spacesPromise = null; n.tasks.innerHTML = ""; });
  // 仅在预约页直接加载，避免登录前发请求。
  if (window.HguReservation?.isRoute()) route();
})();
