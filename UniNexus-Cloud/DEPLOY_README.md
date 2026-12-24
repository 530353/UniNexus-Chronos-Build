# UniNexus × Chronos Cloud + Web PWA｜5 分鐘部署手冊

本資料夾包含：
- `worker/`：Cloudflare Workers + D1 後端（多端同步、CWA／Open-Meteo 天氣代理、TDX 桃園公車代理、MCP OAuth 2.1 + PKCE 唯讀／提案端點、防 LINE 爬蟲家長配對 API）
- `web/`：響應式純靜態 Web PWA（iPhone 家長唯讀模式 ＋ 個人電腦版雙欄總覽）

---

## 1. 建立 D1 資料庫與套用遷移

```bash
cd worker
npm install
npx wrangler login
npx wrangler d1 create uninexus-chronos-db
```

把指令輸出的 `database_id` 貼回 `worker/wrangler.toml` 的 `database_id = "YOUR_D1_DATABASE_ID"` 欄位，接著套用資料表：

```bash
npx wrangler d1 migrations apply uninexus-chronos-db --remote
```

---

## 2. 設定機密金鑰（嚴禁寫死在程式碼中）

```bash
# 必填：手機 App 與電腦版同步用密鑰（請產生長隨機字串）
npx wrangler secret put SYNC_TOKEN

# 選填：中央氣象署開放資料 API Key（未設時自動回退免金鑰 Open-Meteo 平鎮區）
npx wrangler secret put CWA_API_KEY

# 選填：TDX 運輸資料流通服務平台金鑰（桃園市公車即時動態）
npx wrangler secret put TDX_CLIENT_ID
npx wrangler secret put TDX_CLIENT_SECRET
```

如需允許正式上線的 Pages 網域跨域存取，請更新 `worker/wrangler.toml` 的 `ALLOWED_ORIGINS`（多個網域以逗號分隔，勿加結尾斜線）。

---

## 3. 部署 Worker API 與 Web PWA

```bash
# 1. 部署 Worker 後端
cd worker
npx wrangler deploy
# 記下輸出的網址，例如：https://uninexus-chronos-api.<subdomain>.workers.dev

# 2. 部署 Web PWA 至 Cloudflare Pages
cd ..
npx wrangler pages deploy web --project-name uninexus-chronos-web
```

---

## 4. 手機 Android App 設定方式

1. 開啟 **UniNexus Chronos** → **設定** → **「雲端同步與校務代理設定」**。
2. 填入：
   - **Cloudflare Worker URL**：剛部署的 `https://uninexus-chronos-api.<subdomain>.workers.dev`
   - **Sync Token**：第 2 步設定的 `SYNC_TOKEN`
   - **常用公車路線關鍵字**：例如 `205`
3. 點擊 **「儲存設定」** 與 **「立即同步」** 即可完成多端同步與出門小卡天氣／公車動態串接。

---

## 5. iPhone 家長唯讀模式使用方式

1. 於 **個人電腦版** 登入後，點擊 **「產生配對碼」** 取得 10 分鐘有效的一次性 6 位數數字碼。
2. 家長使用 iPhone Safari 開啟 Web PWA 網址（建議點「分享 → 加入主畫面」），選擇 **「iPhone 家長唯讀」**，輸入後端網址與 6 位數配對碼（系統強制使用 `POST` 兌換，避免 LINE 連結預覽爬蟲提前消耗配對碼）。

---

## 6. 本機測試

```bash
cd worker
npm test
```
