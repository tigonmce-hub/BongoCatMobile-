create table if not exists public.bombi_beta_google_links (
    google_sub text primary key,
    account_id uuid not null unique
        references public.bombi_beta_accounts(id) on delete cascade,
    email text,
    created_at timestamptz not null default now()
);

create index if not exists bombi_beta_google_links_account_id_idx
    on public.bombi_beta_google_links(account_id);

alter table public.bombi_beta_google_links enable row level security;

revoke all on table public.bombi_beta_google_links from anon, authenticated;
grant all on table public.bombi_beta_google_links to service_role;
