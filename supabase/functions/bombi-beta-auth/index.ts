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

  try {
    const body = await req.json();
    const action = String(body.action ?? "");

    if (action === "login") {
      const username = String(body.username ?? "").trim().toLowerCase();
      const password = String(body.password ?? "");
      if (!/^[a-z0-9_.-]{3,32}$/.test(username) || password.length < 8 || password.length > 128) {
        return json(400, { error: "Usuário ou senha inválidos." });
      }
      const rows = await rpc("bombi_beta_verify_login", { p_username: username, p_password: password });
      if (!Array.isArray(rows) || rows.length === 0 || rows[0].is_active !== true) {
        return json(401, { error: "Acesso não autorizado. Confira os dados ou fale com quem liberou sua conta." });
      }
      const token = Array.from(crypto.getRandomValues(new Uint8Array(32)))
        .map((b) => b.toString(16).padStart(2, "0")).join("");
      const issued = await rpc("bombi_beta_issue_session", {
        p_username: username,
        p_token_hash: await sha256(token),
      });
      if (!Array.isArray(issued) || issued.length === 0) {
        return json(403, { error: "Esta conta não está autorizada." });
      }
      return json(200, { ok: true, token, expires_at: issued[0].expires_at, role: rows[0].role ?? "beta", entitlements: rows[0].entitlements ?? {} });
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
      if (!Array.isArray(sessions) || sessions.length === 0 || sessions[0].is_active !== true) {
        return json(401, { error: "Sua sessão beta expirou. Entre novamente." });
      }
      const headers: Record<string, string> = { apikey: serviceKey };
      if (!serviceKey.startsWith("sb_secret_")) headers.Authorization = `Bearer ${serviceKey}`;
      const response = await fetch(
        `${url}/rest/v1/bombi_beta_catalog?select=id,kind,slug,title,description,asset_uri,sort_order,is_published&is_published=eq.true&order=sort_order.asc,created_at.asc`,
        { headers }
      );
      const data = await response.json();
      if (!response.ok) throw new Error("Falha ao listar catálogo público");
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
    return json(400, { error: "Não foi possível processar a solicitação." });
  }
});