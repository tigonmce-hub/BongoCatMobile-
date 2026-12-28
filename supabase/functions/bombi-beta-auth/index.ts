import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-bombi-admin-key",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};
function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), { status, headers: cors });
}
async function sha256(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest)).map((b) => b.toString(16).padStart(2, "0")).join("");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json(405, { error: "Método não permitido." });

  let secretMap: Record<string, string> = {};
  try { secretMap = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") ?? "{}"); } catch { /* use legacy env fallback */ }
  const serviceKey = secretMap.default ?? Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const url = Deno.env.get("SUPABASE_URL");
  if (!url || !serviceKey) return json(503, { error: "Serviço beta não configurado." });
  const adminKey = Deno.env.get("BOMBI_BETA_ADMIN_KEY");

  // PostgREST RPC returns the function result directly (array/scalar), not {data,error}.
  async function rpc(name: string, args: Record<string, unknown>) {
    const headers: Record<string, string> = {
      apikey: serviceKey,
      "Content-Type": "application/json",
    };
    if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
    const response = await fetch(`${url}/rest/v1/rpc/${name}`, {
      method: "POST",
      headers,
      body: JSON.stringify(args),
    });
    const responseText = await response.text();
    if (!response.ok) throw new Error(`RPC ${name} failed (${response.status}): ${responseText.slice(0, 300)}`);
    return responseText ? JSON.parse(responseText) : null;
  }

  async function resolveGoogleIdentity(accessToken: string) {
    if (!accessToken || accessToken.length > 8192) throw new Error("Sessão Google inválida.");
    const response = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
      headers: { Authorization: `Bearer ${accessToken}` },
    });
    const user = await response.json().catch(() => ({}));
    if (!response.ok || !user?.sub) throw new Error("Não foi possível validar a conta Google.");
    return {
      id: String(user.sub),
      email: typeof user.email === "string" ? user.email.slice(0, 254) : "",
    };
  }

  try {
    const body = await req.json();
    const action = String(body.action ?? "");

    if (action === "google_login") {
      const identity = await resolveGoogleIdentity(String(body.google_access_token ?? ""));
      const headers: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json" };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
      const linkUrl = `${url}/rest/v1/bombi_beta_google_links?select=account_id&google_sub=eq.${encodeURIComponent(identity.id)}&limit=1`;
      let linkResponse = await fetch(linkUrl, { headers });
      let links = await linkResponse.json();
      if (!linkResponse.ok) throw new Error("Falha ao consultar vínculo Google.");
      let accountId = Array.isArray(links) && links.length ? String(links[0].account_id) : "";
      if (!accountId) {
        const legacyToken = String(body.existing_session_token ?? "");
        if (!/^[a-f0-9]{64}$/.test(legacyToken)) {
          return json(403, { error: "Esta conta Google ainda não está vinculada. Entre com sua sessão beta atual e vincule o Google no perfil." });
        }
        const sessions = await rpc("bombi_beta_validate_session", { p_token_hash: await sha256(legacyToken) });
        if (!Array.isArray(sessions) || !sessions.length || sessions[0].is_active !== true) {
          return json(401, { error: "A sessão beta anterior expirou. Entre novamente para vincular o Google." });
        }
        accountId = String(sessions[0].account_id);
        const accountLink = await fetch(`${url}/rest/v1/bombi_beta_google_links?select=google_sub&account_id=eq.${encodeURIComponent(accountId)}&limit=1`, { headers });
        const accountLinks = await accountLink.json();
        if (!accountLink.ok) throw new Error("Falha ao consultar vínculo Google da conta.");
        if (Array.isArray(accountLinks) && accountLinks.length && String(accountLinks[0].google_sub) !== identity.id) {
          return json(409, { error: "Esta conta Bombi já está vinculada a outro Google." });
        }
        const inserted = await fetch(`${url}/rest/v1/bombi_beta_google_links`, {
          method: "POST",
          headers: { ...headers, Prefer: "resolution=ignore-duplicates,return=minimal" },
          body: JSON.stringify({ google_sub: identity.id, account_id: accountId, email: identity.email || null }),
        });
        if (!inserted.ok) throw new Error("Não foi possível salvar o vínculo Google.");
        linkResponse = await fetch(linkUrl, { headers });
        links = await linkResponse.json();
        if (!linkResponse.ok || !Array.isArray(links) || !links.length || String(links[0].account_id) !== accountId) {
          throw new Error("Não foi possível confirmar o vínculo Google.");
        }
      }
      const accountResponse = await fetch(`${url}/rest/v1/bombi_beta_accounts?select=username,is_active,role,entitlements&id=eq.${encodeURIComponent(accountId)}&limit=1`, { headers });
      const accounts = await accountResponse.json();
      if (!accountResponse.ok) throw new Error("Falha ao consultar conta Bombi.");
      if (!Array.isArray(accounts) || !accounts.length || accounts[0].is_active !== true) {
        return json(403, { error: "Esta conta Bombi não está autorizada." });
      }
      const token = Array.from(crypto.getRandomValues(new Uint8Array(32)))
        .map((b) => b.toString(16).padStart(2, "0")).join("");
      const issued = await rpc("bombi_beta_issue_session", {
        p_username: String(accounts[0].username), p_token_hash: await sha256(token),
      });
      if (!Array.isArray(issued) || !issued.length) return json(403, { error: "Não foi possível iniciar a sessão Bombi." });
      return json(200, {
        ok: true, token, expires_at: issued[0].expires_at,
        role: accounts[0].role ?? "beta", entitlements: accounts[0].entitlements ?? {},
      });
    }

    if (action === "discord_login") {
      const identity = await resolveDiscordIdentity(String(body.discord_access_token ?? ""));
      const headers: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json" };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;

      let linkResponse = await fetch(
        `${url}/rest/v1/bombi_beta_discord_links?select=account_id&discord_id=eq.${encodeURIComponent(identity.id)}&limit=1`,
        { headers },
      );
      let links = await linkResponse.json();
      if (!linkResponse.ok) throw new Error("Falha ao consultar vínculo Discord.");
      let accountId = Array.isArray(links) && links.length ? String(links[0].account_id) : "";

      if (!accountId) {
        const legacyToken = String(body.existing_session_token ?? "");
        if (legacyToken) {
          if (!/^[a-f0-9]{64}$/.test(legacyToken)) {
            return json(401, { error: "A sessão anterior do Bombi é inválida. Entre novamente." });
          }
          const legacySessions = await rpc("bombi_beta_validate_session", {
            p_token_hash: await sha256(legacyToken),
          });
          if (!Array.isArray(legacySessions) || !legacySessions.length || legacySessions[0].is_active !== true) {
            return json(401, { error: "A sessão anterior expirou. Não foi possível preservar o perfil." });
          }
          accountId = String(legacySessions[0].account_id);

          const accountLinkResponse = await fetch(
            `${url}/rest/v1/bombi_beta_discord_links?select=discord_id&account_id=eq.${encodeURIComponent(accountId)}&limit=1`,
            { headers },
          );
          const accountLinks = await accountLinkResponse.json();
          if (!accountLinkResponse.ok) throw new Error("Falha ao consultar vínculo atual da conta.");
          if (Array.isArray(accountLinks) && accountLinks.length &&
              String(accountLinks[0].discord_id) !== identity.id) {
            return json(409, { error: "Esta conta Bombi já está vinculada a outro Discord." });
          }
        } else {
          const username = `dc_${identity.id}`.slice(0, 32);
          const randomPassword = Array.from(crypto.getRandomValues(new Uint8Array(32)))
            .map((b) => b.toString(16).padStart(2, "0")).join("");
          const created = await fetch(`${url}/rest/v1/bombi_beta_accounts?select=id,username`, {
            method: "POST",
            headers: { ...headers, Prefer: "return=representation" },
            body: JSON.stringify({
              username,
              password_hash: await sha256(randomPassword),
              is_active: true,
              role: "beta",
              entitlements: {},
            }),
          });
          const createdRows = await created.json().catch(() => []);
          if (created.ok && Array.isArray(createdRows) && createdRows.length) {
            accountId = String(createdRows[0].id);
          } else {
            // Uma tentativa simultânea de primeiro login pode já ter criado a conta.
            const accountLookup = await fetch(
              `${url}/rest/v1/bombi_beta_accounts?select=id&username=eq.${encodeURIComponent(username)}&limit=1`,
              { headers },
            );
            const accountRows = await accountLookup.json().catch(() => []);
            if (!accountLookup.ok || !Array.isArray(accountRows) || !accountRows.length) {
              throw new Error("Não foi possível criar a conta Bombi para este Discord.");
            }
            accountId = String(accountRows[0].id);
          }
        }

        const linkInsert = await fetch(`${url}/rest/v1/bombi_beta_discord_links`, {
          method: "POST",
          headers: { ...headers, Prefer: "resolution=ignore-duplicates,return=minimal" },
          body: JSON.stringify({
            discord_id: identity.id,
            account_id: accountId,
            email: identity.email || null,
          }),
        });
        if (!linkInsert.ok) {
          const detail = await linkInsert.text().catch(() => "");
          throw new Error("Não foi possível salvar o vínculo Discord." + (detail ? " " + detail.slice(0, 180) : ""));
        }
        linkResponse = await fetch(
          `${url}/rest/v1/bombi_beta_discord_links?select=account_id&discord_id=eq.${encodeURIComponent(identity.id)}&limit=1`,
          { headers },
        );
        links = await linkResponse.json();
        if (!linkResponse.ok || !Array.isArray(links) || !links.length) {
          throw new Error("Não foi possível confirmar o vínculo Discord.");
        }
        accountId = String(links[0].account_id);
      }

      const accountResponse = await fetch(
        `${url}/rest/v1/bombi_beta_accounts?select=username,is_active,role,entitlements&id=eq.${encodeURIComponent(accountId)}&limit=1`,
        { headers },
      );
      const accounts = await accountResponse.json();
      if (!accountResponse.ok) throw new Error("Falha ao consultar conta Bombi.");
      if (!Array.isArray(accounts) || !accounts.length || accounts[0].is_active !== true) {
        return json(403, { error: "Esta conta Bombi não está autorizada." });
      }

      const token = Array.from(crypto.getRandomValues(new Uint8Array(32)))
        .map((b) => b.toString(16).padStart(2, "0")).join("");
      const issued = await rpc("bombi_beta_issue_session", {
        p_username: String(accounts[0].username),
        p_token_hash: await sha256(token),
      });
      if (!Array.isArray(issued) || !issued.length) {
        return json(403, { error: "Não foi possível iniciar a sessão Bombi." });
      }

      const cleanDeviceField = (value: unknown, fallback: string, max: number) =>
        String(value ?? "").replace(/[\\x00-\\x1F\\x7F]/g, "").trim().slice(0, max) || fallback;
      const userAgent = req.headers.get("user-agent") ?? "";
      const uaMatch = userAgent.match(/Android\\s+([0-9.]+)[^;]*;\\s*([^;)]+?)\\s+Build\\//i);
      const uaAndroid = uaMatch?.[1] ?? "";
      const uaModel = uaMatch?.[2]?.trim() ?? "";
      const valid = (value: unknown) => {
        const v = String(value ?? "").trim();
        return v.length > 0 && !/^(desconhecido|unknown|null|undefined|ad)$/i.test(v);
      };
      const bodyModel = cleanDeviceField(body.device_model, "", 80);
      const deviceModel = valid(bodyModel) ? bodyModel : (uaModel || "Modelo não informado");
      const bodyAndroid = cleanDeviceField(body.android_version, "", 40);
      const androidVersion = valid(bodyAndroid) ? bodyAndroid : (uaAndroid ? "Android " + uaAndroid : "Versão não informada");
      const knownNames: Record<string, string> = {
        "2405CPCFBG": "POCO Pad",
        "SM-A105M": "Samsung Galaxy A10", "SM-A105F": "Samsung Galaxy A10",
        "SM-A105G": "Samsung Galaxy A10", "SM-A105FN": "Samsung Galaxy A10",
      };
      const suppliedName = cleanDeviceField(body.device_name, "", 100);
      const deviceName = valid(suppliedName) ? suppliedName : (knownNames[deviceModel.toUpperCase()] ?? deviceModel);
      const installationIdRaw = cleanDeviceField(body.device_installation_id, "", 80);
      let installationId = /^[a-f0-9-]{36}$/i.test(installationIdRaw) ? installationIdRaw : null;
      if (!installationId && userAgent) {
        const fingerprint = (await sha256("bombi-install:" + userAgent)).slice(0, 32);
        installationId = fingerprint.slice(0, 8) + "-" + fingerprint.slice(8, 12) + "-5" +
          fingerprint.slice(13, 16) + "-a" + fingerprint.slice(17, 20) + "-" + fingerprint.slice(20, 32);
      }
      const eventHeaders: Record<string, string> = { ...headers, Prefer: "return=minimal" };
      const eventResponse = await fetch(`${url}/rest/v1/bombi_beta_login_events`, {
        method: "POST",
        headers: eventHeaders,
        body: JSON.stringify({
          account_id: accountId,
          device_model: deviceModel,
          device_name: deviceName,
          android_version: androidVersion,
          device_installation_id: installationId,
        }),
      });
      if (!eventResponse.ok) throw new Error("Não foi possível registrar o acesso beta.");
      return json(200, {
        ok: true,
        token,
        expires_at: issued[0].expires_at,
        role: accounts[0].role ?? "beta",
        entitlements: accounts[0].entitlements ?? {},
      });
    }

    if (action === "validate") {
      const token = String(body.token ?? "");
      if (!/^[a-f0-9]{64}$/.test(token)) return json(401, { valid: false });
      const rows = await rpc("bombi_beta_validate_session", { p_token_hash: await sha256(token) });
      if (!Array.isArray(rows) || rows.length === 0 || rows[0].is_active !== true) {
        return json(401, { valid: false });
      }
      return json(200, { valid: true, expires_at: rows[0].expires_at, role: rows[0].role ?? "beta", entitlements: rows[0].entitlements ?? {} });
    }

    if (action === "logout") {
      const token = String(body.token ?? "");
      if (/^[a-f0-9]{64}$/.test(token)) {
        await rpc("bombi_beta_revoke_session", { p_token_hash: await sha256(token) });
      }
      return json(200, { ok: true });
    }



    if (action === "catalog-public-list") {
      const token = String(body.token ?? "");
      if (!/^[a-f0-9]{64}$/.test(token)) return json(401, { error: "Sessão inválida." });
      const sessions = await rpc("bombi_beta_validate_session", { p_token_hash: await sha256(token) });
      if (!Array.isArray(sessions) || sessions.length === 0 || sessions[0].is_active !== true) return json(401, { error: "Sessão inválida." });
      const headers: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json" };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
      const response = await fetch(`${url}/rest/v1/bombi_beta_catalog?select=id,kind,slug,title,description,asset_uri,sort_order&is_published=eq.true&order=sort_order.asc,title.asc`, { headers });
      const data = await response.json();
      if (!response.ok) throw new Error("Falha ao carregar catálogo público");
      return json(200, { items: data });
    }

    if (action === "catalog-list" || action === "catalog-save" || action === "catalog-delete") {
      const token = String(body.token ?? "");
      if (!/^[a-f0-9]{64}$/.test(token)) return json(401, { error: "Sessão inválida." });
      const sessions = await rpc("bombi_beta_validate_session", { p_token_hash: await sha256(token) });
      if (!Array.isArray(sessions) || sessions.length === 0 || sessions[0].role !== "creator_admin") {
        return json(403, { error: "Somente a conta Creator Admin pode gerenciar o catálogo." });
      }
      const headers: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json" };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
      if (action === "catalog-list") {
        const response = await fetch(`${url}/rest/v1/bombi_beta_catalog?select=*&order=sort_order.asc,created_at.asc`, { headers });
        const data = await response.json();
        if (!response.ok) throw new Error("Falha ao listar catálogo");
        return json(200, { items: data });
      }
      if (action === "catalog-save") {
        const kind = String(body.kind ?? "");
        const slug = String(body.slug ?? "").trim().toLowerCase();
        const title = String(body.title ?? "").trim();
        if (!["frame", "font", "accessory"].includes(kind) || !/^[a-z0-9_-]{3,48}$/.test(slug) || !title || title.length > 64) {
          return json(400, { error: "Confira tipo, identificador e nome (até 64 caracteres)." });
        }
        const item = {
          kind, slug, title,
          description: String(body.description ?? "").slice(0, 240),
          asset_uri: String(body.asset_uri ?? "").slice(0, 500),
          sort_order: Math.max(-9999, Math.min(9999, Number(body.sort_order ?? 0) || 0)),
          is_published: body.is_published === true,
          updated_at: new Date().toISOString()
        };
        const response = await fetch(`${url}/rest/v1/bombi_beta_catalog?on_conflict=slug`, {
          method: "POST",
          headers: { ...headers, Prefer: "resolution=merge-duplicates,return=representation" },
          body: JSON.stringify(item)
        });
        const data = await response.json();
        if (!response.ok) throw new Error("Falha ao salvar item");
        return json(200, { item: Array.isArray(data) ? data[0] : data });
      }
      const id = String(body.id ?? "");
      if (!/^[0-9a-f-]{36}$/i.test(id)) return json(400, { error: "Item inválido." });
      const response = await fetch(`${url}/rest/v1/bombi_beta_catalog?id=eq.${encodeURIComponent(id)}`, {
        method: "DELETE", headers: { ...headers, Prefer: "return=representation" }
      });
      if (!response.ok) throw new Error("Falha ao excluir item");
      return json(200, { ok: true });
    }

    if (action === "device-heartbeat") {
      const token = String(body.token ?? "");
      if (!/^[a-f0-9]{64}$/.test(token)) return json(401, { error: "Sessão inválida." });
      const sessions = await rpc("bombi_beta_validate_session", { p_token_hash: await sha256(token) });
      if (!Array.isArray(sessions) || sessions.length === 0 || sessions[0].is_active !== true) return json(401, { error: "Sessão inválida." });
      const installationId = String(body.device_installation_id ?? "").trim();
      if (!/^[a-f0-9-]{36}$/i.test(installationId)) return json(400, { error: "Identificador do dispositivo inválido." });
      const clean = (value: unknown, fallback: string, max: number) =>
        String(value ?? "").replace(/[\\x00-\\x1F\\x7F]/g, "").trim().slice(0, max) || fallback;
      const deviceModel = clean(body.device_model, "Desconhecido", 80);
      const deviceName = clean(body.device_name, deviceModel, 100);
      const androidVersion = clean(body.android_version, "Desconhecido", 40);
      const appVersion = clean(body.app_version, "Desconhecida", 40);
      const headers: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json", Prefer: "resolution=merge-duplicates,return=minimal" };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
      const now = new Date().toISOString();
      const response = await fetch(`${url}/rest/v1/bombi_beta_device_presence?on_conflict=account_id,device_installation_id`, {
        method: "POST", headers,
        body: JSON.stringify({
          account_id: sessions[0].account_id, device_installation_id: installationId,
          device_model: deviceModel, device_name: deviceName, android_version: androidVersion,
          app_version: appVersion, last_seen_at: now, updated_at: now
        })
      });
      if (!response.ok) throw new Error("Não foi possível atualizar a presença do dispositivo.");
      return json(200, { ok: true, last_seen_at: now });
    }

    if (action === "admin-usage") {
      if (!adminKey || req.headers.get("x-bombi-admin-key") !== adminKey) {
        return json(403, { error: "Ação administrativa não autorizada." });
      }
      const headers: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json" };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
      const response = await fetch(`${url}/rest/v1/bombi_beta_login_events?select=account_id,device_model,device_name,android_version,device_installation_id,logged_in_at,bombi_beta_accounts(username)&order=logged_in_at.desc&limit=10000`, { headers });
      const events = await response.json();
      if (!response.ok || !Array.isArray(events)) throw new Error("Falha ao consultar acessos beta.");
      const grouped = new Map<string, { username: string; login_count: number; last_access_at: string; devices: Map<string, { device_name: string; device_model: string; android_version: string; device_installation_id: string | null; login_count: number; last_access_at: string }> }>();
      for (const event of events) {
        const accountId = String(event.account_id);
        const username = String(event.bombi_beta_accounts?.username ?? "Conta");
        let item = grouped.get(accountId);
        if (!item) {
          item = { username, login_count: 0, last_access_at: String(event.logged_in_at), devices: new Map() };
          grouped.set(accountId, item);
        }
        item.login_count += 1;
        if (String(event.logged_in_at) > item.last_access_at) item.last_access_at = String(event.logged_in_at);
        const installationId = event.device_installation_id ? String(event.device_installation_id) : null;
        const deviceKey = installationId ?? `legacy:${String(event.device_name ?? event.device_model ?? "Desconhecido")}`;
        let device = item.devices.get(deviceKey);
        if (!device) {
          device = {
            device_name: String(event.device_name ?? event.device_model ?? "Desconhecido"),
            device_model: String(event.device_model ?? "Desconhecido"),
            android_version: String(event.android_version ?? "Desconhecido"),
            device_installation_id: installationId,
            login_count: 0,
            last_access_at: String(event.logged_in_at)
          };
          item.devices.set(deviceKey, device);
        }
        device.login_count += 1;
        if (String(event.logged_in_at) > device.last_access_at) device.last_access_at = String(event.logged_in_at);
      }
      return json(200, { accounts: Array.from(grouped.values()).map((item) => ({
        username: item.username,
        login_count: item.login_count,
        last_access_at: item.last_access_at,
        devices: Array.from(item.devices.values())
      })) });
    }

    if (action === "admin-create" || action === "admin-set-active") {
      if (!adminKey || req.headers.get("x-bombi-admin-key") !== adminKey) {
        return json(403, { error: "Ação administrativa não autorizada." });
      }
      const username = String(body.username ?? "").trim().toLowerCase();
      if (!/^[a-z0-9_.-]{3,32}$/.test(username)) return json(400, { error: "Nome de usuário inválido." });
      if (action === "admin-create") {
        const password = String(body.password ?? "");
        if (password.length < 8 || password.length > 128) {
          return json(400, { error: "A senha deve ter entre 8 e 128 caracteres." });
        }
        const accountId = await rpc("bombi_beta_create_account", { p_username: username, p_password: password });
        return json(200, { ok: true, account_id: accountId });
      }
      const active = body.active === true;
      const changed = await rpc("bombi_beta_set_active", { p_username: username, p_active: active });
      if (changed !== true) return json(404, { error: "Conta não encontrada." });
      return json(200, { ok: true, active });
    }

    return json(400, { error: "Ação desconhecida." });
  } catch (_error) {
    console.error("bombi-beta-auth processing error:", _error instanceof Error ? _error.message : String(_error));
    return json(400, { error: "Não foi possível processar a solicitação." });
  }
});