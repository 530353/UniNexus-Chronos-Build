/* UniNexus × Chronos Web PWA v2.0 */
const DEFAULT_WORKER = "https://uninexus-chronos-api.1060175a.workers.dev";
const DEFAULT_ROUTES = "L217,5035,5032,5039,L218";
const LS_KEY = "chronos_v2_state";

const NAV_ITEMS = [
  { id: "today", label: "今日總覽", short: "今日", icon: "◈" },
  { id: "ai", label: "AI 總控助理", short: "AI", icon: "✦", desktopOnly: true },
  { id: "timetable", label: "週課表", short: "課表", icon: "▤" },
  { id: "homework", label: "作業與考試", short: "作業", icon: "☑" },
  { id: "grades", label: "成績與出缺勤", short: "成績", icon: "◎" },
  { id: "commute", label: "回家路線小幫手", short: "回家", icon: "🚌" },
  { id: "school", label: "午餐與校務", short: "校務", icon: "🏫" },
  { id: "settings", label: "總設定與管理中心", short: "設定", icon: "⚙", desktopOnly: true },
];

const PERIODS = [
  { p: 0, label: "早自習", time: "07:30–08:05" },
  { p: 1, label: "第 1 節", time: "08:10–09:00" },
  { p: 2, label: "第 2 節", time: "09:10–10:00" },
  { p: 3, label: "第 3 節", time: "10:10–11:00" },
  { p: 4, label: "第 4 節", time: "11:10–12:00" },
  { p: 5, label: "第 5 節", time: "13:05–13:55" },
  { p: 6, label: "第 6 節", time: "14:05–14:55" },
  { p: 7, label: "第 7 節", time: "15:10–16:00" },
  { p: 8, label: "第 8 節", time: "16:10–17:00" },
];

const DAYS = ["週一", "週二", "週三", "週四", "週五"];

const state = {
  role: null, // "desktop" | "parent_readonly" | "offline"
  workerUrl: DEFAULT_WORKER,
  syncToken: "",
  parentToken: "",
  tab: "today",
  schoolSubTab: "lunch",
  includePeriod8: false,
  busRoutes: DEFAULT_ROUTES,
  selectedStop: "pjhs",
  lastSyncAt: 0,
  weather: null,
  commute: null,
  todayLunchMenu: null,
  data: {
    timetable_entries: [],
    subjects: [],
    homeworks: [],
    exams: [],
    grades: [],
    time_blocks: [],
    period_overrides: [],
    packing_items: [
      { id: "pkg_id", name: "學生證", checked: false, updated_at: 1 },
      { id: "pkg_card", name: "悠遊卡", checked: false, updated_at: 1 },
      { id: "pkg_water", name: "水壺", checked: false, updated_at: 1 },
      { id: "pkg_umb", name: "雨傘", checked: false, updated_at: 1 },
    ],
    lunch_ratings: [],
    attendance_records: [],
    mcp_proposals: [],
  },
  schoolData: {
    business: [],
    teachers: {},
    handbook: [],
    loaded: false,
  },
  pairCode: null,
  pairExpiresAt: 0,
  pairTimer: null,
  handbookQuery: "",
  teacherDept: "國文科",
  aiConfig: {
    apiKey: "",
    baseUrl: "",
    model: "openai/gpt-6-luna",
    apiMode: "auto",
    fullControl: true,
  },
  aiMessages: [],
  aiLoading: false,
};

function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function uuid() {
  if (crypto && crypto.randomUUID) return crypto.randomUUID();
  return `id_${Date.now()}_${Math.random().toString(16).slice(2)}`;
}

function showToast(msg) {
  const el = document.getElementById("toast");
  if (!el) return;
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(showToast._t);
  showToast._t = setTimeout(() => el.classList.add("hidden"), 2600);
}

function saveLocal() {
  try {
    localStorage.setItem(
      LS_KEY,
      JSON.stringify({
        workerUrl: state.workerUrl,
        syncToken: state.syncToken,
        parentToken: state.parentToken,
        role: state.role,
        includePeriod8: state.includePeriod8,
        busRoutes: state.busRoutes,
        todayLunchMenu: state.todayLunchMenu,
        aiConfig: state.aiConfig,
        lastSyncAt: state.lastSyncAt,
        data: state.data,
      })
    );
  } catch {}
}

function loadLocal() {
  try {
    const raw = localStorage.getItem(LS_KEY);
    if (!raw) return;
    const saved = JSON.parse(raw);
    if (saved.workerUrl) state.workerUrl = saved.workerUrl;
    if (saved.syncToken) state.syncToken = saved.syncToken;
    if (saved.parentToken) state.parentToken = saved.parentToken;
    if (typeof saved.includePeriod8 === "boolean") state.includePeriod8 = saved.includePeriod8;
    if (saved.busRoutes) state.busRoutes = saved.busRoutes;
    if (saved.todayLunchMenu && typeof saved.todayLunchMenu === "object") state.todayLunchMenu = saved.todayLunchMenu;
    if (saved.aiConfig && typeof saved.aiConfig === "object") state.aiConfig = { ...state.aiConfig, ...saved.aiConfig };
    if (saved.lastSyncAt) state.lastSyncAt = saved.lastSyncAt;
    if (saved.data) state.data = { ...state.data, ...saved.data };
  } catch {}
}

function cleanUrl(u) {
  return String(u || DEFAULT_WORKER).trim().replace(/\/+$/, "");
}

function tdxStatusLabel(status, httpStatus) {
  switch (status) {
    case "ok":
      return { cls: "pill", text: "TDX 即時連線正常" };
    case "unconfigured":
      return { cls: "pill amber", text: "未設定 TDX Secret（需於 Worker 設定）" };
    case "auth_failed":
      return {
        cls: "pill warn",
        text: `TDX 驗證失敗（HTTP ${httpStatus ?? "err"}）— Secret 錯誤或無效`,
      };
    case "api_error":
      return {
        cls: "pill warn",
        text: `TDX API 錯誤（HTTP ${httpStatus ?? "err"}）`,
      };
    case "no_service":
      return { cls: "pill neutral", text: "目前無即時班次資訊（未發車／已過末班）" };
    default:
      return { cls: "pill neutral", text: "尚未查詢公車動態" };
  }
}

function getMorningBusCountdown() {
  const now = new Date();
  const target = new Date(now);
  target.setHours(7, 3, 0, 0);
  const diffMs = target.getTime() - now.getTime();
  const isBeforeSchool = now.getHours() < 8;
  if (diffMs > 0) {
    const mins = Math.floor(diffMs / 60000);
    const secs = Math.floor((diffMs % 60000) / 1000);
    return { isBeforeSchool, text: `${mins} 分 ${String(secs).padStart(2, "0")} 秒後發車`, sub: "每日 07:03 專車準時出發" };
  }
  return { isBeforeSchool, text: "07:03 專車已過發車時間", sub: "放學後請使用 4 站牌回家路線小幫手" };
}

function todayIso() {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

async function loadSchoolJson() {
  if (state.schoolData.loaded) return;
  try {
    const [b, t, h] = await Promise.all([
      fetch("./data/school_business.json").then((r) => r.json()),
      fetch("./data/school_teachers.json").then((r) => r.json()),
      fetch("./data/school_handbook.json").then((r) => r.json()),
    ]);
    state.schoolData = { business: b, teachers: t, handbook: h, loaded: true };
  } catch {
    state.schoolData.loaded = false;
  }
}

async function fetchWeather() {
  try {
    const resp = await fetch(`${cleanUrl(state.workerUrl)}/api/weather`);
    if (resp.ok) {
      state.weather = await resp.json();
    }
  } catch {}
}

async function fetchCommute() {
  try {
    const q = new URLSearchParams({ routes: state.busRoutes, city: "Taoyuan" });
    const resp = await fetch(`${cleanUrl(state.workerUrl)}/api/commute/home?${q}`);
    if (resp.ok) {
      state.commute = await resp.json();
    }
  } catch (err) {
    state.commute = {
      destination: "營房前",
      tdxStatus: "api_error",
      message: `連線失敗：${err.message}`,
      stops: [],
      recommendedPlans: [],
    };
  }
}

async function syncWithCloud(pushFirst = false) {
  if (state.role === "offline") {
    showToast("目前為離線瀏覽模式");
    return;
  }
  const base = cleanUrl(state.workerUrl);
  try {
    if (state.role === "parent_readonly") {
      const resp = await fetch(`${base}/api/parent/snapshot`, {
        headers: { Authorization: `Bearer ${state.parentToken}` },
      });
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const snap = await resp.json();
      ["time_blocks", "period_overrides", "subjects", "timetable_entries", "homeworks", "exams", "packing_items", "lunch_ratings", "attendance_records"].forEach((k) => {
        if (Array.isArray(snap[k])) state.data[k] = snap[k];
      });
      const p8 = (snap.user_preferences || []).find((p) => p.id === "includePeriod8" || p.key === "includePeriod8");
      if (p8 !== undefined) state.includePeriod8 = Boolean(p8.value);
      const lm = (snap.user_preferences || []).find((p) => p.id === "todayLunchMenu" || p.key === "todayLunchMenu");
      if (lm && lm.value && typeof lm.value === "object") state.todayLunchMenu = lm.value;
      state.lastSyncAt = snap.serverTime || Date.now();
      saveLocal();
      render();
      showToast("已更新家長唯讀快照");
      return;
    }

    if (pushFirst) {
      const pushResp = await fetch(`${base}/api/sync/push`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${state.syncToken}`,
        },
        body: JSON.stringify({
          includePeriod8: state.includePeriod8,
          updated_at: Date.now(),
          homeworks: state.data.homeworks,
          exams: state.data.exams,
          timetable_entries: state.data.timetable_entries,
          subjects: state.data.subjects,
          grades: state.data.grades,
          packing_items: state.data.packing_items,
          lunch_ratings: state.data.lunch_ratings,
          attendance_records: state.data.attendance_records,
          user_preferences: [
            { id: "includePeriod8", key: "includePeriod8", value: state.includePeriod8, updated_at: Date.now() },
            { id: "busRoutes", key: "busRoutes", value: state.busRoutes, updated_at: Date.now() },
          ],
        }),
      });
      if (!pushResp.ok) throw new Error(`Push HTTP ${pushResp.status}`);
    }

    const pullResp = await fetch(`${base}/api/sync/pull?since=0`, {
      headers: { Authorization: `Bearer ${state.syncToken}` },
    });
    if (!pullResp.ok) throw new Error(`Pull HTTP ${pullResp.status}`);
    const pulled = await pullResp.json();
    const keys = [
      "time_blocks", "period_overrides", "homeworks", "exams", "subjects",
      "timetable_entries", "grades", "packing_items", "lunch_ratings",
      "attendance_records", "mcp_proposals",
    ];
    for (const k of keys) {
      if (Array.isArray(pulled[k])) {
        state.data[k] = pulled[k].filter((item) => !item.deleted && item.deleted_at == null);
      }
    }
    if (typeof pulled.includePeriod8 === "boolean") state.includePeriod8 = pulled.includePeriod8;
    const br = (pulled.user_preferences || []).find((p) => p.id === "busRoutes" || p.key === "busRoutes");
    if (br && typeof br.value === "string") state.busRoutes = br.value;
    const lm = (pulled.user_preferences || []).find((p) => p.id === "todayLunchMenu" || p.key === "todayLunchMenu");
    if (lm && lm.value && typeof lm.value === "object") state.todayLunchMenu = lm.value;
    state.lastSyncAt = pulled.serverTime || Date.now();
    saveLocal();
    render();
    showToast("雲端雙向同步完成");
  } catch (err) {
    showToast(`同步失敗：${err.message}`);
  }
}

function isOfficialLeaveRecord(r) {
  if (!r) return false;
  if (r.is_official_leave === true || r.isOfficialLeave === true) return true;
  const t = String(r.type || r.leaveType || r.label || "").trim().toLowerCase();
  return t === "official_leave" || t === "公" || t.includes("公假");
}

function formatLeaveTypeLabel(r) {
  const raw = String(r?.label || r?.type || r?.leaveType || "").trim();
  const key = raw.toLowerCase();
  const map = {
    official_leave: "公假",
    sick_leave: "病假",
    personal_leave: "事假",
    bereavement_leave: "喪假",
    truancy: "曠課",
    late: "遲到",
    absent: "缺席",
    "公": "公假",
    "病": "病假",
    "事": "事假",
    "喪": "喪假",
    "曠": "曠課",
    "遲": "遲到",
    "缺": "缺席"
  };
  return map[key] || map[raw] || raw || "請假";
}

function getAttendanceSummary() {
  // 依據教育部《高級中等學校學生學習評量辦法》第25、26條：
  // - 第25條：單科「曠課 + 事假」達該科全學期總節數 1/3，該科成績以 0 分計（病假、公假、喪假不計入第25條）。
  // - 第26條：除公假外，全學期缺課達總修習節數 1/2（每週35節×18週=630節，門檻315節），或曠課累積達 42 節，啟動適性輔導。
  const SEMESTER_TOTAL_PERIODS = 630;
  const TRUANCY_LIMIT = 42;
  const records = state.data.attendance_records || [];
  let officialLeaveCount = 0;
  let countedLeaveCount = 0; // 第26條：除公假、遲到外之全學期缺課節數
  let art25Count = 0; // 第25條：僅計「曠課 + 事假」
  const breakdown = { 公假: 0, 病假: 0, 事假: 0, 喪假: 0, 曠課: 0, 遲到: 0, 其他: 0 };
  for (const r of records) {
    const label = formatLeaveTypeLabel(r);
    if (isOfficialLeaveRecord(r)) {
      officialLeaveCount++;
      breakdown["公假"]++;
    } else {
      if (Object.prototype.hasOwnProperty.call(breakdown, label)) breakdown[label]++;
      else breakdown["其他"]++;
      if (label !== "遲到") {
        countedLeaveCount++;
      }
      if (label === "事假" || label === "曠課") {
        art25Count++;
      }
    }
  }
  const truancyCount = breakdown["曠課"];
  const pct = Math.min(100, Number(((countedLeaveCount / SEMESTER_TOTAL_PERIODS) * 100).toFixed(1)));
  const isRed = pct >= 50 || truancyCount >= 36;
  const isAmber = !isRed && (pct >= 35 || truancyCount >= 28);
  const status = isRed ? "紅燈警告" : isAmber ? "黃燈提醒" : "安全範圍";
  const pillCls = isRed ? "warn" : isAmber ? "amber" : "";
  return {
    officialLeaveCount,
    countedLeaveCount,
    art25Count,
    truancyCount,
    semesterTotalPeriods: SEMESTER_TOTAL_PERIODS,
    truancyLimit: TRUANCY_LIMIT,
    pct,
    status,
    pillCls,
    breakdown,
  };
}

function getTodayLunchRating() {
  const today = todayIso();
  const item = (state.data.lunch_ratings || []).find((x) => x.date === today);
  return item ? Number(item.stars || 0) : 0;
}

function renderTodayLunchMenuBox() {
  const today = todayIso();
  const m = state.todayLunchMenu;
  if (!m || m.date !== today || (!m.mainDish && !m.preview)) {
    return `<div class="muted small" style="margin-bottom:10px;padding:8px 10px;border-radius:10px;background:var(--primary-soft);">尚未同步今日（${esc(today)}）菜單（開啟手機版「午餐」頁並同步後即自動顯示）</div>`;
  }
  const vendorHtml = m.vendor ? `<div class="muted small">${esc(m.vendor)}</div>` : "";
  const sidesHtml = m.sides ? `<div class="muted small" style="margin-top:2px;">配菜：${esc(m.sides)}</div>` : "";
  return `<div style="margin-bottom:10px;padding:10px 12px;border-radius:10px;background:var(--primary-soft);">
    ${vendorHtml}
    <div style="font-weight:700;color:var(--primary);font-size:15px;margin-top:2px;">🍱 ${esc(m.mainDish || m.preview)}</div>
    ${sidesHtml}
  </div>`;
}

async function setTodayLunchRating(stars) {
  if (state.role === "parent_readonly") return;
  const today = todayIso();
  const list = state.data.lunch_ratings || [];
  const existing = list.find((x) => x.date === today);
  if (existing) {
    existing.stars = stars;
    existing.updated_at = Date.now();
  } else {
    list.push({ id: `lunch_${today}`, date: today, stars, updated_at: Date.now() });
  }
  state.data.lunch_ratings = list;
  saveLocal();
  render();
  if (state.role === "desktop") await syncWithCloud(true);
  else showToast(`已評分今日午餐 ${stars} 顆星`);
}

function renderNav() {
  const isParent = state.role === "parent_readonly";
  const visible = NAV_ITEMS.filter((it) => !(isParent && it.desktopOnly));
  const dNav = document.getElementById("desktopNavList");
  dNav.innerHTML = visible
    .map(
      (it) =>
        `<button class="nav-item ${state.tab === it.id ? "active" : ""}" data-tab="${it.id}" type="button">
          <span>${it.icon}</span><span>${it.label}</span>
        </button>`
    )
    .join("");
  dNav.querySelectorAll("button").forEach((b) =>
    b.addEventListener("click", () => {
      state.tab = b.dataset.tab;
      render();
    })
  );

  const mItems = visible.slice(0, 6);
  const mNav = document.getElementById("mobileNavList");
  mNav.innerHTML = mItems
    .map(
      (it) =>
        `<button class="${state.tab === it.id ? "active" : ""}" data-tab="${it.id}" type="button">
          <span class="ico">${it.icon}</span><span>${it.short}</span>
        </button>`
    )
    .join("");
  mNav.querySelectorAll("button").forEach((b) =>
    b.addEventListener("click", () => {
      state.tab = b.dataset.tab;
      render();
    })
  );
}

function renderWeatherCard() {
  const w = state.weather;
  const s = w?.locations?.shuanglian;
  const b = w?.locations?.beishi;
  return `
    <div class="card">
      <div class="card-header">
        <h3 class="card-title">平鎮雙地點即時天氣</h3>
        ${w?.needUmbrella ? '<span class="pill warn">☔ 建議帶傘</span>' : w ? '<span class="pill">降雨機率偏低</span>' : '<span class="pill neutral">載入中</span>'}
      </div>
      <div class="weather-pair">
        <div class="weather-tile">
          <div class="loc">🏠 平鎮雙連里（住家）</div>
          <div class="temp">${s?.temperatureC != null ? `${s.temperatureC}°C` : "--"}</div>
          <div class="muted">${esc(s?.weatherText ?? "等待連線")} · 降雨 <strong>${s?.precipitationProbPercent ?? "--"}%</strong></div>
        </div>
        <div class="weather-tile">
          <div class="loc">🏫 平鎮北勢里（平鎮高中）</div>
          <div class="temp">${b?.temperatureC != null ? `${b.temperatureC}°C` : "--"}</div>
          <div class="muted">${esc(b?.weatherText ?? "等待連線")} · 降雨 <strong>${b?.precipitationProbPercent ?? "--"}%</strong></div>
        </div>
      </div>
      <div class="muted small" style="margin-top:10px;">資料來源：${w?.source === "cwa" ? "中央氣象署 CWA" : "Open-Meteo（免金鑰自動備援）"}</div>
    </div>
  `;
}

function renderTodayView() {
  const bus = getMorningBusCountdown();
  const hwPending = (state.data.homeworks || []).filter((h) => !h.isDone).slice(0, 5);
  const pkg = state.data.packing_items || [];
  const pkgDone = pkg.filter((p) => p.checked).length;
  const lunchStars = getTodayLunchRating();
  const att = getAttendanceSummary();
  const tdxInfo = tdxStatusLabel(state.commute?.tdxStatus, state.commute?.httpStatus);

  return `
    <div class="grid-2" style="margin-bottom:16px;">
      ${renderWeatherCard()}
      <div class="card">
        <div class="card-header">
          <h3 class="card-title">${bus.isBeforeSchool ? "早上上學通勤（07:03 專車）" : "放學通勤小幫手（→ 營房前）"}</h3>
          <span class="pill ${bus.isBeforeSchool ? "" : "neutral"}">${bus.isBeforeSchool ? "專車倒數" : "4 站牌規劃"}</span>
        </div>
        ${
          bus.isBeforeSchool
            ? `<div style="font-size:28px;font-weight:800;color:var(--primary);margin:8px 0;">${esc(bus.text)}</div>
               <div class="muted">${esc(bus.sub)}</div>`
            : `<div style="margin-bottom:10px;"><span class="${tdxInfo.cls}">${esc(tdxInfo.text)}</span></div>
               <div class="muted small" style="margin-bottom:12px;">${esc(state.commute?.message ?? "點擊下方查看 4 候選站牌直達與轉乘方案")}</div>
               <button class="btn sm" id="btnGoCommute" type="button">🚌 開啟 4 站牌回家規劃</button>`
        }
      </div>
    </div>

    <div class="grid-3">
      <div class="card">
        <div class="card-header">
          <h3 class="card-title">待辦作業（${hwPending.length}）</h3>
          <button class="btn secondary sm" data-goto="homework" type="button">全部</button>
        </div>
        <div class="list-stack">
          ${
            hwPending.length === 0
              ? '<div class="muted">目前沒有未完成的作業。</div>'
              : hwPending
                  .map(
                    (h) => `<div class="list-row"><div><div class="row-title">${esc(h.title)}</div><div class="muted small">${esc(h.subjectName || "")} ${esc(h.dueDate || "")}</div></div></div>`
                  )
                  .join("")
          }
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <h3 class="card-title">書包攜帶清單（${pkgDone}/${pkg.length}）</h3>
        </div>
        <div class="list-stack">
          ${pkg
            .map(
              (p) => `<label class="list-row ${p.checked ? "done" : ""}" style="cursor:pointer;">
                <span class="row-title">${esc(p.name)}</span>
                <input type="checkbox" class="toggle" data-pkg="${esc(p.id)}" ${p.checked ? "checked" : ""} ${state.role === "parent_readonly" ? "disabled" : ""} />
              </label>`
            )
            .join("")}
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <h3 class="card-title">今日午餐 & 預警</h3>
        </div>
        ${renderTodayLunchMenuBox()}
        <div style="margin-bottom:12px;">
          <div class="muted small" style="margin-bottom:6px;">點選星星評分今日午餐（同步手機與手錶）</div>
          <div class="star-row" id="todayLunchStars">
            ${[1, 2, 3, 4, 5]
              .map(
                (n) => `<button class="star-btn ${n <= lunchStars ? "on" : ""}" data-star="${n}" type="button" ${state.role === "parent_readonly" ? "disabled" : ""}>★</button>`
              )
              .join("")}
          </div>
        </div>
        <div class="list-row" style="margin-top:10px;">
          <div>
            <div class="row-title">缺曠扣考狀態</div>
            <div class="muted small">已計入 ${att.countedLeaveCount} 節 · 公假 ${att.officialLeaveCount} 節（排除）</div>
          </div>
          <span class="pill ${att.pillCls}">${att.status}</span>
        </div>
      </div>
    </div>
  `;
}

function renderTimetableView() {
  const activePeriods = state.includePeriod8 ? PERIODS : PERIODS.filter((x) => x.p !== 8);
  const entries = state.data.timetable_entries || [];
  const canEdit = state.role !== "parent_readonly";

  const rows = activePeriods
    .map((per) => {
      const cells = DAYS.map((_, dIdx) => {
        const dow = dIdx + 1;
        const found = entries.find((e) => Number(e.dayOfWeek) === dow && Number(e.period) === per.p);
        return `<td class="tt-cell ${found ? "" : "empty"}" data-dow="${dow}" data-period="${per.p}">
          ${found ? `<strong>${esc(found.subjectName || found.title || "")}</strong><div class="muted small">${esc(found.room || "")}</div>` : canEdit ? "＋" : "—"}
        </td>`;
      }).join("");
      return `<tr><td class="period-col">${per.label}<div class="muted small">${per.time}</div></td>${cells}</tr>`;
    })
    .join("");

  return `
    <div class="card">
      <div class="card-header">
        <div>
          <h3 class="card-title">平鎮高中週課表</h3>
          <div class="muted small">${state.includePeriod8 ? "目前已顯示第 8 節輔導課" : "第 8 節輔導課已關閉（16:10 直接銜接放學後模式）"}</div>
        </div>
        ${canEdit ? `<span class="pill">點擊格子可直接編輯</span>` : `<span class="pill neutral">家長唯讀</span>`}
      </div>
      <div class="tt-scroll">
        <table class="tt-grid">
          <thead><tr><th>節次</th>${DAYS.map((d) => `<th>${d}</th>`).join("")}</tr></thead>
          <tbody>${rows}</tbody>
        </table>
      </div>
    </div>
  `;
}

function renderHomeworkView() {
  const canEdit = state.role !== "parent_readonly";
  const hws = [...(state.data.homeworks || [])].sort((a, b) => Number(Boolean(a.isDone)) - Number(Boolean(b.isDone)));
  const exams = state.data.exams || [];

  return `
    <div class="grid-2">
      <div class="card">
        <div class="card-header"><h3 class="card-title">作業清單（${hws.filter((h) => !h.isDone).length} 項未完成）</h3></div>
        ${
          canEdit
            ? `<form id="hwForm" class="list-stack" style="margin-bottom:14px;">
                <div class="grid-2" style="gap:8px;">
                  <input id="hwTitle" class="input" placeholder="作業名稱（例如：數學 p.42）" required />
                  <input id="hwSubject" class="input" placeholder="科目（例如：數學）" />
                </div>
                <div class="grid-2" style="gap:8px;">
                  <input id="hwDue" class="input" type="date" value="${todayIso()}" />
                  <button class="btn" type="submit">＋ 新增作業並同步</button>
                </div>
              </form>`
            : ""
        }
        <div class="list-stack">
          ${
            hws.length === 0
              ? '<div class="muted">尚無作業紀錄</div>'
              : hws
                  .map(
                    (h) => `<div class="list-row ${h.isDone ? "done" : ""}">
                      <label style="display:flex;align-items:center;gap:10px;cursor:pointer;flex:1;">
                        <input type="checkbox" class="toggle" data-hw-toggle="${esc(h.id)}" ${h.isDone ? "checked" : ""} ${!canEdit ? "disabled" : ""} />
                        <div><div class="row-title">${esc(h.title)}</div><div class="muted small">${esc(h.subjectName || "")} · 到期 ${esc(h.dueDate || "未定")}</div></div>
                      </label>
                      ${canEdit ? `<button class="btn danger sm" data-hw-del="${esc(h.id)}" type="button">刪除</button>` : ""}
                    </div>`
                  )
                  .join("")
          }
        </div>
      </div>

      <div class="card">
        <div class="card-header"><h3 class="card-title">近期考試（${exams.length}）</h3></div>
        ${
          canEdit
            ? `<form id="examForm" class="list-stack" style="margin-bottom:14px;">
                <div class="grid-2" style="gap:8px;">
                  <input id="examTitle" class="input" placeholder="考試名稱（例如：英文單字小考）" required />
                  <input id="examDate" class="input" type="date" value="${todayIso()}" />
                </div>
                <button class="btn secondary" type="submit">＋ 新增考試提醒</button>
              </form>`
            : ""
        }
        <div class="list-stack">
          ${
            exams.length === 0
              ? '<div class="muted">尚無考試紀錄</div>'
              : exams
                  .map(
                    (e) => `<div class="list-row">
                      <div><div class="row-title">${esc(e.title)}</div><div class="muted small">${esc(e.date || e.examDate || "")}</div></div>
                      ${canEdit ? `<button class="btn danger sm" data-exam-del="${esc(e.id)}" type="button">刪除</button>` : ""}
                    </div>`
                  )
                  .join("")
          }
        </div>
      </div>
    </div>
  `;
}

function renderGradesView() {
  const att = getAttendanceSummary();
  const grades = state.data.grades || [];
  const records = state.data.attendance_records || [];

  return `
    <div class="card" style="margin-bottom:16px;">
      <div class="card-header">
        <h3 class="card-title">高中法定缺曠預警（學習評量辦法第 25、26 條）</h3>
        <span class="pill ${att.pillCls}">${att.status}</span>
      </div>
      <div class="grid-3">
        <div class="weather-tile"><div class="loc">單科 1/3 計入（第 25 條）</div><div class="temp">${att.art25Count} 節</div><div class="muted small">僅計「曠課 ${att.truancyCount}＋事假 ${att.breakdown["事假"]}」（病假/喪假/公假不計入）</div></div>
        <div class="weather-tile"><div class="loc">全學期缺課比例（第 26 條）</div><div class="temp">${att.pct}%</div><div class="muted small">${att.countedLeaveCount} / ${att.semesterTotalPeriods} 節（達 50% 或曠課 42 節啟動輔導）</div></div>
        <div class="weather-tile"><div class="loc">公假抽離（已排除）</div><div class="temp" style="color:var(--primary);">${att.officialLeaveCount} 節</div><div class="muted small">依法嚴格排除不計入</div></div>
      </div>
    </div>

    <div class="grid-2">
      <div class="card">
        <div class="card-header"><h3 class="card-title">段考與成績紀錄</h3></div>
        <div class="list-stack">
          ${
            grades.length === 0
              ? '<div class="muted">同步手機端成績後將自動顯示於此。</div>'
              : grades
                  .map(
                    (g) => `<div class="list-row"><div><div class="row-title">${esc(g.subjectName || g.title || "科目")}</div><div class="muted small">${esc(g.examName || "")}</div></div><strong>${esc(g.score ?? "--")} 分</strong></div>`
                  )
                  .join("")
          }
        </div>
      </div>
      <div class="card">
        <div class="card-header"><h3 class="card-title">校務系統同步請假與出缺勤</h3></div>
        ${
          records.length > 0
            ? `<div class="muted small" style="margin-bottom:10px;">公假 ${att.breakdown["公假"]}（排除）· 病假 ${att.breakdown["病假"]} · 事假 ${att.breakdown["事假"]} · 喪假 ${att.breakdown["喪假"]} · 曠課 ${att.breakdown["曠課"]} · 遲到 ${att.breakdown["遲到"]}</div>`
            : ""
        }
        <div class="list-stack">
          ${
            records.length === 0
              ? '<div class="muted">尚未從 Android 端平鎮高中校務系統同步請假紀錄。</div>'
              : records
                  .map((r) => {
                    const isOfficial = isOfficialLeaveRecord(r);
                    const label = formatLeaveTypeLabel(r);
                    const detail = [r.periods, r.note].filter(Boolean).join(" · ");
                    return `<div class="list-row">
                      <div><div class="row-title">${esc(r.date || "")} · ${esc(label)}</div><div class="muted small">${esc(detail)}</div></div>
                      <span class="pill ${isOfficial ? "" : "amber"}">${isOfficial ? "公假（排除）" : "計入缺曠"}</span>
                    </div>`;
                  })
                  .join("")
          }
        </div>
      </div>
    </div>
  `;
}

function renderCommuteView() {
  const c = state.commute;
  const info = tdxStatusLabel(c?.tdxStatus, c?.httpStatus);
  const stops = c?.stops || [];
  const activeStop = stops.find((s) => s.id === state.selectedStop) || stops[0];

  return `
    <div class="card" style="margin-bottom:16px;">
      <div class="card-header">
        <div>
          <h3 class="card-title">放學回家路線規劃小幫手（平鎮高中 → 營房前）</h3>
          <div class="muted small">查詢路線：${esc(state.busRoutes)}</div>
        </div>
        <button id="btnRefreshCommute" class="btn sm" type="button">⟳ 重新查詢即時動態</button>
      </div>
      <div style="margin-bottom:12px;">
        <span class="${info.cls}">${esc(info.text)}</span>
        <div class="muted small" style="margin-top:6px;">${esc(c?.message ?? "")}</div>
      </div>
      <div class="seg-tabs" style="flex-wrap:wrap;">
        ${(stops.length ? stops : [
          { id: "pjhs", name: "平鎮高中站牌" },
          { id: "library", name: "平鎮圖書分館站牌" },
          { id: "cht", name: "中華電信站牌" },
          { id: "pharma", name: "第一製藥廠站牌" },
        ])
          .map(
            (s) => `<button class="${state.selectedStop === s.id ? "active" : ""}" data-stop="${esc(s.id)}" type="button">${esc(s.name)}</button>`
          )
          .join("")}
      </div>
      ${
        activeStop
          ? `<div class="weather-tile" style="margin-bottom:12px;">
              <div class="loc">📍 ${esc(activeStop.name)} · 步行約 ${activeStop.walkMinutes} 分鐘</div>
              <div class="muted small" style="margin-top:4px;">${esc(activeStop.transferHint || "")}</div>
              <div class="muted small" style="margin-top:4px;">支援路線：${esc((activeStop.supportedRoutes || []).join("、"))}</div>
            </div>`
          : ""
      }
      <div class="list-stack">
        ${
          (activeStop?.plans || []).length > 0
            ? activeStop.plans
                .map(
                  (p) => `<div class="list-row">
                    <div>
                      <div class="row-title">${esc(p.routeSummary)}</div>
                      <div class="muted small">步行 ${p.walkMinutes} 分 + 等車 ${p.waitEtaMinutes ?? "--"} 分 + 乘車 ${p.rideMinutes} 分${p.transferMinutes ? ` + 轉乘 ${p.transferMinutes} 分` : ""}</div>
                    </div>
                    <span class="pill">${p.totalMinutes ?? "--"} 分</span>
                  </div>`
                )
                .join("")
            : '<div class="muted">目前此站牌無即時班次可試算（不會顯示假即時時間；若 TDX 驗證失敗請檢查 Worker Secret）。</div>'
        }
      </div>
    </div>
  `;
}

function renderSchoolView() {
  const sub = state.schoolSubTab;
  const tabs = `
    <div class="seg-tabs">
      <button class="${sub === "lunch" ? "active" : ""}" data-sub="lunch" type="button">午餐評分</button>
      <button class="${sub === "business" ? "active" : ""}" data-sub="business" type="button">處室業務</button>
      <button class="${sub === "teachers" ? "active" : ""}" data-sub="teachers" type="button">教師名錄</button>
      <button class="${sub === "handbook" ? "active" : ""}" data-sub="handbook" type="button">學生手冊 (178 頁)</button>
    </div>
  `;

  let body = "";
  if (sub === "lunch") {
    const stars = getTodayLunchRating();
    const hist = [...(state.data.lunch_ratings || [])].sort((a, b) => String(b.date).localeCompare(String(a.date)));
    body = `
      <div class="card">
        <div class="card-header"><h3 class="card-title">平鎮高中午餐菜色與評分</h3></div>
        ${renderTodayLunchMenuBox()}
        <div style="margin-bottom:14px;">
          <div class="muted small" style="margin-bottom:6px;">今日（${todayIso()}）評分：</div>
          <div class="star-row" id="schoolLunchStars">
            ${[1, 2, 3, 4, 5].map((n) => `<button class="star-btn ${n <= stars ? "on" : ""}" data-star="${n}" type="button" ${state.role === "parent_readonly" ? "disabled" : ""}>★</button>`).join("")}
          </div>
        </div>
        <div class="list-stack">
          ${hist.length === 0 ? '<div class="muted">尚無歷史評分紀錄</div>' : hist.map((h) => `<div class="list-row"><span>${esc(h.date)}</span><span style="color:#D99B00;">${"★".repeat(Number(h.stars || 0))}${"☆".repeat(Math.max(0, 5 - Number(h.stars || 0)))}</span></div>`).join("")}
        </div>
      </div>`;
  } else if (sub === "business") {
    const list = state.schoolData.business || [];
    body = `<div class="grid-2">${list
      .map(
        (o) => `<div class="card">
          <div class="card-header"><h3 class="card-title">${esc(o.office)}</h3></div>
          <div class="small" style="display:flex;gap:12px;margin-bottom:8px;">
            ${o.membersUrl ? `<a href="${esc(o.membersUrl)}" target="_blank" rel="noopener">成員名單 ↗</a>` : ""}
            ${o.dutiesUrl ? `<a href="${esc(o.dutiesUrl)}" target="_blank" rel="noopener">職掌業務 ↗</a>` : ""}
          </div>
          <div class="muted small">${esc((o.members || []).length || (o.duties || []).length ? `已收錄 ${(o.members || []).length} 位成員 / ${(o.duties || []).length} 項業務` : "點擊連結開啟官方頁面")}</div>
        </div>`
      )
      .join("")}</div>`;
  } else if (sub === "teachers") {
    const depts = Object.keys(state.schoolData.teachers || {});
    const currentDept = depts.includes(state.teacherDept) ? state.teacherDept : depts[0];
    const info = currentDept ? state.schoolData.teachers[currentDept] : null;
    body = `<div class="card">
      <div class="seg-tabs" style="flex-wrap:wrap;">
        ${depts.map((d) => `<button class="${d === currentDept ? "active" : ""}" data-dept="${esc(d)}" type="button">${esc(d)}</button>`).join("")}
      </div>
      <div style="display:flex;flex-wrap:wrap;gap:8px;margin-top:8px;">
        ${(info?.names || []).map((n) => `<span class="pill neutral">${esc(n)}</span>`).join("")}
      </div>
    </div>`;
  } else {
    const q = state.handbookQuery.trim();
    const pages = state.schoolData.handbook || [];
    const hits = q
      ? pages.filter((p) => String(p.text || "").toLowerCase().includes(q.toLowerCase())).slice(0, 20)
      : pages.slice(0, 5);
    body = `<div class="card">
      <div class="field">
        <label>全文檢索平鎮高中學生手冊（共 ${pages.length} 頁）</label>
        <input id="handbookSearch" class="input" placeholder="輸入關鍵字，例如：請假、服儀、公假、扣考、獎懲..." value="${esc(q)}" />
      </div>
      <div class="muted small" style="margin-bottom:10px;">${q ? `找到 ${hits.length} 頁符合結果（顯示前 20 頁）` : "顯示前 5 頁目錄預覽"}</div>
      ${hits
        .map((p) => {
          const text = esc(String(p.text || "").slice(0, 600));
          const highlighted = q
            ? text.replace(new RegExp(q.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"), "gi"), (m) => `<mark>${m}</mark>`)
            : text;
          return `<div class="search-hit"><strong>第 ${p.page} 頁</strong>\n${highlighted}</div>`;
        })
        .join("")}
    </div>`;
  }

  return tabs + body;
}

function renderSettingsView() {
  const proposals = state.data.mcp_proposals || [];
  return `
    <div class="grid-2">
      <div class="card">
        <div class="card-header"><h3 class="card-title">雲端同步與課表總開關</h3></div>
        <div class="field"><label>Worker URL</label><input id="setWorkerUrl" class="input" value="${esc(state.workerUrl)}" /></div>
        <div class="field"><label>SYNC_TOKEN</label><input id="setSyncToken" class="input" type="password" value="${esc(state.syncToken)}" /></div>
        <div class="field"><label>多路線公車（逗號分隔）</label><input id="setBusRoutes" class="input" value="${esc(state.busRoutes)}" /></div>
        <div class="switch-row">
          <div><strong>參加第 8 節輔導課</strong><div class="muted small">關閉時課表與今日行程完全隱藏第 8 節，同步至雲端與手錶</div></div>
          <input id="setPeriod8" type="checkbox" class="toggle" ${state.includePeriod8 ? "checked" : ""} />
        </div>
        <button id="btnSaveSettings" class="btn" style="margin-top:12px;" type="button">儲存並立即同步</button>
      </div>

      <div class="card">
        <div class="card-header"><h3 class="card-title">家長 6 位數配對碼（POST 一次性）</h3></div>
        <p class="muted small">產生後 10 分鐘內有效，供 iPhone 家長端輸入登入唯讀版（防 LINE 預覽爬蟲誤用）。</p>
        <button id="btnGenPair" class="btn" type="button">產生 6 位數配對碼</button>
        ${
          state.pairCode
            ? `<div class="pair-box">${esc(state.pairCode)}</div>
               <div class="muted small" id="pairCountdown" style="text-align:center;">有效倒數中...</div>
               <button id="btnCopyPair" class="btn secondary sm" style="width:100%;margin-top:8px;" type="button">複製配對碼</button>`
            : ""
        }
      </div>

      <div class="card">
        <div class="card-header"><h3 class="card-title">MCP AI 待審核提案（${proposals.length}）</h3></div>
        <div class="list-stack">
          ${
            proposals.length === 0
              ? '<div class="muted">目前沒有待審核的 AI 提案。</div>'
              : proposals
                  .map(
                    (p) => `<div class="list-row">
                      <div><div class="row-title">${esc(p.summary)}</div><div class="muted small">${esc(p.batch_id)}</div></div>
                      <div style="display:flex;gap:6px;">
                        <button class="btn sm" data-prop-act="approved" data-prop-id="${esc(p.batch_id)}" type="button">核准</button>
                        <button class="btn danger sm" data-prop-act="rejected" data-prop-id="${esc(p.batch_id)}" type="button">退回</button>
                      </div>
                    </div>`
                  )
                  .join("")
          }
        </div>
      </div>

      <div class="card">
        <div class="card-header"><h3 class="card-title">完整 JSON 備份與還原</h3></div>
        <p class="muted small">匯出與匯入本機同步資料（絕不包含任何 API 金鑰或校務帳密）。</p>
        <div style="display:flex;gap:10px;flex-wrap:wrap;">
          <button id="btnExportJson" class="btn secondary" type="button">下載 JSON 備份</button>
          <label class="btn secondary" style="cursor:pointer;">匯入 JSON 備份<input id="importJsonFile" type="file" accept="application/json" style="display:none;" /></label>
        </div>
      </div>
    </div>
  `;
}

function renderAiView() {
  const cfg = state.aiConfig;
  const configured = Boolean(cfg.apiKey && cfg.baseUrl && cfg.model);
  const quickPrompts = [
    "幫我檢查今天課表、未完成作業跟有沒有快扣考的科目",
    "幫我新增一項明天交的數學作業，預估 45 分鐘",
    "查現在平鎮高中附近四個站牌的即時回家公車",
    "幫我排今晚 19:30 到 22:00 的讀書時間軸並直接寫入系統",
    "幫我在帶物清單加上計算機跟體育服",
  ];
  return `
    <div class="grid two">
      <div class="card">
        <div class="card-header">
          <h3 class="card-title">✦ AI 總控助理（100% 系統操控）</h3>
          <span class="pill ${cfg.fullControl ? "" : "neutral"}">${cfg.fullControl ? "🔥 全權限模式" : "👀 唯讀模式"}</span>
        </div>
        <p class="muted small" style="margin-bottom:10px;">支援直接新增／修改／刪除課表、調課、時間軸、作業、考試、成績、缺曠請假、帶物清單、午餐評分與設定，並自動同步到雲端與手機。</p>
        <div style="display:flex;flex-wrap:wrap;gap:6px;margin-bottom:12px;">
          ${quickPrompts.map((p, idx) => `<button class="btn secondary sm" data-ai-quick="${idx}" type="button">${esc(p)}</button>`).join("")}
        </div>
        <div id="aiChatLog" class="list-stack" style="max-height:420px;overflow-y:auto;padding:8px;background:#f4f2ec;border-radius:12px;margin-bottom:12px;">
          ${
            state.aiMessages.length === 0
              ? '<div class="muted small" style="padding:12px;">尚無對話。填好右側 API 設定後，直接輸入任何指令，例如「幫我把明天第 5 節改成自習」或「新增明天英文小考」。</div>'
              : state.aiMessages
                  .map((m) => {
                    const isUser = m.role === "user";
                    const actionsHtml = Array.isArray(m.actions) && m.actions.length
                      ? `<div style="margin-top:8px;display:flex;flex-wrap:wrap;gap:6px;">${m.actions
                          .map((a) => `<span class="pill ${a.ok ? "" : "warn"}">${a.ok ? "✅" : "❌"} ${esc(a.summary || a.op)}</span>`)
                          .join("")}</div>`
                      : "";
                    return `<div style="padding:10px 12px;border-radius:10px;background:${isUser ? "#e8f0eb" : "#fff"};border:1px solid #e2dfd7;">
                      <div class="small muted" style="margin-bottom:4px;">${isUser ? "你" : `AI 總控助理${m.apiUsed ? ` (${m.apiUsed})` : ""}`}</div>
                      <div style="white-space:pre-wrap;line-height:1.5;">${esc(m.content)}</div>
                      ${actionsHtml}
                    </div>`;
                  })
                  .join("")
          }
          ${state.aiLoading ? '<div class="muted small" style="padding:8px;">⏳ AI 正在思考並執行系統操作…</div>' : ""}
        </div>
        <form id="aiChatForm" style="display:flex;gap:8px;">
          <input id="aiPromptInput" class="input" placeholder="輸入指令（例如：幫我把明天第 3 節調成自習、新增物理作業）" style="flex:1;" ${state.aiLoading ? "disabled" : ""} />
          <button class="btn" type="submit" ${state.aiLoading ? "disabled" : ""}>${state.aiLoading ? "執行中…" : "送出"}</button>
        </form>
      </div>

      <div class="card">
        <div class="card-header">
          <h3 class="card-title">API 與權限設定（本機儲存）</h3>
          <span class="pill ${configured ? "" : "amber"}">${configured ? "已設定" : "未設定"}</span>
        </div>
        <div class="field">
          <label>API Key（僅存於本機瀏覽器，絕不寫入程式碼）</label>
          <input id="aiApiKey" class="input" type="password" value="${esc(cfg.apiKey)}" placeholder="貼上 API Key / Token" />
        </div>
        <div class="field">
          <label>Base URL</label>
          <input id="aiBaseUrl" class="input" type="url" value="${esc(cfg.baseUrl)}" placeholder="例如 https://ai.nmking.io/hxoym/api" />
        </div>
        <div class="field">
          <label>Model 名稱</label>
          <input id="aiModel" class="input" value="${esc(cfg.model)}" placeholder="例如 openai/gpt-6-luna" />
        </div>
        <div class="field">
          <label>API 格式</label>
          <select id="aiApiMode" class="input">
            <option value="auto" ${cfg.apiMode === "auto" ? "selected" : ""}>自動偵測（優先 /responses，自動備援 /chat/completions）</option>
            <option value="responses" ${cfg.apiMode === "responses" ? "selected" : ""}>OpenAI Responses API (/responses)</option>
            <option value="chat" ${cfg.apiMode === "chat" ? "selected" : ""}>Chat Completions API (/chat/completions)</option>
          </select>
        </div>
        <div class="field">
          <label style="display:flex;align-items:center;gap:8px;cursor:pointer;">
            <input id="aiFullControl" type="checkbox" ${cfg.fullControl ? "checked" : ""} />
            <span>🔥 啟用 100% 全權限直接操控模式（允許 AI 直接讀寫全部 12 張系統表）</span>
          </label>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;">
          <button id="btnSaveAiConfig" class="btn" type="button">儲存 AI 設定</button>
          <button id="btnClearAiChat" class="btn secondary" type="button">清除對話</button>
        </div>
      </div>
    </div>
  `;
}

function render() {
  const auth = document.getElementById("authScreen");
  const shell = document.getElementById("appShell");
  if (!state.role) {
    auth.classList.remove("hidden");
    shell.classList.add("hidden");
    return;
  }
  auth.classList.add("hidden");
  shell.classList.remove("hidden");

  renderNav();

  const meta = NAV_ITEMS.find((x) => x.id === state.tab) || NAV_ITEMS[0];
  document.getElementById("pageTitle").textContent = meta.label;
  document.getElementById("modeBadge").textContent =
    state.role === "parent_readonly" ? "家長唯讀版" : state.role === "offline" ? "離線模式" : "個人電腦版";
  document.getElementById("sidebarRoleLabel").textContent = document.getElementById("modeBadge").textContent;
  document.getElementById("period8Badge").textContent = `第 8 節：${state.includePeriod8 ? "開啟" : "關閉"}`;

  const container = document.getElementById("viewContainer");
  if (state.tab === "today") container.innerHTML = renderTodayView();
  else if (state.tab === "ai") container.innerHTML = renderAiView();
  else if (state.tab === "timetable") container.innerHTML = renderTimetableView();
  else if (state.tab === "homework") container.innerHTML = renderHomeworkView();
  else if (state.tab === "grades") container.innerHTML = renderGradesView();
  else if (state.tab === "commute") container.innerHTML = renderCommuteView();
  else if (state.tab === "school") container.innerHTML = renderSchoolView();
  else if (state.tab === "settings") container.innerHTML = renderSettingsView();

  bindViewEvents();
}

function bindViewEvents() {
  const c = document.getElementById("viewContainer");
  c.querySelectorAll("[data-goto]").forEach((b) =>
    b.addEventListener("click", () => {
      state.tab = b.dataset.goto;
      render();
    })
  );
  c.querySelector("#btnGoCommute")?.addEventListener("click", async () => {
    state.tab = "commute";
    await fetchCommute();
    render();
  });
  c.querySelector("#btnRefreshCommute")?.addEventListener("click", async () => {
    await fetchCommute();
    render();
    showToast("已重新查詢公車動態");
  });
  c.querySelectorAll("[data-pkg]").forEach((chk) =>
    chk.addEventListener("change", async (e) => {
      const id = e.target.dataset.pkg;
      const item = state.data.packing_items.find((x) => x.id === id);
      if (item) {
        item.checked = e.target.checked;
        item.updated_at = Date.now();
        saveLocal();
        render();
        if (state.role === "desktop") await syncWithCloud(true);
      }
    })
  );
  c.querySelectorAll("[data-star]").forEach((b) =>
    b.addEventListener("click", () => setTodayLunchRating(Number(b.dataset.star)))
  );
  c.querySelectorAll(".tt-cell").forEach((td) =>
    td.addEventListener("click", async () => {
      if (state.role === "parent_readonly") return;
      const dow = Number(td.dataset.dow);
      const period = Number(td.dataset.period);
      const existing = state.data.timetable_entries.find((e) => Number(e.dayOfWeek) === dow && Number(e.period) === period);
      const name = prompt(`輸入 ${DAYS[dow - 1]} 第 ${period} 節科目（留空清除）：`, existing?.subjectName || "");
      if (name === null) return;
      const trimmed = name.trim();
      if (!trimmed && existing) {
        existing.deleted = 1;
        existing.updated_at = Date.now();
        state.data.timetable_entries = state.data.timetable_entries.filter((e) => e !== existing);
      } else if (trimmed) {
        const room = prompt("教室（可選）：", existing?.room || "") ?? "";
        if (existing) {
          existing.subjectName = trimmed;
          existing.room = room.trim();
          existing.updated_at = Date.now();
        } else {
          state.data.timetable_entries.push({
            id: uuid(),
            dayOfWeek: dow,
            period,
            subjectName: trimmed,
            room: room.trim(),
            updated_at: Date.now(),
          });
        }
      }
      saveLocal();
      render();
      if (state.role === "desktop") await syncWithCloud(true);
    })
  );
  c.querySelector("#hwForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const title = c.querySelector("#hwTitle").value.trim();
    if (!title) return;
    state.data.homeworks.push({
      id: uuid(),
      title,
      subjectName: c.querySelector("#hwSubject").value.trim(),
      dueDate: c.querySelector("#hwDue").value,
      isDone: false,
      updated_at: Date.now(),
    });
    saveLocal();
    render();
    if (state.role === "desktop") await syncWithCloud(true);
  });
  c.querySelectorAll("[data-hw-toggle]").forEach((chk) =>
    chk.addEventListener("change", async (e) => {
      const h = state.data.homeworks.find((x) => x.id === e.target.dataset.hwToggle);
      if (h) {
        h.isDone = e.target.checked;
        h.updated_at = Date.now();
        saveLocal();
        render();
        if (state.role === "desktop") await syncWithCloud(true);
      }
    })
  );
  c.querySelectorAll("[data-hw-del]").forEach((b) =>
    b.addEventListener("click", async () => {
      const id = b.dataset.hwDel;
      state.data.homeworks = state.data.homeworks.filter((x) => x.id !== id);
      saveLocal();
      render();
    })
  );
  c.querySelector("#examForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const title = c.querySelector("#examTitle").value.trim();
    if (!title) return;
    state.data.exams.push({
      id: uuid(),
      title,
      date: c.querySelector("#examDate").value,
      updated_at: Date.now(),
    });
    saveLocal();
    render();
    if (state.role === "desktop") await syncWithCloud(true);
  });
  c.querySelectorAll("[data-exam-del]").forEach((b) =>
    b.addEventListener("click", () => {
      state.data.exams = state.data.exams.filter((x) => x.id !== b.dataset.examDel);
      saveLocal();
      render();
    })
  );
  c.querySelectorAll("[data-stop]").forEach((b) =>
    b.addEventListener("click", () => {
      state.selectedStop = b.dataset.stop;
      render();
    })
  );
  c.querySelectorAll("[data-sub]").forEach((b) =>
    b.addEventListener("click", () => {
      state.schoolSubTab = b.dataset.sub;
      render();
    })
  );
  c.querySelectorAll("[data-dept]").forEach((b) =>
    b.addEventListener("click", () => {
      state.teacherDept = b.dataset.dept;
      render();
    })
  );
  c.querySelector("#handbookSearch")?.addEventListener("input", (e) => {
    state.handbookQuery = e.target.value;
    const pos = e.target.selectionStart;
    render();
    const next = document.getElementById("handbookSearch");
    if (next) {
      next.focus();
      next.setSelectionRange(pos, pos);
    }
  });
  c.querySelector("#btnSaveSettings")?.addEventListener("click", async () => {
    state.workerUrl = cleanUrl(c.querySelector("#setWorkerUrl").value);
    state.syncToken = c.querySelector("#setSyncToken").value.trim();
    state.busRoutes = c.querySelector("#setBusRoutes").value.trim() || DEFAULT_ROUTES;
    state.includePeriod8 = c.querySelector("#setPeriod8").checked;
    saveLocal();
    render();
    await syncWithCloud(true);
    await fetchCommute();
    render();
  });
  c.querySelector("#btnGenPair")?.addEventListener("click", async () => {
    try {
      const resp = await fetch(`${cleanUrl(state.workerUrl)}/api/parent/pair/create`, {
        method: "POST",
        headers: { Authorization: `Bearer ${state.syncToken}` },
      });
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const json = await resp.json();
      state.pairCode = json.code;
      state.pairExpiresAt = json.expiresAt;
      clearInterval(state.pairTimer);
      state.pairTimer = setInterval(() => {
        const el = document.getElementById("pairCountdown");
        if (!el) return;
        const left = Math.max(0, Math.floor((state.pairExpiresAt - Date.now()) / 1000));
        el.textContent = left > 0 ? `有效倒數 ${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}` : "配對碼已過期，請重新產生";
      }, 1000);
      render();
      showToast("已產生 6 位數家長配對碼");
    } catch (err) {
      showToast(`產生失敗：${err.message}`);
    }
  });
  c.querySelector("#btnCopyPair")?.addEventListener("click", () => {
    navigator.clipboard?.writeText(state.pairCode || "");
    showToast("已複製配對碼");
  });
  c.querySelectorAll("[data-prop-act]").forEach((b) =>
    b.addEventListener("click", async () => {
      const batch_id = b.dataset.propId;
      const decision = b.dataset.propAct;
      try {
        const resp = await fetch(`${cleanUrl(state.workerUrl)}/api/mcp/proposals/decide`, {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            Authorization: `Bearer ${state.syncToken}`,
          },
          body: JSON.stringify({ batch_id, decision }),
        });
        if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
        state.data.mcp_proposals = state.data.mcp_proposals.filter((p) => p.batch_id !== batch_id);
        render();
        showToast(decision === "approved" ? "已核准提案" : "已退回提案");
      } catch (err) {
        showToast(`操作失敗：${err.message}`);
      }
    })
  );
  c.querySelector("#btnSaveAiConfig")?.addEventListener("click", () => {
    state.aiConfig = {
      apiKey: c.querySelector("#aiApiKey").value.trim(),
      baseUrl: c.querySelector("#aiBaseUrl").value.trim(),
      model: c.querySelector("#aiModel").value.trim() || "openai/gpt-6-luna",
      apiMode: c.querySelector("#aiApiMode").value || "auto",
      fullControl: c.querySelector("#aiFullControl").checked,
    };
    saveLocal();
    render();
    showToast("已儲存 AI 總控設定");
  });
  c.querySelector("#btnClearAiChat")?.addEventListener("click", () => {
    state.aiMessages = [];
    render();
  });
  c.querySelectorAll("[data-ai-quick]").forEach((b) =>
    b.addEventListener("click", () => {
      const input = c.querySelector("#aiPromptInput");
      if (input) {
        input.value = b.textContent.trim();
        input.focus();
      }
    })
  );
  c.querySelector("#aiChatForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const input = c.querySelector("#aiPromptInput");
    const msg = (input?.value || "").trim();
    if (!msg || state.aiLoading) return;
    if (!state.syncToken) {
      showToast("請先以個人模式（SYNC_TOKEN）登入");
      return;
    }
    state.aiMessages.push({ role: "user", content: msg });
    state.aiLoading = true;
    render();
    try {
      const resp = await fetch(`${cleanUrl(state.workerUrl)}/api/ai/agent`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${state.syncToken}`,
        },
        body: JSON.stringify({
          message: msg,
          history: state.aiMessages.slice(-8).map((m) => ({ role: m.role, content: m.content })),
          fullControl: state.aiConfig.fullControl,
          aiConfig: {
            apiKey: state.aiConfig.apiKey,
            baseUrl: state.aiConfig.baseUrl,
            model: state.aiConfig.model,
            apiMode: state.aiConfig.apiMode,
          },
        }),
      });
      const json = await resp.json().catch(() => ({}));
      if (!resp.ok || json.ok === false) {
        throw new Error(json.message || `HTTP ${resp.status}`);
      }
      state.aiMessages.push({
        role: "assistant",
        content: json.reply || "已完成操作。",
        actions: json.executedActions || [],
        apiUsed: json.apiUsed,
      });
      if (Array.isArray(json.executedActions) && json.executedActions.some((a) => a.ok)) {
        await syncWithCloud(false);
        showToast(`AI 已執行 ${json.executedActions.filter((a) => a.ok).length} 項系統操作`);
      }
    } catch (err) {
      state.aiMessages.push({
        role: "assistant",
        content: `❌ 執行失敗：${err.message}`,
      });
    } finally {
      state.aiLoading = false;
      render();
      const log = document.getElementById("aiChatLog");
      if (log) log.scrollTop = log.scrollHeight;
    }
  });
  c.querySelector("#btnExportJson")?.addEventListener("click", () => {
    const blob = new Blob([JSON.stringify({ includePeriod8: state.includePeriod8, busRoutes: state.busRoutes, data: state.data }, null, 2)], { type: "application/json" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = `chronos_backup_${todayIso()}.json`;
    a.click();
  });
  c.querySelector("#importJsonFile")?.addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const parsed = JSON.parse(await file.text());
      if (typeof parsed.includePeriod8 === "boolean") state.includePeriod8 = parsed.includePeriod8;
      if (parsed.busRoutes) state.busRoutes = parsed.busRoutes;
      if (parsed.data) state.data = { ...state.data, ...parsed.data };
      saveLocal();
      render();
      showToast("已匯入 JSON 備份");
    } catch {
      showToast("JSON 格式錯誤");
    }
  });
}

function initAuth() {
  loadLocal();
  document.getElementById("workerUrlInput").value = state.workerUrl;
  document.getElementById("syncTokenInput").value = state.syncToken;

  document.getElementById("tabDesktopAuth").addEventListener("click", () => {
    document.getElementById("tabDesktopAuth").classList.add("active");
    document.getElementById("tabParentAuth").classList.remove("active");
    document.getElementById("desktopAuthPane").classList.remove("hidden");
    document.getElementById("parentAuthPane").classList.add("hidden");
  });
  document.getElementById("tabParentAuth").addEventListener("click", () => {
    document.getElementById("tabParentAuth").classList.add("active");
    document.getElementById("tabDesktopAuth").classList.remove("active");
    document.getElementById("parentAuthPane").classList.remove("hidden");
    document.getElementById("desktopAuthPane").classList.add("hidden");
  });

  document.getElementById("btnDesktopLogin").addEventListener("click", async () => {
    state.workerUrl = cleanUrl(document.getElementById("workerUrlInput").value);
    state.syncToken = document.getElementById("syncTokenInput").value.trim();
    if (!state.syncToken) {
      document.getElementById("authError").textContent = "請輸入 SYNC_TOKEN";
      return;
    }
    state.role = "desktop";
    saveLocal();
    await loadSchoolJson();
    render();
    Promise.all([syncWithCloud(false), fetchWeather(), fetchCommute()]).then(render);
  });

  document.getElementById("btnOfflineDemo").addEventListener("click", async () => {
    state.role = "offline";
    await loadSchoolJson();
    render();
    Promise.all([fetchWeather(), fetchCommute()]).then(render);
  });

  document.getElementById("btnParentLogin").addEventListener("click", async () => {
    const base = cleanUrl(document.getElementById("workerUrlInput").value);
    const code = document.getElementById("pairCodeInput").value.trim();
    const errEl = document.getElementById("authError");
    errEl.textContent = "";
    try {
      const resp = await fetch(`${base}/api/parent/pair/redeem`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ code }),
      });
      const json = await resp.json();
      if (!resp.ok) {
        errEl.textContent = json.message || "配對失敗";
        return;
      }
      state.workerUrl = base;
      state.parentToken = json.token;
      state.role = "parent_readonly";
      state.tab = "today";
      saveLocal();
      await loadSchoolJson();
      render();
      Promise.all([syncWithCloud(false), fetchWeather(), fetchCommute()]).then(render);
    } catch (err) {
      errEl.textContent = `連線失敗：${err.message}`;
    }
  });

  document.getElementById("btnSidebarSync").addEventListener("click", () => {
    Promise.all([syncWithCloud(false), fetchWeather(), fetchCommute()]).then(render);
  });
  document.getElementById("btnTopSync").addEventListener("click", () => {
    Promise.all([syncWithCloud(false), fetchWeather(), fetchCommute()]).then(render);
  });
  document.getElementById("btnLogout").addEventListener("click", () => {
    state.role = null;
    clearInterval(state.pairTimer);
    render();
  });

  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  }
  initGlobalAiDrawer();
}

// ==================== GLOBAL PURE ICON-ONLY ✦ FLOATING AI DRAWER (v2.5) ====================
let globalAiOpen = false;
let globalAiSettingsOpen = false;

function renderGlobalAiDrawer() {
  const fab = document.getElementById("globalAiFab");
  const backdrop = document.getElementById("globalAiDrawerBackdrop");
  const panel = document.getElementById("globalAiDrawerPanel");
  if (!fab || !backdrop || !panel) return;

  const showFab = Boolean(state.role && state.role !== "parent_readonly" && !globalAiOpen);
  fab.classList.toggle("hidden", !showFab);
  backdrop.classList.toggle("open", globalAiOpen);
  if (!globalAiOpen) return;

  const quickPrompts = [
    "幫我檢查今天課表、未完成作業跟有沒有快扣考的科目",
    "整理今天書包攜帶清單",
    "查詢放學公車往營房前即時動態",
  ];

  const msgsHtml = (state.aiMessages || []).length === 0
    ? `<div class="ai-msg-bot">嗨！我是 Chronos AI。我已同步你的課表、作業、書包清單、公車動態與教育部 §25／§26 缺曠規則，直接輸入需求或點下方快捷指令即可開始。</div>`
    : state.aiMessages.map((m) => {
        if (m.role === "user") {
          return `<div class="ai-msg-user">${esc(m.content)}</div>`;
        }
        const acts = Array.isArray(m.actions) && m.actions.length
          ? m.actions.map((a) => `<div class="ai-action-chip">${a.ok ? "✅" : "⚠️"} ${esc(a.summary || a.op || "")}</div>`).join("")
          : "";
        return `<div class="ai-msg-bot"><div>${esc(m.content)}</div>${acts}</div>`;
      }).join("");

  panel.innerHTML = `
    <div class="ai-drawer-header">
      <div style="display:flex;align-items:center;gap:10px;min-width:0;">
        <div style="width:34px;height:34px;border-radius:999px;background:var(--primary-soft);color:var(--primary);display:flex;align-items:center;justify-content:center;font-weight:700;flex-shrink:0;">✦</div>
        <div style="min-width:0;">
          <div style="font-size:14px;font-weight:700;color:var(--text);">Chronos AI</div>
          <div class="muted small" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">${esc(state.aiConfig.model || "openai/gpt-6-luna")}</div>
        </div>
      </div>
      <div style="display:flex;align-items:center;gap:6px;flex-shrink:0;">
        <button id="drawerAiPermBtn" type="button" class="pill ${state.aiConfig.fullControl ? "" : "neutral"}" style="border:none;cursor:pointer;">
          ${state.aiConfig.fullControl ? "🔥 全權限" : "👀 唯讀"}
        </button>
        <button id="drawerAiGearBtn" type="button" class="btn secondary sm" title="設定">⚙</button>
        <button id="drawerAiCloseBtn" type="button" class="btn secondary sm" title="關閉">✕</button>
      </div>
    </div>
    ${globalAiSettingsOpen ? `
      <div style="padding:12px 16px;background:var(--surface-soft);border-bottom:1px solid var(--border);display:flex;flex-direction:column;gap:8px;">
        <div style="display:flex;justify-content:space-between;align-items:center;">
          <strong class="small">BYOK 連線設定（僅存於本機）</strong>
          <button id="drawerAiClearBtn" type="button" class="btn danger sm">清除對話</button>
        </div>
        <input id="drawerAiBaseUrl" class="input" style="padding:7px 10px;font-size:12px;" value="${esc(state.aiConfig.baseUrl || "")}" placeholder="Base URL（例如 https://ai.nmking.io/hxoym/api）" />
        <input id="drawerAiModel" class="input" style="padding:7px 10px;font-size:12px;" value="${esc(state.aiConfig.model || "openai/gpt-6-luna")}" placeholder="模型名稱" />
        <div style="display:flex;gap:6px;">
          <input id="drawerAiKey" type="password" class="input" style="padding:7px 10px;font-size:12px;flex:1;" value="${esc(state.aiConfig.apiKey || "")}" placeholder="API Key" />
          <button id="drawerAiSaveCfgBtn" type="button" class="btn sm">儲存</button>
        </div>
      </div>
    ` : ""}
    <div id="drawerAiStream" class="ai-drawer-stream">
      ${msgsHtml}
      ${state.aiLoading ? `<div class="ai-msg-bot muted">思考與同步系統資料中...</div>` : ""}
    </div>
    <div class="ai-drawer-footer">
      <div class="ai-quick-row">
        ${quickPrompts.map((p) => `<button type="button" class="ai-quick-pill" data-drawer-quick="${esc(p)}">${esc(p)}</button>`).join("")}
      </div>
      <form id="drawerAiForm" class="ai-composer">
        <input id="drawerAiInput" type="text" placeholder="輸入指令..." autocomplete="off" ${state.aiLoading ? "disabled" : ""} />
        <button type="submit" class="ai-send-btn" ${state.aiLoading ? "disabled" : ""} aria-label="送出">➤</button>
      </form>
    </div>
  `;

  const stream = document.getElementById("drawerAiStream");
  if (stream) stream.scrollTop = stream.scrollHeight;

  document.getElementById("drawerAiCloseBtn")?.addEventListener("click", () => {
    globalAiOpen = false;
    renderGlobalAiDrawer();
  });
  document.getElementById("drawerAiPermBtn")?.addEventListener("click", () => {
    state.aiConfig.fullControl = !state.aiConfig.fullControl;
    saveLocal();
    renderGlobalAiDrawer();
  });
  document.getElementById("drawerAiGearBtn")?.addEventListener("click", () => {
    globalAiSettingsOpen = !globalAiSettingsOpen;
    renderGlobalAiDrawer();
  });
  document.getElementById("drawerAiClearBtn")?.addEventListener("click", () => {
    state.aiMessages = [];
    renderGlobalAiDrawer();
  });
  document.getElementById("drawerAiSaveCfgBtn")?.addEventListener("click", () => {
    state.aiConfig.baseUrl = document.getElementById("drawerAiBaseUrl").value.trim();
    state.aiConfig.model = document.getElementById("drawerAiModel").value.trim() || "openai/gpt-6-luna";
    state.aiConfig.apiKey = document.getElementById("drawerAiKey").value.trim();
    saveLocal();
    globalAiSettingsOpen = false;
    renderGlobalAiDrawer();
    showToast("已儲存 AI 連線設定");
  });
  panel.querySelectorAll("[data-drawer-quick]").forEach((btn) =>
    btn.addEventListener("click", () => {
      const inp = document.getElementById("drawerAiInput");
      if (inp) {
        inp.value = btn.dataset.drawerQuick;
        document.getElementById("drawerAiForm")?.requestSubmit();
      }
    })
  );
  document.getElementById("drawerAiForm")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const inp = document.getElementById("drawerAiInput");
    const msg = (inp?.value || "").trim();
    if (!msg || state.aiLoading) return;
    if (!state.syncToken) {
      showToast("請先以個人模式（SYNC_TOKEN）登入");
      return;
    }
    state.aiMessages.push({ role: "user", content: msg });
    state.aiLoading = true;
    renderGlobalAiDrawer();
    try {
      const resp = await fetch(`${cleanUrl(state.workerUrl)}/api/ai/agent`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${state.syncToken}`,
        },
        body: JSON.stringify({
          message: msg,
          history: state.aiMessages.slice(-8).map((m) => ({ role: m.role, content: m.content })),
          fullControl: state.aiConfig.fullControl,
          aiConfig: {
            apiKey: state.aiConfig.apiKey,
            baseUrl: state.aiConfig.baseUrl,
            model: state.aiConfig.model,
            apiMode: state.aiConfig.apiMode || "auto",
          },
        }),
      });
      const json = await resp.json().catch(() => ({}));
      if (!resp.ok || json.ok === false) throw new Error(json.message || `HTTP ${resp.status}`);
      state.aiMessages.push({
        role: "assistant",
        content: json.reply || "已完成操作。",
        actions: json.executedActions || [],
        apiUsed: json.apiUsed,
      });
      if (Array.isArray(json.executedActions) && json.executedActions.some((a) => a.ok)) {
        await syncWithCloud(false);
        render();
        showToast(`AI 已執行 ${json.executedActions.filter((a) => a.ok).length} 項操作`);
      }
    } catch (err) {
      state.aiMessages.push({ role: "assistant", content: `❌ 執行失敗：${err.message}` });
    } finally {
      state.aiLoading = false;
      renderGlobalAiDrawer();
    }
  });
}

function initGlobalAiDrawer() {
  const fab = document.getElementById("globalAiFab");
  const backdrop = document.getElementById("globalAiDrawerBackdrop");
  fab?.addEventListener("click", () => {
    globalAiOpen = true;
    renderGlobalAiDrawer();
    setTimeout(() => document.getElementById("drawerAiInput")?.focus(), 200);
  });
  backdrop?.addEventListener("click", (e) => {
    if (e.target === backdrop) {
      globalAiOpen = false;
      renderGlobalAiDrawer();
    }
  });
  // Hook render() so FAB visibility tracks login/logout automatically
  const origRender = render;
  render = function wrappedRender() {
    origRender();
    renderGlobalAiDrawer();
  };
  renderGlobalAiDrawer();
}

initAuth();
