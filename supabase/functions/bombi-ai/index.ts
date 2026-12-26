import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};
function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), { status, headers: cors });
}
const recent = new Map<string, number[]>();

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json(405, { error: "Método não permitido." });

  const auth = req.headers.get("Authorization") ?? "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!/^[a-f0-9]{64}$/.test(token)) return json(401, { error: "Entre na sua conta beta para usar o Bombi." });

  let secretMap: Record<string, string> = {};
  try { secretMap = JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") ?? "{}"); } catch { /* fallback */ }
  const serviceKey = secretMap.default ?? Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  if (!serviceKey || !supabaseUrl) return json(503, { error: "Serviço do Bombi indisponível." });

  const rpcHeaders: Record<string, string> = { apikey: serviceKey, "Content-Type": "application/json" };
  if (!serviceKey.startsWith("sb_secret_")) rpcHeaders.Authorization = `Bearer ${serviceKey}`;
  async function rpc(name: string, args: Record<string, unknown>) {
    const response = await fetch(`${supabaseUrl}/rest/v1/rpc/${name}`, {
      method: "POST", headers: rpcHeaders, body: JSON.stringify(args),
    });
    const raw = await response.text();
    if (!response.ok) throw new Error(`RPC ${name} failed: ${response.status} ${raw.slice(0, 300)}`);
    return raw ? JSON.parse(raw) : null;
  }

  try {
    const validation = await fetch(`${supabaseUrl}/rest/v1/rpc/bombi_beta_validate_session`, {
      method: "POST", headers: rpcHeaders,
      body: JSON.stringify({ p_token_hash: await sha256(token) }),
    });
    if (!validation.ok) return json(503, { error: "Não foi possível validar sua sessão beta." });
    const sessions = await validation.json();
    if (!Array.isArray(sessions) || sessions.length === 0 || sessions[0].is_active !== true) {
      return json(401, { error: "Sua sessão beta expirou. Entre novamente." });
    }
    const tokenHash = await sha256(token);
    const body = await req.json();
    const action = String(body.action ?? "chat");

    if (action === "status") {
      return json(200, {
        ok: true,
        provider: "OpenRouter",
        ai_configured: Boolean(Deno.env.get("OPENROUTER_API_KEY")),
      });
    }

    async function signedAvatar(path: string | null) {
      if (!path) return null;
      const signed = await fetch(`${supabaseUrl}/storage/v1/object/sign/bombi-avatars/${path}`, {
        method: "POST", headers: rpcHeaders, body: JSON.stringify({ expiresIn: 3600 }),
      });
      if (!signed.ok) return null;
      const data = await signed.json();
      const value = String(data.signedURL ?? data.signedUrl ?? "");
      return value.startsWith("http") ? value : value ? `${supabaseUrl}/storage/v1${value.startsWith("/") ? "" : "/"}${value}` : null;
    }
    if (action === "profile_get") {
      const profile = await rpc("bombi_ai_get_profile", { p_token_hash: tokenHash });
      profile.avatar_url = await signedAvatar(profile.avatar_path ?? null);
      return json(200, { profile });
    }
    if (action === "profile_save") {
      const name = String(body.name ?? "").trim().slice(0, 24);
      const bio = String(body.bio ?? "").trim().slice(0, 100);
      if (!name) return json(400, { error: "Escolha um nome para o perfil." });
      const profile = await rpc("bombi_ai_save_profile", { p_token_hash: tokenHash, p_name: name, p_bio: bio });
      profile.avatar_url = await signedAvatar(profile.avatar_path ?? null);
      return json(200, { profile });
    }
    if (action === "profile_avatar_save") {
      const encoded = String(body.image_base64 ?? "");
      if (!encoded || encoded.length > 1400000) return json(400, { error: "A imagem precisa ser menor que 1 MB." });
      const mime = String(body.mime_type ?? "image/jpeg");
      if (!["image/jpeg","image/png","image/webp"].includes(mime)) return json(400, { error: "Formato de imagem não permitido." });
      let bytes: Uint8Array;
      try { bytes = Uint8Array.from(atob(encoded), c => c.charCodeAt(0)); } catch { return json(400, { error: "Imagem inválida." }); }
      if (bytes.length > 1048576) return json(400, { error: "A imagem precisa ser menor que 1 MB." });
      const accountId = String(sessions[0].account_id);
      const path = `${accountId}/avatar.jpg`;
      const upload = await fetch(`${supabaseUrl}/storage/v1/object/bombi-avatars/${path}`, {
        method: "PUT", headers: { ...rpcHeaders, "Content-Type": mime, "x-upsert": "true" }, body: bytes,
      });
      if (!upload.ok) {
        const detail = (await upload.text()).slice(0,180);
        console.error("Avatar upload failed:", upload.status, detail);
        return json(502, { error: "Não foi possível enviar a foto. Tente novamente." });
      }
      const profile = await rpc("bombi_ai_set_avatar_path", { p_token_hash: tokenHash, p_avatar_path: path });
      profile.avatar_url = await signedAvatar(path);
      return json(200, { profile });
    }
    if (action === "friend_add") return json(200, await rpc("bombi_social_add_friend", { p_token_hash: tokenHash, p_username: String(body.username ?? "") }));
    if (action === "friend_requests") return json(200, { requests: await rpc("bombi_social_requests", { p_token_hash: tokenHash }) });
    if (action === "friend_respond") return json(200, await rpc("bombi_social_respond_friend", { p_token_hash: tokenHash, p_request_id: String(body.request_id ?? ""), p_accept: body.accept === true }));
    if (action === "friends") return json(200, { friends: await rpc("bombi_social_friends", { p_token_hash: tokenHash }) });
    if (action === "post_create") return json(200, { post: await rpc("bombi_social_create_post", { p_token_hash: tokenHash, p_content: String(body.content ?? "") }) });
    if (action === "feed") return json(200, { posts: await rpc("bombi_social_feed", { p_token_hash: tokenHash }) });

    if (action === "public_profile") {
      const profile = await rpc("bombi_social_public_profile", { p_token_hash: tokenHash, p_username: String(body.username ?? "") });
      if (!profile) return json(404, { error: "Perfil não encontrado." });
      profile.avatar_url = await signedAvatar(profile.avatar_path ?? null);
      return json(200, { profile });
    }
    if (action === "post_like") {
      return json(200, await rpc("bombi_social_like_post", { p_token_hash: tokenHash, p_post_id: String(body.post_id ?? "") }));
    }
    if (action === "post_comment") {
      return json(200, { comment: await rpc("bombi_social_comment_post", { p_token_hash: tokenHash, p_post_id: String(body.post_id ?? ""), p_content: String(body.content ?? "") }) });
    }
    if (action === "post_comments") {
      return json(200, { comments: await rpc("bombi_social_post_comments", { p_token_hash: tokenHash, p_post_id: String(body.post_id ?? "") }) });
    }

    if (action === "block_user") return json(200, await rpc("bombi_social_block", { p_token_hash: tokenHash, p_username: String(body.username ?? "") }));
    if (action === "report_user") return json(200, await rpc("bombi_social_report", { p_token_hash: tokenHash, p_username: String(body.username ?? ""), p_reason: String(body.reason ?? "") }));
    if (action === "roulette") {
      const result = await rpc("bombi_ai_roll_daily", { p_token_hash: tokenHash });
      return json(200, result);
    }
    if (action !== "chat") return json(400, { error: "Ação desconhecida." });

    const openRouterKey = Deno.env.get("OPENROUTER_API_KEY");
    if (!openRouterKey) return json(503, { error: "Falta configurar OPENROUTER_API_KEY nos Secrets das Edge Functions do Supabase." });
    const now = Date.now();
    const recentCalls = (recent.get(tokenHash) ?? []).filter((time) => now - time < 60_000);
    if (recentCalls.length >= 12) return json(429, { error: "Você atingiu o limite temporário. Aguarde um minuto." });
    recentCalls.push(now);
    recent.set(tokenHash, recentCalls);

    const consumed = await rpc("bombi_ai_consume_message", { p_token_hash: tokenHash });
    if (!consumed?.ok) return json(402, { error: "Suas mensagens acabaram. Gire a roleta diária para ganhar mais." });
    let refunded = false;
    const refund = async () => {
      if (!refunded) { refunded = true; await rpc("bombi_ai_refund_message", { p_token_hash: tokenHash }); }
    };
    try {
      const message = String(body.message ?? "").trim().slice(0, 1500);
      if (!message) { await refund(); return json(400, { error: "Digite uma mensagem." }); }
      const history = Array.isArray(body.history) ? body.history.slice(-10).map((item: any) => ({
        role: item?.role === "assistant" ? "assistant" : "user",
        content: String(item?.content ?? "").slice(0, 1200),
      })) : [];
      const aiResponse = await fetch("https://openrouter.ai/api/v1/chat/completions", {
        method: "POST",
        headers: { Authorization: `Bearer ${openRouterKey}`, "Content-Type": "application/json", "HTTP-Referer": "https://bombi.app", "X-Title": "Bombi Cat Mobile" },
        body: JSON.stringify({
          model: "openrouter/free", max_tokens: 500,
          messages: [
            { role: "system", content: "Você é o Bombi AI, assistente exclusivo do aplicativo Bombi Cat Mobile. Responda em português brasileiro. Seu escopo é somente o aplicativo: perfil, nome, biografia, molduras, acessórios PNG, personalização do gato, teclado, mouse, skins, configurações, roleta e mensagens. Se perguntarem algo fora do app, explique educadamente que você só ajuda com o Bombi Cat Mobile. Não invente recursos nem diga que executou ações no aparelho. Nunca peça senhas, tokens ou dados pessoais." },
            ...history, { role: "user", content: message },
          ],
        }),
      });
      const rawAiBody = await aiResponse.text();
      let result: any = {};
      try { result = rawAiBody ? JSON.parse(rawAiBody) : {}; } catch { result = {}; }
      if (!aiResponse.ok) {
        const providerMessage = String(result?.error?.message ?? "").slice(0, 240);
        console.error("OpenRouter request failed:", aiResponse.status, providerMessage);
        await refund();
        let userMessage = "O OpenRouter recusou a solicitação (HTTP " + aiResponse.status + "). A mensagem foi devolvida ao seu saldo.";
        if (aiResponse.status === 401) userMessage = "A chave do OpenRouter foi recusada. Confira o secret OPENROUTER_API_KEY no Supabase.";
        else if (aiResponse.status === 429) userMessage = "O limite gratuito do OpenRouter foi atingido ou os provedores estão ocupados. Aguarde e tente novamente. Sua mensagem foi devolvida ao saldo.";
        else if (aiResponse.status === 403) userMessage = "O OpenRouter não autorizou esta solicitação. Confira as permissões da chave.";
        return json(502, { error: userMessage, provider_status: aiResponse.status });
      }
      const reply = result?.choices?.[0]?.message?.content;
      if (typeof reply !== "string" || !reply.trim()) { await refund(); return json(502, { error: "A IA retornou uma resposta vazia. A mensagem foi devolvida ao seu saldo." }); }
      const profile = await rpc("bombi_ai_get_profile", { p_token_hash: tokenHash });
      return json(200, { reply: reply.trim(), messages: profile.messages });
    } catch (error) {
      await refund();
      throw error;
    }
  } catch (error) {
    console.error("Bombi AI error:", error);
    return json(500, { error: "Erro ao processar sua solicitação. Tente novamente." });
  }
});

async function sha256(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest)).map((b) => b.toString(16).padStart(2, "0")).join("");
}
