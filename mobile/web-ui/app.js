// Versa Mobile Hot-Reload Web UI
// Talks to iPhone's embedded Go core via window.VersaNative (loopback, zero CORS/proxy issues)
// or directly to local cmd/webui-dev Go proxy when previewing in Windows Chrome/Edge.

const isNativeIOS = Boolean(window.VersaNative && window.webkit?.messageHandlers?.versaBridge);

async function coreAPI(method, path, body) {
  if (isNativeIOS) {
    return await window.VersaNative.api(method, path, body);
  }
  const init = { method, headers: {} };
  if (body !== undefined && body !== null && method !== 'GET') {
    init.headers['Content-Type'] = 'application/json; charset=utf-8';
    init.body = typeof body === 'string' ? body : JSON.stringify(body);
  }
  const res = await fetch(path, init);
  const text = await res.text();
  const data = text ? JSON.parse(text) : {};
  if (!res.ok) {
    throw new Error(data?.error?.message || `HTTP ${res.status}`);
  }
  return data;
}

function imageSrc(rawUrl, source) {
  if (!rawUrl) return '';
  if (isNativeIOS) return window.VersaNative.imageUrl(rawUrl, source);
  if (rawUrl.startsWith('/api/v1/image')) return rawUrl;
  return `/api/v1/image?url=${encodeURIComponent(rawUrl)}&source=${encodeURIComponent(source || '')}`;
}

const MODE_GROUPS = [
  { title: '短视频 · 短剧', ids: ['douyin', 'hongguo', 'tiktok'] },
  { title: '影视 · 视频', ids: ['tvbox', 'bili', 'youtube', 'renren'] },
  { title: '聚合直播', ids: ['live'] },
  { title: '阅读 · 听书', ids: ['fanqie', 'ximalaya'] },
];

const state = {
  tab: 'browse',
  modes: [],
  mode: 'tvbox',
  channels: [],
  channelId: '',
  feed: { hero: null, shelves: [], items: [], filters: [], nextCursor: '', hasMore: false },
  filters: {},
  loading: false,
  error: '',
  settings: {},
  history: [],
  searchQuery: '',
  searchScope: 'all',
  searchSections: [],
  suggest: { hot: [], recent: [], suggestions: [] },
  tvboxPresets: [],
  tvboxSources: { subscriptions: [], disks: [], lives: [] },
};

const $main = document.getElementById('main-content');
const $channels = document.getElementById('channel-strip');
const $modeTitle = document.getElementById('mode-title');
const $modeDot = document.getElementById('mode-dot');
const $backdrop = document.getElementById('sheet-backdrop');
const $sheet = document.getElementById('sheet-panel');
const $toast = document.getElementById('toast');

let toastTimer = null;
function showToast(msg) {
  $toast.textContent = msg;
  $toast.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { $toast.hidden = true; }, 2600);
}

function escapeHtml(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

function currentModeInfo() {
  return state.modes.find((m) => m.id === state.mode) || { id: state.mode, label: state.mode, accentColor: '#0EA5E9' };
}

function applyAccent(hex) {
  document.documentElement.style.setProperty('--accent', hex || '#0EA5E9');
  $modeDot.style.background = hex || '#0EA5E9';
}

function openCard(card, context = []) {
  if (isNativeIOS) {
    window.VersaNative.openCard(card, context);
    return;
  }
  showToast(`浏览器预览：选中「${card.title || card.id}」（真机上将拉起原生 AVPlayer / 详情页）`);
}

// MARK: - Data Loading

async function boot() {
  try {
    const [modesRes, settingsRes] = await Promise.all([
      coreAPI('GET', '/api/v1/modes'),
      coreAPI('GET', '/api/v1/settings').catch(() => ({})),
    ]);
    state.modes = modesRes.modes || [];
    state.settings = settingsRes || {};
    const hidden = new Set(state.settings.hiddenModes || []);
    const preferred = state.settings.defaultMode || 'tvbox';
    const firstVisible = state.modes.find((m) => !hidden.has(m.id));
    state.mode = (!hidden.has(preferred) && state.modes.some((m) => m.id === preferred))
      ? preferred
      : (firstVisible?.id || 'tvbox');
    await selectMode(state.mode);
  } catch (err) {
    state.error = err.message;
    render();
  }
}

async function selectMode(modeId) {
  state.mode = modeId;
  state.channelId = '';
  state.filters = {};
  state.feed = { hero: null, shelves: [], items: [], filters: [], nextCursor: '', hasMore: false };
  state.error = '';
  state.loading = true;
  const info = currentModeInfo();
  $modeTitle.textContent = info.label || info.name || modeId;
  applyAccent(info.accentColor);
  render();

  try {
    const chRes = await coreAPI('GET', `/api/v1/modes/${encodeURIComponent(modeId)}/channels`);
    state.channels = chRes.channels || [];
    if (state.channels.length > 0) {
      await selectChannel(state.channels[0].id);
    } else {
      state.loading = false;
      render();
    }
  } catch (err) {
    state.loading = false;
    state.error = err.message;
    render();
  }
}

async function selectChannel(channelId) {
  state.channelId = channelId;
  state.filters = {};
  state.loading = true;
  state.error = '';
  render();

  const tab = state.channels.find((c) => c.id === channelId);
  if (tab?.kind === 'sources') {
    try {
      const [src, pre] = await Promise.all([
        coreAPI('GET', '/api/v1/tvbox/sources'),
        coreAPI('GET', '/api/v1/tvbox/presets').catch(() => ({ presets: [] })),
      ]);
      state.tvboxSources = src;
      state.tvboxPresets = pre.presets || [];
      state.loading = false;
      render();
    } catch (err) {
      state.loading = false;
      state.error = err.message;
      render();
    }
    return;
  }

  try {
    const filterStr = Object.entries(state.filters)
      .filter(([, v]) => v)
      .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
      .join('&');
    const url = `/api/v1/modes/${encodeURIComponent(state.mode)}/feed?channel=${encodeURIComponent(channelId)}&cursor=&filter=${encodeURIComponent(filterStr)}`;
    state.feed = await coreAPI('GET', url);
    state.loading = false;
    render();
  } catch (err) {
    state.loading = false;
    state.error = err.message;
    render();
  }
}

async function loadMoreFeed() {
  if (state.loading || !state.feed.hasMore || !state.feed.nextCursor) return;
  state.loading = true;
  try {
    const url = `/api/v1/modes/${encodeURIComponent(state.mode)}/feed?channel=${encodeURIComponent(state.channelId)}&cursor=${encodeURIComponent(state.feed.nextCursor)}`;
    const next = await coreAPI('GET', url);
    const seen = new Set((state.feed.items || []).map((x) => `${x.source}:${x.id}`));
    const merged = [...(state.feed.items || []), ...(next.items || []).filter((x) => !seen.has(`${x.source}:${x.id}`))];
    state.feed = { ...state.feed, items: merged, nextCursor: next.nextCursor || '', hasMore: Boolean(next.hasMore && next.nextCursor) };
  } catch (err) {
    showToast(err.message);
  } finally {
    state.loading = false;
    render();
  }
}

async function loadHistory() {
  try {
    const res = await coreAPI('GET', '/api/v1/hub/history?limit=80');
    state.history = res.items || [];
    render();
  } catch (err) {
    showToast(err.message);
  }
}

async function runSearch(q) {
  state.searchQuery = q.trim();
  if (!state.searchQuery) return;
  state.loading = true;
  render();
  try {
    const res = await coreAPI('GET', `/api/v1/search?q=${encodeURIComponent(state.searchQuery)}&mode=${encodeURIComponent(state.searchScope)}`);
    state.searchSections = res.sections || [];
  } catch (err) {
    showToast(err.message);
  } finally {
    state.loading = false;
    render();
  }
}

// MARK: - Rendering

function aspectClass(aspect) {
  if (aspect === '2:3') return 'poster';
  if (aspect === '3:4') return 'portrait';
  if (aspect === '9:16') return 'vertical';
  return '';
}

function renderCardHTML(card, aspectOverride, idx, scopeKey) {
  const aspect = aspectOverride || card.aspect || '16:9';
  const progress = card.durationSec > 0 && card.progressSec > 0
    ? Math.min(100, Math.round((card.progressSec / card.durationSec) * 100))
    : 0;
  const src = imageSrc(card.cover, card.source);
  return `
    <div class="media-card" data-scope="${escapeHtml(scopeKey)}" data-idx="${idx}">
      <div class="media-thumb ${aspectClass(aspect)}">
        ${src ? `<img src="${escapeHtml(src)}" loading="lazy" alt="" />` : ''}
        ${card.isLive ? '<span class="badge live">直播</span>' : (card.score ? `<span class="badge score">${escapeHtml(card.score)}</span>` : '')}
        ${card.badge ? `<span class="badge">${escapeHtml(card.badge)}</span>` : ''}
        ${progress > 0 ? `<div class="progress-track"><div class="progress-fill" style="width:${progress}%"></div></div>` : ''}
      </div>
      <div class="card-title">${escapeHtml(card.title || '未命名')}</div>
      <div class="card-sub">${escapeHtml([card.author, card.subtitle].filter(Boolean).join(' · '))}</div>
    </div>`;
}

const cardPools = new Map();

function render() {
  cardPools.clear();
  document.querySelectorAll('.tab-btn').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.tab === state.tab);
  });

  if (state.tab === 'browse' && state.channels.length > 0) {
    $channels.hidden = false;
    $channels.innerHTML = state.channels.map((ch) =>
      `<button class="chip ${ch.id === state.channelId ? 'active' : ''}" data-channel="${escapeHtml(ch.id)}">${escapeHtml(ch.title)}</button>`
    ).join('');
  } else {
    $channels.hidden = true;
  }

  if (state.tab === 'browse') renderBrowse();
  else if (state.tab === 'search') renderSearch();
  else if (state.tab === 'history') renderHistory();
  else renderSettings();
}

function renderBrowse() {
  const tab = state.channels.find((c) => c.id === state.channelId);
  if (state.loading && !(state.feed.items?.length || state.feed.shelves?.length)) {
    $main.innerHTML = `<div class="empty-state">正在加载 ${escapeHtml(currentModeInfo().label)}…</div>`;
    return;
  }
  if (state.error) {
    $main.innerHTML = `
      <div class="empty-state">
        <p>${escapeHtml(state.error)}</p>
        <button class="btn" id="btn-retry-feed">重试</button>
      </div>`;
    document.getElementById('btn-retry-feed')?.addEventListener('click', () => selectMode(state.mode));
    return;
  }

  if (tab?.kind === 'sources') {
    renderTVBoxSources();
    return;
  }

  let html = '';
  if (state.feed.hero) {
    cardPools.set('hero', [state.feed.hero]);
    const h = state.feed.hero;
    html += `
      <div class="hero-card" data-scope="hero" data-idx="0">
        <img src="${escapeHtml(imageSrc(h.cover, h.source))}" alt="" />
        <div class="hero-overlay">
          <div class="hero-title">${escapeHtml(h.title)}</div>
          ${h.subtitle ? `<div class="hero-sub">${escapeHtml(h.subtitle)}</div>` : ''}
        </div>
      </div>`;
  }

  (state.feed.shelves || []).forEach((shelf, sIdx) => {
    const key = `shelf_${sIdx}`;
    cardPools.set(key, shelf.items || []);
    const width = shelf.aspect === '16:9' ? 196 : 120;
    html += `
      <div class="section-header">
        <span class="section-title">${escapeHtml(shelf.title)}</span>
        <span class="section-meta">${(shelf.items || []).length} 项</span>
      </div>
      <div class="shelf-row">
        ${(shelf.items || []).map((item, idx) =>
          `<div style="width:${width}px;flex-shrink:0">${renderCardHTML(item, shelf.aspect, idx, key)}</div>`
        ).join('')}
      </div>`;
  });

  if ((state.feed.items || []).length > 0) {
    cardPools.set('grid', state.feed.items);
    const firstAspect = state.feed.items[0]?.aspect || '16:9';
    const portrait = firstAspect !== '16:9';
    html += `
      <div class="card-grid ${portrait ? 'portrait' : ''}">
        ${state.feed.items.map((item, idx) => renderCardHTML(item, null, idx, 'grid')).join('')}
      </div>`;
    if (state.feed.hasMore) {
      html += `<div style="text-align:center;margin-top:16px"><button class="btn secondary" id="btn-load-more">加载更多</button></div>`;
    }
  }

  $main.innerHTML = html || '<div class="empty-state">暂无内容</div>';
  bindCardClicks();
  document.getElementById('btn-load-more')?.addEventListener('click', loadMoreFeed);
}

function renderTVBoxSources() {
  const subs = state.tvboxSources.subscriptions || [];
  let html = '<div class="section-header"><span class="section-title">Versa 内置推荐源</span></div><div class="list-card">';
  (state.tvboxPresets || []).forEach((p, i) => {
    const installed = subs.some((s) => s.url === p.url);
    html += `
      <div class="list-row">
        <div><div class="list-label">${escapeHtml(p.name)}</div><div class="list-sub">${escapeHtml(p.url)}</div></div>
        ${installed ? '<span style="color:#22c55e;font-size:12px">已添加</span>' : `<button class="btn secondary" data-add-preset="${i}" style="padding:6px 12px;font-size:12px">导入</button>`}
      </div>`;
  });
  html += '</div><div class="section-header"><span class="section-title">已添加订阅源</span></div><div class="list-card">';
  html += subs.length
    ? subs.map((s) => `<div class="list-row" data-activate-sub="${escapeHtml(s.id)}"><div><div class="list-label">${escapeHtml(s.name || '订阅源')}</div><div class="list-sub">${escapeHtml(s.url)}</div></div><span>${s.active ? '✅' : '○'}</span></div>`).join('')
    : '<div class="list-row"><div class="list-sub">暂无订阅源，点击上方一键导入</div></div>';
  html += '</div>';
  $main.innerHTML = html;

  $main.querySelectorAll('[data-add-preset]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const p = state.tvboxPresets[Number(btn.dataset.addPreset)];
      try {
        await coreAPI('POST', '/api/v1/tvbox/sources', { kind: 'sub', name: p.name, url: p.url });
        showToast(`已导入：${p.name}`);
        await selectChannel(state.channelId);
      } catch (err) { showToast(err.message); }
    });
  });
  $main.querySelectorAll('[data-activate-sub]').forEach((row) => {
    row.addEventListener('click', async () => {
      try {
        await coreAPI('POST', `/api/v1/tvbox/sources/${encodeURIComponent(row.dataset.activateSub)}/activate`, {});
        showToast('已切换活跃源');
        await selectChannel(state.channelId);
      } catch (err) { showToast(err.message); }
    });
  });
}

function renderSearch() {
  let html = `
    <form id="search-form" class="search-bar">
      <input id="search-input" class="input" type="search" placeholder="搜索全部平台视频、短剧、小说、直播…" value="${escapeHtml(state.searchQuery)}" />
      <button class="btn" type="submit">搜索</button>
    </form>`;
  if (state.loading) {
    html += '<div class="empty-state">正在并发检索…</div>';
  } else if (state.searchSections.length > 0) {
    state.searchSections.filter((s) => (s.items || []).length > 0).forEach((sec, sIdx) => {
      const key = `search_${sIdx}`;
      cardPools.set(key, sec.items);
      html += `
        <div class="section-header"><span class="section-title">${escapeHtml(sec.label)}</span><span class="section-meta">${sec.items.length} 条</span></div>
        <div class="shelf-row">
          ${sec.items.map((item, idx) => `<div style="width:${item.aspect === '16:9' ? 190 : 120}px;flex-shrink:0">${renderCardHTML(item, null, idx, key)}</div>`).join('')}
        </div>`;
    });
  } else {
    html += '<div class="empty-state">输入关键词开始跨平台搜索</div>';
  }
  $main.innerHTML = html;
  document.getElementById('search-form')?.addEventListener('submit', (e) => {
    e.preventDefault();
    runSearch(document.getElementById('search-input').value);
  });
  bindCardClicks();
}

function renderHistory() {
  if (!state.history.length) {
    $main.innerHTML = '<div class="empty-state">暂无观看历史</div>';
    return;
  }
  cardPools.set('history', state.history);
  $main.innerHTML = `
    <div class="card-grid">
      ${state.history.map((item, idx) => renderCardHTML(item, '16:9', idx, 'history')).join('')}
    </div>`;
  bindCardClicks();
}

function renderSettings() {
  const info = isNativeIOS ? window.VersaNative.info() : { version: 'dev-browser', platform: 'windows-preview' };
  $main.innerHTML = `
    <div class="list-card">
      <div class="list-row" id="row-dev-settings">
        <div><div class="list-label">⚡ Windows 热更新与联调设置</div><div class="list-sub">配置局域网地址实现保存即刷新，或切回内置离线包</div></div>
        <span>›</span>
      </div>
      <div class="list-row" id="row-switch-native">
        <div><div class="list-label">切换为纯原生 SwiftUI 界面</div><div class="list-sub">随时可在设置里再切回热更 Web UI</div></div>
        <span>›</span>
      </div>
      <div class="list-row" id="row-open-cast">
        <div><div class="list-label">📺 电视投屏 (DLNA / AirPlay)</div><div class="list-sub">局域网电视投屏与苹果隔空播放控制</div></div>
        <span>›</span>
      </div>
    </div>
    <div class="list-card">
      <div class="list-row">
        <div><div class="list-label">当前版本</div><div class="list-sub">Versa v${escapeHtml(info.version || '1.0.2')} (${escapeHtml(info.platform || 'ios')})</div></div>
      </div>
    </div>`;

  document.getElementById('row-dev-settings')?.addEventListener('click', () => {
    if (isNativeIOS) window.VersaNative.openDevSettings();
    else showToast('当前正在 Windows 浏览器实时预览中');
  });
  document.getElementById('row-switch-native')?.addEventListener('click', () => {
    if (isNativeIOS) window.VersaNative.setShellMode('native');
    else showToast('仅在 iOS 真机壳内支持切换纯原生 UI');
  });
  document.getElementById('row-open-cast')?.addEventListener('click', () => {
    if (isNativeIOS) window.VersaNative.openCast();
    else showToast('投屏控制请在 iPhone 真机内使用');
  });
}

function bindCardClicks() {
  $main.querySelectorAll('[data-scope][data-idx]').forEach((el) => {
    el.addEventListener('click', () => {
      const list = cardPools.get(el.dataset.scope) || [];
      const card = list[Number(el.dataset.idx)];
      if (card) openCard(card, list);
    });
  });
}

function openModeDeck() {
  const hidden = new Set(state.settings.hiddenModes || []);
  const visible = state.modes.filter((m) => !hidden.has(m.id));
  const grouped = MODE_GROUPS.map((g) => ({
    title: g.title,
    items: visible.filter((m) => g.ids.includes(m.id)),
  })).filter((g) => g.items.length > 0);
  const known = new Set(MODE_GROUPS.flatMap((g) => g.ids));
  const extra = visible.filter((m) => !known.has(m.id));
  if (extra.length) grouped.push({ title: '扩展平台', items: extra });

  $sheet.innerHTML = `
    <div class="section-header" style="margin-top:0">
      <span class="section-title">切换平台</span>
      <button class="btn secondary" id="btn-close-sheet" style="padding:6px 12px;font-size:12px">关闭</button>
    </div>
    ${grouped.map((g) => `
      <div class="section-meta" style="margin:10px 0 6px">${escapeHtml(g.title)}</div>
      <div class="mode-grid">
        ${g.items.map((m) => `<button class="mode-tile ${m.id === state.mode ? 'active' : ''}" data-pick-mode="${escapeHtml(m.id)}">${escapeHtml(m.label || m.name)}</button>`).join('')}
      </div>
    `).join('')}`;
  $backdrop.hidden = false;

  document.getElementById('btn-close-sheet')?.addEventListener('click', () => { $backdrop.hidden = true; });
  $sheet.querySelectorAll('[data-pick-mode]').forEach((btn) => {
    btn.addEventListener('click', () => {
      $backdrop.hidden = true;
      state.tab = 'browse';
      selectMode(btn.dataset.pickMode);
    });
  });
}

// MARK: - Event Listeners & Dev Live Reload

document.getElementById('btn-mode-deck').addEventListener('click', openModeDeck);
document.getElementById('btn-cast').addEventListener('click', () => {
  if (isNativeIOS) window.VersaNative.openCast();
  else showToast('请在 iPhone 真机内使用 DLNA / AirPlay 投屏');
});
document.getElementById('btn-auth').addEventListener('click', () => {
  if (isNativeIOS) window.VersaNative.openAuth(state.mode);
  else showToast('请在 iPhone 真机内打开原生扫码/网页登录');
});
document.getElementById('btn-dev').addEventListener('click', () => {
  if (isNativeIOS) window.VersaNative.openDevSettings();
  else showToast('Windows 本地热重载服务已连接');
});
$backdrop.addEventListener('click', (e) => {
  if (e.target === $backdrop) $backdrop.hidden = true;
});

$channels.addEventListener('click', (e) => {
  const btn = e.target.closest('[data-channel]');
  if (btn) selectChannel(btn.dataset.channel);
});

document.querySelectorAll('.tab-btn').forEach((btn) => {
  btn.addEventListener('click', () => {
    state.tab = btn.dataset.tab;
    if (state.tab === 'history') loadHistory();
    else render();
  });
});

// Connect to Windows cmd/webui-dev SSE live-reload endpoint when loaded over HTTP.
if (location.protocol === 'http:' || location.protocol === 'https:') {
  try {
    const es = new EventSource('/__livereload');
    es.onmessage = (ev) => {
      if (ev.data === 'reload') location.reload();
    };
  } catch {}
}

boot();
