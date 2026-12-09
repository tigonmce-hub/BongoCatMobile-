-- Bombi beta access schema
create extension if not exists pgcrypto;

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text not null unique,
  role text not null default 'user' check (role in ('user', 'admin')),
  is_active boolean not null default true,
  created_at timestamptz not null default now(),
  created_by uuid references auth.users(id) on delete set null,
  constraint profiles_username_format check (username ~ '^[a-zA-Z0-9_.-]{3,24}$')
);

create table if not exists public.beta_requests (
  id uuid primary key default gen_random_uuid(),
  username text not null,
  contact_email text,
  message text,
  status text not null default 'pending' check (status in ('pending', 'approved', 'rejected')),
  created_at timestamptz not null default now(),
  reviewed_at timestamptz,
  reviewed_by uuid references auth.users(id) on delete set null
);

create index if not exists beta_requests_status_created_idx
  on public.beta_requests(status, created_at desc);

alter table public.profiles enable row level security;
alter table public.beta_requests enable row level security;

-- No direct client access. Edge Functions use the server-side service role
-- after validating the caller or the public request payload.
revoke all on public.profiles from anon, authenticated;
revoke all on public.beta_requests from anon, authenticated;
grant usage on schema public to anon, authenticated;

comment on table public.profiles is 'Bombi beta identities and admin roles; access only through trusted Edge Functions.';
comment on table public.beta_requests is 'Public beta access requests; access only through trusted Edge Functions.';
