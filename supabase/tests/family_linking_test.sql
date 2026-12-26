-- Transactional integration tests. No fixtures survive rollback.
begin;
insert into auth.users (id,email) values
  ('00000000-0000-4000-8000-000000000a01','sideby-fixture-parent@example.invalid'),
  ('00000000-0000-4000-8000-000000000a02','sideby-fixture-child@example.invalid'),
  ('00000000-0000-4000-8000-000000000a03','sideby-fixture-outsider@example.invalid');

set local role authenticated;
do $test$
declare
 a uuid := '00000000-0000-4000-8000-000000000a01';
 b uuid := '00000000-0000-4000-8000-000000000a02';
 c uuid := '00000000-0000-4000-8000-000000000a03';
 code1 text; code2 text; link_id uuid; n integer;
begin
 -- 1: A can create and edit their own profile.
 perform set_config('request.jwt.claim.sub',a::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',a,'role','authenticated','is_anonymous',false)::text,true);
 insert into public.sideby_profiles (display_name,preferred_language,shared_phone)
   values ('Fixture Parent','te-IN','+919900000001');
 update public.sideby_profiles set display_name='Fixture Amma' where user_id=a;
 assert (select display_name from public.sideby_profiles where user_id=a)='Fixture Amma', '1 self profile update';

 -- 2: B can create a separate profile; unlinked A is hidden.
 perform set_config('request.jwt.claim.sub',b::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',false)::text,true);
 insert into public.sideby_profiles (display_name,preferred_language) values ('Fixture Child','en-IN');
 assert (select count(*) from public.sideby_profiles)=1, '2 unlinked profiles isolated';

 -- 3: C is separate. Direct link insertion denied.
 perform set_config('request.jwt.claim.sub',c::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',c,'role','authenticated','is_anonymous',false)::text,true);
 insert into public.sideby_profiles (display_name) values ('Fixture Outsider');
 begin
   insert into public.sideby_family_links (member_a,member_b) values(a,c);
   raise exception '3 direct insert incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 assert (select count(*) from public.sideby_profiles)=1, '3 outsider isolation';

 -- 4: invite created with correct shape and expiry.
 perform set_config('request.jwt.claim.sub',a::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',a,'role','authenticated','is_anonymous',false)::text,true);
 select x.invite_code into code1 from public.sideby_create_invite() x;
 assert code1 ~ '^[0-9a-f]{32}$', '4 code format';
 -- 5: self acceptance prohibited.
 begin
   perform public.sideby_accept_invite(code1);
   raise exception '5 self-accept incorrectly succeeded';
 exception when invalid_parameter_value then null;
 end;
 -- 6: generating a new code invalidates the previous one.
 select x.invite_code into code2 from public.sideby_create_invite() x;
 assert code1 <> code2, '6 fresh code';
 perform set_config('request.jwt.claim.sub',b::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',false)::text,true);
 begin
   perform public.sideby_accept_invite(code1);
   raise exception '6 stale invite incorrectly succeeded';
 exception when invalid_parameter_value then null;
 end;

 -- 7: valid link accepted; B can read only linked A and B.
 link_id := public.sideby_accept_invite(code2);
 assert link_id is not null, '7 valid invite';
 assert (select count(*) from public.sideby_family_links)=1, '7 new pair';
 assert (select count(*) from public.sideby_profiles)=2, '7 linked profiles only';
 assert (select shared_phone from public.sideby_profiles where user_id=a)='+919900000001', '7 optional shared phone';
 -- 8: used code fails; profile and links are not editable by other member.
 begin
   perform public.sideby_accept_invite(code2);
   raise exception '8 used invite incorrectly succeeded';
 exception when invalid_parameter_value then null;
 end;
 update public.sideby_profiles set display_name='wrong' where user_id=a;
 get diagnostics n = row_count;
 assert n=0, '8 peer update denied';
 begin
   delete from public.sideby_family_links where id=link_id;
   raise exception '8 direct delete incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;

 -- 9: A sees the link and B; C cannot see or remove it.
 perform set_config('request.jwt.claim.sub',a::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',a,'role','authenticated','is_anonymous',false)::text,true);
 assert (select count(*) from public.sideby_family_links)=1, '9 reciprocal link';
 assert (select count(*) from public.sideby_profiles)=2, '9 reciprocal profiles';
 begin
   perform token_hash from sideby_private.family_invites;
   raise exception '9 private invitation read incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 perform set_config('request.jwt.claim.sub',c::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',c,'role','authenticated','is_anonymous',false)::text,true);
 assert (select count(*) from public.sideby_family_links)=0, '9 outsider link hidden';
 assert (select count(*) from public.sideby_profiles)=1, '9 outsider profiles hidden';
 assert public.sideby_unlink(link_id)=false, '9 outsider cannot unlink';

 -- 10: B disconnects. Peer access disappears immediately.
 perform set_config('request.jwt.claim.sub',b::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',false)::text,true);
 assert public.sideby_unlink(link_id)=true, '10 participant unlinks';
 assert (select count(*) from public.sideby_family_links)=0, '10 link removed';
 assert (select count(*) from public.sideby_profiles)=1, '10 peer profile hidden';

 -- 11: A's revoked invite cannot be redeemed.
 perform set_config('request.jwt.claim.sub',a::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',a,'role','authenticated','is_anonymous',false)::text,true);
 select x.invite_code into code1 from public.sideby_create_invite() x;
 assert public.sideby_revoke_invite()=true, '11 owner revokes';
 perform set_config('request.jwt.claim.sub',b::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',false)::text,true);
 begin
   perform public.sideby_accept_invite(code1);
   raise exception '11 revoked invite incorrectly succeeded';
 exception when invalid_parameter_value then null;
 end;

 -- 12: anonymous Supabase Auth users cannot access the feature.
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',true)::text,true);
 assert (select count(*) from public.sideby_profiles)=0, '12 anonymous profiles blocked';
 begin
   perform public.sideby_create_invite();
   raise exception '12 anonymous invite incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
end
$test$;

reset role;
-- 13: expire a disposable test invitation on the server and reject it.
set local role authenticated;
select set_config('request.jwt.claim.sub','00000000-0000-4000-8000-000000000a01',true);
select set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000a01","role":"authenticated","is_anonymous":false}',true);
-- Keep the token only in transaction-local settings, never test output.
do $test$ begin
  perform set_config('sideby.test_invite', (select invite_code from public.sideby_create_invite()), true);
end $test$;
reset role;
update sideby_private.family_invites set expires_at=now()-interval '1 minute'
  where inviter_id='00000000-0000-4000-8000-000000000a01';
set local role authenticated;
do $test$ begin
  perform set_config('request.jwt.claim.sub','00000000-0000-4000-8000-000000000a02',true);
  perform set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000a02","role":"authenticated","is_anonymous":false}',true);
  begin
    perform public.sideby_accept_invite(current_setting('sideby.test_invite'));
    raise exception '13 expired invite incorrectly succeeded';
  exception when invalid_parameter_value then null;
  end;
end $test$;
reset role;

-- 14: signed-out API role has neither table nor RPC access.
set local role anon;
do $test$ begin
  begin
    perform user_id from public.sideby_profiles;
    raise exception '14 anon table read incorrectly succeeded';
  exception when insufficient_privilege then null;
  end;
  begin
    perform public.sideby_create_invite();
    raise exception '14 anon RPC incorrectly succeeded';
  exception when insufficient_privilege then null;
  end;
end $test$;
reset role;

rollback;
select 'PASS: 14 family-linking scenarios, fixtures rolled back' as result;
