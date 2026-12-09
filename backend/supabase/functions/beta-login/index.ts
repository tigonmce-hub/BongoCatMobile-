import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

function reply(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), { status, headers: cors });
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return reply(405, { error: "Método não permitido." });

  try {
    const { username, password } = await req.json();
    const cleanUsername = String(username ?? "").trim().toLowerCase();
    if (!/^[a-z0-9_.-]{3,24}$/.test(cleanUsername) ||
        typeof password !== "string" || password.length < 8 || password.length > 128) {
      return reply(400, { error: "Usuário ou senha inválidos." });
    }

    const url = Deno.env.get("SUPABASE_URL")!;
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const admin = createClient(url, serviceKey, { auth: { persistSession: false } });
    const { data: profile, error: profileError } = await admin
      .from("profiles")
      .select("id, is_active")
      .eq("username", cleanUsername)
      .maybeSingle();

    if (profileError || !profile || !profile.is_active) {
      return reply(401, { error: "Acesso não autorizado. Verifique suas credenciais ou solicite acesso beta." });
    }

    const { data: userData, error: userError } = await admin.auth.admin.getUserById(profile.id);
    const email = userData.user?.email;
    if (userError || !email) return reply(401, { error: "Acesso não autorizado." });

    const client = createClient(url, anonKey, { auth: { persistSession: false } });
    const { data, error } = await client.auth.signInWithPassword({ email, password });
    if (error || !data.session) return reply(401, { error: "Acesso não autorizado. Verifique suas credenciais." });

    return reply(200, {
      access_token: data.session.access_token,
      refresh_token: data.session.refresh_token,
      token_type: data.session.token_type,
      expires_in: data.session.expires_in,
      expires_at: data.session.expires_at,
      user: { id: data.user.id, username: cleanUsername, role: "user" }
    });
  } catch {
    return reply(400, { error: "Não foi possível processar o login." });
  }
});
