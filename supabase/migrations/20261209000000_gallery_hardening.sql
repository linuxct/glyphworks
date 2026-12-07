begin;

-- If two accounts already claim one owner, their timestamps cannot tell us which
-- one is legitimate. Unlink both; the code holder can reclaim normally. Keep
-- the owner, its cooldown, recovery hash and all published content intact.
lock table public.owner_links in access exclusive mode;
delete from public.owner_links
where owner_id in (
  select owner_id from public.owner_links group by owner_id having count(*) > 1
);
alter table public.owner_links add constraint owner_links_one_account_per_owner unique (owner_id);
drop index public.owner_links_owner_idx;

create or replace function public.claim_owner(p_secret text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := auth.uid();
  s text := upper(regexp_replace(coalesce(p_secret, ''), '[^A-Za-z0-9]', '', 'g'));
  o public.owners%rowtype;
begin
  if me is null then raise exception 'sign in first' using errcode = '28000'; end if;
  -- Take the lock before reading either the cooldown or the current link. A
  -- second claimant must make both decisions against the committed transfer.
  select * into o from public.owners where secret_hash = sha256(convert_to(s, 'UTF8')) for update;
  if not found then raise exception 'recovery code not recognised' using errcode = 'P0001'; end if;
  if exists (select 1 from public.owner_links where auth_id = me and owner_id = o.owner_id) then return o.owner_id; end if;
  if o.claimed_at is not null and o.claimed_at > now() - interval '7 days' then
    raise exception 'recovery is allowed once a week' using errcode = 'P0001';
  end if;

  delete from public.owner_links where owner_id = o.owner_id;
  insert into public.owner_links (auth_id, owner_id) values (me, o.owner_id)
    on conflict (auth_id) do update set owner_id = excluded.owner_id, linked_at = now();
  update public.owners set claimed_at = now() where owner_id = o.owner_id;
  return o.owner_id;
end;
$$;

-- Bound the value actually stored, not just its trimmed portion. The previous
-- constraints already bounded btrim(value). Preserve its content on upgrade;
-- whitespace-only legacy values (e.g. tabs) have no content to keep.
alter table public.toys drop constraint toys_title_length;
update public.toys
set title = case when title ~ '[^[:space:]]' then btrim(title) else 'Untitled' end
where char_length(title) > 48 or title !~ '[^[:space:]]';
alter table public.toys add constraint toys_title_length
  check (char_length(title) <= 48 and title ~ '[^[:space:]]');

alter table public.toy_reports drop constraint toy_reports_reason_length;
update public.toy_reports
set reason = case when reason ~ '[^[:space:]]' then btrim(reason) else 'No reason supplied' end
where char_length(reason) > 280 or reason !~ '[^[:space:]]';
alter table public.toy_reports add constraint toy_reports_reason_length
  check (char_length(reason) <= 280 and reason ~ '[^[:space:]]');

-- Storage updates may replace the bytes/metadata at an existing gallery path.
-- An UPDATE policy can check each folder, but cannot compare OLD with NEW.
create function public.reject_gallery_object_move() returns trigger
language plpgsql set search_path = '' as $$
begin
  raise exception 'gallery files cannot be moved' using errcode = '42501';
end;
$$;
revoke all on function public.reject_gallery_object_move() from public, anon, authenticated;
create trigger gallery_object_key_immutable
  before update on storage.objects for each row
  when ((old.bucket_id = 'community-files' or new.bucket_id = 'community-files') and
        (old.bucket_id is distinct from new.bucket_id or old.name is distinct from new.name))
  execute function public.reject_gallery_object_move();

-- A toy's free-form artwork credit is not a registered publishing identity.
create or replace view public.toys_feed with (security_invoker = true) as
  select t.id, t.user_id, t.title, coalesce(p.username, '') as author,
         t.path, t.kind, t.created_at
  from public.toys t left join public.profiles p on p.user_id = t.user_id;

commit;
