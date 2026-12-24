# AGENTS.md — UniNexus × Chronos v2.2 跨平台開發交接與紅線規範

本文件供所有接手本專案的 AI Coding Agent（Codex、Claude Code、Cursor、Jules、Antigravity 等）在修改任何程式碼前**強制詳讀並嚴格遵守**。所有架構、資料庫版本、資安紅線與桃園市立平鎮高中專屬規則皆已於實機（Samsung S22 Ultra、小米 Watch 2 Pro、Cloudflare 線上環境）驗證通過，**未經使用者明確指示，嚴禁破壞既有相容性或回退已修復之 Bug**。

## 1. 專案總覽與目錄結構

本專案為個人化跨端高中學習、課表、通勤、校務與成績管理生態系，包含兩大子目錄：

| 目錄 | 模組 / 技術棧 | 套件 / 服務名稱 | 目前狀態（v2.2） |
| :--- | :--- | :--- | :--- |
| `UniNexus/app/` | Android 原生 App（Kotlin + Jetpack Compose + Room） | `com.example.timetable.chronos`（顯示名稱 `UniNexus Chronos`） | Room v10，54/54 單元測試通過，v2 簽章 |
| `UniNexus/wear/` | Wear OS 手錶端（Compose for Wear OS，小米 Watch 2 Pro 藍牙同步、無 SIM） | `com.example.timetable.wear.chronos`（顯示名稱 `Chronos Watch`） | 2/2 單元測試通過，v2 簽章 |
| `UniNexus-Cloud/worker/` | Cloudflare Workers + D1（TypeScript） | `uninexus-chronos-api` | 8/8 測試通過，`tsc --noEmit` 0 錯誤 |
| `UniNexus-Cloud/web/` | 響應式 Web PWA 2.0（HTML/CSS/JS + Service Worker） | `uninexus-chronos-web` | 7 分頁 Chronos 桌面版 + iPhone 家長唯讀版 |

### 雙端功能對齊鐵則

- **Web 2.0 有的所有核心功能，Android `:app` 必須全部具備**，並透過 Cloudflare D1 LWW（Last-Write-Wins）雙向同步。
- **共存安裝原則**：`:app` 的 `applicationId`（debug build）必須維持 `com.example.timetable.chronos`，與使用者手機中的舊版 `com.example.timetable` 並存，不可覆蓋或清空舊版資料。

## 2. 不可違反的資安與架構紅線（Hard Guardrails）

1. **嚴禁開啟 `fallbackToDestructiveMigration()`**：
   - Room 資料庫目前為 **v10**（`AppDatabase.kt` 已包含 `MIGRATION_7_8`、`MIGRATION_8_9`、`MIGRATION_9_10`）。
   - 任何資料表或欄位異動**必須遞增版本號並撰寫正式無損 Migration**，並補上對應單元測試。

2. **嚴禁硬編碼任何密鑰、Token 或帳密**：
   - Cloudflare Worker 的 `SYNC_TOKEN`、`TDX_CLIENT_ID`、`TDX_CLIENT_SECRET`、`CWA_API_KEY`（選填）**僅透過 `wrangler secret put` 注入**，絕不可寫進 `wrangler.toml`、程式碼或前端 JS。
   - Android 端之 **平鎮高中校務系統帳密**（`SecureSchoolPortalStore.kt`）與 **BYOK AI API Key**（`SecureAiKeyStore.kt`）**僅能使用 Android Keystore AES-256-GCM 加密儲存於 `noBackupFilesDir`**，**嚴格排除於 `BackupManager` JSON 匯出與雲端同步資料外**。

3. **公假（`official_leave`）嚴格排除於扣考預警外**：
   - `AcademicAlertEngine` 計算 3 合 1 學業與缺課扣考預警時，所有標記為 `official_leave` / `isOfficialLeave = true` / 單字假別碼 `公` 之紀錄**絕對不得計入扣考門檻**。

4. **家長配對碼防爬蟲原則**：
   - Cloudflare Worker 6 位數家長配對碼兌換（`/api/parent/pair/redeem`）**必須維持 `POST`-only**，禁止用 GET 查詢參數直接兌換，以防 LINE 等通訊軟體預覽爬蟲誤耗配對碼。

5. **MCP AI Agent 權限邊界**：
   - `POST /mcp`（OAuth 2.1 + PKCE）**僅限 Read 與 Propose（提案）4 項工具**；所有課表與行程變更必須由使用者本人手動核准（Accept）或復原（PartialUndo）。

## 3. 硬體與個人使用情境規範

### 3.1 Samsung S22 Ultra 左下角觸控死區避讓

- 使用者手機螢幕**左下角邊緣有觸控不良區域**。
- 底部 5 分頁導覽列（今日 / 課表 / 作業 / 成績 / 更多）必須維持 **懸浮膠囊式設計（Lifted Floating Pill）**，預設抬升 `32dp`（設定中保留 `0dp` / `32dp` / `48dp` 切換），底部保留裝飾性芽苗頁尾 `Chronos · 慢慢來，比較快`。

### 3.2 第 8 節輔導課總開關（`showPeriod8` / `includePeriod8`）

- **預設值必須為 `false`（關閉）**，並同步於 Android、Web 2.0 與 Wear OS。
- 當開關關閉時：
  - Android 課表區（`TimetableScreen`）與今日行程區（`TodayTimelineScreen`）**皆完全不顯示第 8 節**。
  - Web 2.0 週課表與今日總覽亦隱藏第 8 節。
  - Wear OS 手錶於第 7 節下課（16:10）後直接無縫切換為「放學後」時段。

### 3.3 雙地點天氣與早晚通勤規則

- **雙地點天氣（溫度、天氣狀態、降雨機率 % 同時顯示）**：
  - 平鎮雙連里（住家，座標約 `24.956, 121.196`）
  - 平鎮北勢里（平鎮高中，座標約 `24.945, 121.218`）
  - 無 `CWA_API_KEY` 時自動降級至 Open-Meteo，不可空白或報錯。
- **早晚自動切換通勤模式**：
  - **早上（上學前）**：固定顯示 **07:03 專車倒數**，**早上不查詢公車**。
  - **放學後（搭車回家路線規劃小幫手）**：同時追蹤多條桃園公車（預設 `L217,5035,5032,5039,L218`，設定可編輯），針對平鎮高中周邊 4 個候選上車站牌（平鎮高中站牌、平鎮圖書分館站牌、中華電信站牌、第一製藥廠站牌）前往終點 **營房前**，計算直達與轉乘方案（步行時間＋進站倒數＋預估總耗時）。

### 3.4 小米 Watch 2 Pro（`:wear`）時段設計規範

- **規格**：Wear OS 圓形 466×466 AMOLED，**未插 SIM 卡**，全程以 **藍牙 Wearable Data Layer（`DataClient` / `MessageClient`）** 與手機同步（路徑 `/chronos/v2/state`、`/chronos/v2/lunch_today`）。
- **視覺**：純黑省電底色 `#080B09`＋Chronos 翠綠 `#4ADE80` 外圍圓形進度環。
- **8 時段行為規範**：
  1. **上學前／早上**：07:03 專車倒數環＋雙連里／北勢里溫度與降雨機率＋攜帶物品快速打勾＋今日重要考試／作業。
  2. **第 1–3 節 & 第 5–7 節**：**強制靜音不震動**＋圓形進度環與百分比（%）＋下課倒數＋適度鼓勵語＋**完整靜音快速登記（選科目 → 模板或語音 → 取消／確認送出）**；藍牙斷線須存入 `SharedPreferences` 離線佇列並誠實顯示 `已暫存（待藍牙連線同步）`，絕不可盲目顯示「已送出」。
  3. **第 4 節**：同上課模式，額外顯示手機同步之**今日真實午餐菜色預告**。
  4. **午餐時段**：鼓勵語＋**1–5 顆星午餐評分**（同步回手機與雲端）。**嚴禁硬編碼「美味午餐」字樣**；無菜單時誠實顯示 `尚未查詢今日菜單`。
  5. **午休時段**：靜音低亮度護眼＋**公假提醒**。
  6. **第 8 節**：連動 `includePeriod8`（預設不顯示）。
  7. **放學後**：大顆 **「🚌 準備出發」** 按鈕，點擊後透過藍牙 `MessageClient` 觸發手機開啟 `CommuteHomeScreen` 顯示回家路線。

## 4. 桃園市立平鎮高中專屬爬蟲與資料規則

### 4.1 校務行政系統（`SCH_UI`）出缺勤抓取規則

- **登入網址**：`https://content.pjhs.tyc.edu.tw/SCH_UI/`（亞昕資訊系統，**無圖形驗證碼**，純帳號＋密碼）。
- **登入後頁面**：`https://content.pjhs.tyc.edu.tw/SCH_UI/SSO/SIndex.aspx?AsParam=...`，選單項目名稱為 **`出勤記錄`**。
- **DOM 抓取必備條件（`SchoolPortalSyncEngine.kt`）**：
  - JS 必須**遞迴穿透主頁面與所有同源 `iframe.contentDocument`**。
  - **表 1（學期出勤總計表）**：表頭含 `學年期`、`公假`、`病假`、`喪假`、`事假`、`曠課`、`早讀缺席`、`升旗缺席`、`降旗缺席`、`午休缺席`、`缺席`、`遲到`。
  - **表 2（`【本學期】出勤紀錄` 逐日逐節明細表）**：
    - 表頭含 `日期`、`早讀`、`升旗`、`第一節`～`第七節`（選配 `第八節`／`降旗`）。
    - 日期格式為**民國年含換行與星期**（例如 `115/09/22\n(二)` → 必須轉為西元 `2026-09-22`）。
    - 儲存格為**單字假別縮寫**：`公`→`official_leave`（`isOfficialLeave = true`）、`病`→`sick_leave`、`事`→`personal_leave`、`喪`→`bereavement_leave`、`曠`→`truancy`、`遲`→`late`、`缺`→`absent`。

### 4.2 平鎮高中營養午餐 Excel 解析規則（`LunchWorkbook.kt` / `LunchMenu.kt` / `LunchScreen.kt`）

- 官方公告頁：`https://dept.pjhs.tyc.edu.tw/DEPT/lunch/index.aspx?FL_Num=F011&FNI_id=0&FN_id=5489`（編碼多為 Big5，需依 Content-Type 偵測編碼並支援同網域 HTTPS 轉址）。
- **已踩雷之真實 `.xlsx` 格式特性（切勿回退）**：
  1. 表頭 A3 含有換行符號 **`"日\n期"`**，正規化表頭時必須使用 `Regex("\\s+")` 清除換行、全形空白與 Tab，不可只用 `replace(" ", "")`。
  2. 表頭 **`E3="副菜"`** 後的 F3/G3/H3 為合併空白欄，解析器必須將後續合併延伸欄納入同一日的副菜清單。
  3. 日期同時支援 Excel 序號、西元 ISO 與民國年（如 `115/12/24`）。
- **UI 要求**：`LunchScreen.kt` 最上方必須保留 **「今日午餐」置頂重點卡片**（自動載入最新 `.xlsx`、顯示日期／廠商／主菜／配菜／內嵌 1–5 星評分，載入後立即透過 `WearSyncBridge.pushTodayLunchToWatch` 推播給手錶）。
- **PDF 菜單檢視**：使用 Android 原生 `PdfRenderer`，不可引入未驗證之重量級 `pdfbox` 依賴以免編譯失敗。

### 4.3 離線校務資產（同時內建於 Android `assets/` 與 Web `web/data/`）

- `school_business.json`（各處室分機與業務）
- `school_teachers.json`（教師名錄）
- `school_handbook.json`（178 頁平鎮高中學生手冊，供全文檢索）

## 5. Cloudflare 線上部署設定與 TDX 除錯規則

| 項目 | 設定值 |
| :--- | :--- |
| Worker 名稱 | `uninexus-chronos-api` |
| Worker 正式網址 | `https://uninexus-chronos-api.1060175a.workers.dev` |
| D1 資料庫 | `uninexus-chronos-db`（binding `DB`，`database_id = "249a30ca-6482-40ef-a2fc-ba2384bf012c"`，APAC） |
| Pages 專案與正式網址 | `uninexus-chronos-web` → `https://uninexus-chronos-web.pages.dev` |
| `ALLOWED_ORIGINS` | 必須包含 `https://uninexus-chronos-web.pages.dev`（結尾不可加 `/`） |
| 預設公車路線 | `DEFAULT_BUS_ROUTES = "L217,5035,5032,5039,L218"` |

- **TDX 錯誤狀態區分**：`/api/bus` 不可將所有錯誤混稱為「尚未設定」，必須明確回傳 `status`：`unconfigured`、`auth_failed`（附 HTTP 狀態碼）、`api_error`、`no_service`、`ok`。

## 6. 視覺設計規範（Chronos Theme Tokens）

- **Android / Web 暖紙白主題**：Canvas `#F9F8F4`、Card `#FFFFFF`、Primary `#2F5D46`、Primary Soft `#E6F0EA`、Primary Text `#1C2420`、Secondary Text `#4D5B53`、Locked / Warning `#8A6100` on `#FBF5E6`、Danger `#B33A22`。
- **Wear OS AMOLED 主題**：Background `#080B09`、Surface `#141B17`、Accent `#4ADE80`、Warm Highlight `#FBBF24`。

## 7. 建置與驗收標準指令

任何 Agent 提交變更前，**必須全數執行並通過以下驗證**：

### Cloudflare Worker & Web PWA

```bash
cd UniNexus-Cloud/worker
npm install
node --experimental-strip-types --test test/worker.test.ts
npx tsc --noEmit
node --check ../web/app.js && node --check ../web/sw.js
```

### Android `:app` & Wear OS `:wear`

```bash
cd UniNexus
gradle :app:testDebugUnitTest :wear:testDebugUnitTest :app:assembleDebug :wear:assembleDebug --no-daemon
```

- 確認 `:app` 與 `:wear` 測試 **0 failures / 0 errors**，且兩個產出 APK 皆通過 `apksigner verify --verbose`（v2 簽章有效）。
- 若於 `:wear` 遇到 Maven Central 429 速率限制，優先對齊本地快取之 `kotlin-stdlib-jdk7`/`jdk8` 版本。
- 打包原始碼時務必排除 `build/`、`.gradle/`、`node_modules/`、`.wrangler/`。
