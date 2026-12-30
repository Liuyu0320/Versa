/* ============================================================================
 * Versa iOS Web UI — Apple HIG App Controller + Native Bridge + Remote Update
 * ============================================================================ */

(() => {
  const isNative = Boolean(window.VersaNative && typeof window.VersaNative.api === "function");

  const MODE_META = {
    tvbox:    { label: "TVBox 影视", group: "影视与剧集", color: "#0a84ff", icon: "TV" },
    iqiyi:    { label: "爱奇艺",     group: "影视与剧集", color: "#30d158", icon: "爱" },
    youku:    { label: "优酷",       group: "影视与剧集", color: "#0a84ff", icon: "优" },
    tencent:  { label: "腾讯视频",   group: "影视与剧集", color: "#ff9f0a", icon: "腾" },
    mango:    { label: "芒果TV",     group: "影视与剧集", color: "#ff6b00", icon: "芒" },
    hongguo:  { label: "红果短剧",   group: "短剧与视频", color: "#ff453a", icon: "果" },
    bilibili: { label: "哔哩哔哩",   group: "短剧与视频", color: "#ff6699", icon: "B" },
    douyin:   { label: "抖音",       group: "短剧与视频", color: "#ff2d55", icon: "抖" },
    tiktok:   { label: "TikTok",     group: "短剧与视频", color: "#64d2ff", icon: "TT" },
    xhs:      { label: "小红书",     group: "短剧与视频", color: "#ff3b30", icon: "红" },
    live:     { label: "电视直播",   group: "直播与阅读", color: "#bf5af2", icon: "播" },
    fanqie:   { label: "番茄小说",   group: "直播与阅读", color: "#ff9500", icon: "书" },
  };

  const AUTH_MODES = ["bilibili", "douyin", "xhs", "iqiyi", "youku", "tencent", "mango", "tiktok"];

  const state = {
    tab: "browse",
    modes: [],
    currentMode: "tvbox",
    channels: [],
    selectedChannel: "",
    filters: {},
    feed: { items: [], shelves: [], hasMore: false, nextCursor: "" },
    loading: false,
    loadingMore: false,
    searchQuery: "",
    searchScope: "all",
    searchItems: [],
    recentSearches: JSON.parse(localStorage.getItem("versa.recentSearches") || "[]"),
    history: [],
    authStatus: {},
    settings: {},
    tvboxSources: { sites: [], activeKey: "" },
    tvboxPresets: [],
    theme: localStorage.getItem("versa.theme") || "dark",
    updateStatus: null,
    checkingUpdate: false,
    applyingUpdate: false,
  };

  // ---------------------------------------------------------------------------
  // Core API & Native Bridge Wrapper
  // ---------------------------------------------------------------------------

  async function api(method, path, body) {
    if (isNative) {
      return await window.VersaNative.api(method, path, body);
    }
    const opts = { method, headers: {} };
    if (body !== undefined && body !== null) {
      opts.headers["Content-Type"] = "application/json";
      opts.body = typeof body === "string" ? body : JSON.stringify(body);
    }
    const res = await fetch(path, opts);
    const text = await res.text();
    if (!res.ok) {
      let msg = `HTTP ${res.status}`;
      try {
        const j = JSON.parse(text);
        msg = (j.error && j.error.message) || j.message || msg;
      } catch {}
      throw new Error(msg);
    }
    return text ? JSON.parse(text) : {};
  }

  function imgUrl(raw, source) {
    if (!raw) return "";
    if (isNative && window.VersaNative.imageUrl) {
      return window.VersaNative.imageUrl(raw, source || state.currentMode);
    }
    if (raw.startsWith("/api/")) return raw;
    return `/api/v1/image?url=${encodeURIComponent(raw)}&source=${encodeURIComponent(source || state.currentMode)}`;
  }

  function modeInfo(id) {
    const found = state.modes.find((m) => m.id === id);
    const fallback = MODE_META[id] || { label: id, group: "其他", color: "#0a84ff", icon: (id || "?").slice(0, 2).toUpperCase() };
    return {
      id,
      label: (found && found.label) || fallback.label,
      group: fallback.group,
      color: (found && found.accentColor) || fallback.color,
      icon: fallback.icon,
    };
  }

  function esc(str) {
    return String(str ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  let toastTimer = null;
  function toast(msg) {
    const el = document.getElementById("toast");
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.add("hidden"), 2400);
  }

  function applyTheme(theme) {
    state.theme = theme;
    localStorage.setItem("versa.theme", theme);
    if (theme === "system") {
      const light = window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches;
      document.documentElement.setAttribute("data-theme", light ? "light" : "dark");
    } else {
      document.documentElement.setAttribute("data-theme", theme);
    }
  }

  // ---------------------------------------------------------------------------
  // Navigation Bar Scroll Collapse + Tab Routing
  // ---------------------------------------------------------------------------

  const mainScroll = document.getElementById("main-scroll");
  const navBar = document.getElementById("nav-bar");
  const navInlineTitle = document.getElementById("nav-inline-title");

  mainScroll.addEventListener("scroll", () => {
    navBar.classList.toggle("scrolled", mainScroll.scrollTop > 22);
  }, { passive: true });

  function updateNavHeader() {
    const info = modeInfo(state.currentMode);
    document.getElementById("nav-mode-label").textContent = info.label;
    document.getElementById("nav-mode-dot").style.background = info.color;
    document.getElementById("browse-large-title").textContent = info.label;
    const titles = {
      browse: info.label,
      search: "搜索",
      history: "历史记录",
      settings: "设置",
    };
    navInlineTitle.textContent = titles[state.tab] || "Versa";
  }

  function switchTab(tab) {
    state.tab = tab;
    document.querySelectorAll(".tab-view").forEach((v) => v.classList.remove("active"));
    document.getElementById(`view-${tab}`).classList.add("active");
    document.querySelectorAll(".ios-tab").forEach((btn) => {
      const active = btn.dataset.tab === tab;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-selected", active ? "true" : "false");
    });
    mainScroll.scrollTop = 0;
    navBar.classList.remove("scrolled");
    updateNavHeader();

    if (tab === "history") loadHistory();
    if (tab === "settings") renderSettings();
    if (tab === "search") renderSearchScopeBar();
  }

  // ---------------------------------------------------------------------------
  // iOS Modal Bottom Sheet
  // ---------------------------------------------------------------------------

  const sheetBackdrop = document.getElementById("sheet-backdrop");
  const sheetTitle = document.getElementById("sheet-title");
  const sheetBody = document.getElementById("sheet-body");

  function openSheet(title, html, onBind) {
    sheetTitle.textContent = title;
    sheetBody.innerHTML = html;
    sheetBackdrop.classList.remove("hidden");
    if (onBind) onBind(sheetBody);
  }

  function closeSheet() {
    sheetBackdrop.classList.add("hidden");
  }

  document.getElementById("sheet-close").addEventListener("click", closeSheet);
  sheetBackdrop.addEventListener("click", (e) => {
    if (e.target === sheetBackdrop) closeSheet();
  });

  function openPlatformSheet() {
    const ids = state.modes.length ? state.modes.map((m) => m.id) : Object.keys(MODE_META);
    const groups = new Map();
    for (const id of ids) {
      const info = modeInfo(id);
      if (!groups.has(info.group)) groups.set(info.group, []);
      groups.get(info.group).push(info);
    }

    let html = "";
    for (const [groupName, items] of groups.entries()) {
      html += `<div class="ios-group-header">${esc(groupName)}</div><div class="ios-group">`;
      for (const m of items) {
        const active = m.id === state.currentMode;
        html += `
          <button class="ios-row" data-pick-mode="${esc(m.id)}" type="button">
            <span class="ios-row-icon" style="background:${esc(m.color)}">${esc(m.icon)}</span>
            <span class="ios-row-main">
              <span class="ios-row-title">${esc(m.label)}</span>
            </span>
            ${active ? '<span class="status-pill accent">当前</span>' : '<svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>'}
          </button>`;
      }
      html += `</div>`;
    }

    openSheet("切换平台", html, (root) => {
      root.querySelectorAll("[data-pick-mode]").forEach((btn) => {
        btn.addEventListener("click", () => {
          closeSheet();
          switchTab("browse");
          selectMode(btn.dataset.pickMode);
        });
      });
    });
  }

  // ---------------------------------------------------------------------------
  // Browse Mode, Channels & Feed
  // ---------------------------------------------------------------------------

  async function selectMode(modeId) {
    state.currentMode = modeId;
    state.selectedChannel = "";
    state.filters = {};
    state.feed = { items: [], shelves: [], hasMore: false, nextCursor: "" };
    updateNavHeader();
    renderSkeleton();

    try {
      const res = await api("GET", `/api/v1/channels?mode=${encodeURIComponent(modeId)}`);
      state.channels = Array.isArray(res) ? res : (res.channels || res.items || []);
      renderChannelBar();
      if (state.channels.length) {
        const preferred = modeId === "douyin"
          ? state.channels.find((c) => c.id === "recommend")
          : null;
        await selectChannel((preferred || state.channels[0]).id);
      } else {
        await loadFeed(true);
      }
    } catch (err) {
      renderEmpty("加载频道失败", err.message, () => selectMode(modeId));
    }
  }

  function renderChannelBar() {
    const bar = document.getElementById("channel-bar");
    bar.innerHTML = state.channels.map((ch) => `
      <button class="ios-pill ${ch.id === state.selectedChannel ? "active" : ""}" data-ch="${esc(ch.id)}" type="button">
        ${esc(ch.label || ch.name || ch.id)}
      </button>
    `).join("");

    bar.querySelectorAll("[data-ch]").forEach((btn) => {
      btn.addEventListener("click", () => selectChannel(btn.dataset.ch));
    });
  }

  async function selectChannel(channelId) {
    state.selectedChannel = channelId;
    state.filters = {};
    renderChannelBar();

    const ch = state.channels.find((c) => c.id === channelId);
    renderFilterBar(ch);

    if (ch && ch.kind === "sources") {
      await loadTVBoxSourcesInline();
      return;
    }
    await loadFeed(true);
  }

  function renderFilterBar(ch) {
    const bar = document.getElementById("filter-bar");
    const groups = (ch && ch.filters) || [];
    if (!groups.length) {
      bar.classList.add("hidden");
      bar.innerHTML = "";
      return;
    }
    bar.classList.remove("hidden");
    bar.innerHTML = groups.map((g) => `
      <select class="ios-filter-select" data-filter-key="${esc(g.key)}">
        <option value="">${esc(g.label || g.key)}</option>
        ${(g.options || []).map((o) => `<option value="${esc(o.value)}" ${state.filters[g.key] === o.value ? "selected" : ""}>${esc(o.label)}</option>`).join("")}
      </select>
    `).join("");

    bar.querySelectorAll("[data-filter-key]").forEach((sel) => {
      sel.addEventListener("change", () => {
        const key = sel.dataset.filterKey;
        if (sel.value) state.filters[key] = sel.value;
        else delete state.filters[key];
        loadFeed(true);
      });
    });
  }

  async function loadFeed(refresh) {
    if (refresh) {
      state.loading = true;
      renderSkeleton();
    } else {
      if (state.loadingMore || !state.feed.hasMore) return;
      state.loadingMore = true;
    }

    try {
      const params = new URLSearchParams({
        mode: state.currentMode,
        channel: state.selectedChannel || "",
      });
      if (!refresh && state.feed.nextCursor) params.set("cursor", state.feed.nextCursor);
      for (const [k, v] of Object.entries(state.filters)) {
        params.append(`filter.${k}`, v);
      }

      const page = await api("GET", `/api/v1/feed?${params.toString()}`);
      if (refresh) {
        state.feed = {
          items: page.items || [],
          shelves: page.shelves || [],
          hasMore: Boolean(page.hasMore && page.nextCursor),
          nextCursor: page.nextCursor || "",
        };
      } else {
        const seen = new Set(state.feed.items.map((x) => x.id));
        const extra = (page.items || []).filter((x) => !seen.has(x.id));
        state.feed.items.push(...extra);
        state.feed.nextCursor = page.nextCursor || "";
        state.feed.hasMore = Boolean(page.hasMore && page.nextCursor);
      }
      renderFeed();
    } catch (err) {
      if (refresh) renderEmpty("加载内容失败", err.message, () => loadFeed(true));
      else toast(err.message);
    } finally {
      state.loading = false;
      state.loadingMore = false;
    }
  }

  function renderSkeleton() {
    document.getElementById("browse-content").innerHTML = `
      <div class="skeleton-grid">
        ${Array.from({ length: 9 }).map(() => '<div class="skeleton-box"></div>').join("")}
      </div>
    `;
  }

  function renderEmpty(title, sub, onRetry) {
    const el = document.getElementById("browse-content");
    el.innerHTML = `
      <div class="empty-state">
        <div class="empty-title">${esc(title)}</div>
        <div class="empty-sub">${esc(sub || "")}</div>
        ${onRetry ? '<button id="btn-empty-retry" class="ios-btn primary" style="max-width:180px;margin:0 auto;" type="button">重新加载</button>' : ""}
      </div>
    `;
    if (onRetry) {
      document.getElementById("btn-empty-retry").addEventListener("click", onRetry);
    }
  }

  function isLandscapeCard(card) {
    return card.aspect === "landscape" || card.source === "bilibili" || card.source === "live";
  }

  function renderCardHTML(card, idx, ctxName) {
    const landscape = isLandscapeCard(card);
    const badge = card.isLive ? "直播中" : (card.badge || card.remarks || "");
    const duration = card.durationText || "";
    const sub = card.author || card.subtitle || card.category || "";
    return `
      <article class="media-card" data-ctx="${ctxName}" data-idx="${idx}">
        <div class="media-thumb ${landscape ? "landscape" : ""}">
          ${card.cover ? `<img loading="lazy" src="${esc(imgUrl(card.cover, card.source))}" alt="" />` : ""}
          ${badge ? `<span class="media-badge ${card.isLive ? "live" : ""}">${esc(badge)}</span>` : ""}
          ${duration ? `<span class="media-duration">${esc(duration)}</span>` : ""}
        </div>
        <div class="media-title">${esc(card.title || "未命名")}</div>
        ${sub ? `<div class="media-sub">${esc(sub)}</div>` : ""}
      </article>
    `;
  }

  function renderFeed() {
    const root = document.getElementById("browse-content");
    const shelves = state.feed.shelves || [];
    const items = state.feed.items || [];

    if (!shelves.length && !items.length) {
      renderEmpty("暂无内容", "可以切换上方频道、平台，或稍后刷新重试。", () => loadFeed(true));
      return;
    }

    const cardRegistry = {};
    let html = "";

    // Apple TV Style Featured Hero (first item when grid has items)
    if (items.length > 0 && !shelves.length) {
      const hero = items[0];
      cardRegistry.hero = [hero];
      html += `
        <div class="hero-card" data-ctx="hero" data-idx="0">
          ${hero.cover ? `<img src="${esc(imgUrl(hero.cover, hero.source))}" alt="" />` : ""}
          <div class="hero-scrim">
            <div class="hero-kicker">${esc(modeInfo(hero.source || state.currentMode).label)} · 精选推荐</div>
            <div class="hero-title">${esc(hero.title)}</div>
            <div class="hero-meta">${esc(hero.author || hero.remarks || hero.subtitle || "点击立即观看")}</div>
          </div>
        </div>
      `;
    }

    shelves.forEach((shelf, sIdx) => {
      const list = shelf.items || [];
      if (!list.length) return;
      const key = `shelf_${sIdx}`;
      cardRegistry[key] = list;
      const landscape = isLandscapeCard(list[0]);
      html += `
        <div class="section-header">
          <h2 class="section-title">${esc(shelf.title || "推荐")}</h2>
          <span class="section-count">${list.length} 项</span>
        </div>
        <div class="shelf-scroll ${landscape ? "landscape" : ""}">
          ${list.map((c, i) => renderCardHTML(c, i, key)).join("")}
        </div>
      `;
    });

    if (items.length > 0) {
      const rest = shelves.length ? items : items.slice(1);
      if (rest.length) {
        cardRegistry.grid = rest;
        const landscape = isLandscapeCard(rest[0]);
        html += `
          <div class="section-header">
            <h2 class="section-title">${shelves.length ? "更多内容" : "为你推荐"}</h2>
            <span class="section-count">${items.length} 项</span>
          </div>
          <div class="card-grid ${landscape ? "landscape" : ""}">
            ${rest.map((c, i) => renderCardHTML(c, i, "grid")).join("")}
          </div>
        `;
      }
    }

    if (state.feed.hasMore) {
      html += `
        <div class="load-more-wrap">
          <button id="btn-load-more" class="ios-btn secondary" type="button">加载更多</button>
        </div>
      `;
    }

    root.innerHTML = html;

    root.querySelectorAll("[data-ctx]").forEach((el) => {
      el.addEventListener("click", () => {
        const list = cardRegistry[el.dataset.ctx] || [];
        const card = list[Number(el.dataset.idx)];
        if (card) openCard(card, items);
      });
    });

    const moreBtn = document.getElementById("btn-load-more");
    if (moreBtn) {
      moreBtn.addEventListener("click", () => loadFeed(false));
    }
  }

  async function openCard(card, contextList) {
    if (isNative) {
      try {
        await window.VersaNative.openCard(card, contextList || []);
      } catch (err) {
        toast(err.message);
      }
    } else {
      toast(`预览模式：${card.title}（真机上由原生 AVPlayer 播放）`);
    }
  }

  // ---------------------------------------------------------------------------
  // TVBox Sources (iOS Inset Grouped List)
  // ---------------------------------------------------------------------------

  async function loadTVBoxSourcesInline() {
    renderSkeleton();
    try {
      const [src, presets] = await Promise.all([
        api("GET", "/api/v1/tvbox/sources"),
        api("GET", "/api/v1/tvbox/presets").catch(() => []),
      ]);
      state.tvboxSources = src || { sites: [] };
      state.tvboxPresets = Array.isArray(presets) ? presets : (presets.presets || []);
      renderTVBoxSources();
    } catch (err) {
      renderEmpty("加载片源失败", err.message, loadTVBoxSourcesInline);
    }
  }

  function renderTVBoxSources() {
    const root = document.getElementById("browse-content");
    const sites = state.tvboxSources.sites || [];
    const activeKey = state.tvboxSources.activeKey || "";

    let html = `
      <div class="ios-group-header">添加自定义接口</div>
      <div class="ios-group" style="padding:12px;">
        <input id="tvbox-url-input" class="ios-input" type="url" placeholder="粘贴 TVBox 订阅 / JSON 接口地址…" />
        <div class="ios-btn-row">
          <button id="btn-tvbox-add" class="ios-btn primary" type="button">导入接口</button>
        </div>
      </div>
    `;

    if (state.tvboxPresets.length) {
      html += `<div class="ios-group-header">内置推荐源</div><div class="ios-group">`;
      state.tvboxPresets.forEach((p, idx) => {
        html += `
          <button class="ios-row" data-preset="${idx}" type="button">
            <span class="ios-row-icon" style="background:#0a84ff">源</span>
            <span class="ios-row-main">
              <span class="ios-row-title">${esc(p.name || p.label || "预设源")}</span>
              <span class="ios-row-sub">${esc(p.url || "")}</span>
            </span>
            <span class="status-pill accent">切换</span>
          </button>`;
      });
      html += `</div>`;
    }

    if (sites.length) {
      html += `<div class="ios-group-header">当前站点 (${sites.length})</div><div class="ios-group">`;
      sites.forEach((s) => {
        const active = s.key === activeKey;
        html += `
          <button class="ios-row" data-site-key="${esc(s.key)}" type="button">
            <span class="ios-row-main">
              <span class="ios-row-title">${esc(s.name || s.key)}</span>
            </span>
            ${active ? '<span class="status-pill ok">使用中</span>' : '<span class="ios-row-value">切换</span>'}
          </button>`;
      });
      html += `</div>`;
    }

    root.innerHTML = html;

    document.getElementById("btn-tvbox-add").addEventListener("click", async () => {
      const url = document.getElementById("tvbox-url-input").value.trim();
      if (!url) return toast("请输入接口地址");
      try {
        await api("POST", "/api/v1/tvbox/sources", { url });
        toast("已切换片源接口");
        loadTVBoxSourcesInline();
      } catch (err) {
        toast(err.message);
      }
    });

    root.querySelectorAll("[data-preset]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const p = state.tvboxPresets[Number(btn.dataset.preset)];
        if (!p) return;
        try {
          await api("POST", "/api/v1/tvbox/sources", { url: p.url });
          toast(`已切换到 ${p.name || "预设源"}`);
          loadTVBoxSourcesInline();
        } catch (err) {
          toast(err.message);
        }
      });
    });

    root.querySelectorAll("[data-site-key]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        try {
          await api("POST", "/api/v1/tvbox/site", { key: btn.dataset.siteKey });
          toast("已切换当前站点");
          loadTVBoxSourcesInline();
        } catch (err) {
          toast(err.message);
        }
      });
    });
  }

  // ---------------------------------------------------------------------------
  // Search Tab
  // ---------------------------------------------------------------------------

  const searchInput = document.getElementById("search-input");
  const searchClear = document.getElementById("btn-search-clear");

  searchInput.addEventListener("input", () => {
    searchClear.classList.toggle("hidden", !searchInput.value);
  });

  searchClear.addEventListener("click", () => {
    searchInput.value = "";
    searchClear.classList.add("hidden");
    renderSearchEmpty();
  });

  searchInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      searchInput.blur();
      performSearch();
    }
  });

  document.getElementById("btn-search-go").addEventListener("click", performSearch);

  function renderSearchScopeBar() {
    const scopes = [
      { id: "all", label: "全部平台" },
      { id: state.currentMode, label: modeInfo(state.currentMode).label },
      ...["tvbox", "bilibili", "douyin", "iqiyi", "tencent", "hongguo", "fanqie"]
        .filter((id) => id !== state.currentMode)
        .map((id) => ({ id, label: modeInfo(id).label })),
    ];
    const bar = document.getElementById("search-scope-bar");
    bar.innerHTML = scopes.map((s) => `
      <button class="ios-pill ${state.searchScope === s.id ? "active" : ""}" data-scope="${esc(s.id)}" type="button">${esc(s.label)}</button>
    `).join("");

    bar.querySelectorAll("[data-scope]").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.searchScope = btn.dataset.scope;
        renderSearchScopeBar();
        if (searchInput.value.trim()) performSearch();
      });
    });

    if (!state.searchItems.length) renderSearchEmpty();
  }

  function renderSearchEmpty() {
    const root = document.getElementById("search-results");
    if (!state.recentSearches.length) {
      root.innerHTML = `<div class="empty-state"><div class="empty-title">全网聚合搜索</div><div class="empty-sub">支持同时搜索影视、B站、抖音、短剧、小说与直播。</div></div>`;
      return;
    }
    root.innerHTML = `
      <div class="ios-group-header">最近搜索</div>
      <div class="ios-group">
        ${state.recentSearches.map((q) => `
          <button class="ios-row" data-recent="${esc(q)}" type="button">
            <span class="ios-row-main"><span class="ios-row-title">${esc(q)}</span></span>
            <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
          </button>
        `).join("")}
      </div>
    `;
    root.querySelectorAll("[data-recent]").forEach((btn) => {
      btn.addEventListener("click", () => {
        searchInput.value = btn.dataset.recent;
        searchClear.classList.remove("hidden");
        performSearch();
      });
    });
  }

  async function performSearch() {
    const q = searchInput.value.trim();
    if (!q) return;
    state.recentSearches = [q, ...state.recentSearches.filter((x) => x !== q)].slice(0, 8);
    localStorage.setItem("versa.recentSearches", JSON.stringify(state.recentSearches));

    const root = document.getElementById("search-results");
    root.innerHTML = `<div class="skeleton-grid">${Array.from({ length: 6 }).map(() => '<div class="skeleton-box"></div>').join("")}</div>`;

    try {
      const path = state.searchScope === "all"
        ? `/api/v1/search?q=${encodeURIComponent(q)}`
        : `/api/v1/search?q=${encodeURIComponent(q)}&mode=${encodeURIComponent(state.searchScope)}`;
      const res = await api("GET", path);
      const items = res.items || (res.groups ? res.groups.flatMap((g) => g.items || []) : []);
      state.searchItems = items;
      if (!items.length) {
        root.innerHTML = `<div class="empty-state"><div class="empty-title">未找到相关结果</div><div class="empty-sub">换个关键词或切换上方平台范围试试。</div></div>`;
        return;
      }
      const landscape = isLandscapeCard(items[0]);
      root.innerHTML = `<div class="card-grid ${landscape ? "landscape" : ""}">${items.map((c, i) => renderCardHTML(c, i, "search")).join("")}</div>`;
      root.querySelectorAll("[data-ctx='search']").forEach((el) => {
        el.addEventListener("click", () => openCard(items[Number(el.dataset.idx)], items));
      });
    } catch (err) {
      root.innerHTML = `<div class="empty-state"><div class="empty-title">搜索失败</div><div class="empty-sub">${esc(err.message)}</div></div>`;
    }
  }

  // ---------------------------------------------------------------------------
  // History Tab
  // ---------------------------------------------------------------------------

  async function loadHistory() {
    const root = document.getElementById("history-content");
    try {
      const res = await api("GET", "/api/v1/history?limit=80");
      const items = Array.isArray(res) ? res : (res.items || []);
      state.history = items;
      if (!items.length) {
        root.innerHTML = `<div class="empty-state"><div class="empty-title">暂无观看历史</div><div class="empty-sub">你看过的影片、短剧和小说会自动同步到这里。</div></div>`;
        return;
      }
      root.innerHTML = `<div class="ios-group">${items.map((item, idx) => {
        const pct = item.duration > 0 ? Math.min(100, Math.round((item.position / item.duration) * 100)) : 0;
        const sub = [modeInfo(item.source).label, item.episodeName || (item.episode ? `第 ${item.episode} 集` : ""), pct ? `已看 ${pct}%` : ""].filter(Boolean).join(" · ");
        return `
          <button class="ios-row" data-hist="${idx}" type="button">
            ${item.cover ? `<img class="history-thumb" loading="lazy" src="${esc(imgUrl(item.cover, item.source))}" alt="" />` : '<div class="history-thumb"></div>'}
            <span class="ios-row-main">
              <span class="ios-row-title">${esc(item.title)}</span>
              <span class="ios-row-sub">${esc(sub)}</span>
              ${pct > 0 ? `<div class="progress-track"><div class="progress-fill" style="width:${pct}%"></div></div>` : ""}
            </span>
            <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
          </button>`;
      }).join("")}</div>`;

      root.querySelectorAll("[data-hist]").forEach((btn) => {
        btn.addEventListener("click", () => openCard(items[Number(btn.dataset.hist)], items));
      });
    } catch (err) {
      root.innerHTML = `<div class="empty-state"><div class="empty-title">加载历史失败</div><div class="empty-sub">${esc(err.message)}</div></div>`;
    }
  }

  document.getElementById("btn-clear-history").addEventListener("click", () => {
    openSheet("清空历史记录", `
      <div class="empty-sub" style="padding:8px 4px 14px;">确定要清空全部观看与阅读历史吗？此操作无法撤销。</div>
      <div class="ios-btn-row">
        <button id="btn-confirm-clear-hist" class="ios-btn danger" type="button">确认清空</button>
      </div>
    `, () => {
      document.getElementById("btn-confirm-clear-hist").addEventListener("click", async () => {
        closeSheet();
        try {
          await api("DELETE", "/api/v1/history");
          toast("历史记录已清空");
          loadHistory();
        } catch (err) {
          toast(err.message);
        }
      });
    });
  });

  // ---------------------------------------------------------------------------
  // Remote Update (GitHub Releases OTA Web UI + Native IPA Detection)
  // ---------------------------------------------------------------------------

  async function checkRemoteUpdate(silent = false) {
    if (state.checkingUpdate) return;
    state.checkingUpdate = true;
    if (!silent && state.tab === "settings") renderSettings();

    try {
      let status;
      if (isNative && typeof window.VersaNative.checkUpdate === "function") {
        status = await window.VersaNative.checkUpdate();
      } else {
        // Fallback for Windows local browser preview: query GitHub API directly
        const res = await fetch("https://api.github.com/repos/Liuyu0320/Versa/releases/tags/ios-latest");
        const rel = res.ok ? await res.json() : null;
        status = {
          repo: "Liuyu0320/Versa",
          currentAppVersion: "1.0.2",
          latestAppVersion: (rel && rel.name) || "1.0.2",
          appUpdateAvailable: false,
          currentWebUIBuild: "local-dev",
          latestWebUIBuild: (rel && rel.published_at) || "local-dev",
          webUIUpdateAvailable: false,
          usingRemoteWebUI: false,
          releaseNotes: (rel && rel.body) || "当前为本地开发预览模式。",
          ipaDownloadUrl: "",
        };
      }
      state.updateStatus = status;
      updateBadgesFromStatus(status);
      if (!silent) {
        if (status.webUIUpdateAvailable || status.appUpdateAvailable) {
          toast("发现新版本，可立即更新");
        } else {
          toast("已是最新版本");
        }
      }
    } catch (err) {
      if (!silent) toast(`检测更新失败：${err.message}`);
    } finally {
      state.checkingUpdate = false;
      if (state.tab === "settings") renderSettings();
    }
  }

  function updateBadgesFromStatus(status) {
    const hasUpdate = Boolean(status && (status.webUIUpdateAvailable || status.appUpdateAvailable));
    document.getElementById("settings-badge").classList.toggle("hidden", !hasUpdate);
    const banner = document.getElementById("update-banner");
    if (hasUpdate) {
      banner.classList.remove("hidden");
      document.getElementById("update-banner-title").textContent = status.webUIUpdateAvailable
        ? `发现新版界面 (${status.latestWebUIBuild || status.latestAppVersion})`
        : `发现新版 IPA (${status.latestAppVersion})`;
      document.getElementById("update-banner-sub").textContent = status.webUIUpdateAvailable
        ? "支持一键在线热更新，无需重装 App"
        : "点击前往设置下载最新 GitHub 安装包";
    } else {
      banner.classList.add("hidden");
    }
  }

  async function applyWebUIUpdate() {
    if (!isNative || typeof window.VersaNative.applyWebUIUpdate !== "function") {
      return toast("请在 iPhone 真机端执行一键热更新");
    }
    state.applyingUpdate = true;
    renderSettings();
    try {
      await window.VersaNative.applyWebUIUpdate();
      toast("更新完成，正在刷新界面…");
    } catch (err) {
      toast(`热更新失败：${err.message}`);
    } finally {
      state.applyingUpdate = false;
      renderSettings();
    }
  }

  // ---------------------------------------------------------------------------
  // Settings Tab (Authentic Apple iOS Settings Grouped Inset UI)
  // ---------------------------------------------------------------------------

  function renderSettings() {
    const root = document.getElementById("settings-content");
    const info = isNative && window.VersaNative.info ? window.VersaNative.info() : { version: "1.0.2", webUIBuild: "local-dev" };
    const u = state.updateStatus;
    const hasWebUIUpdate = Boolean(u && u.webUIUpdateAvailable);
    const hasIPAUpdate = Boolean(u && u.appUpdateAvailable);

    const themeLabels = { dark: "深色", light: "浅色", system: "跟随系统" };

    let html = `
      <div class="update-card">
        <div class="update-card-top">
          <div class="update-app-glyph">V</div>
          <div class="ios-row-main">
            <div class="ios-row-title">Versa for iOS</div>
            <div class="ios-row-sub">壳版本 v${esc(info.version || "1.0.2")} · 界面 ${esc((u && u.currentWebUIBuild) || info.webUIBuild || "内置")}</div>
            <div class="ios-row-sub">更新源：github.com/${esc((u && u.repo) || "Liuyu0320/Versa")}</div>
          </div>
          ${(hasWebUIUpdate || hasIPAUpdate) ? '<span class="status-pill warn">有新版本</span>' : '<span class="status-pill ok">最新</span>'}
        </div>

        ${u && u.releaseNotes ? `<div class="update-notes">${esc(u.releaseNotes)}</div>` : ""}

        <div class="ios-btn-row">
          <button id="btn-check-update" class="ios-btn ${hasWebUIUpdate ? "secondary" : "primary"}" type="button" ${state.checkingUpdate ? "disabled" : ""}>
            ${state.checkingUpdate ? "正在检测 GitHub…" : "检查远程更新"}
          </button>
          ${hasWebUIUpdate ? `
            <button id="btn-apply-ota" class="ios-btn primary" type="button" ${state.applyingUpdate ? "disabled" : ""}>
              ${state.applyingUpdate ? "正在下载校验…" : "一键热更新界面"}
            </button>` : ""}
        </div>

        ${hasIPAUpdate && u.ipaDownloadUrl ? `
          <div class="ios-btn-row">
            <button id="btn-download-ipa" class="ios-btn secondary" type="button">下载最新 IPA (v${esc(u.latestAppVersion)})</button>
          </div>` : ""}

        ${u && u.usingRemoteWebUI ? `
          <div class="ios-btn-row">
            <button id="btn-rollback-ota" class="ios-btn danger" type="button">还原内置默认界面</button>
          </div>` : ""}
      </div>

      <div class="ios-group-header">外观与体验</div>
      <div class="ios-group">
        <button id="btn-theme-cycle" class="ios-row" type="button">
          <span class="ios-row-icon" style="background:#5e5ce6">色</span>
          <span class="ios-row-main"><span class="ios-row-title">外观主题</span></span>
          <span class="ios-row-value">${esc(themeLabels[state.theme] || "深色")}</span>
          <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
        </button>
        <button id="btn-settings-cast" class="ios-row" type="button">
          <span class="ios-row-icon" style="background:#0a84ff">投</span>
          <span class="ios-row-main"><span class="ios-row-title">投屏设备 (AirPlay / DLNA)</span></span>
          <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
        </button>
      </div>

      <div class="ios-group-header">平台账号登录</div>
      <div class="ios-group">
        ${AUTH_MODES.map((m) => {
          const meta = modeInfo(m);
          const loggedIn = Boolean(state.authStatus && state.authStatus[m] && state.authStatus[m].loggedIn);
          return `
            <button class="ios-row" data-auth="${esc(m)}" type="button">
              <span class="ios-row-icon" style="background:${esc(meta.color)}">${esc(meta.icon)}</span>
              <span class="ios-row-main"><span class="ios-row-title">${esc(meta.label)}</span></span>
              <span class="status-pill ${loggedIn ? "ok" : ""}">${loggedIn ? "已登录" : "未登录"}</span>
              <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
            </button>`;
        }).join("")}
      </div>

      <div class="ios-group-header">开发与调试</div>
      <div class="ios-group">
        <button id="btn-dev-hotreload" class="ios-row" type="button">
          <span class="ios-row-icon" style="background:#ff9f0a">⚡</span>
          <span class="ios-row-main">
            <span class="ios-row-title">Windows 局域网热重载</span>
            <span class="ios-row-sub">连接本地 dev-ios-webui.ps1 秒级调试</span>
          </span>
          <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
        </button>
        <button id="btn-switch-native-ui" class="ios-row" type="button">
          <span class="ios-row-icon" style="background:#30d158">S</span>
          <span class="ios-row-main">
            <span class="ios-row-title">切换回纯原生 SwiftUI 界面</span>
            <span class="ios-row-sub">随时可在设置中切回</span>
          </span>
          <svg class="sf-icon sf-chevron-right" viewBox="0 0 16 16" fill="none"><path d="M6 3.5L10.5 8L6 12.5" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
        </button>
      </div>
    `;

    root.innerHTML = html;

    document.getElementById("btn-check-update").addEventListener("click", () => checkRemoteUpdate(false));
    const applyBtn = document.getElementById("btn-apply-ota");
    if (applyBtn) applyBtn.addEventListener("click", applyWebUIUpdate);

    const ipaBtn = document.getElementById("btn-download-ipa");
    if (ipaBtn) {
      ipaBtn.addEventListener("click", () => {
        if (isNative && window.VersaNative.openURL) {
          window.VersaNative.openURL(u.ipaDownloadUrl);
        } else {
          window.open(u.ipaDownloadUrl, "_blank");
        }
      });
    }

    const rollbackBtn = document.getElementById("btn-rollback-ota");
    if (rollbackBtn) {
      rollbackBtn.addEventListener("click", async () => {
        if (isNative && window.VersaNative.rollbackWebUI) {
          await window.VersaNative.rollbackWebUI();
          toast("已还原为内置界面");
        }
      });
    }

    document.getElementById("btn-theme-cycle").addEventListener("click", () => {
      const order = ["dark", "light", "system"];
      const next = order[(order.indexOf(state.theme) + 1) % order.length];
      applyTheme(next);
      renderSettings();
    });

    document.getElementById("btn-settings-cast").addEventListener("click", () => {
      if (isNative) window.VersaNative.openCast();
      else toast("真机端支持 AirPlay 与 DLNA 投屏");
    });

    root.querySelectorAll("[data-auth]").forEach((btn) => {
      btn.addEventListener("click", () => {
        if (isNative) window.VersaNative.openAuth(btn.dataset.auth);
        else toast(`请在 iPhone 真机上登录 ${modeInfo(btn.dataset.auth).label}`);
      });
    });

    document.getElementById("btn-dev-hotreload").addEventListener("click", () => {
      if (isNative) window.VersaNative.openDevSettings();
      else toast("当前已在 Windows 本地热重载服务中运行");
    });

    document.getElementById("btn-switch-native-ui").addEventListener("click", () => {
      if (isNative) window.VersaNative.setShellMode("native");
      else toast("仅在 iOS App 内可切换原生 SwiftUI 壳");
    });
  }

  // ---------------------------------------------------------------------------
  // Global Event Wiring & Boot
  // ---------------------------------------------------------------------------

  document.getElementById("btn-nav-mode").addEventListener("click", openPlatformSheet);
  document.getElementById("btn-switch-platform-inline").addEventListener("click", openPlatformSheet);
  document.getElementById("btn-cast").addEventListener("click", () => {
    if (isNative) window.VersaNative.openCast();
    else toast("真机端支持 AirPlay 与 DLNA 投屏");
  });
  document.getElementById("btn-refresh").addEventListener("click", () => {
    if (state.tab === "browse") loadFeed(true);
    else if (state.tab === "history") loadHistory();
    else if (state.tab === "settings") checkRemoteUpdate(false);
    else if (state.tab === "search" && searchInput.value.trim()) performSearch();
  });
  document.getElementById("update-banner").addEventListener("click", () => switchTab("settings"));

  document.querySelectorAll(".ios-tab").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  // Live reload SSE when running against Windows local dev server
  if (location.protocol.startsWith("http")) {
    try {
      const es = new EventSource("/__livereload");
      es.onmessage = (ev) => {
        if (ev.data === "reload") location.reload();
      };
    } catch {}
  }

  async function boot() {
    applyTheme(state.theme);
    try {
      const [modesRes, authRes, settingsRes] = await Promise.all([
        api("GET", "/api/v1/modes").catch(() => []),
        api("GET", "/api/v1/auth/status").catch(() => ({})),
        api("GET", "/api/v1/settings").catch(() => ({})),
      ]);
      state.modes = Array.isArray(modesRes) ? modesRes : (modesRes.modes || []);
      state.authStatus = authRes || {};
      state.settings = settingsRes || {};
      const preferred = (state.settings && state.settings.defaultMode) || "tvbox";
      await selectMode(preferred);
    } catch (err) {
      renderEmpty("无法连接内核", err.message, boot);
    }

    // Silently check GitHub Releases for OTA Web UI / IPA updates on launch (like desktop)
    checkRemoteUpdate(true);
  }

  boot();
})();
