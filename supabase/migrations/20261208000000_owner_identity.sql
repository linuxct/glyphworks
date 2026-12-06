-- Ownership that survives losing the anonymous account.
--
-- Until now a toy belonged to the anonymous account that shared it, so clearing the app's data (which
-- makes a new anonymous account) orphaned everything. Now a toy belongs to an OWNER. The anonymous account
-- is only a login handle linked to that owner, and the link can be moved to a new account by whoever holds
-- the owner's recovery code.
--
--   * the phone makes a random recovery code the first time you share and keeps it; the server keeps only
--     a hash of it, in tables nobody can read through the API (no policy, no grant). The code is never put
--     in a toy file or a listing, because those are public.
--   * `register_owner` makes the owner and links this account to it. A person who shared before this
--     migration keeps the same id (their account id), so their files and listings stay theirs.
--   * `claim_owner` moves the link to the calling account when the code matches, once a week at most.
--
-- Run after 20261204, 06 and 07. It can be run again. Row-level security and the storage policies below
-- now compare against the owner, not the account.

create table if not exists public.owners (
  owner_id    uuid primary key default gen_random_uuid(),
  secret_hash bytea not null,
  claimed_at  timestamptz,            -- when the link was last moved by a recovery; null if never
  created_at  timestamptz not null default now()
);
create unique index if not exists owners_secret_hash_unique on public.owners (secret_hash);

create table if not exists public.owner_links (
  auth_id   uuid primary key references auth.users (id) on delete cascade,
  owner_id  uuid not null references public.owners (owner_id) on delete cascade,
  linked_at timestamptz not null default now()
);
create index if not exists owner_links_owner_idx on public.owner_links (owner_id);

alter table public.owners enable row level security;
alter table public.owner_links enable row level security;
-- No policies and no grants: only the functions below, which run as their owner, can touch these.
revoke all on public.owners from anon, authenticated;
revoke all on public.owner_links from anon, authenticated;

-- Who is the signed-in account an owner of? Null if it is not linked to one yet.
create or replace function public.my_owner()
returns uuid
language sql
stable
security definer
set search_path = ''
as $$
  select l.owner_id from public.owner_links l where l.auth_id = auth.uid();
$$;
revoke all on function public.my_owner() from public;
grant execute on function public.my_owner() to authenticated;

create or replace function public.register_owner(p_secret text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me       uuid := auth.uid();
  s        text := upper(regexp_replace(coalesce(p_secret, ''), '[^A-Za-z0-9]', '', 'g'));
  h        bytea;
  existing uuid;
  oid      uuid;
begin
  if me is null then raise exception 'sign in first' using errcode = '28000'; end if;
  if length(s) < 20 then raise exception 'recovery code is too short' using errcode = '22023'; end if;
  h := sha256(convert_to(s, 'UTF8'));

  select l.owner_id into existing from public.owner_links l where l.auth_id = me;
  if existing is not null then
    -- asking twice with the same code (a retry after a lost reply) is fine; a different code is not
    if exists (select 1 from public.owners o where o.owner_id = existing and o.secret_hash = h) then return existing; end if;
    raise exception 'this account already has a recovery code' using errcode = 'P0001';
  end if;

  -- someone who shared before owners existed keeps the same id, so their folder and listings stay theirs
  if exists (select 1 from public.toys t where t.user_id = me) then oid := me; else oid := gen_random_uuid(); end if;
  insert into public.owners (owner_id, secret_hash) values (oid, h);
  insert into public.owner_links (auth_id, owner_id) values (me, oid);
  return oid;
end;
$$;
revoke all on function public.register_owner(text) from public;
grant execute on function public.register_owner(text) to authenticated;

create or replace function public.claim_owner(p_secret text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := auth.uid();
  s  text := upper(regexp_replace(coalesce(p_secret, ''), '[^A-Za-z0-9]', '', 'g'));
  o  public.owners%rowtype;
begin
  if me is null then raise exception 'sign in first' using errcode = '28000'; end if;
  select * into o from public.owners w where w.secret_hash = sha256(convert_to(s, 'UTF8'));
  if not found then raise exception 'recovery code not recognised' using errcode = 'P0001'; end if;

  if exists (select 1 from public.owner_links l where l.auth_id = me and l.owner_id = o.owner_id) then return o.owner_id; end if;
  if o.claimed_at is not null and o.claimed_at > now() - interval '7 days' then
    raise exception 'recovery is allowed once a week' using errcode = 'P0001';
  end if;

  -- the earlier account stops being the owner; this one is it from now on
  delete from public.owner_links where owner_id = o.owner_id;
  insert into public.owner_links (auth_id, owner_id) values (me, o.owner_id)
    on conflict (auth_id) do update set owner_id = excluded.owner_id, linked_at = now();
  update public.owners set claimed_at = now() where owner_id = o.owner_id;
  return o.owner_id;
end;
$$;
revoke all on function public.claim_owner(text) from public;
grant execute on function public.claim_owner(text) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- Listings and profiles belong to the owner
-- ---------------------------------------------------------------------------------------------

alter table public.toys drop constraint if exists toys_user_id_fkey;
alter table public.toys alter column user_id set default public.my_owner();
alter table public.profiles drop constraint if exists profiles_user_id_fkey;
alter table public.profiles alter column user_id set default public.my_owner();

drop policy if exists toys_insert_own_limited on public.toys;
create policy toys_insert_own_limited
  on public.toys for insert
  to authenticated
  with check (
    user_id = (select public.my_owner())
    and exists (
      select 1 from storage.objects o
      where o.bucket_id = 'community-files' and o.name = toys.path
    )
    and (
      select count(*)
      from public.toys t
      where t.user_id = (select public.my_owner())
        and t.created_at > now() - interval '24 hours'
    ) < 5
  );

drop policy if exists toys_delete_own on public.toys;
create policy toys_delete_own
  on public.toys for delete
  to authenticated
  using (user_id = (select public.my_owner()));

drop policy if exists toys_update_own on public.toys;
create policy toys_update_own
  on public.toys for update
  to authenticated
  using (user_id = (select public.my_owner()))
  with check (user_id = (select public.my_owner()));

create or replace function public.update_toy(p_id uuid, p_title text, p_author text)
returns setof public.toys
language sql
security invoker
set search_path = ''
as $$
  update public.toys
     set title = p_title, author = p_author, updated_at = now()
   where id = p_id and user_id = (select public.my_owner())
  returning *;
$$;
revoke all on function public.update_toy(uuid, text, text) from public;
grant execute on function public.update_toy(uuid, text, text) to authenticated;

drop policy if exists profiles_insert_own on public.profiles;
create policy profiles_insert_own
  on public.profiles for insert
  to authenticated
  with check (user_id = (select public.my_owner()));

drop policy if exists profiles_update_own on public.profiles;
create policy profiles_update_own
  on public.profiles for update
  to authenticated
  using (user_id = (select public.my_owner()))
  with check (user_id = (select public.my_owner()));

create or replace function public.set_username(p_name text)
returns public.profiles
language sql
security invoker
set search_path = ''
as $$
  insert into public.profiles (user_id, username)
  values ((select public.my_owner()), p_name)
  on conflict (user_id) do update set username = excluded.username, updated_at = now()
  returning *;
$$;
revoke all on function public.set_username(text) from public;
grant execute on function public.set_username(text) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- Files: the folder is the owner's
-- ---------------------------------------------------------------------------------------------

drop policy if exists "toy files: upload to your own folder, five a day" on storage.objects;
create policy "toy files: upload to your own folder, five a day"
  on storage.objects for insert
  to authenticated
  with check (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select public.my_owner())::text
    and name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json$'
    and public.toy_files_in_last_day((select public.my_owner()), name) < 5
  );

drop policy if exists "toy files: delete your own" on storage.objects;
create policy "toy files: delete your own"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select public.my_owner())::text
  );

drop policy if exists "toy files: replace your own" on storage.objects;
create policy "toy files: replace your own"
  on storage.objects for update
  to authenticated
  using (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select public.my_owner())::text
  )
  with check (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select public.my_owner())::text
  );
