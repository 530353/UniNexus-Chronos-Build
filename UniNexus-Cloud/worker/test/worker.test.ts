import { test } from "node:test";
import assert from "node:assert/strict";
import worker, { resetTdxTokenCacheForTest } from "../src/index.ts";
import { sha256Base64Url } from "../src/crypto.ts";
import type { Env } from "../src/types.ts";

/** Minimal in-memory D1 mock supporting all queries used by src/index.ts. */
function createMockD1(): D1Database {
  const syncRecords = new Map<string, { entity_type: string; remote_uuid: string; updated_at: number; deleted: number; payload_json: string }>();
  const mcpProposals = new Map<string, { batch_id: string; created_at: number; expires_at: number; status: string; summary: string; items_json: string }>();
  const pairingCodes = new Map<string, { code: string; created_at: number; expires_at: number; consumed: number }>();
  const parentSessions = new Map<string, { token_hash: string; created_at: number; expires_at: number }>();
  const oauthCodes = new Map<string, { code: string; code_challenge: string; redirect_uri: string; scope: string; expires_at: number }>();
  const oauthTokens = new Map<string, { token_hash: string; scope: string; expires_at: number }>();

  const prepare = (sql: string) => {
    const stmt = {
      _args: [] as any[],
      bind(...args: any[]) {
        this._args = args;
        return this;
      },
      async first<T = any>(): Promise<T | null> {
        const a = this._args;
        if (sql.includes("FROM sync_records") && sql.includes("entity_type = ? AND remote_uuid = ?")) {
          const row = syncRecords.get(`${a[0]}::${a[1]}`);
          return (row ?? null) as any;
        }
        if (sql.includes("FROM parent_pairing_codes")) {
          return (pairingCodes.get(a[0]) ?? null) as any;
        }
        if (sql.includes("FROM parent_sessions")) {
          return (parentSessions.get(a[0]) ?? null) as any;
        }
        if (sql.includes("FROM oauth_codes")) {
          return (oauthCodes.get(a[0]) ?? null) as any;
        }
        if (sql.includes("FROM oauth_tokens")) {
          return (oauthTokens.get(a[0]) ?? null) as any;
        }
        return null;
      },
      async all<T = any>(): Promise<{ results: T[] }> {
        const a = this._args;
        if (sql.includes("FROM sync_records") && sql.includes("updated_at > ?")) {
          const results = [...syncRecords.values()]
            .filter((r) => r.entity_type === a[0] && r.updated_at > a[1])
            .sort((x, y) => x.updated_at - y.updated_at)
            .map((r) => ({ payload_json: r.payload_json }));
          return { results: results as any };
        }
        if (sql.includes("FROM sync_records") && sql.includes("deleted = 0")) {
          const results = [...syncRecords.values()]
            .filter((r) => r.entity_type === a[0] && r.deleted === 0)
            .map((r) => ({ payload_json: r.payload_json }));
          return { results: results as any };
        }
        if (sql.includes("FROM mcp_proposals")) {
          const results = [...mcpProposals.values()]
            .filter((r) => r.status === "pending" && r.expires_at > a[0]);
          return { results: results as any };
        }
        return { results: [] };
      },
      async run() {
        const a = this._args;
        if (sql.includes("INSERT INTO sync_records")) {
          const key = `${a[0]}::${a[1]}`;
          syncRecords.set(key, {
            entity_type: a[0],
            remote_uuid: a[1],
            updated_at: a[2],
            deleted: a[3],
            payload_json: a[4],
          });
        } else if (sql.includes("INSERT INTO mcp_proposals")) {
          mcpProposals.set(a[0], {
            batch_id: a[0],
            created_at: a[1],
            expires_at: a[2],
            status: "pending",
            summary: a[3],
            items_json: a[4],
          });
        } else if (sql.includes("UPDATE mcp_proposals SET status = ?")) {
          const row = mcpProposals.get(a[1]);
          if (row) row.status = a[0];
        } else if (sql.includes("INSERT OR REPLACE INTO parent_pairing_codes")) {
          pairingCodes.set(a[0], {
            code: a[0],
            created_at: a[1],
            expires_at: a[2],
            consumed: 0,
          });
        } else if (sql.includes("UPDATE parent_pairing_codes SET consumed = 1")) {
          const row = pairingCodes.get(a[0]);
          if (row) row.consumed = 1;
        } else if (sql.includes("INSERT INTO parent_sessions")) {
          parentSessions.set(a[0], { token_hash: a[0], created_at: a[1], expires_at: a[2] });
        } else if (sql.includes("INSERT INTO oauth_codes")) {
          oauthCodes.set(a[0], {
            code: a[0],
            code_challenge: a[1],
            redirect_uri: a[2],
            scope: a[3],
            expires_at: a[4],
          });
        } else if (sql.includes("DELETE FROM oauth_codes")) {
          oauthCodes.delete(a[0]);
        } else if (sql.includes("INSERT INTO oauth_tokens")) {
          oauthTokens.set(a[0], { token_hash: a[0], scope: a[1], expires_at: a[2] });
        }
        return { success: true };
      },
    };
    return stmt;
  };

  return { prepare } as unknown as D1Database;
}

function makeEnv(overrides: Partial<Env> = {}): Env {
  return {
    DB: createMockD1(),
    SYNC_TOKEN: "test-sync-token-secret",
    ALLOWED_ORIGINS: "http://localhost:8788",
    DEFAULT_CITY: "Taoyuan",
    DEFAULT_TIMEZONE: "Asia/Taipei",
    ...overrides,
  };
}

test("sync push & pull enforces 401 auth and LWW merging", async () => {
  const env = makeEnv();

  // Unauthenticated push -> 401
  const unauth = await worker.fetch(
    new Request("https://api.example/api/sync/push", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ time_blocks: [] }),
    }),
    env
  );
  assert.equal(unauth.status, 401);

  // Push newer record (updated_at: 2000)
  const push1 = await worker.fetch(
    new Request("https://api.example/api/sync/push", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer test-sync-token-secret",
      },
      body: JSON.stringify({
        time_blocks: [{ id: "tb-1", title: "新標題", updated_at: 2000 }],
      }),
    }),
    env
  );
  assert.equal(push1.status, 200);
  const p1Json = (await push1.json()) as any;
  assert.equal(p1Json.accepted, 1);

  // Push stale record (updated_at: 1000) -> MUST be ignored by LWW
  const pushStale = await worker.fetch(
    new Request("https://api.example/api/sync/push", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer test-sync-token-secret",
      },
      body: JSON.stringify({
        time_blocks: [{ id: "tb-1", title: "舊標題", updated_at: 1000 }],
      }),
    }),
    env
  );
  const p2Json = (await pushStale.json()) as any;
  assert.equal(p2Json.accepted, 0);

  // Pull verifies newer title preserved
  const pull = await worker.fetch(
    new Request("https://api.example/api/sync/pull?since=0", {
      headers: { Authorization: "Bearer test-sync-token-secret" },
    }),
    env
  );
  assert.equal(pull.status, 200);
  const pullJson = (await pull.json()) as any;
  assert.equal(pullJson.time_blocks.length, 1);
  assert.equal(pullJson.time_blocks[0].title, "新標題");
});

test("weather falls back to Open-Meteo when CWA_API_KEY is unset and sets needUmbrella >= 40%", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input: RequestInfo | URL) => {
    const urlStr = String(input);
    assert.ok(urlStr.includes("open-meteo.com"), "Expected Open-Meteo fallback URL");
    return new Response(
      JSON.stringify({
        daily: {
          precipitation_probability_max: [65],
          temperature_2m_max: [24.0],
          temperature_2m_min: [17.5],
        },
      }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  };

  try {
    const env = makeEnv({ CWA_API_KEY: undefined });
    const resp = await worker.fetch(new Request("https://api.example/api/weather"), env);
    assert.equal(resp.status, 200);
    const data = (await resp.json()) as any;
    assert.equal(data.source, "open-meteo");
    assert.equal(data.precipitationProbPercent, 65);
    assert.equal(data.needUmbrella, true);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("bus returns structured unconfigured response when TDX secrets are absent", async () => {
  const env = makeEnv({ TDX_CLIENT_ID: undefined, TDX_CLIENT_SECRET: undefined });
  const resp = await worker.fetch(new Request("https://api.example/api/bus?route=205"), env);
  assert.equal(resp.status, 200);
  const data = (await resp.json()) as any;
  assert.equal(data.configured, false);
  assert.deepEqual(data.arrivals, []);
});

test("parent pairing rejects GET, allows one-time POST redeem, and enforces read-only boundary", async () => {
  const env = makeEnv();

  // Reject GET on redeem (anti-LINE preview crawler)
  const getRedeem = await worker.fetch(
    new Request("https://api.example/api/parent/pair/redeem?code=123456", { method: "GET" }),
    env
  );
  assert.equal(getRedeem.status, 405);

  // Create pairing code
  const createResp = await worker.fetch(
    new Request("https://api.example/api/parent/pair/create", {
      method: "POST",
      headers: { Authorization: "Bearer test-sync-token-secret" },
    }),
    env
  );
  assert.equal(createResp.status, 200);
  const { code } = (await createResp.json()) as { code: string };
  assert.match(code, /^\d{6}$/);

  // First POST redeem succeeds
  const redeem1 = await worker.fetch(
    new Request("https://api.example/api/parent/pair/redeem", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code }),
    }),
    env
  );
  assert.equal(redeem1.status, 200);
  const { token } = (await redeem1.json()) as { token: string };
  assert.ok(token.length >= 32);

  // Second POST redeem -> 410 Gone
  const redeem2 = await worker.fetch(
    new Request("https://api.example/api/parent/pair/redeem", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code }),
    }),
    env
  );
  assert.equal(redeem2.status, 410);

  // Parent session can read snapshot
  const snap = await worker.fetch(
    new Request("https://api.example/api/parent/snapshot", {
      headers: { Authorization: `Bearer ${token}` },
    }),
    env
  );
  assert.equal(snap.status, 200);
  assert.equal(((await snap.json()) as any).role, "parent_readonly");

  // Parent session CANNOT write via /api/sync/push
  const forbiddenPush = await worker.fetch(
    new Request("https://api.example/api/sync/push", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({ time_blocks: [] }),
    }),
    env
  );
  assert.equal(forbiddenPush.status, 401);
});

test("MCP OAuth2.1 + PKCE issues token, lists strictly 4 tools, and writes pending proposal", async () => {
  const env = makeEnv();
  const verifier = "chronos-pkce-test-verifier-0123456789abcdef";
  const challenge = await sha256Base64Url(verifier);

  // Authorize
  const form = new FormData();
  form.set("sync_token", "test-sync-token-secret");
  form.set("redirect_uri", "https://client.example/cb");
  form.set("code_challenge", challenge);
  form.set("scope", "chronos:read chronos:propose");
  const authResp = await worker.fetch(
    new Request("https://api.example/oauth/authorize", { method: "POST", body: form }),
    env
  );
  assert.equal(authResp.status, 302);
  const loc = new URL(authResp.headers.get("Location")!);
  const code = loc.searchParams.get("code")!;
  assert.ok(code);

  // Exchange with PKCE verifier
  const tokResp = await worker.fetch(
    new Request("https://api.example/oauth/token", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code, code_verifier: verifier }),
    }),
    env
  );
  assert.equal(tokResp.status, 200);
  const { access_token } = (await tokResp.json()) as { access_token: string };

  // tools/list returns strictly 4 read-only/propose tools
  const listResp = await worker.fetch(
    new Request("https://api.example/mcp", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${access_token}`,
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/list" }),
    }),
    env
  );
  assert.equal(listResp.status, 200);
  const tools = ((await listResp.json()) as any).result.tools.map((t: any) => t.name);
  assert.deepEqual(tools, [
    "get_today_schedule",
    "get_weekly_timetable",
    "list_homework",
    "propose_schedule_adjustment",
  ]);

  // propose_schedule_adjustment stores pending proposal visible in /api/sync/pull
  const propResp = await worker.fetch(
    new Request("https://api.example/mcp", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${access_token}`,
      },
      body: JSON.stringify({
        jsonrpc: "2.0",
        id: 2,
        method: "tools/call",
        params: {
          name: "propose_schedule_adjustment",
          arguments: {
            summary: "演算法練習移至 10:00–10:45",
            items: [{ operation: "create", title: "演算法練習" }],
          },
        },
      }),
    }),
    env
  );
  assert.equal(propResp.status, 200);

  const pullResp = await worker.fetch(
    new Request("https://api.example/api/sync/pull?since=0", {
      headers: { Authorization: "Bearer test-sync-token-secret" },
    }),
    env
  );
  const pullData = (await pullResp.json()) as any;
  assert.equal(pullData.mcp_proposals.length, 1);
  assert.equal(pullData.mcp_proposals[0].status, "pending");
  assert.equal(pullData.mcp_proposals[0].summary, "演算法練習移至 10:00–10:45");
});

test("v2 weather returns both Pingzhen Shuanglian and Beishi locations", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = (async (input: string | URL | Request) => {
    const u = String(input);
    const isShuanglian = u.includes("24.956");
    return new Response(
      JSON.stringify({
        current: {
          temperature_2m: isShuanglian ? 23.4 : 24.1,
          weather_code: isShuanglian ? 61 : 3,
        },
        daily: {
          precipitation_probability_max: [isShuanglian ? 55 : 25],
          temperature_2m_min: [19],
          temperature_2m_max: [26],
        },
      }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  }) as typeof fetch;

  try {
    const resp = await worker.fetch(new Request("https://example.com/api/weather"), env);
    assert.equal(resp.status, 200);
    const json = (await resp.json()) as any;
    assert.equal(json.source, "open-meteo");
    assert.equal(json.needUmbrella, true);
    assert.equal(json.locations.shuanglian.name, "平鎮雙連里");
    assert.equal(json.locations.shuanglian.precipitationProbPercent, 55);
    assert.equal(json.locations.shuanglian.weatherText, "下雨");
    assert.equal(json.locations.beishi.name, "平鎮北勢里");
    assert.equal(json.locations.beishi.precipitationProbPercent, 25);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("v2 bus distinguishes unconfigured, auth_failed, no_service, and ok", async () => {
  const originalFetch = globalThis.fetch;

  try {
    // 1. Auth failure must NOT report configured=false
    resetTdxTokenCacheForTest();
    const envWithKeys = makeEnv({ TDX_CLIENT_ID: "id", TDX_CLIENT_SECRET: "secret" });
    globalThis.fetch = (async () => new Response("Unauthorized", { status: 401 })) as typeof fetch;
    const authResp = await worker.fetch(
      new Request("https://example.com/api/bus?routes=L217,5035"),
      envWithKeys
    );
    const authJson = (await authResp.json()) as any;
    assert.equal(authJson.configured, true);
    assert.equal(authJson.status, "auth_failed");
    assert.equal(authJson.httpStatus, 401);

    // 2. Empty arrivals reports no_service (configured=true)
    resetTdxTokenCacheForTest();
    globalThis.fetch = (async (input: string | URL | Request) => {
      const u = String(input);
      if (u.includes("/token")) {
        return new Response(JSON.stringify({ access_token: "tok_ok", expires_in: 3600 }), { status: 200 });
      }
      return new Response(JSON.stringify([]), { status: 200 });
    }) as typeof fetch;
    const emptyResp = await worker.fetch(
      new Request("https://example.com/api/bus?route=L217"),
      envWithKeys
    );
    const emptyJson = (await emptyResp.json()) as any;
    assert.equal(emptyJson.configured, true);
    assert.equal(emptyJson.status, "no_service");

    // 3. Home commute API returns 4 candidate stops and sorts plans to 營房前
    resetTdxTokenCacheForTest();
    globalThis.fetch = (async (input: string | URL | Request) => {
      const u = String(input);
      if (u.includes("/token")) {
        return new Response(JSON.stringify({ access_token: "tok_ok", expires_in: 3600 }), { status: 200 });
      }
      if (u.includes("/L217")) {
        return new Response(
          JSON.stringify([
            {
              RouteName: { Zh_tw: "L217" },
              StopName: { Zh_tw: "平鎮高中" },
              EstimateTime: 300,
              StopStatus: 0,
            },
          ]),
          { status: 200 }
        );
      }
      if (u.includes("/5035")) {
        return new Response(
          JSON.stringify([
            {
              RouteName: { Zh_tw: "5035" },
              StopName: { Zh_tw: "中華電信" },
              EstimateTime: 180,
              StopStatus: 0,
            },
          ]),
          { status: 200 }
        );
      }
      return new Response(JSON.stringify([]), { status: 200 });
    }) as typeof fetch;
    const commuteResp = await worker.fetch(
      new Request("https://example.com/api/commute/home?routes=L217,5035"),
      envWithKeys
    );
    const commuteJson = (await commuteResp.json()) as any;
    assert.equal(commuteJson.destination, "營房前");
    assert.equal(commuteJson.stops.length, 4);
    assert.equal(commuteJson.tdxStatus, "ok");
    assert.ok(commuteJson.recommendedPlans.length >= 2);
    assert.ok(
      commuteJson.recommendedPlans[0].totalMinutes <= commuteJson.recommendedPlans[1].totalMinutes
    );
  } finally {
    globalThis.fetch = originalFetch;
    resetTdxTokenCacheForTest();
  }
});

test("v2 sync supports includePeriod8, packing_items, lunch_ratings, and attendance_records", async () => {
  const env = makeEnv();
  const pushResp = await worker.fetch(
    new Request("https://example.com/api/sync/push", {
      method: "POST",
      headers: {
        Authorization: "Bearer test-sync-token-secret",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        includePeriod8: true,
        updated_at: 2000,
        packing_items: [{ id: "p1", name: "水壺", checked: true, updated_at: 2000 }],
        lunch_ratings: [{ id: "l1", date: "2026-12-23", stars: 5, updated_at: 2000 }],
        attendance_records: [{ id: "a1", date: "2026-12-23", type: "official_leave", updated_at: 2000 }],
      }),
    }),
    env
  );
  assert.equal(pushResp.status, 200);

  const pullResp = await worker.fetch(
    new Request("https://example.com/api/sync/pull?since=0", {
      headers: { Authorization: "Bearer test-sync-token-secret" },
    }),
    env
  );
  assert.equal(pullResp.status, 200);
  const pulled = (await pullResp.json()) as any;
  assert.equal(pulled.includePeriod8, true);
  assert.equal(pulled.packing_items.length, 1);
  assert.equal(pulled.lunch_ratings[0].stars, 5);
  assert.equal(pulled.attendance_records[0].type, "official_leave");
});
