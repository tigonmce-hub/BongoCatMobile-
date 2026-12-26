DO $migration$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = 'public'
      AND table_name = 'bombi_ai_profiles'
      AND column_name = 'last_daily_roll'
  ) AND NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = 'public'
      AND table_name = 'bombi_ai_profiles'
      AND column_name = 'last_daily_reset'
  ) THEN
    ALTER TABLE public.bombi_ai_profiles RENAME COLUMN last_daily_roll TO last_daily_reset;
  END IF;
END
$migration$;

ALTER TABLE public.bombi_ai_profiles
  ALTER COLUMN messages_balance SET DEFAULT 10;

CREATE OR REPLACE FUNCTION public.bombi_ai_get_profile(p_token_hash text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public'
AS $function$
declare
  v_account_id uuid;
  v_username text;
  r public.bombi_ai_profiles;
  today_local date := (timezone('America/Bahia', now()))::date;
begin
  select s.account_id, a.username
    into v_account_id, v_username
  from public.bombi_beta_sessions s
  join public.bombi_beta_accounts a on a.id = s.account_id
  where s.token_hash = p_token_hash
    and s.expires_at > now()
    and a.is_active = true
  limit 1;

  if v_account_id is null then
    raise exception 'invalid session';
  end if;

  insert into public.bombi_ai_profiles(account_id)
  values (v_account_id)
  on conflict (account_id) do nothing;

  select * into r
  from public.bombi_ai_profiles
  where account_id = v_account_id
  for update;

  if r.last_daily_reset is distinct from today_local then
    update public.bombi_ai_profiles
    set messages_balance = 10,
        last_daily_reset = today_local,
        updated_at = now()
    where account_id = v_account_id;

    select * into r
    from public.bombi_ai_profiles
    where account_id = v_account_id;
  end if;

  return jsonb_build_object(
    'name', r.display_name,
    'username', v_username,
    'bio', r.bio,
    'messages', r.messages_balance,
    'daily_limit', 10,
    'last_reset', r.last_daily_reset,
    'next_reset_at', ((today_local + 1)::timestamp at time zone 'America/Bahia'),
    'cosmetics', r.cosmetics,
    'avatar_path', r.avatar_path,
    'posts_count', (select count(*) from public.bombi_posts where author_id = v_account_id),
    'friends_count', (
      select count(*) from public.bombi_friendships f
      where f.status = 'accepted'
        and (f.requester_id = v_account_id or f.addressee_id = v_account_id)
    )
  );
end
$function$;

CREATE OR REPLACE FUNCTION public.bombi_ai_consume_message(p_token_hash text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  v_account_id uuid;
  r public.bombi_ai_profiles;
  remaining integer;
  today_local date := (timezone('America/Bahia', now()))::date;
begin
  select s.account_id into v_account_id
  from public.bombi_beta_sessions s
  join public.bombi_beta_accounts a on a.id = s.account_id
  where s.token_hash = p_token_hash
    and s.expires_at > now()
    and a.is_active = true
  limit 1;

  if v_account_id is null then
    raise exception 'invalid session';
  end if;

  insert into public.bombi_ai_profiles(account_id)
  values (v_account_id)
  on conflict (account_id) do nothing;

  select * into r
  from public.bombi_ai_profiles
  where account_id = v_account_id
  for update;

  if r.last_daily_reset is distinct from today_local then
    update public.bombi_ai_profiles
    set messages_balance = 10,
        last_daily_reset = today_local,
        updated_at = now()
    where account_id = v_account_id;
  end if;

  update public.bombi_ai_profiles
  set messages_balance = messages_balance - 1,
      updated_at = now()
  where account_id = v_account_id
    and messages_balance > 0
  returning messages_balance into remaining;

  if remaining is null then
    return jsonb_build_object('ok', false, 'messages', 0, 'daily_limit', 10);
  end if;

  return jsonb_build_object('ok', true, 'messages', remaining, 'daily_limit', 10);
end
$function$;

CREATE OR REPLACE FUNCTION public.bombi_ai_refund_message(p_token_hash text)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  v_account_id uuid;
  today_local date := (timezone('America/Bahia', now()))::date;
begin
  select s.account_id into v_account_id
  from public.bombi_beta_sessions s
  join public.bombi_beta_accounts a on a.id = s.account_id
  where s.token_hash = p_token_hash
    and s.expires_at > now()
    and a.is_active = true
  limit 1;

  if v_account_id is not null then
    update public.bombi_ai_profiles
    set messages_balance = case
          when last_daily_reset is distinct from today_local then 10
          else messages_balance + 1
        end,
        last_daily_reset = today_local,
        updated_at = now()
    where account_id = v_account_id;
  end if;
end
$function$;
