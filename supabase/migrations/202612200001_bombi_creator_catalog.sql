create table if not exists public.bombi_beta_catalog (
  id uuid primary key default gen_random_uuid(),
  kind text not null check (kind in ('frame','font','accessory')),
  slug text not null unique,
  title text not null,
  description text not null default '',
  asset_uri text not null default '',
  sort_order integer not null default 0,
  is_published boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
alter table public.bombi_beta_catalog enable row level security;
revoke all on public.bombi_beta_catalog from anon, authenticated, public;
