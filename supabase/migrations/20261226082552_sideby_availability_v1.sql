-- Sideby voluntary availability and call requests.
begin;
create table public.sideby_availability (
  link_id uuid not null references public.sideby_family_links(id) on delete cascade,
  user_id uuid not null references public.sideby_profiles(user_id) on delete cascade,
  available_until timestamptz not null,
  updated_at timestamptz not null default now(),
  primary key(link_id,user_id)
);
create index sideby_availability_user_idx on public.sideby_availability(user_id);

create table public.sideby_call_requests (
  id uuid primary key default gen_random_uuid(),
  link_id uuid not null references public.sideby_family_links(id) on delete cascade,
  sender_id uuid not null references public.sideby_profiles(user_id) on delete cascade,
  recipient_id uuid not null references public.sideby_profiles(user_id) on delete cascade,
  status text not null default 'pending' check(status in ('pending','accepted','declined','cancelled','expired')),
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default now()+interval '24 hours',
  responded_at timestamptz,
  check (sender_id <> recipient_id),
  check ((status = 'pending' and responded_at is null) or (status <> 'pending' and responded_at is not null))
);
create index sideby_call_requests_link_created_idx on public.sideby_call_requests(link_id,created_at desc);
create index sideby_call_requests_sender_idx on public.sideby_call_requests(sender_id);
create index sideby_call_requests_recipient_idx on public.sideby_call_requests(recipient_id);
create unique index sideby_one_pending_request_idx on public.sideby_call_requests(link_id,sender_id)
  where status = 'pending';

alter table public.sideby_availability enable row level security;
alter table public.sideby_call_requests enable row level security;
revoke all on public.sideby_availability, public.sideby_call_requests from public, anon, authenticated;
grant select on public.sideby_availability, public.sideby_call_requests to authenticated;

create policy sideby_availability_read_link on public.sideby_availability
for select to authenticated using (
  coalesce((select auth.jwt())->>'is_anonymous','false') <> 'true'
  and exists (
    select 1 from public.sideby_family_links l
    where l.id = sideby_availability.link_id and ((select auth.uid())=l.member_a or (select auth.uid())=l.member_b)
  )
);
create policy sideby_call_requests_read_link on public.sideby_call_requests
for select to authenticated using (
  coalesce((select auth.jwt())->>'is_anonymous','false') <> 'true'
  and exists (
    select 1 from public.sideby_family_links l
    where l.id = sideby_call_requests.link_id and ((select auth.uid())=l.member_a or (select auth.uid())=l.member_b)
  )
);

-- Only a participant can write, using their own identity rather than a supplied user ID.
-- A row lock serializes requests for the same pair and blocks unlink during a write.
create function sideby_private.set_availability(p_link_id uuid,p_minutes integer)
returns timestamptz
language plpgsql security definer set search_path=''
as $$
declare
  v_user uuid := sideby_private.require_account();
  v_until timestamptz;
begin
  if p_minutes is null or p_minutes not in (0,15,30,60,120) then
    raise exception 'Choose 0, 15, 30, 60 or 120 minutes' using errcode='22023';
  end if;
  perform 1 from public.sideby_family_links l where l.id=p_link_id
    and (l.member_a=v_user or l.member_b=v_user) for share;
  if not found then
    raise exception 'Family link unavailable' using errcode='42501';
  end if;
  if p_minutes=0 then
    delete from public.sideby_availability a where a.link_id=p_link_id and a.user_id=v_user;
    return null;
  end if;
  v_until := now()+make_interval(mins=>p_minutes);
  insert into public.sideby_availability (link_id,user_id,available_until,updated_at)
    values(p_link_id,v_user,v_until,now())
    on conflict(link_id,user_id) do update set available_until=excluded.available_until,updated_at=excluded.updated_at;
  return v_until;
end
$$;

create function sideby_private.request_call(p_link_id uuid)
returns uuid
language plpgsql security definer set search_path=''
as $$
declare
  v_user uuid := sideby_private.require_account();
  v_other uuid;
  v_id uuid;
begin
  select case when l.member_a=v_user then l.member_b else l.member_a end
    into v_other from public.sideby_family_links l where l.id=p_link_id
    and (l.member_a=v_user or l.member_b=v_user) for update;
  if not found then
    raise exception 'Family link unavailable' using errcode='42501';
  end if;
  update public.sideby_call_requests r set status='expired',responded_at=now()
    where r.link_id=p_link_id and r.status='pending' and r.expires_at<=now();
  select r.id into v_id from public.sideby_call_requests r
    where r.link_id=p_link_id and r.sender_id=v_user and r.status='pending';
  if v_id is not null then return v_id; end if;
  if exists (select 1 from public.sideby_call_requests r
    where r.link_id=p_link_id and r.sender_id=v_user and r.created_at>now()-interval '5 minutes') then
    raise exception 'Please wait before sending another call request' using errcode='22023';
  end if;
  insert into public.sideby_call_requests(link_id,sender_id,recipient_id)
    values(p_link_id,v_user,v_other) returning id into v_id;
  return v_id;
end
$$;

create function sideby_private.respond_call(p_request_id uuid,p_action text)
returns text
language plpgsql security definer set search_path=''
as $$
declare
  v_user uuid := sideby_private.require_account();
  v_row public.sideby_call_requests%rowtype;
  v_link uuid;
begin
  if p_action is null or p_action not in ('accepted','declined','cancelled') then
    raise exception 'Invalid action' using errcode='22023';
  end if;
  -- Acquire the same locks in the same order as request_call.
  select r.link_id into v_link from public.sideby_call_requests r
    where r.id=p_request_id and (r.sender_id=v_user or r.recipient_id=v_user);
  if not found then raise exception 'Call request unavailable' using errcode='42501'; end if;
  perform 1 from public.sideby_family_links l where l.id=v_link
    and (l.member_a=v_user or l.member_b=v_user) for update;
  if not found then raise exception 'Family link unavailable' using errcode='42501'; end if;
  select r.* into v_row from public.sideby_call_requests r
    where r.id=p_request_id for update;
  if not found then raise exception 'Call request unavailable' using errcode='42501'; end if;
  if (p_action='cancelled' and v_row.sender_id<>v_user) or
     (p_action in ('accepted','declined') and v_row.recipient_id<>v_user) then
    raise exception 'Action not permitted' using errcode='42501';
  end if;
  if v_row.status<>'pending' then return v_row.status; end if;
  if v_row.expires_at<=now() then
    update public.sideby_call_requests set status='expired',responded_at=now() where id=p_request_id;
    return 'expired';
  end if;
  update public.sideby_call_requests set status=p_action,responded_at=now() where id=p_request_id;
  return p_action;
end
$$;

revoke all on function sideby_private.set_availability(uuid,integer), sideby_private.request_call(uuid),
   sideby_private.respond_call(uuid,text) from public,anon,authenticated;
grant execute on function sideby_private.set_availability(uuid,integer), sideby_private.request_call(uuid),
   sideby_private.respond_call(uuid,text) to authenticated;

create function public.sideby_set_availability(p_link_id uuid,p_minutes integer) returns timestamptz
language sql security invoker set search_path=''
as $$ select sideby_private.set_availability(p_link_id,p_minutes) $$;
create function public.sideby_request_call(p_link_id uuid) returns uuid
language sql security invoker set search_path=''
as $$ select sideby_private.request_call(p_link_id) $$;
create function public.sideby_respond_call(p_request_id uuid,p_action text) returns text
language sql security invoker set search_path=''
as $$ select sideby_private.respond_call(p_request_id,p_action) $$;
revoke all on function public.sideby_set_availability(uuid,integer), public.sideby_request_call(uuid),
   public.sideby_respond_call(uuid,text) from public,anon,authenticated;
grant execute on function public.sideby_set_availability(uuid,integer), public.sideby_request_call(uuid),
   public.sideby_respond_call(uuid,text) to authenticated;

commit;
