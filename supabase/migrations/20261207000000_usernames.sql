-- Usernames. A person picks a name once; it is kept against their anonymous identity on the server, and
-- every toy and animation they shared shows that name, including the ones shared before they chose it.
-- Changing the name changes it everywhere at once, because the listing reads the name from here and
-- not from a copy stored with each toy. Run after 20261204000000_toy_gallery.sql. It can be run again.

create table if not exists public.profiles (
  user_id    uuid primary key default auth.uid() references auth.users (id) on delete cascade,
  username   text not null,
  updated_at timestamptz not null default now(),

  -- letters, digits, underscore, dot and dash; 3 to 20 long
  constraint profiles_username_shape check (username ~ '^[A-Za-z0-9_.-]{3,20}$'),
  -- nobody can pass as the app itself or as someone who runs the place
  constraint profiles_username_not_official check (username !~* '^(glyphworks|glyph[-_. ]?works|admin|administrator|moderator|official|staff|support|nothing)')
);

-- one person per name, whatever the capital letters
create unique index if not exists profiles_username_unique on public.profiles (lower(username));

alter table public.profiles enable row level security;

drop policy if exists profiles_select_public on public.profiles;
create policy profiles_select_public
  on public.profiles for select
  to anon, authenticated
  using (true);

drop policy if exists profiles_insert_own on public.profiles;
create policy profiles_insert_own
  on public.profiles for insert
  to authenticated
  with check (user_id = (select auth.uid()));

drop policy if exists profiles_update_own on public.profiles;
create policy profiles_update_own
  on public.profiles for update
  to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

revoke all on public.profiles from anon, authenticated;
grant select on public.profiles to anon, authenticated;
grant insert (user_id, username) on public.profiles to authenticated;
grant update (username, updated_at) on public.profiles to authenticated;

-- The app sets a name through this (one request, whether it is the first name or a change).
-- It runs as the caller, so row-level security still says you can only touch your own row.
create or replace function public.set_username(p_name text)
returns public.profiles
language sql
security invoker
set search_path = ''
as $$
  insert into public.profiles (user_id, username)
  values ((select auth.uid()), p_name)
  on conflict (user_id) do update set username = excluded.username, updated_at = now()
  returning *;
$$;

revoke all on function public.set_username(text) from public;
grant execute on function public.set_username(text) to authenticated;

-- What the gallery shows: each toy with its maker's CURRENT name (the name stored with the toy itself is
-- only the fallback for someone who never chose one). It runs with the caller's rights, so it shows no
-- row the caller could not already read.
create or replace view public.toys_feed
with (security_invoker = true) as
  select t.id, t.user_id, t.title,
         coalesce(p.username, t.author) as author,
         t.path, t.kind, t.created_at
  from public.toys t
  left join public.profiles p on p.user_id = t.user_id;

revoke all on public.toys_feed from anon, authenticated;
grant select on public.toys_feed to anon, authenticated;
