-- Install the forward migration over rows that were valid under its predecessor.
\set alice '10000000-0000-0000-0000-000000000001'
\set bob   '10000000-0000-0000-0000-000000000002'
\set carol '10000000-0000-0000-0000-000000000003'
\set toy   '10000000-0000-0000-0000-000000000004'

insert into auth.users (id) values (:'alice'), (:'bob'), (:'carol');
insert into public.owners (owner_id, secret_hash, claimed_at) values
  (:'alice', sha256('LEGACYCODEFORTESTS01'), '2026-01-01'),
  (:'carol', sha256('LEGACYCODEFORTESTS02'), null);
insert into public.owner_links (auth_id, owner_id) values
  (:'alice', :'alice'), (:'bob', :'alice'), (:'carol', :'carol');
insert into public.toys (id, user_id, title, author, path)
  values (:'toy', :'alice', repeat(' ', 48) || 'Orbit', 'Drawing credit', :'alice' || '/' || :'toy' || '.json');
insert into public.toy_reports (toy_id, reporter_id, reason) values
  (:'toy', :'bob', 'Broken' || repeat(' ', 280)), (:'toy', :'carol', E'\t');

\i :migration

do $$
declare
  alice uuid := '10000000-0000-0000-0000-000000000001';
  carol uuid := '10000000-0000-0000-0000-000000000003';
begin
  if exists (select 1 from public.owner_links where owner_id = alice)
     or not exists (select 1 from public.owners where owner_id = alice and claimed_at = '2026-01-01' and secret_hash = sha256('LEGACYCODEFORTESTS01'))
     or not exists (select 1 from public.owner_links where auth_id = carol and owner_id = carol) then
    raise exception 'ambiguous links were not revoked safely';
  end if;
  if not exists (select 1 from public.toys where user_id = alice and title = 'Orbit' and author = 'Drawing credit')
     or not exists (select 1 from public.toy_reports where reason = 'Broken')
     or not exists (select 1 from public.toy_reports where reporter_id = carol and reason = 'No reason supplied') then
    raise exception 'legacy content was not preserved and bounded';
  end if;
  begin
    insert into public.owner_links (auth_id, owner_id) values (alice, carol);
    raise exception 'a second account was allowed to link to one owner';
  exception when unique_violation then null;
  end;
end;
$$;

delete from public.toys where id = :'toy';
delete from public.owners where owner_id in (:'alice', :'carol');
delete from auth.users where id in (:'alice', :'bob', :'carol');
