-- =============================================================================
-- Bot Skins - Schema Supabase (Contas com aprovacao + Reports de Erro)
-- Cole este arquivo inteiro no SQL Editor do seu projeto Supabase e clique Run.
-- =============================================================================

-- 1. Tabela de perfis e controle de acesso (licenca / aprovacao manual)
create table if not exists public.profiles (
    id uuid primary key references auth.users(id) on delete cascade,
    email text not null,
    display_name text default 'Jogador',
    is_active boolean not null default false,
    plan text not null default 'padrao',
    app_version text,
    device_model text,
    last_seen_at timestamptz,
    created_at timestamptz not null default now()
);

-- 2. Tabela de reports de erro enviados pelos usuarios do app
create table if not exists public.bug_reports (
    id bigint generated always as identity primary key,
    user_id uuid references auth.users(id) on delete set null,
    user_email text,
    site text default 'Geral',
    description text not null,
    logs text,
    device_info text,
    app_version text,
    status text not null default 'aberto',
    created_at timestamptz not null default now()
);

-- 3. Trigger: cria automaticamente o profile (is_active = false) quando alguem se cadastra
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    insert into public.profiles (id, email, display_name, is_active)
    values (
        new.id,
        coalesce(new.email, ''),
        coalesce(new.raw_user_meta_data ->> 'display_name', split_part(coalesce(new.email, 'Jogador'), '@', 1)),
        false
    )
    on conflict (id) do nothing;
    return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
    after insert on auth.users
    for each row execute procedure public.handle_new_user();

-- 4. Protecao: impede que o proprio usuario altere is_active ou plan pela API
create or replace function public.protect_profile_admin_fields()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    if auth.role() = 'authenticated' then
        new.is_active := old.is_active;
        new.plan := old.plan;
        new.email := old.email;
    end if;
    return new;
end;
$$;

revoke execute on function public.handle_new_user() from public, anon, authenticated;
revoke execute on function public.protect_profile_admin_fields() from public, anon, authenticated;

create index if not exists idx_bug_reports_user_id on public.bug_reports (user_id);
create index if not exists idx_bug_reports_created_at on public.bug_reports (created_at desc);

drop trigger if exists trg_protect_profile_admin_fields on public.profiles;
create trigger trg_protect_profile_admin_fields
    before update on public.profiles
    for each row execute procedure public.protect_profile_admin_fields();

-- 5. Permissoes e Row Level Security (RLS)
grant usage on schema public to authenticated;
grant select, update on public.profiles to authenticated;
grant select, insert, update on public.bug_reports to authenticated;
grant usage, select on all sequences in schema public to authenticated;

alter table public.profiles enable row level security;
alter table public.bug_reports enable row level security;

-- Policies para profiles: usuario so ve e atualiza o proprio perfil
drop policy if exists "Usuario ve proprio perfil" on public.profiles;
create policy "Usuario ve proprio perfil"
    on public.profiles for select
    to authenticated
    using (auth.uid() = id);

drop policy if exists "Usuario atualiza telemetria do proprio perfil" on public.profiles;
create policy "Usuario atualiza telemetria do proprio perfil"
    on public.profiles for update
    to authenticated
    using (auth.uid() = id)
    with check (auth.uid() = id);

-- Policies para bug_reports: usuario cria e consulta apenas os proprios reports
drop policy if exists "Usuario envia proprio report" on public.bug_reports;
create policy "Usuario envia proprio report"
    on public.bug_reports for insert
    to authenticated
    with check (auth.uid() = user_id);

drop policy if exists "Usuario ve proprios reports" on public.bug_reports;
create policy "Usuario ve proprios reports"
    on public.bug_reports for select
    to authenticated
    using (auth.uid() = user_id);
