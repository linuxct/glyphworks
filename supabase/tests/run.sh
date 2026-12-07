#!/usr/bin/env bash
set -euo pipefail
: "${PGDATABASE:?Set PGDATABASE to a fresh disposable PostgreSQL database}"
root=$(cd "$(dirname "$0")/.." && pwd)
psql=(psql -X -v ON_ERROR_STOP=1)

"${psql[@]}" <<'SQL'
do $$
begin
  if exists (select 1 from pg_database where datname = current_database() and datistemplate)
     or exists (select 1 from pg_namespace where nspname !~ '^pg_' and nspname not in ('information_schema', 'public'))
     or exists (select 1 from pg_depend where refclassid = 'pg_namespace'::regclass and refobjid = 'public'::regnamespace) then
    raise exception 'use a fresh disposable database, not an installed gallery';
  end if;
end $$;
SQL
"${psql[@]}" -f "$root/tests/00_supabase_shim.sql"
for migration in "$root"/migrations/*.sql; do
  case ${migration##*/} in
    20261209000000_gallery_hardening.sql)
      # The upgrade test seeds legacy rows, applies this migration, then checks the result.
      "${psql[@]}" -v migration="$migration" -f "$root/tests/gallery_upgrade.sql" ;;
    *) "${psql[@]}" -f "$migration" ;;
  esac
done
"${psql[@]}" -f "$root/tests/toy_gallery_rls.sql"

# Hold the winning claim open until PostgreSQL confirms a second session is
# actually waiting for it. Merely launching two fast calls can run serially.
coproc FIRST { exec "${psql[@]}" -qAt; }
first_pid=$FIRST_PID
input=${FIRST[1]}
output=${FIRST[0]}
cat >&"$input" <<'SQL'
insert into auth.users (id) values ('20000000-0000-0000-0000-000000000001'),
  ('20000000-0000-0000-0000-000000000002'), ('20000000-0000-0000-0000-000000000003');
insert into public.owners (owner_id, secret_hash) values
  ('20000000-0000-0000-0000-000000000001', sha256('CONCURRENTRECOVERYTEST'));
insert into public.owner_links (auth_id, owner_id) values
  ('20000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001');
begin;
set local role authenticated;
set local request.jwt.claim.sub = '20000000-0000-0000-0000-000000000002';
select public.claim_owner('CONCURRENTRECOVERYTEST');
SQL
if ! read -r -t 15 owner <&"$output" || [[ $owner != 20000000-0000-0000-0000-000000000001 ]]; then
  echo 'First session did not acquire the owner' >&2
  exit 1
fi

PGAPPNAME=gallery_contending_claim "${psql[@]}" <<'SQL' &
set statement_timeout = '15s';
set role authenticated;
set request.jwt.claim.sub = '20000000-0000-0000-0000-000000000003';
do $$
begin
  perform public.claim_owner('CONCURRENTRECOVERYTEST');
  raise exception 'second recovery unexpectedly succeeded';
exception when raise_exception then
  if sqlerrm <> 'recovery is allowed once a week' then raise; end if;
end $$;
SQL
second_pid=$!
cat >&"$input" <<'SQL'
reset role;
set local statement_timeout = '10s';
do $$
begin
  loop
    perform pg_stat_clear_snapshot();
    exit when exists (select 1 from pg_stat_activity where datname = current_database()
      and application_name = 'gallery_contending_claim' and pg_backend_pid() = any(pg_blocking_pids(pid)));
    perform pg_sleep(0.02);
  end loop;
end $$;
commit;
\q
SQL
wait "$first_pid"
wait "$second_pid"
"${psql[@]}" <<'SQL'
do $$
begin
  if (select array_agg(auth_id) from public.owner_links where owner_id = '20000000-0000-0000-0000-000000000001')
     is distinct from array['20000000-0000-0000-0000-000000000002'::uuid] then
    raise exception 'only the winning account should be linked';
  end if;
end $$;
SQL
echo 'All gallery SQL tests passed.'
