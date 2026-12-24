import {
  constantTimeEqual,
  extractBearer,
  randomSixDigitCode,
  randomToken,
  sha256Base64Url,
  sha256Hex,
} from "./crypto.ts";
import type {
  BusArrivalItem,
  Env,
  LocationWeather,
  McpProposalRow,
  OAuthCodeRow,
  OAuthTokenRow,
  PairingCodeRow,
  SessionRow,
  SyncRecordRow,
  TdxStatus,
} from "./types.ts";

const SHUANGLIAN_COORDS = {
  id: "shuanglian" as const,
  name: "平鎮雙連里",
  label: "住家",
  lat: 24.956,
  lon: 121.196,
};

const BEISHI_COORDS = {
  id: "beishi" as const,
  name: "平鎮北勢里",
  label: "平鎮高中",
  lat: 24.945,
  lon: 121.218,
};

const CWA_TAOYUAN_URL =
  "https://opendata.cwa.gov.tw/api/v1/rest/datastore/F-D0047-005?locationName=%E5%B9%B3%E9%8E%AE%E5%8D%80";
const TDX_TOKEN_URL =
  "https://tdx.transportdata.tw/auth/realms/TDXConnect/protocol/openid-connect/token";
const TDX_BUS_BASE =
  "https://tdx.transportdata.tw/api/basic/v2/Bus/EstimatedTimeOfArrival/City";

const DEFAULT_BUS_ROUTES = ["L217", "5035", "5032", "5039", "L218"];
const WEATHER_TTL_SEC = 30 * 60;
const BUS_TTL_SEC = 30;
const PAIRING_TTL_MS = 10 * 60 * 1000;
const PARENT_SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const OAUTH_CODE_TTL_MS = 5 * 60 * 1000;
const OAUTH_TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const PROPOSAL_TTL_MS = 2 * 60 * 60 * 1000;

export const HOME_COMMUTE_DESTINATION = "營房前";

export const CANDIDATE_STOPS = [
  {
    id: "pjhs",
    name: "平鎮高中站牌",
    stopAliases: ["平鎮高中", "平鎮高中(環南路)", "平鎮高中站", "市立平鎮高中"],
    walkMinutes: 2,
    rideMinutesToDest: 18,
    supportedRoutes: ["L217", "L218", "5035", "5032", "5039"],
    transferHint: "校門口最近站牌；直達優先，亦可於中壢轉乘往營房前。",
  },
  {
    id: "library",
    name: "平鎮圖書分館站牌",
    stopAliases: ["平鎮圖書分館", "平鎮圖書館", "平鎮區圖書館", "圖書分館", "平鎮分館"],
    walkMinutes: 5,
    rideMinutesToDest: 16,
    supportedRoutes: ["L217", "5035", "5032", "5039"],
    transferHint: "沿環南路步行 5 分鐘，班次涵蓋 L217 與 503x 幹線。",
  },
  {
    id: "cht",
    name: "中華電信站牌",
    stopAliases: ["中華電信", "中華電信(環南路)", "中壢中華電信"],
    walkMinutes: 7,
    rideMinutesToDest: 14,
    supportedRoutes: ["5035", "5032", "5039", "L218"],
    transferHint: "步行約 7 分鐘，可銜接幹線往營房前或轉乘 L217。",
  },
  {
    id: "pharma",
    name: "第一製藥廠站牌",
    stopAliases: ["第一製藥廠", "第一製藥", "第一製藥公司"],
    walkMinutes: 9,
    rideMinutesToDest: 12,
    supportedRoutes: ["L217", "L218", "5035", "5032", "5039"],
    transferHint: "離校稍遠但路線交會最密，適合錯過校門口班次時步行備案。",
  },
] as const;

const SYNC_ENTITY_KEYS = [
  "time_blocks",
  "period_overrides",
  "homeworks",
  "exams",
  "subjects",
  "timetable_entries",
  "grades",
  "school_calendar_rules",
  "packing_items",
  "lunch_ratings",
  "attendance_records",
  "user_preferences",
] as const;

let tdxTokenCache: { token: string; expiresAt: number } | null = null;
const tdxBusCache = new Map<string, { expiresAt: number; result: RouteQueryResult }>();

export function resetTdxTokenCacheForTest(): void {
  tdxTokenCache = null;
  tdxBusCache.clear();
}

function buildCorsHeaders(request: Request, env: Env): Record<string, string> {
  const origin = request.headers.get("Origin") ?? "";
  const allowedList = (env.ALLOWED_ORIGINS ?? "")
    .split(",")
    .map((s) => s.trim().replace(/\/+$/, ""))
    .filter(Boolean);

  const allowOrigin =
    allowedList.includes("*")
      ? "*"
      : origin && allowedList.includes(origin)
        ? origin
        : allowedList[0] ?? "*";

  return {
    "Access-Control-Allow-Origin": allowOrigin,
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization",
    "Access-Control-Max-Age": "86400",
    Vary: "Origin",
  };
}

function jsonResponse(
  data: unknown,
  status: number,
  corsHeaders: Record<string, string>,
  extraHeaders: Record<string, string> = {}
): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...corsHeaders,
      ...extraHeaders,
    },
  });
}

function isSyncAuthorized(request: Request, env: Env): boolean {
  const expected = env.SYNC_TOKEN?.trim();
  if (!expected) return false;
  const provided = extractBearer(request.headers.get("Authorization"));
  if (!provided) return false;
  return constantTimeEqual(provided, expected);
}

async function isParentAuthorized(request: Request, env: Env): Promise<boolean> {
  const token = extractBearer(request.headers.get("Authorization"));
  if (!token) return false;
  const hash = await sha256Hex(token);
  const row = await env.DB.prepare(
    "SELECT token_hash, created_at, expires_at FROM parent_sessions WHERE token_hash = ?"
  )
    .bind(hash)
    .first<SessionRow>();
  if (!row) return false;
  return row.expires_at > Date.now();
}

async function isOAuthAuthorized(request: Request, env: Env): Promise<boolean> {
  const token = extractBearer(request.headers.get("Authorization"));
  if (!token) return false;
  const hash = await sha256Hex(token);
  const row = await env.DB.prepare(
    "SELECT token_hash, scope, expires_at FROM oauth_tokens WHERE token_hash = ?"
  )
    .bind(hash)
    .first<OAuthTokenRow>();
  if (!row) return false;
  return row.expires_at > Date.now();
}

async function upsertSyncRecord(
  db: D1Database,
  entityType: string,
  remoteUuid: string,
  updatedAt: number,
  deleted: number,
  payload: unknown
): Promise<boolean> {
  const existing = await db
    .prepare(
      "SELECT updated_at FROM sync_records WHERE entity_type = ? AND remote_uuid = ?"
    )
    .bind(entityType, remoteUuid)
    .first<{ updated_at: number }>();

  if (existing && existing.updated_at > updatedAt) {
    return false;
  }

  await db
    .prepare(
      `INSERT INTO sync_records (entity_type, remote_uuid, updated_at, deleted, payload_json)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(entity_type, remote_uuid) DO UPDATE SET
         updated_at = excluded.updated_at,
         deleted = excluded.deleted,
         payload_json = excluded.payload_json`
    )
    .bind(entityType, remoteUuid, updatedAt, deleted, JSON.stringify(payload))
    .run();
  return true;
}

async function getEntitiesSince(
  db: D1Database,
  entityType: string,
  since: number
): Promise<unknown[]> {
  const res = await db
    .prepare(
      "SELECT payload_json FROM sync_records WHERE entity_type = ? AND updated_at > ? ORDER BY updated_at ASC"
    )
    .bind(entityType, since)
    .all<Pick<SyncRecordRow, "payload_json">>();
  return (res.results ?? []).map((r) => JSON.parse(r.payload_json));
}

async function getActiveEntities(
  db: D1Database,
  entityType: string
): Promise<unknown[]> {
  const res = await db
    .prepare(
      "SELECT payload_json FROM sync_records WHERE entity_type = ? AND deleted = 0 ORDER BY updated_at DESC"
    )
    .bind(entityType)
    .all<Pick<SyncRecordRow, "payload_json">>();
  return (res.results ?? []).map((r) => JSON.parse(r.payload_json));
}

async function getPendingProposals(db: D1Database, now: number) {
  const res = await db
    .prepare(
      "SELECT batch_id, created_at, expires_at, status, summary, items_json FROM mcp_proposals WHERE status = 'pending' AND expires_at > ? ORDER BY created_at DESC"
    )
    .bind(now)
    .all<McpProposalRow>();
  return (res.results ?? []).map((r) => ({
    batch_id: r.batch_id,
    created_at: r.created_at,
    expires_at: r.expires_at,
    status: r.status,
    summary: r.summary,
    items: JSON.parse(r.items_json),
  }));
}

function wmoCodeToZh(code: number | null | undefined): string {
  if (code == null || Number.isNaN(code)) return "多雲時晴";
  if (code === 0) return "晴朗";
  if (code === 1) return "大致晴朗";
  if (code === 2) return "局部多雲";
  if (code === 3) return "陰天";
  if (code === 45 || code === 48) return "有霧";
  if (code >= 51 && code <= 57) return "毛毛雨";
  if (code >= 61 && code <= 65) return "下雨";
  if (code >= 66 && code <= 67) return "凍雨";
  if (code >= 71 && code <= 77) return "降雪";
  if (code >= 80 && code <= 82) return "陣雨";
  if (code >= 95 && code <= 99) return "雷陣雨";
  return "多雲";
}

function buildOpenMeteoUrl(lat: number, lon: number): string {
  return `https://api.open-meteo.com/v1/forecast?latitude=${lat}&longitude=${lon}&current=temperature_2m,weather_code&daily=precipitation_probability_max,temperature_2m_max,temperature_2m_min&timezone=Asia%2FTaipei&forecast_days=1`;
}

async function fetchOpenMeteoLocation(
  meta: typeof SHUANGLIAN_COORDS | typeof BEISHI_COORDS
): Promise<LocationWeather> {
  const resp = await fetch(buildOpenMeteoUrl(meta.lat, meta.lon));
  if (!resp.ok) {
    throw new Error(`Open-Meteo HTTP ${resp.status} for ${meta.name}`);
  }
  const json = (await resp.json()) as any;
  const currentTemp =
    typeof json?.current?.temperature_2m === "number"
      ? Math.round(json.current.temperature_2m * 10) / 10
      : null;
  const weatherCode =
    typeof json?.current?.weather_code === "number"
      ? json.current.weather_code
      : null;
  const daily = json?.daily ?? {};
  const pop = Number(daily?.precipitation_probability_max?.[0] ?? 0);
  const tmin =
    typeof daily?.temperature_2m_min?.[0] === "number"
      ? daily.temperature_2m_min[0]
      : null;
  const tmax =
    typeof daily?.temperature_2m_max?.[0] === "number"
      ? daily.temperature_2m_max[0]
      : null;
  const fallbackTemp =
    currentTemp ??
    (tmin !== null && tmax !== null ? Math.round(((tmin + tmax) / 2) * 10) / 10 : null);

  return {
    id: meta.id,
    name: meta.name,
    label: meta.label,
    lat: meta.lat,
    lon: meta.lon,
    temperatureC: fallbackTemp,
    tempMinC: tmin,
    tempMaxC: tmax,
    weatherText: wmoCodeToZh(weatherCode),
    precipitationProbPercent: Number.isNaN(pop) ? 0 : Math.max(0, Math.min(100, pop)),
    needUmbrella: pop >= 40,
    source: "open-meteo",
  };
}

async function fetchCwaDistrictWeather(cwaKey: string): Promise<{
  pop: number;
  temp: number | null;
  wx: string;
} | null> {
  const resp = await fetch(
    `${CWA_TAOYUAN_URL}&Authorization=${encodeURIComponent(cwaKey)}`
  );
  if (!resp.ok) return null;
  const data = (await resp.json()) as any;
  const elements: any[] =
    data?.records?.locations?.[0]?.location?.[0]?.weatherElement ?? [];
  const popEl = elements.find(
    (e) => e.elementName === "PoP12h" || e.elementName === "PoP6h"
  );
  const tEl = elements.find((e) => e.elementName === "T");
  const wxEl = elements.find((e) => e.elementName === "Wx");
  const popRaw = popEl?.time?.[0]?.elementValue?.[0]?.value;
  const pop = Number.parseInt(String(popRaw ?? ""), 10);
  if (Number.isNaN(pop)) return null;
  const tempVal = Number.parseFloat(
    String(tEl?.time?.[0]?.elementValue?.[0]?.value ?? "NaN")
  );
  const wxText = String(wxEl?.time?.[0]?.elementValue?.[0]?.value ?? "多雲時晴");
  return {
    pop: Math.max(0, Math.min(100, pop)),
    temp: Number.isNaN(tempVal) ? null : tempVal,
    wx: wxText,
  };
}

async function fetchWeatherData(env: Env, now = Date.now()) {
  const cwaKey = env.CWA_API_KEY?.trim();
  let cwaData: { pop: number; temp: number | null; wx: string } | null = null;
  if (cwaKey) {
    try {
      cwaData = await fetchCwaDistrictWeather(cwaKey);
    } catch {
      cwaData = null;
    }
  }

  let shuanglian: LocationWeather;
  let beishi: LocationWeather;

  if (cwaData) {
    shuanglian = {
      ...SHUANGLIAN_COORDS,
      temperatureC: cwaData.temp,
      tempMinC: cwaData.temp,
      tempMaxC: cwaData.temp,
      weatherText: cwaData.wx,
      precipitationProbPercent: cwaData.pop,
      needUmbrella: cwaData.pop >= 40,
      source: "cwa",
    };
    beishi = {
      ...BEISHI_COORDS,
      temperatureC: cwaData.temp,
      tempMinC: cwaData.temp,
      tempMaxC: cwaData.temp,
      weatherText: cwaData.wx,
      precipitationProbPercent: cwaData.pop,
      needUmbrella: cwaData.pop >= 40,
      source: "cwa",
    };
  } else {
    const [s, b] = await Promise.all([
      fetchOpenMeteoLocation(SHUANGLIAN_COORDS),
      fetchOpenMeteoLocation(BEISHI_COORDS),
    ]);
    shuanglian = s;
    beishi = b;
  }

  const maxPop = Math.max(
    shuanglian.precipitationProbPercent,
    beishi.precipitationProbPercent
  );
  const source = cwaData ? "cwa" : "open-meteo";

  return {
    precipitationProbPercent: maxPop,
    pop: maxPop,
    tempMinC: beishi.tempMinC,
    tempMaxC: beishi.tempMaxC,
    temperatureC: beishi.temperatureC,
    weatherText: beishi.weatherText,
    needUmbrella: maxPop >= 40,
    source,
    fetchedAt: now,
    locations: {
      shuanglian,
      beishi,
    },
    locationList: [shuanglian, beishi],
  };
}

function parseRouteList(rawParam: string | null, env: Env): string[] {
  const source =
    rawParam && rawParam.trim().length > 0
      ? rawParam
      : env.DEFAULT_BUS_ROUTES || DEFAULT_BUS_ROUTES.join(",");
  const parsed = source
    .split(",")
    .map((r) => r.trim().toUpperCase())
    .filter(Boolean);
  return parsed.length > 0 ? Array.from(new Set(parsed)) : DEFAULT_BUS_ROUTES;
}

class TdxAuthError extends Error {
  httpStatus: number;
  constructor(httpStatus: number, message: string) {
    super(message);
    this.httpStatus = httpStatus;
  }
}

class TdxApiError extends Error {
  httpStatus: number;
  constructor(httpStatus: number, message: string) {
    super(message);
    this.httpStatus = httpStatus;
  }
}

async function getTdxToken(env: Env, now = Date.now()): Promise<string> {
  if (tdxTokenCache && tdxTokenCache.expiresAt > now + 30_000) {
    return tdxTokenCache.token;
  }
  const clientId = env.TDX_CLIENT_ID?.trim() ?? "";
  const clientSecret = env.TDX_CLIENT_SECRET?.trim() ?? "";
  const body = new URLSearchParams({
    grant_type: "client_credentials",
    client_id: clientId,
    client_secret: clientSecret,
  });
  let resp: Response;
  try {
    resp = await fetch(TDX_TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: body.toString(),
    });
  } catch (err) {
    throw new TdxAuthError(
      0,
      `TDX 驗證連線失敗：${err instanceof Error ? err.message : "network error"}`
    );
  }
  if (!resp.ok) {
    throw new TdxAuthError(resp.status, `TDX 驗證失敗（HTTP ${resp.status}）`);
  }
  const data = (await resp.json()) as { access_token?: string; expires_in?: number };
  if (!data.access_token) {
    throw new TdxAuthError(resp.status, "TDX 驗證回應缺少 access_token");
  }
  const ttlMs = (data.expires_in ?? 3600) * 1000;
  tdxTokenCache = { token: data.access_token, expiresAt: now + ttlMs };
  return data.access_token;
}

function mapTdxEtaList(list: any[], fallbackRoute: string): BusArrivalItem[] {
  return (Array.isArray(list) ? list : []).map((item) => {
    const sec = typeof item.EstimateTime === "number" ? item.EstimateTime : null;
    const etaMin = sec !== null ? Math.max(0, Math.round(sec / 60)) : null;
    const stopStatus = typeof item.StopStatus === "number" ? item.StopStatus : null;
    const statusText =
      etaMin !== null
        ? etaMin === 0
          ? "進站中"
          : `${etaMin} 分後到站`
        : stopStatus === 1
          ? "尚未發車"
          : stopStatus === 2
            ? "交管不停靠"
            : stopStatus === 3
              ? "末班車已過"
              : "無動態資訊";
    return {
      routeName: String(item?.RouteName?.Zh_tw ?? fallbackRoute),
      stopName: String(item?.StopName?.Zh_tw ?? ""),
      direction: typeof item?.Direction === "number" ? item.Direction : null,
      etaMinutes: etaMin,
      stopStatus,
      statusText,
    };
  });
}

interface RouteQueryResult {
  configured: boolean;
  status: TdxStatus;
  httpStatus?: number;
  message: string;
  byRoute: Record<string, BusArrivalItem[]>;
  arrivals: BusArrivalItem[];
}

async function queryMultipleRoutes(
  env: Env,
  city: string,
  routes: string[],
  maxPerRoute = 12
): Promise<RouteQueryResult> {
  const clientId = env.TDX_CLIENT_ID?.trim() ?? "";
  const clientSecret = env.TDX_CLIENT_SECRET?.trim() ?? "";
  if (!clientId || !clientSecret) {
    return {
      configured: false,
      status: "unconfigured",
      message:
        "尚未設定 TDX_CLIENT_ID 或 TDX_CLIENT_SECRET Secret（請於 Worker 後台以 wrangler secret put 設定）。",
      byRoute: {},
      arrivals: [],
    };
  }

  let token: string;
  try {
    token = await getTdxToken(env);
  } catch (err) {
    const status = err instanceof TdxAuthError ? err.httpStatus : 0;
    return {
      configured: true,
      status: "auth_failed",
      httpStatus: status || undefined,
      message:
        err instanceof Error
          ? err.message
          : "TDX OAuth2 Token 取得失敗，請確認 Secret 是否正確或額度是否有效。",
      byRoute: {},
      arrivals: [],
    };
  }

  const cacheKey = `${city}:${routes.join(",")}:${maxPerRoute}`;
  const now = Date.now();
  const cached = tdxBusCache.get(cacheKey);
  if (cached && cached.expiresAt > now) {
    return cached.result;
  }

  const byRoute: Record<string, BusArrivalItem[]> = {};
  for (const r of routes) byRoute[r] = [];
  const allArrivals: BusArrivalItem[] = [];
  let apiErrors = 0;
  let lastHttpStatus: number | undefined;
  let lastErrMsg = "";

  // 1. Single batched OData $filter call for multi-route queries to avoid TDX HTTP 429 burst limits
  let batchSucceeded = false;
  if (routes.length > 1) {
    const filterExpr = routes
      .map((r) => `RouteName/Zh_tw eq '${r.replace(/'/g, "''")}'`)
      .join(" or ");
    const batchUrl = `${TDX_BUS_BASE}/${encodeURIComponent(city)}?$filter=${encodeURIComponent(filterExpr)}&$format=JSON`;
    try {
      const resp = await fetch(batchUrl, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (resp.ok) {
        const list = (await resp.json()) as any[];
        if (Array.isArray(list) && list.length > 0) {
          const routeSet = new Set(routes.map((r) => r.toUpperCase()));
          const grouped: Record<string, any[]> = {};
          for (const item of list) {
            const rn = String(item?.RouteName?.Zh_tw ?? "").trim().toUpperCase();
            if (routeSet.has(rn)) {
              if (!grouped[rn]) grouped[rn] = [];
              grouped[rn].push(item);
            }
          }
          for (const r of routes) {
            const mapped = mapTdxEtaList(grouped[r.toUpperCase()] ?? [], r).slice(0, maxPerRoute);
            byRoute[r] = mapped;
            allArrivals.push(...mapped);
          }
          if (allArrivals.length > 0) {
            batchSucceeded = true;
          }
        }
      }
    } catch {
      // Fall back to sequential per-route query below
    }
  }

  // 2. Sequential per-route fallback (no parallel burst) with 429 retry
  if (!batchSucceeded) {
    for (let i = 0; i < routes.length; i++) {
      const route = routes[i];
      if (i > 0) {
        await new Promise((resolve) => setTimeout(resolve, 180));
      }
      const apiUrl = `${TDX_BUS_BASE}/${encodeURIComponent(city)}/${encodeURIComponent(route)}?$format=JSON`;
      try {
        let resp = await fetch(apiUrl, {
          headers: { Authorization: `Bearer ${token}` },
        });
        if (resp.status === 429) {
          await new Promise((resolve) => setTimeout(resolve, 650));
          resp = await fetch(apiUrl, {
            headers: { Authorization: `Bearer ${token}` },
          });
        }
        if (!resp.ok) {
          throw new TdxApiError(resp.status, `TDX 路線 ${route} 回傳 HTTP ${resp.status}`);
        }
        const list = (await resp.json()) as any[];
        const mapped = mapTdxEtaList(list, route).slice(0, maxPerRoute);
        byRoute[route] = mapped;
        allArrivals.push(...mapped);
      } catch (err) {
        apiErrors++;
        if (err instanceof TdxApiError) {
          lastHttpStatus = err.httpStatus;
          lastErrMsg = err.message;
        } else {
          lastErrMsg = err instanceof Error ? err.message : `TDX ${route} 查詢失敗`;
        }
        byRoute[route] = [];
      }
    }
  }

  if (apiErrors === routes.length && allArrivals.length === 0) {
    return {
      configured: true,
      status: "api_error",
      httpStatus: lastHttpStatus,
      message: lastErrMsg || "TDX 公車動態 API 呼叫失敗。",
      byRoute,
      arrivals: [],
    };
  }

  const result: RouteQueryResult =
    allArrivals.length === 0
      ? {
          configured: true,
          status: "no_service",
          message: "目前查詢路線暫無即時班次資訊（可能尚未發車或已過末班車）。",
          byRoute,
          arrivals: [],
        }
      : {
          configured: true,
          status: "ok",
          message: `已取得 ${allArrivals.length} 筆即時動態`,
          byRoute,
          arrivals: allArrivals,
        };

  tdxBusCache.set(cacheKey, { expiresAt: Date.now() + 30_000, result });
  return result;
}

async function handleBus(
  url: URL,
  env: Env,
  corsHeaders: Record<string, string>
): Promise<Response> {
  const city = (url.searchParams.get("city") ?? env.DEFAULT_CITY ?? "Taoyuan").trim();
  const singleRoute = (url.searchParams.get("route") ?? "").trim();
  const multiParam = url.searchParams.get("routes");
  const routes = singleRoute
    ? [singleRoute.toUpperCase()]
    : parseRouteList(multiParam, env);

  const result = await queryMultipleRoutes(env, city, routes, 16);

  return jsonResponse(
    {
      configured: result.configured,
      status: result.status,
      httpStatus: result.httpStatus ?? null,
      city,
      route: singleRoute || routes.join(","),
      routes,
      arrivals: result.arrivals,
      byRoute: result.byRoute,
      message: result.message,
      fetchedAt: Date.now(),
    },
    200,
    corsHeaders,
    result.status === "ok"
      ? { "Cache-Control": `public, max-age=${BUS_TTL_SEC}` }
      : {}
  );
}

function stopMatches(stopName: string, aliases: readonly string[]): boolean {
  const normalized = stopName.replace(/\s+/g, "");
  return aliases.some((alias) => normalized.includes(alias.replace(/\s+/g, "")));
}

async function handleCommuteHome(
  url: URL,
  env: Env,
  corsHeaders: Record<string, string>
): Promise<Response> {
  const city = (url.searchParams.get("city") ?? env.DEFAULT_CITY ?? "Taoyuan").trim();
  const routes = parseRouteList(url.searchParams.get("routes"), env);
  const selectedStopId = (url.searchParams.get("stop") ?? "").trim();

  // Use high per-route limit (300) so long Taoyuan routes (5035/5032/5039/L217/L218)
  // are NOT truncated before stopMatches() checks our 4 candidate stops.
  const busData = await queryMultipleRoutes(env, city, routes, 300);

  const stopPlans = CANDIDATE_STOPS.map((stop) => {
    const matchedArrivals = busData.arrivals.filter((a) =>
      stopMatches(a.stopName, stop.stopAliases)
    );
    const liveRoutes = matchedArrivals
      .filter((a) => a.etaMinutes !== null)
      .sort((a, b) => (a.etaMinutes ?? 999) - (b.etaMinutes ?? 999));

    const plans: Array<{
      type: "direct" | "transfer";
      routeSummary: string;
      boardingStop: string;
      destination: string;
      walkMinutes: number;
      waitEtaMinutes: number | null;
      rideMinutes: number;
      transferMinutes: number;
      totalMinutes: number | null;
      statusText: string;
    }> = [];

    if (liveRoutes.length > 0) {
      for (const arr of liveRoutes.slice(0, 6)) {
        const isDirect = arr.routeName === "L217" || arr.routeName === "L218";
        const waitEta = arr.etaMinutes!;
        const transferMin = isDirect ? 0 : 6;
        const rideMin = isDirect ? stop.rideMinutesToDest : stop.rideMinutesToDest + 4;
        plans.push({
          type: isDirect ? "direct" : "transfer",
          routeSummary: isDirect
            ? `${arr.routeName} 直達`
            : `${arr.routeName} → 中壢轉乘往營房前`,
          boardingStop: stop.name,
          destination: HOME_COMMUTE_DESTINATION,
          walkMinutes: stop.walkMinutes,
          waitEtaMinutes: waitEta,
          rideMinutes: rideMin,
          transferMinutes: transferMin,
          totalMinutes: stop.walkMinutes + waitEta + rideMin + transferMin,
          statusText: arr.statusText,
        });
      }
    } else if (matchedArrivals.length > 0) {
      // Show real off-hours TDX status (e.g. 尚未發車 / 末班車已過) without fabricating ETAs
      const seenRoutes = new Set<string>();
      for (const arr of matchedArrivals) {
        const key = `${arr.routeName}:${arr.direction ?? ""}`;
        if (seenRoutes.has(key)) continue;
        seenRoutes.add(key);
        const isDirect = arr.routeName === "L217" || arr.routeName === "L218";
        const transferMin = isDirect ? 0 : 6;
        const rideMin = isDirect ? stop.rideMinutesToDest : stop.rideMinutesToDest + 4;
        plans.push({
          type: isDirect ? "direct" : "transfer",
          routeSummary: `${arr.routeName}（${arr.statusText || "尚未發車"}）`,
          boardingStop: stop.name,
          destination: HOME_COMMUTE_DESTINATION,
          walkMinutes: stop.walkMinutes,
          waitEtaMinutes: null,
          rideMinutes: rideMin,
          transferMinutes: transferMin,
          totalMinutes: null,
          statusText: arr.statusText || "尚未發車",
        });
        if (plans.length >= 6) break;
      }
    }

    const bestTotal =
      plans.length > 0
        ? Math.min(...plans.map((p) => p.totalMinutes ?? 9999))
        : null;

    return {
      id: stop.id,
      name: stop.name,
      walkMinutes: stop.walkMinutes,
      rideMinutesToDest: stop.rideMinutesToDest,
      supportedRoutes: stop.supportedRoutes.filter((r) => routes.includes(r)),
      transferHint: stop.transferHint,
      liveArrivals: matchedArrivals.slice(0, 8),
      plans: plans.sort((a, b) => (a.totalMinutes ?? 9999) - (b.totalMinutes ?? 9999)),
      bestTotalMinutes: bestTotal,
    };
  });

  const allPlans = stopPlans
    .flatMap((s) => s.plans)
    .sort((a, b) => (a.totalMinutes ?? 9999) - (b.totalMinutes ?? 9999));

  const filteredStops = selectedStopId
    ? stopPlans.filter((s) => s.id === selectedStopId || s.name === selectedStopId)
    : stopPlans;

  return jsonResponse(
    {
      destination: HOME_COMMUTE_DESTINATION,
      city,
      routes,
      configured: busData.configured,
      tdxStatus: busData.status,
      httpStatus: busData.httpStatus ?? null,
      message: busData.message,
      stops: filteredStops.length > 0 ? filteredStops : stopPlans,
      recommendedPlans: allPlans.slice(0, 6),
      fetchedAt: Date.now(),
    },
    200,
    corsHeaders,
    busData.status === "ok"
      ? { "Cache-Control": `public, max-age=${BUS_TTL_SEC}` }
      : {}
  );
}

const MCP_TOOLS = [
  {
    name: "get_today_schedule",
    description: "唯讀取得今日課表與已同步的時間軸區塊（不可修改）。",
    inputSchema: {
      type: "object",
      properties: {
        date: { type: "string", description: "YYYY-MM-DD (Asia/Taipei)" },
      },
    },
  },
  {
    name: "get_weekly_timetable",
    description: "唯讀取得週一至週五固定課表（不可修改）。",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "list_homework",
    description: "唯讀取得目前同步的待辦作業清單（不可修改）。",
    inputSchema: {
      type: "object",
      properties: { includeDone: { type: "boolean" } },
    },
  },
  {
    name: "propose_schedule_adjustment",
    description:
      "提交行程調整提案至 mcp_proposals（狀態設為 pending，不會直接修改課表或時間軸）。",
    inputSchema: {
      type: "object",
      required: ["summary", "items"],
      properties: {
        summary: { type: "string" },
        items: { type: "array", items: { type: "object" } },
      },
    },
  },
];

async function handleMcp(
  request: Request,
  env: Env,
  corsHeaders: Record<string, string>
): Promise<Response> {
  if (!(await isOAuthAuthorized(request, env))) {
    return jsonResponse({ error: "unauthorized" }, 401, corsHeaders);
  }
  const body = (await request.json().catch(() => null)) as any;
  if (!body || body.jsonrpc !== "2.0") {
    return jsonResponse(
      {
        jsonrpc: "2.0",
        id: body?.id ?? null,
        error: { code: -32600, message: "Invalid Request" },
      },
      400,
      corsHeaders
    );
  }
  const id = body.id ?? null;
  const method: string = body.method ?? "";
  const params = body.params ?? {};

  if (method === "initialize") {
    return jsonResponse(
      {
        jsonrpc: "2.0",
        id,
        result: {
          protocolVersion: "2024-11-05",
          serverInfo: { name: "uninexus-chronos-mcp", version: "2.0.0" },
          capabilities: { tools: {} },
        },
      },
      200,
      corsHeaders
    );
  }

  if (method === "tools/list") {
    return jsonResponse(
      { jsonrpc: "2.0", id, result: { tools: MCP_TOOLS } },
      200,
      corsHeaders
    );
  }

  if (method === "tools/call") {
    const toolName = String(params.name ?? "");
    const args = params.arguments ?? {};

    if (toolName === "get_today_schedule") {
      const [blocks, overrides] = await Promise.all([
        getActiveEntities(env.DB, "time_blocks"),
        getActiveEntities(env.DB, "period_overrides"),
      ]);
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            content: [
              {
                type: "text",
                text: JSON.stringify({
                  timezone: env.DEFAULT_TIMEZONE ?? "Asia/Taipei",
                  time_blocks: blocks,
                  period_overrides: overrides,
                }),
              },
            ],
          },
        },
        200,
        corsHeaders
      );
    }

    if (toolName === "get_weekly_timetable") {
      const [timetable, subjects] = await Promise.all([
        getActiveEntities(env.DB, "timetable_entries"),
        getActiveEntities(env.DB, "subjects"),
      ]);
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            content: [
              {
                type: "text",
                text: JSON.stringify({ subjects, timetable_entries: timetable }),
              },
            ],
          },
        },
        200,
        corsHeaders
      );
    }

    if (toolName === "list_homework") {
      const hw = (await getActiveEntities(env.DB, "homeworks")) as any[];
      const includeDone = Boolean(args.includeDone);
      const filtered = includeDone ? hw : hw.filter((h) => !h.isDone);
      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            content: [{ type: "text", text: JSON.stringify({ homeworks: filtered }) }],
          },
        },
        200,
        corsHeaders
      );
    }

    if (toolName === "propose_schedule_adjustment") {
      const summary = String(args.summary ?? "").trim();
      const items = Array.isArray(args.items) ? args.items : [];
      if (!summary) {
        return jsonResponse(
          {
            jsonrpc: "2.0",
            id,
            error: { code: -32602, message: "summary is required" },
          },
          400,
          corsHeaders
        );
      }
      const now = Date.now();
      const batchId = `mcp_${randomToken(8)}`;
      const expiresAt = now + PROPOSAL_TTL_MS;
      await env.DB.prepare(
        `INSERT INTO mcp_proposals (batch_id, created_at, expires_at, status, summary, items_json)
         VALUES (?, ?, ?, 'pending', ?, ?)`
      )
        .bind(batchId, now, expiresAt, summary, JSON.stringify(items))
        .run();

      return jsonResponse(
        {
          jsonrpc: "2.0",
          id,
          result: {
            content: [
              {
                type: "text",
                text: JSON.stringify({
                  batch_id: batchId,
                  status: "pending",
                  expires_at: expiresAt,
                  summary,
                }),
              },
            ],
          },
        },
        200,
        corsHeaders
      );
    }

    return jsonResponse(
      {
        jsonrpc: "2.0",
        id,
        error: { code: -32601, message: `Tool not allowed or unknown: ${toolName}` },
      },
      404,
      corsHeaders
    );
  }

  return jsonResponse(
    { jsonrpc: "2.0", id, error: { code: -32601, message: `Method not found: ${method}` } },
    404,
    corsHeaders
  );
}

function extractAiTextFromResponses(json: any): string {
  if (typeof json?.output_text === "string" && json.output_text.trim()) {
    return json.output_text.trim();
  }
  if (Array.isArray(json?.output)) {
    const parts: string[] = [];
    for (const item of json.output) {
      if (typeof item?.text === "string") parts.push(item.text);
      if (Array.isArray(item?.content)) {
        for (const c of item.content) {
          if (typeof c?.text === "string") parts.push(c.text);
          else if (typeof c?.output_text === "string") parts.push(c.output_text);
        }
      }
    }
    if (parts.length > 0) return parts.join("\n").trim();
  }
  if (typeof json?.choices?.[0]?.message?.content === "string") {
    return json.choices[0].message.content.trim();
  }
  return "";
}

async function callUpstreamLlm(params: {
  apiKey: string;
  baseUrl: string;
  model: string;
  apiMode: "auto" | "responses" | "chat";
  systemPrompt: string;
  userPrompt: string;
  history: Array<{ role: string; content: string }>;
}): Promise<{ text: string; apiUsed: "responses" | "chat" }> {
  const base = params.baseUrl.trim().replace(/\/+$/, "");
  const headers = {
    "Content-Type": "application/json",
    Authorization: `Bearer ${params.apiKey.trim()}`,
  };

  const tryResponses = async (): Promise<{ ok: boolean; status: number; text: string; err?: string }> => {
    const endpoint = base.endsWith("/responses")
      ? base
      : base.endsWith("/chat/completions")
        ? base.replace(/\/chat\/completions$/, "/responses")
        : `${base}/responses`;
    const historyText = params.history
      .slice(-8)
      .map((m) => `${m.role === "assistant" ? "助理" : "使用者"}：${m.content}`)
      .join("\n");
    const combinedInput = historyText
      ? `【近期對話紀錄】\n${historyText}\n\n【最新指令】\n${params.userPrompt}`
      : params.userPrompt;
    const resp = await fetch(endpoint, {
      method: "POST",
      headers,
      body: JSON.stringify({
        model: params.model.trim(),
        instructions: params.systemPrompt,
        input: combinedInput,
        max_output_tokens: 2048,
      }),
    });
    const raw = await resp.text();
    if (!resp.ok) {
      return { ok: false, status: resp.status, text: "", err: `HTTP ${resp.status}: ${raw.slice(0, 220)}` };
    }
    const json = JSON.parse(raw);
    const text = extractAiTextFromResponses(json);
    if (!text) return { ok: false, status: 502, text: "", err: "Responses API 回傳內容為空" };
    return { ok: true, status: resp.status, text };
  };

  const tryChat = async (): Promise<{ ok: boolean; status: number; text: string; err?: string }> => {
    const endpoint = base.endsWith("/chat/completions")
      ? base
      : base.endsWith("/responses")
        ? base.replace(/\/responses$/, "/chat/completions")
        : `${base}/chat/completions`;
    const messages = [
      { role: "system", content: params.systemPrompt },
      ...params.history.slice(-8).map((m) => ({
        role: m.role === "assistant" ? "assistant" : "user",
        content: String(m.content ?? ""),
      })),
      { role: "user", content: params.userPrompt },
    ];
    const resp = await fetch(endpoint, {
      method: "POST",
      headers,
      body: JSON.stringify({
        model: params.model.trim(),
        messages,
        temperature: 0.3,
      }),
    });
    const raw = await resp.text();
    if (!resp.ok) {
      return { ok: false, status: resp.status, text: "", err: `HTTP ${resp.status}: ${raw.slice(0, 220)}` };
    }
    const json = JSON.parse(raw);
    const text = extractAiTextFromResponses(json);
    if (!text) return { ok: false, status: 502, text: "", err: "Chat API 回傳內容為空" };
    return { ok: true, status: resp.status, text };
  };

  const preferResponses =
    params.apiMode === "responses" ||
    base.endsWith("/responses") ||
    (params.apiMode === "auto" && !base.endsWith("/chat/completions"));

  if (preferResponses) {
    const r1 = await tryResponses();
    if (r1.ok) return { text: r1.text, apiUsed: "responses" };
    if (params.apiMode === "auto" && [400, 404, 405, 501].includes(r1.status)) {
      const r2 = await tryChat();
      if (r2.ok) return { text: r2.text, apiUsed: "chat" };
      throw new Error(r2.err || r1.err || "AI API 呼叫失敗");
    }
    throw new Error(r1.err || "Responses API 呼叫失敗");
  } else {
    const r1 = await tryChat();
    if (r1.ok) return { text: r1.text, apiUsed: "chat" };
    if (params.apiMode === "auto" && [400, 404, 405, 501].includes(r1.status)) {
      const r2 = await tryResponses();
      if (r2.ok) return { text: r2.text, apiUsed: "responses" };
      throw new Error(r2.err || r1.err || "AI API 呼叫失敗");
    }
    throw new Error(r1.err || "Chat API 呼叫失敗");
  }
}

function parseAiActionEnvelope(rawText: string): { reply: string; actions: any[] } {
  const trimmed = rawText.trim();
  const fenced = trimmed.match(/```(?:json)?\s*([\s\S]*?)```/i);
  const candidate = fenced ? fenced[1].trim() : trimmed;
  const start = candidate.indexOf("{");
  const end = candidate.lastIndexOf("}");
  if (start !== -1 && end > start) {
    try {
      const parsed = JSON.parse(candidate.slice(start, end + 1));
      if (parsed && typeof parsed === "object") {
        return {
          reply: String(parsed.reply ?? parsed.message ?? trimmed),
          actions: Array.isArray(parsed.actions) ? parsed.actions : [],
        };
      }
    } catch {
      // Fallback to plain text reply
    }
  }
  return { reply: trimmed, actions: [] };
}

async function handleAiAgent(
  request: Request,
  env: Env,
  cors: Record<string, string>
): Promise<Response> {
  if (!isSyncAuthorized(request, env)) {
    return jsonResponse({ error: "unauthorized", message: "需要學生端 SYNC_TOKEN 才能使用 AI 總控助理。" }, 401, cors);
  }

  const body = (await request.json().catch(() => null)) as {
    message?: string;
    history?: Array<{ role: string; content: string }>;
    fullControl?: boolean;
    aiConfig?: {
      apiKey?: string;
      baseUrl?: string;
      model?: string;
      apiMode?: "auto" | "responses" | "chat";
    };
  } | null;

  const userMessage = String(body?.message ?? "").trim();
  if (!userMessage) {
    return jsonResponse({ error: "invalid_request", message: "請輸入要給 AI 的指令。" }, 400, cors);
  }

  const apiKey = String(body?.aiConfig?.apiKey ?? env.AI_API_KEY ?? "").trim();
  const baseUrl = String(body?.aiConfig?.baseUrl ?? env.AI_BASE_URL ?? "").trim();
  const model = String(body?.aiConfig?.model ?? env.AI_MODEL ?? "openai/gpt-6-luna").trim();
  const apiMode = (body?.aiConfig?.apiMode ?? "auto") as "auto" | "responses" | "chat";
  const fullControl = body?.fullControl !== false;

  if (!apiKey || !baseUrl || !model) {
    return jsonResponse(
      {
        error: "ai_unconfigured",
        message: "請先在 AI 總控助理設定中填入 API Key、Base URL 與 Model 名稱。",
      },
      400,
      cors
    );
  }

  const now = Date.now();
  const taipeiNow = new Date(now + 8 * 3600 * 1000).toISOString().replace("T", " ").slice(0, 16);

  // Load 100% of current system state from D1
  const snapshot: Record<string, unknown[]> = {};
  await Promise.all(
    SYNC_ENTITY_KEYS.map(async (key) => {
      snapshot[key] = await getActiveEntities(env.DB, key);
    })
  );
  const pendingProposals = await getPendingProposals(env.DB, now);

  // Live bus summary if user mentions bus/commute
  let liveBusSummary = "";
  if (/公車|回家|通勤|站牌|專車|L217|L218|5035|5032|5039/i.test(userMessage)) {
    try {
      const routes = parseRouteList(null, env);
      const busData = await queryMultipleRoutes(env, env.DEFAULT_CITY ?? "Taoyuan", routes, 300);
      const matched = CANDIDATE_STOPS.map((s) => {
        const hits = busData.arrivals
          .filter((a) => stopMatches(a.stopName, s.stopAliases))
          .slice(0, 6)
          .map((a) => `${a.routeName}:${a.etaMinutes !== null ? `${a.etaMinutes}分` : a.statusText}`);
        return `${s.name}(步行${s.walkMinutes}分): ${hits.length ? hits.join(", ") : "暫無即時班次"}`;
      });
      liveBusSummary = `\n【即時公車狀態 (${busData.status})】\n${matched.join("\n")}`;
    } catch {
      liveBusSummary = "\n【即時公車狀態】暫時無法查詢";
    }
  }

  const systemPrompt = `你是「UniNexus × Chronos 最高權限 AI 總控助理」，擁有 100% 讀取與直接操控整個校園學習與生活系統的權限。
目前台北時間：${taipeiNow} (Asia/Taipei)
目前權限模式：${fullControl ? "🔥 100% 全權限直接執行模式（你回傳的 actions 會立刻寫入資料庫生效）" : "👀 唯讀建議模式（actions 請回傳空陣列）"}

【你可操控的 12 個系統資料表（entity_type）】
1. homeworks: { id, title, subject, due_date(YYYY-MM-DD), estimated_minutes, done(boolean), note }
2. exams: { id, title, subject, exam_date(YYYY-MM-DD), scope, score, full_score, done(boolean) }
3. grades: { id, subject, title, score(number), full_score(number), rank, class_avg, date(YYYY-MM-DD), note }
4. time_blocks: { id, title, date(YYYY-MM-DD), start_time(HH:MM), end_time(HH:MM), lane("plan"|"actual"), note }
5. period_overrides: { id, date(YYYY-MM-DD), period(0-8), override_type("swap"|"self_study"|"leave"|"cancel"|"activity"), title, location, note }
6. timetable_entries: { id, day_of_week(1-5), period(0-8), subject_name, teacher, classroom }
7. subjects: { id, name, teacher, classroom, credits }
8. school_calendar_rules: { id, date(YYYY-MM-DD), period, rule_type, title, note }
9. packing_items: { id, name, checked(boolean), category, reason }
10. lunch_ratings: { id, date(YYYY-MM-DD), stars(1-5), note }
11. attendance_records: { id, date(YYYY-MM-DD), periods, leave_type("公假"|"病假"|"事假"|"喪假"|"曠課"|"遲到"), is_official_leave(boolean, 公假必為 true), reason }
12. user_preferences: { id: "prefs", includePeriod8(boolean), busRoutes(string), selectedStop(string), timetableLocked(boolean) }

【重要規則】
- 公假（official_leave）絕不計入扣考缺席！新增公假時 is_official_leave 必須為 true。
- 嚴格禁止編造假的公車即時到站分鐘數；若無即時資料就如實說明。
- 你必須只回傳一個合法的 JSON 物件（不要多餘前言），格式如下：
{
  "reply": "給使用者的繁體中文自然回覆，清楚說明已完成的查詢或系統操作",
  "actions": [
    {
      "op": "upsert_entity",
      "entity_type": "homeworks",
      "id": "可選，更新既有資料時必填原 id，新增時可省略",
      "payload": { ... },
      "summary": "簡短中文摘要，例如：新增數學作業"
    },
    {
      "op": "delete_entity",
      "entity_type": "homeworks",
      "id": "要刪除的既有 id",
      "summary": "刪除指定作業"
    },
    {
      "op": "update_preference",
      "patch": { "includePeriod8": true },
      "summary": "開啟第 8 節顯示"
    },
    {
      "op": "decide_proposal",
      "batch_id": "mcp_xxx",
      "decision": "approved",
      "summary": "核准待審核提案"
    },
    {
      "op": "clear_entity_type",
      "entity_type": "packing_items",
      "summary": "清空帶物清單"
    }
  ]
}
如果使用者只是詢問資訊（不需修改資料），actions 回傳 [] 即可。`;

  const compactSnapshot = JSON.stringify({
    ...snapshot,
    pending_proposals: pendingProposals,
  }).slice(0, 28000);

  const userPrompt = `【目前系統完整資料快照】
${compactSnapshot}${liveBusSummary}

【使用者指令】
${userMessage}`;

  let llmResult: { text: string; apiUsed: "responses" | "chat" };
  try {
    llmResult = await callUpstreamLlm({
      apiKey,
      baseUrl,
      model,
      apiMode,
      systemPrompt,
      userPrompt,
      history: Array.isArray(body?.history) ? body!.history! : [],
    });
  } catch (err) {
    return jsonResponse(
      {
        ok: false,
        error: "llm_error",
        message: err instanceof Error ? err.message : "呼叫 AI 模型失敗",
      },
      502,
      cors
    );
  }

  const envelope = parseAiActionEnvelope(llmResult.text);
  const executedActions: Array<{ op: string; entity_type?: string; id?: string; summary: string; ok: boolean; error?: string }> = [];

  if (fullControl && Array.isArray(envelope.actions) && envelope.actions.length > 0) {
    const validEntities = new Set<string>(SYNC_ENTITY_KEYS);
    for (const act of envelope.actions.slice(0, 25)) {
      const op = String(act?.op ?? "").trim();
      const summary = String(act?.summary ?? op);
      try {
        if (op === "upsert_entity") {
          const et = String(act?.entity_type ?? "").trim();
          if (!validEntities.has(et)) {
            executedActions.push({ op, entity_type: et, summary, ok: false, error: "不支援的資料表" });
            continue;
          }
          const payload = { ...(act?.payload ?? {}) } as Record<string, any>;
          const id = String(act?.id ?? payload.id ?? payload.remote_uuid ?? `ai_${randomToken(6)}`).trim();
          payload.id = id;
          payload.updated_at = now;
          if (et === "attendance_records") {
            const lt = String(payload.leave_type ?? payload.leaveType ?? "");
            if (lt.includes("公假") || lt === "official_leave" || lt === "公") {
              payload.is_official_leave = true;
            }
          }
          await upsertSyncRecord(env.DB, et, id, now, 0, payload);
          executedActions.push({ op, entity_type: et, id, summary, ok: true });
        } else if (op === "delete_entity") {
          const et = String(act?.entity_type ?? "").trim();
          const id = String(act?.id ?? "").trim();
          if (!validEntities.has(et) || !id) {
            executedActions.push({ op, entity_type: et, id, summary, ok: false, error: "缺少資料表或 ID" });
            continue;
          }
          await upsertSyncRecord(env.DB, et, id, now, 1, { id, deleted: true, updated_at: now });
          executedActions.push({ op, entity_type: et, id, summary, ok: true });
        } else if (op === "update_preference") {
          const patch = (act?.patch ?? act?.payload ?? {}) as Record<string, any>;
          const existingPrefs = await getActiveEntities(env.DB, "user_preferences");
          const current = (existingPrefs[0] && typeof existingPrefs[0] === "object"
            ? (existingPrefs[0] as Record<string, any>)
            : { id: "prefs" });
          const prefId = String(current.id ?? "prefs");
          const merged = { ...current, ...patch, id: prefId, updated_at: now };
          await upsertSyncRecord(env.DB, "user_preferences", prefId, now, 0, merged);
          executedActions.push({ op, entity_type: "user_preferences", id: prefId, summary, ok: true });
        } else if (op === "decide_proposal") {
          const batchId = String(act?.batch_id ?? "").trim();
          const decision = act?.decision === "approved" ? "approved" : "rejected";
          if (!batchId) {
            executedActions.push({ op, summary, ok: false, error: "缺少 batch_id" });
            continue;
          }
          await env.DB.prepare("UPDATE mcp_proposals SET status = ? WHERE batch_id = ?")
            .bind(decision, batchId)
            .run();
          executedActions.push({ op, id: batchId, summary, ok: true });
        } else if (op === "clear_entity_type") {
          const et = String(act?.entity_type ?? "").trim();
          if (!validEntities.has(et)) {
            executedActions.push({ op, entity_type: et, summary, ok: false, error: "不支援的資料表" });
            continue;
          }
          await env.DB.prepare(
            "UPDATE sync_records SET deleted = 1, updated_at = ? WHERE entity_type = ? AND deleted = 0"
          )
            .bind(now, et)
            .run();
          executedActions.push({ op, entity_type: et, summary, ok: true });
        }
      } catch (err) {
        executedActions.push({
          op,
          entity_type: act?.entity_type,
          id: act?.id,
          summary,
          ok: false,
          error: err instanceof Error ? err.message : "執行失敗",
        });
      }
    }
  }

  return jsonResponse(
    {
      ok: true,
      reply: envelope.reply,
      executedActions,
      fullControl,
      apiUsed: llmResult.apiUsed,
      serverTime: now,
    },
    200,
    cors
  );
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const cors = buildCorsHeaders(request, env);
    const url = new URL(request.url);
    const path = url.pathname;
    const method = request.method.toUpperCase();

    if (method === "OPTIONS") {
      return new Response(null, { status: 204, headers: cors });
    }

    if (path === "/" || path === "/api/health") {
      return jsonResponse(
        { ok: true, service: "uninexus-chronos-api", version: "2.0.0" },
        200,
        cors
      );
    }

    // === Module 1: Bidirectional Sync API (LWW) ===
    if (path === "/api/sync/push" && method === "POST") {
      if (!isSyncAuthorized(request, env)) {
        return jsonResponse({ error: "unauthorized" }, 401, cors);
      }
      const body = (await request.json().catch(() => null)) as Record<string, any> | null;
      if (!body) return jsonResponse({ error: "invalid_json" }, 400, cors);

      let accepted = 0;
      const now = Date.now();
      for (const entityType of SYNC_ENTITY_KEYS) {
        const list = body[entityType];
        if (!Array.isArray(list)) continue;
        for (const item of list) {
          const uuid = String(item?.id ?? item?.remote_uuid ?? "");
          if (!uuid) continue;
          const updatedAt = Number(item?.updated_at ?? now);
          const deleted = item?.deleted_at != null || item?.deleted === 1 ? 1 : 0;
          const wrote = await upsertSyncRecord(
            env.DB,
            entityType,
            uuid,
            updatedAt,
            deleted,
            item
          );
          if (wrote) accepted++;
        }
      }
      if (typeof body.includePeriod8 === "boolean") {
        const wrote = await upsertSyncRecord(
          env.DB,
          "user_preferences",
          "includePeriod8",
          Number(body.updated_at ?? now),
          0,
          {
            id: "includePeriod8",
            key: "includePeriod8",
            value: body.includePeriod8,
            updated_at: Number(body.updated_at ?? now),
          }
        );
        if (wrote) accepted++;
      }
      return jsonResponse({ ok: true, serverTime: now, accepted }, 200, cors);
    }

    if (path === "/api/sync/pull" && method === "GET") {
      if (!isSyncAuthorized(request, env)) {
        return jsonResponse({ error: "unauthorized" }, 401, cors);
      }
      const since = Number(url.searchParams.get("since") ?? "0") || 0;
      const now = Date.now();
      const results = await Promise.all(
        SYNC_ENTITY_KEYS.map((key) => getEntitiesSince(env.DB, key, since))
      );
      const mcp_proposals = await getPendingProposals(env.DB, now);
      const payload: Record<string, unknown> = {
        serverTime: now,
        mcp_proposals,
      };
      SYNC_ENTITY_KEYS.forEach((key, idx) => {
        payload[key] = results[idx];
      });
      const prefs = results[SYNC_ENTITY_KEYS.indexOf("user_preferences")] as any[];
      const p8 = prefs.find((p) => p?.id === "includePeriod8" || p?.key === "includePeriod8");
      if (p8 !== undefined) {
        payload.includePeriod8 = Boolean(p8.value);
      }
      return jsonResponse(payload, 200, cors);
    }

    if (path === "/api/mcp/proposals/decide" && method === "POST") {
      if (!isSyncAuthorized(request, env)) {
        return jsonResponse({ error: "unauthorized" }, 401, cors);
      }
      const body = (await request.json().catch(() => null)) as {
        batch_id?: string;
        decision?: string;
      } | null;
      const batchId = String(body?.batch_id ?? "").trim();
      const decision = String(body?.decision ?? "").trim();
      if (!batchId || !["approved", "rejected"].includes(decision)) {
        return jsonResponse({ error: "invalid_request" }, 400, cors);
      }
      await env.DB.prepare(
        "UPDATE mcp_proposals SET status = ? WHERE batch_id = ?"
      )
        .bind(decision, batchId)
        .run();
      return jsonResponse({ ok: true, batch_id: batchId, status: decision }, 200, cors);
    }

    // === Module 2: Dual-location Weather, Multi-route Bus & Home Commute ===
    if (path === "/api/weather" && method === "GET") {
      try {
        const data = await fetchWeatherData(env);
        return jsonResponse(data, 200, cors, {
          "Cache-Control": `public, max-age=${WEATHER_TTL_SEC}`,
        });
      } catch (err) {
        return jsonResponse(
          {
            error: "weather_unavailable",
            message: err instanceof Error ? err.message : "unknown",
          },
          502,
          cors
        );
      }
    }

    if (path === "/api/bus" && method === "GET") {
      return handleBus(url, env, cors);
    }

    if (path === "/api/commute/home" && method === "GET") {
      return handleCommuteHome(url, env, cors);
    }

    // === Module 3: MCP OAuth 2.1 + PKCE ===
    if (path === "/.well-known/oauth-authorization-server" && method === "GET") {
      const origin = url.origin;
      return jsonResponse(
        {
          issuer: origin,
          authorization_endpoint: `${origin}/oauth/authorize`,
          token_endpoint: `${origin}/oauth/token`,
          response_types_supported: ["code"],
          grant_types_supported: ["authorization_code"],
          code_challenge_methods_supported: ["S256"],
          scopes_supported: ["chronos:read", "chronos:propose"],
        },
        200,
        cors
      );
    }

    if (path === "/oauth/authorize" && method === "GET") {
      const html = `<!DOCTYPE html><html lang="zh-Hant"><head><meta charset="utf-8"><title>UniNexus Chronos 授權</title></head>
<body style="font-family:system-ui;background:#F9F8F4;color:#1C2420;padding:24px;">
<h2>授權 MCP 唯讀與提案存取</h2>
<p>此授權僅允許讀取課表／作業與提交待確認提案，絕不允許直接修改課表。</p>
<form method="POST" action="/oauth/authorize">
<input type="hidden" name="redirect_uri" value="${(url.searchParams.get("redirect_uri") ?? "").replace(/"/g, "&quot;")}" />
<input type="hidden" name="code_challenge" value="${(url.searchParams.get("code_challenge") ?? "").replace(/"/g, "&quot;")}" />
<input type="hidden" name="state" value="${(url.searchParams.get("state") ?? "").replace(/"/g, "&quot;")}" />
<input type="hidden" name="scope" value="${(url.searchParams.get("scope") ?? "chronos:read chronos:propose").replace(/"/g, "&quot;")}" />
<label>SYNC_TOKEN：<input type="password" name="sync_token" required /></label>
<button type="submit" style="background:#2F5D46;color:#fff;border:none;padding:8px 16px;border-radius:8px;margin-left:8px;">同意授權</button>
</form></body></html>`;
      return new Response(html, {
        status: 200,
        headers: { "Content-Type": "text/html; charset=utf-8", ...cors },
      });
    }

    if (path === "/oauth/authorize" && method === "POST") {
      const form = await request.formData().catch(() => null);
      const token = String(form?.get("sync_token") ?? "").trim();
      const expected = env.SYNC_TOKEN?.trim() ?? "";
      if (!expected || !constantTimeEqual(token, expected)) {
        return jsonResponse({ error: "access_denied" }, 401, cors);
      }
      const codeChallenge = String(form?.get("code_challenge") ?? "").trim();
      const redirectUri = String(form?.get("redirect_uri") ?? "").trim();
      const state = String(form?.get("state") ?? "");
      const scope = String(form?.get("scope") ?? "chronos:read chronos:propose");
      if (!codeChallenge || !redirectUri) {
        return jsonResponse({ error: "invalid_request" }, 400, cors);
      }
      const code = randomToken(16);
      await env.DB.prepare(
        "INSERT INTO oauth_codes (code, code_challenge, redirect_uri, scope, expires_at) VALUES (?, ?, ?, ?, ?)"
      )
        .bind(code, codeChallenge, redirectUri, scope, Date.now() + OAUTH_CODE_TTL_MS)
        .run();
      const target = new URL(redirectUri);
      target.searchParams.set("code", code);
      if (state) target.searchParams.set("state", state);
      return Response.redirect(target.toString(), 302);
    }

    if (path === "/oauth/token" && method === "POST") {
      const contentType = request.headers.get("Content-Type") ?? "";
      let code = "";
      let codeVerifier = "";
      if (contentType.includes("application/json")) {
        const j = (await request.json().catch(() => ({}))) as any;
        code = String(j.code ?? "");
        codeVerifier = String(j.code_verifier ?? "");
      } else {
        const f = await request.formData().catch(() => null);
        code = String(f?.get("code") ?? "");
        codeVerifier = String(f?.get("code_verifier") ?? "");
      }
      if (!code || !codeVerifier) {
        return jsonResponse({ error: "invalid_request" }, 400, cors);
      }
      const row = await env.DB.prepare(
        "SELECT code, code_challenge, redirect_uri, scope, expires_at FROM oauth_codes WHERE code = ?"
      )
        .bind(code)
        .first<OAuthCodeRow>();
      if (!row || row.expires_at <= Date.now()) {
        return jsonResponse({ error: "invalid_grant" }, 400, cors);
      }
      const derived = await sha256Base64Url(codeVerifier);
      if (!constantTimeEqual(derived, row.code_challenge)) {
        return jsonResponse(
          { error: "invalid_grant", error_description: "PKCE verification failed" },
          400,
          cors
        );
      }
      await env.DB.prepare("DELETE FROM oauth_codes WHERE code = ?").bind(code).run();

      const accessToken = randomToken(32);
      const tokenHash = await sha256Hex(accessToken);
      const expiresAt = Date.now() + OAUTH_TOKEN_TTL_MS;
      await env.DB.prepare(
        "INSERT INTO oauth_tokens (token_hash, scope, expires_at) VALUES (?, ?, ?)"
      )
        .bind(tokenHash, row.scope, expiresAt)
        .run();

      return jsonResponse(
        {
          access_token: accessToken,
          token_type: "Bearer",
          expires_in: Math.floor(OAUTH_TOKEN_TTL_MS / 1000),
          scope: row.scope,
        },
        200,
        cors
      );
    }

    if (path === "/mcp" && method === "POST") {
      return handleMcp(request, env, cors);
    }

    // === Module 4: Parent Pairing (anti-LINE preview crawler) ===
    if (path === "/api/parent/pair/create" && method === "POST") {
      if (!isSyncAuthorized(request, env)) {
        return jsonResponse({ error: "unauthorized" }, 401, cors);
      }
      const now = Date.now();
      const code = randomSixDigitCode();
      const expiresAt = now + PAIRING_TTL_MS;
      await env.DB.prepare(
        "INSERT OR REPLACE INTO parent_pairing_codes (code, created_at, expires_at, consumed) VALUES (?, ?, ?, 0)"
      )
        .bind(code, now, expiresAt)
        .run();
      return jsonResponse({ code, expiresAt }, 200, cors);
    }

    if (path === "/api/parent/pair/redeem") {
      if (method !== "POST") {
        return jsonResponse(
          { error: "method_not_allowed", message: "Only POST is allowed" },
          405,
          cors
        );
      }
      const body = (await request.json().catch(() => null)) as { code?: string } | null;
      const code = String(body?.code ?? "").trim();
      if (!/^\d{6}$/.test(code)) {
        return jsonResponse(
          { error: "invalid_code", message: "請輸入 6 位數配對碼" },
          400,
          cors
        );
      }
      const row = await env.DB.prepare(
        "SELECT code, created_at, expires_at, consumed FROM parent_pairing_codes WHERE code = ?"
      )
        .bind(code)
        .first<PairingCodeRow>();

      if (!row) {
        return jsonResponse(
          { error: "not_found", message: "找不到此配對碼" },
          400,
          cors
        );
      }
      if (row.consumed === 1) {
        return jsonResponse(
          { error: "already_consumed", message: "此配對碼已被使用" },
          410,
          cors
        );
      }
      if (row.expires_at <= Date.now()) {
        return jsonResponse(
          { error: "expired", message: "此配對碼已過期" },
          410,
          cors
        );
      }

      await env.DB.prepare(
        "UPDATE parent_pairing_codes SET consumed = 1 WHERE code = ?"
      )
        .bind(code)
        .run();

      const sessionToken = randomToken(32);
      const tokenHash = await sha256Hex(sessionToken);
      const now = Date.now();
      const expiresAt = now + PARENT_SESSION_TTL_MS;
      await env.DB.prepare(
        "INSERT INTO parent_sessions (token_hash, created_at, expires_at) VALUES (?, ?, ?)"
      )
        .bind(tokenHash, now, expiresAt)
        .run();

      return jsonResponse(
        { token: sessionToken, expiresAt, role: "parent_readonly" },
        200,
        cors
      );
    }

    if (path === "/api/parent/snapshot" && method === "GET") {
      if (!(await isParentAuthorized(request, env))) {
        return jsonResponse({ error: "unauthorized" }, 401, cors);
      }
      const [
        time_blocks,
        period_overrides,
        subjects,
        timetable_entries,
        homeworks,
        exams,
        school_calendar_rules,
        packing_items,
        lunch_ratings,
        attendance_records,
        user_preferences,
      ] = await Promise.all([
        getActiveEntities(env.DB, "time_blocks"),
        getActiveEntities(env.DB, "period_overrides"),
        getActiveEntities(env.DB, "subjects"),
        getActiveEntities(env.DB, "timetable_entries"),
        getActiveEntities(env.DB, "homeworks"),
        getActiveEntities(env.DB, "exams"),
        getActiveEntities(env.DB, "school_calendar_rules"),
        getActiveEntities(env.DB, "packing_items"),
        getActiveEntities(env.DB, "lunch_ratings"),
        getActiveEntities(env.DB, "attendance_records"),
        getActiveEntities(env.DB, "user_preferences"),
      ]);
      return jsonResponse(
        {
          role: "parent_readonly",
          serverTime: Date.now(),
          time_blocks,
          period_overrides,
          subjects,
          timetable_entries,
          homeworks,
          exams,
          school_calendar_rules,
          packing_items,
          lunch_ratings,
          attendance_records,
          user_preferences,
        },
        200,
        cors
      );
    }

    // === Full-Control AI Agent (100% system read/write + Responses API & Chat Completions) ===
    if (path === "/api/ai/agent" && method === "POST") {
      return handleAiAgent(request, env, cors);
    }

    return jsonResponse({ error: "not_found" }, 404, cors);
  },
};
