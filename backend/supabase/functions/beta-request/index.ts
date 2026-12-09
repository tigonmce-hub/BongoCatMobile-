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
    const body = await req.json();
    const username = String(body.username ?? "").trim();
    const contactEmail = String(body.contact_email ?? "").trim().slice(0, 254);
    const message = String(body.message ?? "").trim().slice(0, 1000);

    if (!/^[a-zA-Z0-9_.-]{3,24}$/.test(username)) {
      return reply(400, { error: "Escolha um nome de usuário de 3 a 24 caracteres." });
    }
    if (contactEmail && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(contactEmail)) {
      return reply(400, { error: "E-mail de contato inválido." });
    }

    const admin = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
      { auth: { persistSession: false } }
    );
    const { error } = await admin.from("beta_requests").insert({
      username, contact_email: contactEmail || null, message: message || null
    });
    if (error) return reply(500, { error: "Não foi possível registrar a solicitação." });
    return reply(201, { ok: true, message: "Solicitação enviada para análise." });
  } catch {
    return reply(400, { error: "Solicitação inválida." });
  }
});
