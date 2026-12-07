-- GlyphWorks community toy gallery.
--
-- A toy or an animation is a small JSON file (at most 5 KB) in the private `community-files` Storage
-- bucket, plus one row in `public.toys` that gives it a title, an author and a kind. Anyone can browse and download;
-- sharing, deleting and reporting need a (Cloudflare Turnstile-checked) anonymous sign-in.
--
-- The app uses only the publishable key. Row-level security, not the app, is the lock; the
-- service_role key must never ship in the app.
--
-- Before running: the bucket must exist, private, with a 5120-byte file size limit (Storage >
-- Buckets), and CAPTCHA protection (Turnstile) must be on under Authentication > Attack Protection.
-- Tests: supabase/tests/ (plain SQL, runs on any Postgres with psql).

-- ---------------------------------------------------------------------------------------------
-- Files: who may read, write and delete inside the bucket
-- ---------------------------------------------------------------------------------------------

-- Everyone may read toy files (the bucket stays private: no public URLs, only API reads).
create policy "toy files are readable by everyone"
  on storage.objects for select
  to anon, authenticated
  using (bucket_id = 'community-files');

-- Upload only into your own folder, as `<your id>/<uuid>.json`, and no more than five files in any
-- 24 hours. The size is the bucket's own 5120-byte limit. Overwriting is not allowed (no update
-- policy), so what someone installed is what the reports were filed against.
create policy "toy files: upload to your own folder, five a day"
  on storage.objects for insert
  to authenticated
  with check (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select auth.uid())::text
    and name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json$'
    and (
      select count(*)
      from storage.objects o
      where o.bucket_id = 'community-files'
        and (storage.foldername(o.name))[1] = (select auth.uid())::text
        and o.created_at > now() - interval '24 hours'
    ) < 5
  );

-- You can delete your own files, and only yours.
create policy "toy files: delete your own"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'community-files'
    and (storage.foldername(name))[1] = (select auth.uid())::text
  );

-- ---------------------------------------------------------------------------------------------
-- Toys: the listing
-- ---------------------------------------------------------------------------------------------

create table public.toys (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null default auth.uid() references auth.users (id) on delete cascade,
  title      text not null,
  author     text not null default '',
  -- where the file is: `<user_id>/<id>.json`, which the check below makes the only possible value
  path       text not null,
  -- an interactive toy, or a plain animation (which the app installs as a design in Create)
  kind       text not null default 'toy',
  created_at timestamptz not null default now(),

  constraint toys_title_length  check (char_length(btrim(title)) between 1 and 48),
  constraint toys_author_length check (char_length(author) <= 64),
  constraint toys_kind          check (kind in ('toy', 'animation')),
  constraint toys_path_shape    check (path = user_id::text || '/' || id::text || '.json'),
  constraint toys_path_unique   unique (path)
);

create index toys_created_at_idx      on public.toys (created_at desc);
create index toys_user_created_at_idx on public.toys (user_id, created_at desc);

alter table public.toys enable row level security;

-- Anyone may browse.
create policy toys_select_public
  on public.toys for select
  to anon, authenticated
  using (true);

-- A row may only be added for a file that is really there, in your own folder, and (as a second
-- line of defence behind the file upload's own limit) at most five rows in 24 hours.
create policy toys_insert_own_limited
  on public.toys for insert
  to authenticated
  with check (
    user_id = (select auth.uid())
    and exists (
      select 1 from storage.objects o
      where o.bucket_id = 'community-files' and o.name = toys.path
    )
    and (
      select count(*)
      from public.toys t
      where t.user_id = (select auth.uid())
        and t.created_at > now() - interval '24 hours'
    ) < 5
  );

-- You can delete your own listing. (The app then deletes the file through the Storage API; deleting
-- rows of storage.objects directly would leave the bytes behind.)
create policy toys_delete_own
  on public.toys for delete
  to authenticated
  using (user_id = (select auth.uid()));

-- Two uploads racing each other could both count four and both pass. Serialising per user closes
-- that: the second waits for the first to commit and then counts it.
create or replace function public.toys_enforce_upload_limit()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  perform pg_advisory_xact_lock(hashtextextended(new.user_id::text, 0));
  if (
    select count(*)
    from public.toys t
    where t.user_id = new.user_id
      and t.created_at > now() - interval '24 hours'
  ) >= 5 then
    raise exception 'upload limit reached: 5 toys per 24 hours'
      using errcode = 'P0001';
  end if;
  return new;
end;
$$;

create trigger toys_upload_limit
  before insert on public.toys
  for each row execute function public.toys_enforce_upload_limit();

-- ---------------------------------------------------------------------------------------------
-- Reports
-- ---------------------------------------------------------------------------------------------

create table public.toy_reports (
  id          uuid primary key default gen_random_uuid(),
  toy_id      uuid not null references public.toys (id) on delete cascade,
  reporter_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  reason      text not null,
  created_at  timestamptz not null default now(),

  constraint toy_reports_one_per_user unique (toy_id, reporter_id),
  constraint toy_reports_reason_length check (char_length(btrim(reason)) between 1 and 280)
);

create index toy_reports_toy_idx on public.toy_reports (toy_id);

alter table public.toy_reports enable row level security;

-- One report per toy per person, filed as yourself.
create policy toy_reports_insert_own
  on public.toy_reports for insert
  to authenticated
  with check (reporter_id = (select auth.uid()));

-- You can see your own reports (so the app can say "already reported"), nobody else's.
-- Moderators read the whole table in the dashboard or with the service role, never from the app.
create policy toy_reports_select_own
  on public.toy_reports for select
  to authenticated
  using (reporter_id = (select auth.uid()));

-- ---------------------------------------------------------------------------------------------
-- Privileges
-- ---------------------------------------------------------------------------------------------
-- RLS says which rows; grants say which columns and verbs. Start from nothing and give back only
-- what the app uses, so a column added later is not writable by accident.

revoke all on public.toys        from anon, authenticated;
revoke all on public.toy_reports from anon, authenticated;

grant select on public.toys to anon, authenticated;
-- the id is chosen by the app because the file's name needs it; user_id and created_at never are
grant insert (id, title, author, path, kind) on public.toys to authenticated;
grant delete on public.toys to authenticated;

grant select on public.toy_reports to authenticated;
grant insert (toy_id, reason) on public.toy_reports to authenticated;

revoke all on function public.toys_enforce_upload_limit() from public;
