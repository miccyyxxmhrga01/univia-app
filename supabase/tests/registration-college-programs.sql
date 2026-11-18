begin;
create function pg_temp.check_catalog(value boolean, label text) returns void language plpgsql as $$
begin if value is not true then raise exception 'FAIL: %', label; end if; end; $$;
set local role service_role;
do $$
declare
    actor jsonb := '{"uid":"catalog-fixture","email":"bal_895317@bisu.edu.ph","email_verified":true}';
    profile jsonb := '{"uid":"catalog-fixture","email":"bal_895317@bisu.edu.ph","role":"student","firstName":"Catalog","lastName":"Fixture","studentId":"895317","yearLevel":"1st Year"}';
    config jsonb := public.bbco_registration_config(null, '{}');
    college text; programs jsonb; program text;
begin
    perform pg_temp.check_catalog(jsonb_array_length(config->'colleges') = 3, 'exactly three colleges');
    perform pg_temp.check_catalog(jsonb_array_length(config->'programs') = 6, 'exactly six programs');
    for college, programs in select * from jsonb_each(config->'programsByCollege') loop
        for program in select jsonb_array_elements_text(programs) loop
            perform pg_temp.check_catalog(bbco_private.profile_ready(actor, profile || jsonb_build_object('college',college,'course',program)), 'valid college/program pair');
        end loop;
    end loop;
    profile := profile || '{"college":"College of Criminal Justice","course":"Bachelor of Science in Computer Science"}';
    perform pg_temp.check_catalog(not bbco_private.profile_ready(actor, profile), 'cross-college program rejected');
    perform pg_temp.check_catalog(not bbco_private.profile_ready(actor, profile || '{"college":"Unknown college"}'), 'unknown college rejected');
    profile := profile || '{"course":"Bachelor of Science in Criminology"}';
    perform pg_temp.check_catalog(not bbco_private.profile_ready(actor || '{"email_verified":false}', profile), 'unverified identity rejected');
    perform pg_temp.check_catalog(not bbco_private.profile_ready(actor, profile || '{"studentId":"123"}'), 'email and ID coupling retained');
    begin
        perform public.bbco_commit(actor, jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(
            jsonb_build_object('op','set','path','users/catalog-fixture','data',profile || '{"course":"Bachelor of Science in Computer Science"}'))));
        raise exception 'Cross-college profile write accepted';
    exception when insufficient_privilege then null; end;
end;
$$;
reset role;
-- Preserve a pre-catalog completed account without rewriting its stored labels.
insert into public.bbco_documents(path,data) values ('users/catalog-legacy-fixture',
    '{"uid":"catalog-legacy-fixture","email":"bal_895318@bisu.edu.ph","role":"student","firstName":"Existing","lastName":"Student","studentId":"895318","yearLevel":"1st Year","college":"Historical department","course":"BS in Computer Science"}');
insert into bbco_private.onboarding_accounts(uid) values ('catalog-legacy-fixture');
set local role service_role;
do $$
declare actor jsonb := '{"uid":"catalog-legacy-fixture","email":"bal_895318@bisu.edu.ph","email_verified":true}';
    profile jsonb := bbco_private.document('users/catalog-legacy-fixture');
begin
    perform pg_temp.check_catalog(bbco_private.profile_ready(actor, profile || '{"firstName":"Updated"}'), 'existing academic labels can be retained');
    perform pg_temp.check_catalog(not bbco_private.profile_ready(actor, profile || '{"course":"Unknown course"}'), 'completed account cannot introduce invalid academics');
    perform pg_temp.check_catalog(not bbco_private.profile_ready(actor, profile || '{"firstName":""}'), 'completed account must retain required identity');
end;
$$;
reset role;
select pg_temp.check_catalog(not has_function_privilege('authenticated','bbco_private.profile_ready(jsonb,jsonb)','execute'), 'no direct mobile validator access');
rollback;
