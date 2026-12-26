-- Sideby family linking v1. Apply once to the dedicated SARVAM HACK project.
-- Profiles and pair links are exposed; invitation material is private.
begin;

create schema sideby_private;
revoke all on schema sideby_private from public, anon, authenticated;
grant usage on schema sideby_private to authenticated;

create table public.sideby_profiles (
  user_id uuid primary key default auth.uid() references auth.users(id) on delete cascade,
  display_name text not null check (char_length(btrim(display_name)) between 1 and 80),
  preferred_language text not null default 'te-IN' check (preferred_language ~ '^[a-z]{2,3}(-[A-Z]{2})?$'),
  shared_phone text check (shared_phone ~ '^\+[1-9][0-9]{6,14}$'),
  created_at timestamptz not null default now()
);
create table public.sideby_family_links (
  id uuid primary key default gen_random_uuid(),
  member_a uuid not null references public.sideby_profiles(user_id) on delete cascade,
  member_b uuid not null references public.sideby_profiles(user_id) on delete cascade,
  created_at timestamptz not null default now(),
  constraint sideby_ordered_distinct_members check (member_a < member_b),
  unique (member_a, member_b)
);
create index sideby_family_links_member_b_idx on public.sideby_family_links(member_b);

create table sideby_private.family_invites (
  inviter_id uuid primary key references public.sideby_profiles(user_id) on delete cascade,
  token_hash bytea not null unique,
  expires_at timestamptz not null,
  created_at timestamptz not null default now()
);

alter table public.sideby_profiles enable row level security;
alter table public.sideby_family_links enable row level security;
alter table sideby_private.family_invites enable row level security;

revoke all on table public.sideby_profiles, public.sideby_family_links, sideby_private.family_invites from public, anon, authenticated;
grant select on table public.sideby_profiles, public.sideby_family_links to authenticated;
grant insert (user_id, display_name, preferred_language, shared_phone)
  on public.sideby_profiles to authenticated;
grant update (display_name, preferred_language, shared_phone)
  on public.sideby_profiles to authenticated;

create policy sideby_links_read_participant on public.sideby_family_links
  for select to authenticated
  using (
    coalesce((select auth.jwt())->>'is_anonymous', 'false') <> 'true'
    and ((select auth.uid()) = member_a or (select auth.uid()) = member_b)
  );

create policy sideby_profiles_read_self_or_linked on public.sideby_profiles
  for select to authenticated
  using (
    coalesce((select auth.jwt())->>'is_anonymous', 'false') <> 'true'
    and (
      user_id = (select auth.uid())
      or exists (
        select 1 from public.sideby_family_links as l
        where (l.member_a = (select auth.uid()) and l.member_b = sideby_profiles.user_id)
           or (l.member_b = (select auth.uid()) and l.member_a = sideby_profiles.user_id)
      )
    )
  );
create policy sideby_profiles_insert_self on public.sideby_profiles
  for insert to authenticated
  with check (
    user_id = (select auth.uid())
    and coalesce((select auth.jwt())->>'is_anonymous', 'false') <> 'true'
  );
create policy sideby_profiles_update_self on public.sideby_profiles
  for update to authenticated
  using (
    user_id = (select auth.uid())
    and coalesce((select auth.jwt())->>'is_anonymous', 'false') <> 'true'
  )
  with check (
    user_id = (select auth.uid())
    and coalesce((select auth.jwt())->>'is_anonymous', 'false') <> 'true'
  );

-- Internal functions elevate only the specific linking operation.
-- They derive identity from the caller's verified JWT and have a fixed search path.
create function sideby_private.require_account() returns uuid
language plpgsql stable security invoker set search_path = ''
as $$
declare v_user uuid := auth.uid();
begin
  if v_user is null or coalesce(auth.jwt()->>'is_anonymous', 'false') = 'true' then
    raise exception 'Sign in with a permanent account first' using errcode = '42501';
  end if;
  return v_user;
end
$$;

create function sideby_private.create_invite()
returns table (invite_code text, expires_at timestamptz)
language plpgsql security definer set search_path = ''
as $$
declare
  v_user uuid := sideby_private.require_account();
  v_code text := replace(gen_random_uuid()::text, '-', '');
  v_expiry timestamptz := now() + interval '24 hours';
begin
  if not exists (select 1 from public.sideby_profiles p where p.user_id = v_user) then
    raise exception 'Create your profile first' using errcode = '22023';
  end if;
  insert into sideby_private.family_invites as i (inviter_id, token_hash, expires_at)
  values (v_user, sha256(convert_to(v_code, 'UTF8')), v_expiry)
  on conflict (inviter_id) do update
    set token_hash = excluded.token_hash,
        expires_at = excluded.expires_at,
        created_at = now();
  return query select v_code, v_expiry;
end
$$;

create function sideby_private.accept_invite(p_invite_code text)
returns uuid
language plpgsql security definer set search_path = ''
as $$
declare
  v_user uuid := sideby_private.require_account();
  v_code text := lower(btrim(coalesce(p_invite_code, '')));
  v_inviter uuid;
  v_a uuid;
  v_b uuid;
  v_link_id uuid;
begin
  if not exists (select 1 from public.sideby_profiles p where p.user_id = v_user) then
    raise exception 'Create your profile first' using errcode = '22023';
  end if;
  if v_code !~ '^[0-9a-f]{32}$' then
    raise exception 'Invalid or expired invitation' using errcode = '22023';
  end if;
  select i.inviter_id into v_inviter
    from sideby_private.family_invites i
    where i.token_hash = sha256(convert_to(v_code, 'UTF8')) and i.expires_at > now()
    for update;
  if v_inviter is null or v_inviter = v_user then
    raise exception 'Invalid or expired invitation' using errcode = '22023';
  end if;
  v_a := least(v_inviter, v_user);
  v_b := greatest(v_inviter, v_user);
  insert into public.sideby_family_links as l (member_a, member_b)
    values (v_a, v_b)
    on conflict (member_a, member_b) do nothing
    returning l.id into v_link_id;
  if v_link_id is null then
    select l.id into v_link_id from public.sideby_family_links l
      where l.member_a = v_a and l.member_b = v_b;
  end if;
  delete from sideby_private.family_invites i where i.inviter_id = v_inviter;
  return v_link_id;
end
$$;

create function sideby_private.revoke_invite() returns boolean
language plpgsql security definer set search_path = ''
as $$
declare v_user uuid := sideby_private.require_account();
begin
  delete from sideby_private.family_invites i where i.inviter_id = v_user;
  return found;
end
$$;

create function sideby_private.unlink(p_link_id uuid) returns boolean
language plpgsql security definer set search_path = ''
as $$
declare v_user uuid := sideby_private.require_account();
begin
  delete from public.sideby_family_links l
    where l.id = p_link_id and (l.member_a = v_user or l.member_b = v_user);
  return found;
end
$$;

revoke all on all functions in schema sideby_private from public, anon, authenticated;
grant execute on function sideby_private.require_account(), sideby_private.create_invite(),
  sideby_private.accept_invite(text), sideby_private.revoke_invite(),
  sideby_private.unlink(uuid) to authenticated;

-- Public RPC wrappers use the caller's privileges. Internal schema is not exposed.
create function public.sideby_create_invite()
returns table (invite_code text, expires_at timestamptz)
language sql security invoker set search_path = ''
as $$ select * from sideby_private.create_invite() $$;
create function public.sideby_accept_invite(p_invite_code text) returns uuid
language sql security invoker set search_path = ''
as $$ select sideby_private.accept_invite(p_invite_code) $$;
create function public.sideby_revoke_invite() returns boolean
language sql security invoker set search_path = ''
as $$ select sideby_private.revoke_invite() $$;
create function public.sideby_unlink(p_link_id uuid) returns boolean
language sql security invoker set search_path = ''
as $$ select sideby_private.unlink(p_link_id) $$;

revoke all on function public.sideby_create_invite(), public.sideby_accept_invite(text),
  public.sideby_revoke_invite(), public.sideby_unlink(uuid) from public, anon, authenticated;
grant execute on function public.sideby_create_invite(), public.sideby_accept_invite(text),
  public.sideby_revoke_invite(), public.sideby_unlink(uuid) to authenticated;

commit;
