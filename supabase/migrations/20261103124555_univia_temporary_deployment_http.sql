-- Temporary deployment-only HTTP client. Removed after live verification.
create extension http with schema bbco_private;
do $lockdown$
declare function_signature regprocedure;
begin
  for function_signature in
    select p.oid::regprocedure
    from pg_proc p
    join pg_depend d on d.classid = 'pg_proc'::regclass and d.objid = p.oid and d.deptype = 'e'
    join pg_extension e on e.oid = d.refobjid
    where e.extname = 'http'
  loop
    execute format('revoke all on function %s from public, anon, authenticated, service_role', function_signature);
  end loop;
end
$lockdown$;
