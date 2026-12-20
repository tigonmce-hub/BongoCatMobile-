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
  const secretMap = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") ?? "{}");
  const serviceKey = secretMap.default ?? Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const url = Deno.env.get("SUPABASE_URL");
  if (!url || !serviceKey) return json(503, { error: "Serviço beta não configurado." });
  const adminKey = Deno.env.get("BOMBI_BETA_ADMIN_KEY");
  async function rpc(name: string, args: Record<string, unknown>) {
    const headers: Record<string, string> = {
      "apikey": serviceKey,
      "Content-Type": "application/json",
    };
    // New sb_secret keys must not be sent as a Bearer JWT.
    if (!serviceKey.startsWith("sb_secret_")) headers["Authorization"] = `Bearer ${serviceKey}`;
    const response = await fetch(`${url}/rest/v1/rpc/${name}`, {
      method: "POST",
      headers,
      body: JSON.stringify(args),
    });
    const text = await response.text();
    if (!response.ok) throw new Error(`RPC ${name} failed (${response.status}): ${text.slice(0, 300)}`);
    return text ? JSON.parse(text) : null;
  }
  try {
    const body = await req.json();
    const action = String(body.action ?? "");
    if (action === "login") {
      const username = String(body.username ?? "").trim().toLowerCase();
      const password = String(body.password ?? "");
      if (!/^[a-z0-9_.-]{3,32}$/.test(username) || password.length < 8 || password.length > 128) return json(400, { error: "Usuário ou senha inválidos." });
      const { data: rows, error } = await rpc("bombi_beta_verify_login", { p_username: username, p_password: password });
      if (error || !rows?.length || rows[0].is_active !== true) return json(401, { error: "Acesso não autorizado. Confira os dados ou fale com quem liberou sua conta." });
      const token = Array.from(crypto.getRandomValues(new Uint8Array(32))).map((b) => b.toString(16).padStart(2, "0")).join("");
      const { data: issued, error: issueError } = await rpc("bombi_beta_issue_session", { p_username: username, p_token_hash: await sha256(token) });
      if (issueError || !issued?.length) return json(403, { error: "Esta conta não está autorizada." });
      return json(200, { ok: true, token, expires_at: issued[0].expires_at });
    }
    if (action === "validate") {
      const token = String(body.token ?? "");
      if (!/^[a-f0-9]{64}$/.test(token)) return json(401, { valid: false });
      const { data, error } = await rpc("bombi_beta_validate_session", { p_token_hash: await sha256(token) });
      if (error || !data?.length || data[0].is_active !== true) return json(401, { valid: false });
      return json(200, { valid: true, expires_at: data[0].expires_at });
    }
    if (action === "logout") {
      const token = String(body.token ?? "");
      if (/^[a-f0-9]{64}$/.test(token)) await rpc("bombi_beta_revoke_session", { p_token_hash: await sha256(token) });
      return json(200, { ok: true });
    }
    if (action === "admin-create" || action === "admin-set-active") {
      if (!adminKey || req.headers.get("x-bombi-admin-key") !== adminKey) return json(403, { error: "Ação administrativa não autorizada." });
      const username = String(body.username ?? "").trim().toLowerCase();
      if (!/^[a-z0-9_.-]{3,32}$/.test(username)) return json(400, { error: "Nome de usuário inválido." });
      if (action === "admin-create") {
        const password = String(body.password ?? "");
        if (password.length < 8 || password.length > 128) return json(400, { error: "A senha deve ter entre 8 e 128 caracteres." });
        const { data, error } = await rpc("bombi_beta_create_account", { p_username: username, p_password: password });
        if (error) return json(409, { error: "Não foi possível criar a conta. O usuário pode já existir." });
        return json(200, { ok: true, account_id: data });
      }
      const active = body.active === true;
      const { data, error } = await rpc("bombi_beta_set_active", { p_username: username, p_active: active });
      if (error || data !== true) return json(404, { error: "Conta não encontrada." });
      return json(200, { ok: true, active });
    }
    return json(400, { error: "Ação desconhecida." });
  } catch (_error) {
    return json(400, { error: "Não foi possível processar a solicitação." });
  }
});