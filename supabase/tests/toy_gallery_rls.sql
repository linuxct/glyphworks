-- Gallery policy checks. Run with the rest of the SQL suite using
-- PGDATABASE=<fresh disposable database> bash supabase/tests/run.sh.

begin;

create schema test;
grant usage on schema test to anon, authenticated;

create function test.act_as(uid uuid) returns void language plpgsql as $$
begin perform set_config('request.jwt.claim.sub', coalesce(uid::text, ''), false); end $$;

-- Runs [stmt] and demands it fails with exactly [expected]. A statement that succeeds fails the test.
create function test.expect_fail(stmt text, expected text, label text) returns void language plpgsql as $$
declare ok boolean := false;
begin
  begin
    execute stmt;
    ok := true;
  exception when others then
    if sqlstate <> expected then
      raise exception 'TEST FAILED (%): expected %, got % (%)', label, expected, sqlstate, sqlerrm;
    end if;
  end;
  if ok then raise exception 'TEST FAILED (%): statement succeeded but should have failed with %', label, expected; end if;
end $$;

create function test.expect_count(stmt text, expected bigint, label text) returns void language plpgsql as $$
declare n bigint;
begin
  execute 'select count(*) from (' || stmt || ') q' into n;
  if n <> expected then raise exception 'TEST FAILED (%): expected % rows, got %', label, expected, n; end if;
end $$;

grant execute on all functions in schema test to anon, authenticated;

-- fixtures (as the table owner)
insert into storage.buckets (id, name, public, file_size_limit) values ('community-files', 'community-files', false, 5120);
insert into storage.buckets (id, name) values ('other', 'other');
insert into auth.users (id) values
  ('00000000-0000-0000-0000-00000000000a'),
  ('00000000-0000-0000-0000-00000000000b');

-- Both test people shared before owners existed, so each owner id is their account id (the migration's
-- own rule for them). Everything below that compares "your own" now goes through that link.
insert into public.owners (owner_id, secret_hash) values
  ('00000000-0000-0000-0000-00000000000a', sha256(convert_to('AAAAAAAAAAAAAAAAAAAAAAAA', 'UTF8'))),
  ('00000000-0000-0000-0000-00000000000b', sha256(convert_to('BBBBBBBBBBBBBBBBBBBBBBBB', 'UTF8')));
insert into public.owner_links (auth_id, owner_id) values
  ('00000000-0000-0000-0000-00000000000a', '00000000-0000-0000-0000-00000000000a'),
  ('00000000-0000-0000-0000-00000000000b', '00000000-0000-0000-0000-00000000000b');

-- a file name for user A or B, numbered
create function test.file(owner_letter text, n int) returns text language sql immutable as $$
  select '00000000-0000-0000-0000-00000000000' || owner_letter || '/' || '11111111-1111-1111-1111-' || lpad(n::text, 12, '0') || '.json'
$$;
create function test.fileid(n int) returns uuid language sql immutable as $$
  select ('11111111-1111-1111-1111-' || lpad(n::text, 12, '0'))::uuid
$$;
grant execute on function test.file(text, int), test.fileid(int) to anon, authenticated;

-- ===== anonymous visitors =====
set local role anon;
select test.act_as(null);
select test.expect_count($$select 1 from storage.objects where bucket_id = 'community-files'$$, 0, 'anon can read an empty bucket');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 1))$$, '42501', 'anon cannot upload');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(1), 'x', test.file('a', 1))$$, '42501', 'anon cannot list a toy');
select test.expect_fail($$delete from public.toys$$, '42501', 'anon cannot delete a listing');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (gen_random_uuid(), 'x')$$, '42501', 'anon cannot report');
select test.expect_fail($$select 1 from public.toy_reports$$, '42501', 'anon cannot read reports');
select test.expect_count($$select 1 from public.toys$$, 0, 'anon can browse');
reset role;

-- ===== uploading files =====
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000a');
insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 1));
select test.expect_count($$select 1 from storage.objects where name = test.file('a', 1)$$, 1, 'upload to your own folder');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', test.file('b', 2))$$, '42501', 'cannot upload into someone else''s folder');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', 'notes.txt')$$, '42501', 'a file with the wrong name is refused');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 3) || '.exe')$$, '42501', 'a file with the wrong extension is refused');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', '00000000-0000-0000-0000-00000000000a/x/y.json')$$, '42501', 'nested or odd paths are refused');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('other', test.file('a', 4))$$, '42501', 'no other bucket is writable');
select test.expect_fail($$update storage.objects set name = test.file('a', 9) where name = test.file('a', 1)$$, '42501', 'an owner cannot rename its file even inside its folder');

-- five a day: A has one, so four more fit and the sixth does not
insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 5)), ('community-files', test.file('a', 6)), ('community-files', test.file('a', 7)), ('community-files', test.file('a', 8));
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 9))$$, '42501', 'sixth file in 24h refused');
insert into storage.objects (bucket_id, name, metadata) values ('community-files', test.file('a', 1), '{"version": 2}')
  on conflict (bucket_id, name) do update set metadata = excluded.metadata;
select test.expect_count($$select 1 from storage.objects where name = test.file('a', 1) and metadata = '{"version": 2}'::jsonb$$, 1, 'replacing at the same path is allowed even at the limit');
select test.act_as('00000000-0000-0000-0000-00000000000b');
insert into storage.objects (bucket_id, name) values ('community-files', test.file('b', 20));
reset role;
-- the window rolls: age A's files past 24 hours and A can upload again
update storage.objects set created_at = now() - interval '25 hours' where name like '00000000-0000-0000-0000-00000000000a/%';
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000a');
insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 10));

-- everyone can read every file
select test.act_as(null);
reset role; set local role anon;
select test.expect_count($$select 1 from storage.objects where bucket_id = 'community-files'$$, 7, 'anon reads all toy files');
-- with no delete policy for anon, a delete does not fail: it just finds nothing it may delete
delete from storage.objects;
select test.expect_count($$select 1 from storage.objects where bucket_id = 'community-files'$$, 7, 'anon cannot delete files');
reset role;

-- ===== listing a toy =====
-- (A's old files are aged, so the row limit is tested on its own below)
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000a');
insert into public.toys (id, title, author, path) values (test.fileid(1), 'Dino', 'a', test.file('a', 1));
select test.expect_count($$select 1 from public.toys where user_id = '00000000-0000-0000-0000-00000000000a'$$, 1, 'listing is stored under the caller');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(99), 'x', test.file('a', 99))$$, '42501', 'cannot list a file that is not there');
select test.expect_fail($$insert into public.toys (id, title, path, user_id) values (test.fileid(5), 'x', test.file('a', 5), '00000000-0000-0000-0000-00000000000b')$$, '42501', 'cannot set user_id');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(6), 'x', test.file('a', 7))$$, '23514', 'a path that is not <user>/<id>.json is refused');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(20), 'x', test.file('b', 20))$$, '23514', 'cannot list someone else''s file as yours');
select test.expect_fail($$insert into public.toys (id, title, path, created_at) values (test.fileid(7), 'x', test.file('a', 7), now() + interval '1 year')$$, '42501', 'cannot set created_at');
select test.expect_fail($$insert into public.toys (id, title, path, kind) values (test.fileid(5), 'x', test.file('a', 5), 'junk')$$, '23514', 'an unknown kind is refused');
select test.expect_fail($$insert into public.toys (id, title, path, kind) values (test.fileid(5), 'x', test.file('a', 5), '')$$, '23514', 'an empty kind is refused');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(5), '', test.file('a', 5))$$, '23514', 'empty title refused');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(5), '   ', test.file('a', 5))$$, '23514', 'blank title refused');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(5), repeat('t', 49), test.file('a', 5))$$, '23514', 'long title refused');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(5), ' ' || repeat('t', 48), test.file('a', 5))$$, '23514', 'title padding counts towards 48');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(5), E'\t', test.file('a', 5))$$, '23514', 'whitespace-only title refused');
select test.expect_fail($$insert into public.toys (id, title, author, path) values (test.fileid(5), 'x', repeat('a', 65), test.file('a', 5))$$, '23514', 'long author refused');
insert into public.toys (id, title, path) values (test.fileid(5), ' ' || repeat('t', 47), test.file('a', 5));
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(5), 'again', test.file('a', 5))$$, '23505', 'a file is listed once');

-- ===== five listings a day =====
insert into public.toys (id, title, path, kind) values (test.fileid(6), 'Three', test.file('a', 6), 'animation'), (test.fileid(7), 'Four', test.file('a', 7), 'toy'), (test.fileid(8), 'Five', test.file('a', 8), 'animation');
select test.expect_count($$select 1 from public.toys where kind = 'animation'$$, 2, 'animations are told apart from toys');
select test.expect_count($$select 1 from public.toys where title = 'Dino' and kind = 'toy'$$, 1, 'a toy listed without a kind is a toy');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(10), 'Six', test.file('a', 10))$$, 'P0001', 'sixth listing in 24h refused');
select test.act_as('00000000-0000-0000-0000-00000000000b');
insert into public.toys (id, title, path) values (test.fileid(20), 'B toy', test.file('b', 20));
reset role;
update public.toys set created_at = now() - interval '25 hours' where user_id = '00000000-0000-0000-0000-00000000000a';
-- The public byline identifies the publisher, never the artwork credit.
set local role anon;
select test.expect_count($$select 1 from public.toys_feed where id = test.fileid(1) and author = ''$$, 1, 'an unnamed publisher has a blank byline');
reset role;
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000a');
insert into public.toys (id, title, path) values (test.fileid(10), 'Back again', test.file('a', 10));
select public.set_username('DinoMaker');
select test.act_as('00000000-0000-0000-0000-00000000000b');
select test.expect_fail($$select public.set_username('dinomaker')$$, '23505', 'a publishing name cannot be reused with different case');
reset role; set local role anon;
select test.expect_count($$select 1 from public.toys_feed where id = test.fileid(1) and author = 'DinoMaker'$$, 1, 'an existing listing shows the registered name to visitors');
reset role; set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000a');

-- ===== reading, updating, deleting =====
select test.expect_count('select 1 from public.toys', 7, 'signed-in users see everyone''s toys');
-- ===== replacing your own, and only your own =====
select test.expect_count($$select 1 from public.update_toy(test.fileid(1), 'Dino 2', 'ann')$$, 1, 'you can retitle your own listing');
select test.expect_count($$select 1 from public.toys where title = 'Dino 2' and author = 'ann'$$, 1, 'and it stuck');
select test.expect_count($$select 1 from public.update_toy(test.fileid(20), 'hacked', 'x')$$, 0, 'you cannot retitle someone else''s listing');
select test.expect_count($$select 1 from public.toys where title = 'hacked'$$, 0, 'and nothing changed');
select test.expect_count($$select 1 from public.update_toy(gen_random_uuid(), 'x', 'y')$$, 0, 'a listing that is not there is just not found');
select test.expect_fail($$select * from public.update_toy(test.fileid(1), repeat('t', 49), 'x')$$, '23514', 'an over-long title is still refused');
select test.expect_fail($$update public.toys set path = test.file('a', 5) where id = test.fileid(1)$$, '42501', 'a listing cannot be pointed at another file');
select test.expect_fail($$update public.toys set kind = 'animation' where id = test.fileid(1)$$, '42501', 'a listing cannot change kind');
select test.expect_fail($$update public.toys set user_id = '00000000-0000-0000-0000-00000000000b' where id = test.fileid(1)$$, '42501', 'a listing cannot be given away');
select test.expect_fail($$update public.toys set created_at = now() + interval '1 year' where id = test.fileid(1)$$, '42501', 'created_at is never yours');
update storage.objects set metadata = '{"version": 3}' where name = test.file('a', 1);
select test.expect_count($$select 1 from storage.objects where name = test.file('a', 1) and metadata = '{"version": 3}'::jsonb$$, 1, 'an owner can replace its file');
update storage.objects set metadata = '{"version": 3}' where name = test.file('b', 20);
select test.expect_count($$select 1 from storage.objects where name = test.file('b', 20) and metadata is null$$, 1, 'another owner cannot replace the file');
delete from public.toys where title = 'B toy';          -- B's, as A: matches nothing
select test.expect_count($$select 1 from public.toys where title = 'B toy'$$, 1, 'cannot delete someone else''s listing');
delete from public.toys where title = 'Back again';
select test.expect_count($$select 1 from public.toys where title = 'Back again'$$, 0, 'can delete your own listing');
delete from storage.objects where name = test.file('b', 20);   -- B's file, as A: matches nothing
select test.expect_count($$select 1 from storage.objects where name = test.file('b', 20)$$, 1, 'cannot delete someone else''s file');
delete from storage.objects where name = test.file('a', 10);
select test.expect_count($$select 1 from storage.objects where name = test.file('a', 10)$$, 0, 'can delete your own file');
reset role;

-- ===== reporting =====
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000b');
insert into public.toy_reports (toy_id, reason) values (test.fileid(1), repeat('r', 279) || ' ');
select test.expect_count('select 1 from public.toy_reports', 1, 'reporter sees own report');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (test.fileid(1), 'again')$$, '23505', 'one report per toy per user');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (gen_random_uuid(), 'x')$$, '23503', 'cannot report a toy that does not exist');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (test.fileid(5), '')$$, '23514', 'empty reason refused');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (test.fileid(5), repeat('r', 281))$$, '23514', 'long reason refused');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (test.fileid(5), repeat('r', 280) || ' ')$$, '23514', 'reason padding counts towards 280');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason) values (test.fileid(5), E'\n\t')$$, '23514', 'whitespace-only reason refused');
select test.expect_fail($$insert into public.toy_reports (toy_id, reason, reporter_id) values (test.fileid(5), 'x', '00000000-0000-0000-0000-00000000000a')$$, '42501', 'cannot report as someone else');
select test.expect_fail($$update public.toy_reports set reason = 'x'$$, '42501', 'reports cannot be edited');
select test.expect_fail($$delete from public.toy_reports$$, '42501', 'reports cannot be deleted by users');
select test.act_as('00000000-0000-0000-0000-00000000000a');
select test.expect_count('select 1 from public.toy_reports', 0, 'a toy''s owner cannot read reports about it');
reset role;

-- deleting a listing takes its reports with it
delete from public.toys where id = test.fileid(1);
select test.expect_count('select 1 from public.toy_reports', 0, 'reports follow their toy');

-- ===== recovering ownership with the code =====
reset role;
insert into auth.users (id) values ('00000000-0000-0000-0000-00000000000c'), ('00000000-0000-0000-0000-00000000000d');
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000c');
select test.expect_count($$select 1 where public.my_owner() is null$$, 1, 'a fresh account owns nothing');
select test.expect_fail($$select public.claim_owner('WRONGWRONGWRONGWRONGWRONG')$$, 'P0001', 'a wrong code is refused');
select test.expect_fail($$select public.claim_owner('')$$, 'P0001', 'an empty code is refused');
select test.expect_fail($$select public.register_owner('SHORT')$$, '22023', 'a short code cannot register');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 90))$$, '42501', 'an unlinked account cannot write into an owner''s folder');
select test.expect_fail($$insert into public.toys (id, title, path) values (test.fileid(90), 'x', test.file('a', 90))$$, '42501', 'nor list as one');

-- the code AAAA... belongs to owner a: claiming it moves a's toys to account c
select test.expect_count($$select 1 where public.claim_owner('aaaa-aaaa-aaaa-aaaa-aaaa-aaaa') = '00000000-0000-0000-0000-00000000000a'$$, 1, 'the right code gives the owner back (dashes and case do not matter)');
select test.expect_count($$select 1 where public.my_owner() = '00000000-0000-0000-0000-00000000000a'$$, 1, 'the new account is now linked');
select test.expect_count($$select 1 where public.claim_owner('AAAAAAAAAAAAAAAAAAAAAAAA') = public.my_owner()$$, 1, 'the successful claimant can retry without waiting a week');
insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 91));
insert into public.toys (id, title, path) values (test.fileid(91), 'Recovered', test.file('a', 91));
select test.expect_count($$select 1 from public.toys where id = test.fileid(91) and user_id = '00000000-0000-0000-0000-00000000000a'$$, 1, 'it can share as the recovered owner');
select test.expect_count($$select 1 from public.update_toy(test.fileid(91), 'Renamed', 'c')$$, 1, 'and replace');
delete from public.toys where id = test.fileid(91);
select test.expect_count($$select 1 from public.toys where id = test.fileid(91)$$, 0, 'and delete');

select test.act_as('00000000-0000-0000-0000-00000000000a');
select test.expect_count($$select 1 where public.my_owner() is null$$, 1, 'the old account stopped being the owner');
select test.expect_fail($$insert into storage.objects (bucket_id, name) values ('community-files', test.file('a', 92))$$, '42501', 'so it can no longer write there');
select test.expect_count($$select 1 from public.update_toy(test.fileid(5), 'not mine', 'x')$$, 0, 'or change an existing listing');

select test.act_as('00000000-0000-0000-0000-00000000000d');
select test.expect_fail($$select public.claim_owner('AAAAAAAAAAAAAAAAAAAAAAAA')$$, 'P0001', 'a second recovery within a week is refused');
reset role;
update public.owners set claimed_at = now() - interval '8 days' where owner_id = '00000000-0000-0000-0000-00000000000a';
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000d');
select test.expect_count($$select 1 where public.claim_owner('AAAAAAAAAAAAAAAAAAAAAAAA') = '00000000-0000-0000-0000-00000000000a'$$, 1, 'after a week it can move again');

-- registering: a new account gets a new owner, and a retry with the same code changes nothing
reset role;
insert into auth.users (id) values ('00000000-0000-0000-0000-00000000000e');
set local role authenticated;
select test.act_as('00000000-0000-0000-0000-00000000000e');
select public.register_owner('ZZZZ-ZZZZ-ZZZZ-ZZZZ-ZZZZ-ZZZZ');
select test.expect_count($$select 1 where public.my_owner() is not null$$, 1, 'registering links the account');
select test.expect_count($$select 1 where public.register_owner('zzzzzzzzzzzzzzzzzzzzzzzz') = public.my_owner()$$, 1, 'the same code again is the same owner');
select test.expect_fail($$select public.register_owner('YYYYYYYYYYYYYYYYYYYYYYYY')$$, 'P0001', 'a different code cannot replace it');
reset role;
select test.expect_count($$select 1 from public.owners where secret_hash = sha256(convert_to('ZZZZZZZZZZZZZZZZZZZZZZZZ', 'UTF8'))$$, 1, 'only the hash is stored');
set local role authenticated;
select test.expect_fail($$select 1 from public.owners$$, '42501', 'nobody can read the owners table');
select test.expect_fail($$select 1 from public.owner_links$$, '42501', 'nor the links');
reset role;

select 'ALL PASSED' as result;
rollback;
