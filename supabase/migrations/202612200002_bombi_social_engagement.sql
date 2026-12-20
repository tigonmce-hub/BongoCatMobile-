
create table if not exists public.bombi_post_likes (
  post_id uuid not null references public.bombi_posts(id) on delete cascade,
  account_id uuid not null references public.bombi_beta_accounts(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key(post_id, account_id)
);
create table if not exists public.bombi_post_comments (
  id uuid primary key default gen_random_uuid(),
  post_id uuid not null references public.bombi_posts(id) on delete cascade,
  author_id uuid not null references public.bombi_beta_accounts(id) on delete cascade,
  content text not null check (char_length(content) between 1 and 300),
  created_at timestamptz not null default now()
);
alter table public.bombi_post_likes enable row level security;
alter table public.bombi_post_comments enable row level security;
revoke all on public.bombi_post_likes, public.bombi_post_comments from public, anon, authenticated;

-- Social profile lookup, post likes/comments, and enriched feed are exposed only through service-role RPCs.
-- Function definitions are maintained in the Supabase project migration history.
