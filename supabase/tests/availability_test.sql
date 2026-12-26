-- Transactional checks for availability and call requests.
begin;
insert into auth.users (id,email) values
  ('00000000-0000-4000-8000-000000000b01','sideby-availability-parent@example.invalid'),
  ('00000000-0000-4000-8000-000000000b02','sideby-availability-child@example.invalid'),
  ('00000000-0000-4000-8000-000000000b03','sideby-availability-outsider@example.invalid');
insert into public.sideby_profiles(user_id,display_name) values
 ('00000000-0000-4000-8000-000000000b01','Fixture Parent'),
 ('00000000-0000-4000-8000-000000000b02','Fixture Child'),
 ('00000000-0000-4000-8000-000000000b03','Fixture Outsider');
insert into public.sideby_family_links(id,member_a,member_b) values
 ('00000000-0000-4000-8000-000000000b10','00000000-0000-4000-8000-000000000b01','00000000-0000-4000-8000-000000000b02');
set local role authenticated;
do $test$
declare
 a uuid := '00000000-0000-4000-8000-000000000b01';
 b uuid := '00000000-0000-4000-8000-000000000b02';
 c uuid := '00000000-0000-4000-8000-000000000b03';
 l uuid := '00000000-0000-4000-8000-000000000b10';
 r uuid; r2 uuid; expiry timestamptz;
begin
 -- 1: Parent explicitly sets available status for 30 minutes.
 perform set_config('request.jwt.claim.sub',a::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',a,'role','authenticated','is_anonymous',false)::text,true);
 expiry := public.sideby_set_availability(l,30);
 assert expiry=now()+interval '30 minutes', '1 server expiry';
 assert (select count(*) from public.sideby_availability where user_id=a)=1, '1 own availability';
 -- 2: Unsupported duration rejected.
 begin
   perform public.sideby_set_availability(l,9999);
   raise exception '2 invalid duration incorrectly succeeded';
 exception when invalid_parameter_value then null;
 end;
 -- 3: Child can see parent and set own independently.
 perform set_config('request.jwt.claim.sub',b::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',false)::text,true);
 assert (select available_until from public.sideby_availability where user_id=a)=expiry, '3 linked read';
 perform public.sideby_set_availability(l,15);
 assert (select count(*) from public.sideby_availability)=2, '3 separate status';
 -- 4: Direct writes are denied, preventing forged availability.
 begin
   update public.sideby_availability set available_until=now() where user_id=a;
   raise exception '4 direct update incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 -- 5: Child clears only their availability.
 assert public.sideby_set_availability(l,0) is null, '5 cleared';
 assert (select count(*) from public.sideby_availability)=1, '5 other availability retained';

 -- 6: Request created with the derived recipient; duplicate tap reuses ID.
 r := public.sideby_request_call(l);
 assert r is not null, '6 request created';
 assert public.sideby_request_call(l)=r, '6 duplicate idempotent';
 assert (select recipient_id from public.sideby_call_requests where id=r)=a, '6 recipient derived';
 assert (select sender_id from public.sideby_call_requests where id=r)=b, '6 sender derived';
 -- 7: Sender cannot accept their own request.
 begin
   perform public.sideby_respond_call(r,'accepted');
   raise exception '7 sender accepted incorrectly';
 exception when insufficient_privilege then null;
 end;
 -- 8: Outsider cannot read or act.
 perform set_config('request.jwt.claim.sub',c::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',c,'role','authenticated','is_anonymous',false)::text,true);
 assert (select count(*) from public.sideby_availability)=0, '8 status hidden';
 assert (select count(*) from public.sideby_call_requests)=0, '8 requests hidden';
 begin
   perform public.sideby_set_availability(l,30);
   raise exception '8 outsider status write incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 begin
   perform public.sideby_request_call(l);
   raise exception '8 outsider request incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 begin
   perform public.sideby_respond_call(r,'accepted');
   raise exception '8 outsider response incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;

 -- 9: Parent sees child request, cannot cancel it, can accept.
 perform set_config('request.jwt.claim.sub',a::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',a,'role','authenticated','is_anonymous',false)::text,true);
 assert (select count(*) from public.sideby_call_requests where id=r)=1, '9 recipient read';
 begin
   perform public.sideby_respond_call(r,'cancelled');
   raise exception '9 recipient cancellation incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 assert public.sideby_respond_call(r,'accepted')='accepted', '9 recipient acceptance';
 assert public.sideby_respond_call(r,'declined')='accepted','9 terminal status immutable';
 -- 10: Parent can initiate a separate request and cancel.
 r2:=public.sideby_request_call(l);
 assert public.sideby_respond_call(r2,'cancelled')='cancelled','10 own cancellation';

 -- 11: Child can't immediately spam another request; no direct status update.
 perform set_config('request.jwt.claim.sub',b::text,true);
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',false)::text,true);
 begin
   perform public.sideby_request_call(l);
   raise exception '11 cooldown incorrectly bypassed';
 exception when invalid_parameter_value then null;
 end;
 begin
   update public.sideby_call_requests set status='accepted' where id=r2;
   raise exception '11 direct update incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 -- 12: anonymous auth user can't read or invoke.
 perform set_config('request.jwt.claims',json_build_object('sub',b,'role','authenticated','is_anonymous',true)::text,true);
 assert (select count(*) from public.sideby_availability)=0, '12 anonymous status denied';
 assert (select count(*) from public.sideby_call_requests)=0, '12 anonymous requests denied';
 begin
   perform public.sideby_request_call(l);
   raise exception '12 anonymous request incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
end $test$;
reset role;

-- 13: Expired requests cannot be accepted.
insert into public.sideby_call_requests(id,link_id,sender_id,recipient_id,created_at,expires_at) values
 ('00000000-0000-4000-8000-000000000b20','00000000-0000-4000-8000-000000000b10',
  '00000000-0000-4000-8000-000000000b02','00000000-0000-4000-8000-000000000b01',now()-interval '25 hours',now()-interval '1 hour');
set local role authenticated;
do $test$
begin
 perform set_config('request.jwt.claim.sub','00000000-0000-4000-8000-000000000b01',true);
 perform set_config('request.jwt.claims','{"sub":"00000000-0000-4000-8000-000000000b01","role":"authenticated","is_anonymous":false}',true);
 assert public.sideby_respond_call('00000000-0000-4000-8000-000000000b20','accepted')='expired','13 expiry';
 -- 14: Unlink removes pair-scoped availability and call requests.
 assert public.sideby_unlink('00000000-0000-4000-8000-000000000b10')=true,'14 unlink';
 assert (select count(*) from public.sideby_availability)=0,'14 hidden availability';
 assert (select count(*) from public.sideby_call_requests)=0,'14 hidden requests';
end $test$;
reset role;
do $test$
begin
 assert (select count(*) from public.sideby_availability)=0,'14 cascade availability';
 assert (select count(*) from public.sideby_call_requests)=0,'14 cascade requests';
end $test$;
-- 15: signed-out role has no read/write entry points.
set local role anon;
do $test$
begin
 begin
   perform link_id from public.sideby_availability;
   raise exception '15 anon read incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
 begin
   perform public.sideby_request_call('00000000-0000-4000-8000-000000000b10');
   raise exception '15 anon request incorrectly succeeded';
 exception when insufficient_privilege then null;
 end;
end $test$;
reset role;
rollback;
select 'PASS: 15 availability and call request scenarios, fixtures rolled back' as result;
