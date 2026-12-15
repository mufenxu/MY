"use strict";

// 「预约」入口的统一外壳：一个导航项 + 两级页签（研讨间 / 图书馆座位）
// 以及面向预约中心所有动态/静态 <select> 的珍珠玻璃自定义选择器（桌面浮层 + 手机底部抽屉）。
// 各子页签的实现分别放在 libroom-page.js、libroom-records-page.js、
// libroom-auto-page.js、library-seat-page.js、library-seat-waitlist-page.js。
(function initReservationHub() {
  const nav = document.querySelector(".quick-nav");
  const main = document.querySelector(".main-content");
  if (!nav || !main) return;

  // 旧版本或重复执行可能留下多余的导航项/面板，先归一到「只有一个入口」。
  const navLinks = [...nav.querySelectorAll('a[href="#reservation"]')];
  navLinks.slice(1).forEach((node) => node.remove());
  const existingSections = [...document.querySelectorAll("#reservation")];
  existingSections.slice(1).forEach((node) => node.remove());

  // 已经由本脚本初始化过（脚本被引入两次）就直接返回。
  if (existingSections[0] && existingSections[0].querySelector(".resv-switch")) return;
  // 旧版本留下的残缺面板直接淘汰，按当前结构重建。
  if (existingSections[0]) {
    existingSections[0].remove();
    navLinks[0]?.remove();
  }

  if (!document.querySelector("link[data-resv-hub]")) {
    const stylesheet = document.createElement("link");
    stylesheet.rel = "stylesheet";
    stylesheet.href = "./reservation-hub.css?v=20261215-resv-ui-v2";
    stylesheet.dataset.resvHub = "1";
    document.head.append(stylesheet);
  }

  if (!navLinks[0]?.isConnected) {
    const link = document.createElement("a");
    link.href = "#reservation";
    link.innerHTML = '<svg class="nav-icon" viewBox="0 0 24 24" aria-hidden="true"><path fill-rule="evenodd" d="M8.2 2.7a1.2 1.2 0 0 1 1.2 1.2v1.2h5.2V3.9a1.2 1.2 0 0 1 2.4 0v1.2h.2a3 3 0 0 1 3 3v9.7a3 3 0 0 1-3 3H6.8a3 3 0 0 1-3-3V8.1a3 3 0 0 1 3-3h.2V3.9a1.2 1.2 0 0 1 1.2-1.2Zm-1.3 6.6v1.5h10.2V9.3H6.9Zm2.1 3.3a1.15 1.15 0 1 0 0 2.3 1.15 1.15 0 0 0 0-2.3Zm6 0a1.15 1.15 0 1 0 0 2.3 1.15 1.15 0 0 0 0-2.3Zm-3 3.1a1.15 1.15 0 1 0 0 2.3 1.15 1.15 0 0 0 0-2.3Z"/></svg><span>预约</span>';
    nav.insertBefore(link, nav.querySelector('a[href="#campus"]') || null);
  }

  const section = document.createElement("section");
  section.id = "reservation";
  section.className = "app-section resv-section";
  section.innerHTML = `
    <div class="section-head resv-hero">
      <div class="resv-hero-copy">
        <p class="eyebrow">校园空间</p>
        <h2>预约中心</h2>
        <p>研讨间与图书馆座位统一在这里办理，提交结果以学校预约系统记录为准。</p>
      </div>
      <button id="resvReloadButton" class="ghost resv-reload-btn" type="button">
        <svg class="resv-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M20 12a8 8 0 1 1-2.34-5.66M20 4v5h-5"/></svg>
        <span>刷新数据</span>
      </button>
    </div>
    <div class="resv-switch" role="tablist" aria-label="预约类型">
      <button type="button" role="tab" data-resv-view="libroom" aria-selected="true"><svg class="resv-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 19h16M6 19V7a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v12M9 10h6M9 14h4"/></svg><span>研讨间</span></button>
      <button type="button" role="tab" data-resv-view="seat" aria-selected="false" tabindex="-1"><svg class="resv-ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 13V7a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v6M4 13h16v4H4zM6 17v3M18 17v3"/></svg><span>图书馆座位</span></button>
    </div>
    <div id="resvLibroomView" class="resv-view" data-resv-root="libroom">
      <div class="resv-tabs" role="tablist" aria-label="研讨间功能">
        <button type="button" role="tab" data-resv-tab="book" aria-selected="true">单次预约</button>
        <button type="button" role="tab" data-resv-tab="records" aria-selected="false" tabindex="-1">已约空间</button>
        <button type="button" role="tab" data-resv-tab="auto" aria-selected="false" tabindex="-1">自动任务</button>
      </div>
      <div id="resvLibroomBook" class="resv-tabpanel" role="tabpanel" data-resv-panel="book"></div>
      <div id="resvLibroomRecords" class="resv-tabpanel" role="tabpanel" data-resv-panel="records" hidden></div>
      <div id="resvLibroomAuto" class="resv-tabpanel" role="tabpanel" data-resv-panel="auto" hidden></div>
    </div>
    <div id="resvSeatView" class="resv-view" data-resv-root="seat" hidden>
      <div class="resv-tabs" role="tablist" aria-label="图书馆座位功能">
        <button type="button" role="tab" data-resv-tab="query" aria-selected="true">查询座位</button>
        <button type="button" role="tab" data-resv-tab="records" aria-selected="false" tabindex="-1">我的预约</button>
        <button type="button" role="tab" data-resv-tab="waitlist" aria-selected="false" tabindex="-1">自动预约任务</button>
        <button type="button" role="tab" data-resv-tab="waitlist-listen" aria-selected="false" tabindex="-1">候补预约</button>
      </div>
      <div id="resvSeatQuery" class="resv-tabpanel" role="tabpanel" data-resv-panel="query"></div>
      <div id="resvSeatRecords" class="resv-tabpanel" role="tabpanel" data-resv-panel="records" hidden></div>
      <div id="resvSeatWaitlist" class="resv-tabpanel" role="tabpanel" data-resv-panel="waitlist" hidden></div>
      <div id="resvSeatWaitlistListen" class="resv-tabpanel" role="tabpanel" data-resv-panel="waitlist-listen" hidden></div>
    </div>`;
  main.append(section);

  /* ------------------------------------------------------------------ 自定义珍珠玻璃下拉器 */

  const controllers = new Map();
  const valueDesc = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, "value");
  const indexDesc = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, "selectedIndex");
  const disabledDesc = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, "disabled");
  const mobileQuery = typeof window.matchMedia === "function" ? window.matchMedia("(max-width: 640px)") : null;
  let activeController = null;
  let menuSeq = 0;

  let backdrop = document.querySelector(".resv-select-backdrop");
  if (!backdrop) {
    backdrop = document.createElement("div");
    backdrop.className = "resv-select-backdrop";
    backdrop.hidden = true;
    document.body.append(backdrop);
  }

  function isMobileSheet() {
    return Boolean(mobileQuery && mobileQuery.matches);
  }

  function labelTitleOf(select) {
    const aria = select.getAttribute("aria-label");
    if (aria) return aria.trim();
    const label = select.closest("label");
    const span = label?.querySelector(":scope > span");
    if (span) {
      const clone = span.cloneNode(true);
      clone.querySelectorAll("small").forEach((node) => node.remove());
      const text = clone.textContent.trim();
      if (text) return text;
    }
    if (select.classList.contains("auto-space")) return "候选空间";
    return "选项";
  }

  function closeActive(restoreFocus = false) {
    if (!activeController) return;
    const current = activeController;
    activeController = null;
    current.close(restoreFocus);
  }

  backdrop.addEventListener("click", () => closeActive(false));

  document.addEventListener("pointerdown", (event) => {
    if (!activeController) return;
    const target = event.target;
    if (activeController.wrapper.contains(target) || activeController.menu.contains(target)) return;
    closeActive(false);
  });

  document.addEventListener("keydown", (event) => {
    if (!activeController) return;
    if (event.key === "Escape") {
      event.preventDefault();
      closeActive(true);
    }
  });

  window.addEventListener("resize", () => {
    if (activeController) activeController.position();
  });

  window.addEventListener("scroll", (event) => {
    if (!activeController || isMobileSheet()) return;
    if (activeController.menu.contains(event.target)) return;
    activeController.position();
  }, true);

  function enhanceSelect(select) {
    if (!(select instanceof HTMLSelectElement) || controllers.has(select) || select.multiple) return;

    const wrapper = document.createElement("div");
    wrapper.className = "resv-select";
    if (select.classList.contains("auto-space")) wrapper.dataset.selectRole = "auto-space";

    const menuId = `resvSelectMenu${++menuSeq}`;
    const trigger = document.createElement("button");
    trigger.type = "button";
    trigger.className = "resv-select-trigger";
    trigger.setAttribute("aria-haspopup", "listbox");
    trigger.setAttribute("aria-expanded", "false");
    trigger.setAttribute("aria-controls", menuId);
    trigger.innerHTML = '<span class="resv-select-value"></span><span class="resv-select-chevron" aria-hidden="true"></span>';

    const valueNode = trigger.querySelector(".resv-select-value");

    const menu = document.createElement("div");
    menu.id = menuId;
    menu.className = "resv-select-menu";
    menu.hidden = true;
    menu.innerHTML = `
      <div class="resv-select-sheet-head">
        <span class="resv-select-sheet-grip" aria-hidden="true"></span>
        <div class="resv-select-sheet-bar">
          <strong class="resv-select-sheet-title"></strong>
          <button type="button" class="resv-select-sheet-close" aria-label="关闭">×</button>
        </div>
      </div>
      <div class="resv-select-options" role="listbox"></div>`;

    const sheetTitle = menu.querySelector(".resv-select-sheet-title");
    const sheetClose = menu.querySelector(".resv-select-sheet-close");
    const listNode = menu.querySelector(".resv-select-options");

    select.parentNode.insertBefore(wrapper, select);
    wrapper.append(trigger, select);
    select.classList.add("resv-native-select");
    select.tabIndex = -1;
    select.setAttribute("aria-hidden", "true");
    document.body.append(menu);

    let openState = false;
    let optionButtons = [];
    let highlightedIndex = -1;

    function syncLabel() {
      const selected = select.options[select.selectedIndex] || select.options[0] || null;
      const text = selected ? selected.textContent.trim() : "请选择";
      valueNode.textContent = text;
      valueNode.classList.toggle("is-placeholder", !selected || selected.value === "");
      trigger.disabled = Boolean(select.disabled);
      wrapper.classList.toggle("is-disabled", Boolean(select.disabled));
      wrapper.classList.toggle("is-empty", !select.options.length);
      if (openState) {
        optionButtons.forEach((btn, idx) => {
          const isSelected = idx === select.selectedIndex;
          btn.classList.toggle("is-selected", isSelected);
          btn.setAttribute("aria-selected", isSelected ? "true" : "false");
        });
      }
    }

    function setHighlight(nextIndex) {
      if (!optionButtons.length) return;
      let index = nextIndex;
      if (index < 0) index = 0;
      if (index >= optionButtons.length) index = optionButtons.length - 1;
      highlightedIndex = index;
      optionButtons.forEach((btn, idx) => btn.classList.toggle("is-highlighted", idx === index));
      optionButtons[index]?.scrollIntoView({ block: "nearest" });
    }

    function moveHighlight(step) {
      if (!optionButtons.length) return;
      let cursor = highlightedIndex < 0 ? Math.max(0, select.selectedIndex) : highlightedIndex;
      for (let i = 0; i < optionButtons.length; i += 1) {
        cursor = (cursor + step + optionButtons.length) % optionButtons.length;
        if (!optionButtons[cursor].disabled) {
          setHighlight(cursor);
          return;
        }
      }
    }

    function commitIndex(index) {
      const option = select.options[index];
      if (!option || option.disabled) return;
      const changed = select.selectedIndex !== index;
      if (indexDesc?.set) indexDesc.set.call(select, index);
      else select.selectedIndex = index;
      wrapper.classList.remove("is-invalid");
      syncLabel();
      closeActive(true);
      if (changed) {
        select.dispatchEvent(new Event("input", { bubbles: true }));
        select.dispatchEvent(new Event("change", { bubbles: true }));
      }
    }

    function renderOptions() {
      const title = labelTitleOf(select);
      sheetTitle.textContent = `选择${title}`;
      listNode.setAttribute("aria-label", title);
      listNode.replaceChildren();
      optionButtons = [];
      highlightedIndex = select.selectedIndex;

      if (!select.options.length) {
        const empty = document.createElement("div");
        empty.className = "resv-select-empty";
        empty.textContent = "暂无可选项";
        listNode.append(empty);
        return;
      }

      const frag = document.createDocumentFragment();
      [...select.options].forEach((option, idx) => {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.role = "option";
        btn.className = "resv-select-option";
        const selected = idx === select.selectedIndex;
        btn.classList.toggle("is-selected", selected);
        btn.setAttribute("aria-selected", selected ? "true" : "false");
        btn.disabled = Boolean(option.disabled);
        const textSpan = document.createElement("span");
        textSpan.className = "resv-select-option-text";
        textSpan.textContent = option.textContent.trim();
        const checkSpan = document.createElement("span");
        checkSpan.className = "resv-select-option-check";
        checkSpan.setAttribute("aria-hidden", "true");
        btn.append(textSpan, checkSpan);
        btn.addEventListener("click", (event) => {
          event.preventDefault();
          commitIndex(idx);
        });
        btn.addEventListener("pointerenter", () => {
          if (!btn.disabled) setHighlight(idx);
        });
        optionButtons.push(btn);
        frag.append(btn);
      });
      listNode.append(frag);
    }

    function position() {
      if (!openState) return;
      if (isMobileSheet()) {
        menu.classList.add("is-sheet");
        menu.classList.remove("is-dropup");
        menu.style.left = "";
        menu.style.top = "";
        menu.style.minWidth = "";
        menu.style.maxWidth = "";
        listNode.style.maxHeight = "";
        backdrop.hidden = false;
        document.documentElement.classList.add("resv-sheet-open");
        return;
      }

      menu.classList.remove("is-sheet");
      backdrop.hidden = true;
      document.documentElement.classList.remove("resv-sheet-open");

      const rect = trigger.getBoundingClientRect();
      if (rect.width === 0 && rect.height === 0) {
        closeActive(false);
        return;
      }
      const vw = window.innerWidth;
      const vh = window.innerHeight;
      const margin = 12;
      const gap = 6;
      const minW = Math.min(Math.max(rect.width, 148), vw - margin * 2);
      const maxW = Math.min(Math.max(rect.width + 120, 360), vw - margin * 2);
      menu.style.minWidth = `${Math.round(minW)}px`;
      menu.style.maxWidth = `${Math.round(maxW)}px`;

      const spaceBelow = Math.max(0, vh - rect.bottom - margin - gap);
      const spaceAbove = Math.max(0, rect.top - margin - gap);
      const dropUp = spaceBelow < 220 && spaceAbove > spaceBelow;
      const avail = Math.max(120, Math.min(312, dropUp ? spaceAbove : spaceBelow));
      listNode.style.maxHeight = `${Math.round(avail - 12)}px`;
      menu.classList.toggle("is-dropup", dropUp);

      const menuW = Math.min(menu.offsetWidth || minW, maxW);
      const menuH = menu.offsetHeight || avail;
      const left = Math.max(margin, Math.min(rect.left, vw - margin - menuW));
      const top = dropUp ? Math.max(margin, rect.top - gap - menuH) : Math.min(vh - margin - menuH, rect.bottom + gap);
      menu.style.left = `${Math.round(left)}px`;
      menu.style.top = `${Math.round(top)}px`;
    }

    function open() {
      if (select.disabled || !select.isConnected) return;
      if (activeController && activeController !== controller) closeActive(false);
      renderOptions();
      openState = true;
      activeController = controller;
      wrapper.classList.add("is-open");
      trigger.setAttribute("aria-expanded", "true");
      menu.hidden = false;
      position();
      requestAnimationFrame(() => {
        if (!openState) return;
        menu.classList.add("is-visible");
        backdrop.classList.add("is-visible");
        const selectedBtn = optionButtons[select.selectedIndex];
        if (selectedBtn) selectedBtn.scrollIntoView({ block: "center" });
      });
    }

    function close(restoreFocus = false) {
      if (!openState) return;
      openState = false;
      wrapper.classList.remove("is-open");
      trigger.setAttribute("aria-expanded", "false");
      menu.classList.remove("is-visible", "is-sheet", "is-dropup");
      menu.hidden = true;
      backdrop.classList.remove("is-visible");
      backdrop.hidden = true;
      document.documentElement.classList.remove("resv-sheet-open");
      if (restoreFocus && trigger.isConnected) trigger.focus({ preventScroll: true });
    }

    trigger.addEventListener("click", (event) => {
      event.preventDefault();
      if (openState) closeActive(false);
      else open();
    });

    trigger.addEventListener("keydown", (event) => {
      if (select.disabled) return;
      if (event.key === "ArrowDown") {
        event.preventDefault();
        if (!openState) open();
        else moveHighlight(1);
      } else if (event.key === "ArrowUp") {
        event.preventDefault();
        if (!openState) open();
        else moveHighlight(-1);
      } else if (event.key === "Home" && openState) {
        event.preventDefault();
        setHighlight(0);
      } else if (event.key === "End" && openState) {
        event.preventDefault();
        setHighlight(optionButtons.length - 1);
      } else if ((event.key === "Enter" || event.key === " ") && openState) {
        event.preventDefault();
        if (highlightedIndex >= 0) commitIndex(highlightedIndex);
        else closeActive(true);
      } else if (event.key === "Tab" && openState) {
        closeActive(false);
      }
    });

    sheetClose.addEventListener("click", () => closeActive(true));
    select.addEventListener("change", () => {
      wrapper.classList.remove("is-invalid");
      syncLabel();
    });
    select.addEventListener("invalid", () => {
      wrapper.classList.add("is-invalid");
      trigger.focus();
    });

    // 拦截编程赋值（如 select.value = ... / select.disabled = true），保证外部脚本无需改动即可实时刷新。
    if (valueDesc?.get && valueDesc?.set) {
      Object.defineProperty(select, "value", {
        configurable: true,
        get() { return valueDesc.get.call(this); },
        set(next) { valueDesc.set.call(this, next); syncLabel(); }
      });
    }
    if (indexDesc?.get && indexDesc?.set) {
      Object.defineProperty(select, "selectedIndex", {
        configurable: true,
        get() { return indexDesc.get.call(this); },
        set(next) { indexDesc.set.call(this, next); syncLabel(); }
      });
    }
    if (disabledDesc?.get && disabledDesc?.set) {
      Object.defineProperty(select, "disabled", {
        configurable: true,
        get() { return disabledDesc.get.call(this); },
        set(next) { disabledDesc.set.call(this, next); syncLabel(); }
      });
    }

    const selectObserver = new MutationObserver(() => syncLabel());
    selectObserver.observe(select, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["disabled", "selected", "label", "value"]
    });

    function destroy() {
      if (activeController === controller) closeActive(false);
      selectObserver.disconnect();
      menu.remove();
      controllers.delete(select);
    }

    const controller = { wrapper, menu, open, close, position, syncLabel, destroy };
    controllers.set(select, controller);
    syncLabel();
  }

  function scanSelects(root) {
    if (!root || root.nodeType !== 1) return;
    if (root.matches("select")) enhanceSelect(root);
    root.querySelectorAll("select").forEach(enhanceSelect);
  }

  function pruneSelects() {
    for (const [select, controller] of controllers.entries()) {
      if (!select.isConnected) controller.destroy();
    }
  }

  const hubObserver = new MutationObserver((records) => {
    let removed = false;
    records.forEach((record) => {
      record.addedNodes.forEach(scanSelects);
      if (record.removedNodes.length) removed = true;
    });
    if (removed) pruneSelects();
  });
  hubObserver.observe(section, { childList: true, subtree: true });

  /* ------------------------------------------------------------------ 页签路由状态 */

  const views = {
    libroom: { root: section.querySelector("#resvLibroomView"), tabs: ["book", "records", "auto"], tab: "book" },
    seat: { root: section.querySelector("#resvSeatView"), tabs: ["query", "records", "waitlist", "waitlist-listen"], tab: "query" }
  };
  let view = "libroom";

  function isRoute() {
    return window.location.hash === "#reservation";
  }

  function activate(nextView, nextTab, reason = "manual") {
    closeActive(false);
    if (!views[nextView]) nextView = "libroom";
    const config = views[nextView];
    if (nextTab && config.tabs.includes(nextTab)) config.tab = nextTab;
    view = nextView;

    Object.entries(views).forEach(([key, item]) => {
      item.root.hidden = key !== nextView;
    });
    section.querySelectorAll("[data-resv-view]").forEach((button) => {
      const active = button.dataset.resvView === nextView;
      button.classList.toggle("is-active", active);
      button.setAttribute("aria-selected", active ? "true" : "false");
      button.tabIndex = active ? 0 : -1;
    });
    config.root.querySelectorAll("[data-resv-tab]").forEach((button) => {
      const active = button.dataset.resvTab === config.tab;
      button.classList.toggle("is-active", active);
      button.setAttribute("aria-selected", active ? "true" : "false");
      button.tabIndex = active ? 0 : -1;
    });
    config.root.querySelectorAll("[data-resv-panel]").forEach((panel) => {
      panel.hidden = panel.dataset.resvPanel !== config.tab;
    });

    document.dispatchEvent(new CustomEvent("resv:activate", {
      detail: { view: nextView, tab: config.tab, route: isRoute(), reason }
    }));
  }

  section.querySelectorAll("[data-resv-view]").forEach((button) => {
    button.addEventListener("click", () => activate(button.dataset.resvView, "", "view"));
  });
  section.querySelectorAll("[data-resv-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      const root = button.closest("[data-resv-root]");
      activate(root?.dataset.resvRoot || "libroom", button.dataset.resvTab, "tab");
    });
  });
  section.querySelector("#resvReloadButton").addEventListener("click", () => {
    document.dispatchEvent(new CustomEvent("resv:refresh", { detail: { view, tab: views[view].tab } }));
  });

  window.HguReservation = Object.freeze({
    activate,
    state: () => ({ view, tab: views[view].tab }),
    isRoute
  });

  function route() {
    if (isRoute()) activate(view, views[view].tab, "route");
    else closeActive(false);
  }
  window.addEventListener("hashchange", route);
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", route);
  else route();
})();
