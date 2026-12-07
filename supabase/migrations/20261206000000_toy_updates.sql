-- Lets the person who shared a toy or animation REPLACE it later, instead of sharing a copy.
-- Run it after 20261204000000_toy_gallery.sql. It can be run more than once.
--
-- Still true afterwards: nobody can change, replace or delete anyone else's toy. Every rule below
-- is tied to the identity that owns the folder or the row.

-- ---------------------------------------------------------------------------------------------
-- The listing: title and author can change; nothing else can
-- ---------------------------------------------------------------------------------------------

alter table public.toys add column if not exists updated_at timestamptz not null default now();

drop policy if exists toys_update_own on public.toys;
create policy toys_update_own
  on public.toys for update
  to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

-- Only these columns: `path`, `kind`, `user_id`, `created_at` and `id` can never be rewritten.
grant update (title, author, updated_at) on public.toys to authenticated;

-- The app changes a listing through this function, not a PATCH request (a phone's HTTP client does not
-- do PATCH). It runs as the caller, so row-level security still applies: you can only touch your own.
create or replace function public.update_toy(p_id uuid, p_title text, p_author text)
returns setof public.toys
language sql
security invoker
set search_path = ''
as $$
  update public.toys
     set title = p_title, author = p_author, updated_at = now()
   where id = p_id and user_id = (select auth.uid())
  returning *;
$$;

revoke all on function public.update_toy(uuid, text, text) from public;
grant execute on function public.update_toy(uuid, text, text) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- The file: you may replace your own
-- ---------------------------------------------------------------------------------------------

drop policy if exists "toy files: replace your own" on storage.objects;
create policy "toy files: replace your own"
  on storage.objects for update
  to authenticated
  using (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select auth.uid())::text
  )
  with check (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select auth.uid())::text
  );

-- Replacing a file is an "upsert", and Postgres checks the INSERT rule for it too. That rule counts the
-- files you added in the last 24 hours, and the file being replaced is one of them, so after five shares
-- a replacement would be refused. This counts every file except the one named, so replacing is free and
-- adding a sixth is still refused.
create or replace function public.toy_files_in_last_day(p_user uuid, p_except text)
returns integer
language sql
stable
security invoker
set search_path = ''
as $$
  select count(*)::integer
  from storage.objects o
  where o.bucket_id = 'community-files'
    and (storage.foldername(o.name))[1] = p_user::text
    and o.created_at > now() - interval '24 hours'
    and o.name <> p_except;
$$;

revoke all on function public.toy_files_in_last_day(uuid, text) from public;
grant execute on function public.toy_files_in_last_day(uuid, text) to authenticated;

drop policy if exists "toy files: upload to your own folder, five a day" on storage.objects;
create policy "toy files: upload to your own folder, five a day"
  on storage.objects for insert
  to authenticated
  with check (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select auth.uid())::text
    and name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json$'
    and public.toy_files_in_last_day((select auth.uid()), name) < 5
  );
