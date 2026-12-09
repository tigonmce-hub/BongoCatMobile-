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
    const authHeader = req.headers.get("Authorization") ?? "";
    if (!authHeader.startsWith("Bearer ")) return reply(401, { error: "Sessão administrativa necessária." });
    const url = Deno.env.get("SUPABASE_URL")!;
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const admin = createClient(url, serviceKey, { auth: { persistSession: false } });
    const token = authHeader.slice(7);
    const { data: callerData, error: callerError } = await admin.auth.getUser(token);
    if (callerError || !callerData.user) return reply(401, { error: "Sessão inválida." });
    const { data: callerProfile } = await admin.from("profiles")
      .select("role, is_active").eq("id", callerData.user.id).maybeSingle();
    if (!callerProfile || callerProfile.role !== "admin" || !callerProfile.is_active) {
      return reply(403, { error: "Somente administradores autorizados podem executar esta ação." });
    }
    const body = await req.json();
    const action = String(body.action ?? "");

    if (action === "list") {
      const { data, error } = await admin.from("profiles")
        .select("id, username, role, is_active, created_at").order("created_at", { ascending: false });
      if (error) return reply(500, { error: "Falha ao listar usuários." });
      return reply(200, { users: data });
    }
    if (action === "requests") {
      const { data, error } = await admin.from("beta_requests")
        .select("id, username, contact_email, message, status, created_at")
        .order("created_at", { ascending: false }).limit(200);
      if (error) return reply(500, { error: "Falha ao listar solicitações." });
      return reply(200, { requests: data });
    }
    if (action === "review_request") {
      const requestId = String(body.request_id ?? "");
      const status = String(body.status ?? "");
      if (!requestId || !["approved", "rejected"].includes(status)) {
        return reply(400, { error: "Informe request_id e status approved ou rejected." });
      }
      const { error } = await admin.from("beta_requests").update({
        status, reviewed_at: new Date().toISOString(), reviewed_by: callerData.user.id
      }).eq("id", requestId).eq("status", "pending");
      if (error) return reply(500, { error: "Falha ao revisar solicitação." });
      return reply(200, { ok: true, note: "A aprovação registra o pedido; crie a conta beta separadamente com a ação create." });
    }
    if (action === "create") {
      const username = String(body.username ?? "").trim().toLowerCase();
      const password = body.password;
      if (!/^[a-z0-9_.-]{3,24}$/.test(username) ||
          typeof password !== "string" || password.length < 10 || password.length > 128) {
        return reply(400, { error: "Nome de usuário inválido ou senha com menos de 10 caracteres." });
      }
      const email = username + "@accounts.bombi.app";
      const { data: created, error: createError } = await admin.auth.admin.createUser({
        email, password, email_confirm: true, user_metadata: { bombi_username: username }
      });
      if (createError || !created.user) return reply(409, { error: "Não foi possível criar o usuário. Talvez o nome já esteja em uso." });
      const { error: profileError } = await admin.from("profiles").insert({
        id: created.user.id, username, role: "user", is_active: true, created_by: callerData.user.id
      });
      if (profileError) {
        await admin.auth.admin.deleteUser(created.user.id);
        return reply(500, { error: "Falha ao salvar o perfil; a conta foi cancelada." });
      }
      return reply(201, { ok: true, user: { id: created.user.id, username, role: "user", is_active: true } });
    }
    if (action === "set_active") {
      const userId = String(body.user_id ?? "");
      const active = body.active;
      if (!userId || typeof active !== "boolean") return reply(400, { error: "Informe user_id e active." });
      if (userId === callerData.user.id && !active) return reply(400, { error: "Você não pode bloquear sua própria conta administrativa." });
      const { data: target } = await admin.from("profiles").select("role").eq("id", userId).maybeSingle();
      if (!target || target.role !== "user") return reply(404, { error: "Usuário beta não encontrado." });
      const { error } = await admin.from("profiles").update({ is_active: active }).eq("id", userId);
      if (error) return reply(500, { error: "Falha ao atualizar o acesso." });
      const { error: banError } = await admin.auth.admin.updateUserById(userId, {
        ban_duration: active ? "none" : "876000h"
      });
      if (banError) return reply(500, { error: "Status atualizado, mas não foi possível sincronizar o bloqueio de autenticação." });
      return reply(200, { ok: true });
    }
    if (action === "delete") {
      const userId = String(body.user_id ?? "");
      if (!userId || userId === callerData.user.id) return reply(400, { error: "ID inválido." });
      const { data: target } = await admin.from("profiles").select("role").eq("id", userId).maybeSingle();
      if (!target || target.role !== "user") return reply(404, { error: "Usuário beta não encontrado." });
      const { error } = await admin.auth.admin.deleteUser(userId);
      if (error) return reply(500, { error: "Falha ao remover usuário." });
      return reply(200, { ok: true });
    }
    return reply(400, { error: "Ação desconhecida." });
  } catch {
    return reply(400, { error: "Não foi possível processar a operação." });
  }
});
