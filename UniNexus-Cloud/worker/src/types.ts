export interface Env {
  DB: D1Database;
  SYNC_TOKEN?: string;
  CWA_API_KEY?: string;
  TDX_CLIENT_ID?: string;
  TDX_CLIENT_SECRET?: string;
  AI_API_KEY?: string;
  AI_BASE_URL?: string;
  AI_MODEL?: string;
  ALLOWED_ORIGINS?: string;
  DEFAULT_CITY?: string;
  DEFAULT_TIMEZONE?: string;
  DEFAULT_BUS_ROUTES?: string;
}

export interface SyncRecordRow {
  entity_type: string;
  remote_uuid: string;
  updated_at: number;
  deleted: number;
  payload_json: string;
}

export interface McpProposalRow {
  batch_id: string;
  created_at: number;
  expires_at: number;
  status: string;
  summary: string;
  items_json: string;
}

export interface PairingCodeRow {
  code: string;
  created_at: number;
  expires_at: number;
  consumed: number;
}

export interface SessionRow {
  token_hash: string;
  created_at: number;
  expires_at: number;
}

export interface OAuthCodeRow {
  code: string;
  code_challenge: string;
  redirect_uri: string;
  scope: string;
  expires_at: number;
}

export interface OAuthTokenRow {
  token_hash: string;
  scope: string;
  expires_at: number;
}

export type TdxStatus =
  | "ok"
  | "unconfigured"
  | "auth_failed"
  | "api_error"
  | "no_service";

export interface BusArrivalItem {
  routeName: string;
  stopName: string;
  direction: number | null;
  etaMinutes: number | null;
  stopStatus: number | null;
  statusText: string;
}

export interface LocationWeather {
  id: "shuanglian" | "beishi";
  name: string;
  label: string;
  lat: number;
  lon: number;
  temperatureC: number | null;
  tempMinC: number | null;
  tempMaxC: number | null;
  weatherText: string;
  precipitationProbPercent: number;
  needUmbrella: boolean;
  source: "cwa" | "open-meteo";
}
