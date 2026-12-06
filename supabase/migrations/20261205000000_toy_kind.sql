-- Only for a project that already ran the first version of 20261204000000_toy_gallery.sql, which had
-- no `kind`. It adds the column the app now sends. Safe to run on a fresh project too: it does nothing
-- there, because the main migration already created the column.

alter table public.toys add column if not exists kind text not null default 'toy';

do $$ begin
  if not exists (select 1 from pg_constraint where conname = 'toys_kind') then
    alter table public.toys add constraint toys_kind check (kind in ('toy', 'animation'));
  end if;
end $$;

grant insert (kind) on public.toys to authenticated;
