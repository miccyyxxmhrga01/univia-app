-- Execute inside BEGIN/ROLLBACK. These assignments never leave the transaction.
create function pg_temp.landing_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Landing check failed: %',label; end if; end;
$$;
insert into public.bbco_documents(path,data) values
 ('users/__landing_student','{"uid":"__landing_student","role":"student","email":"landing@example.invalid"}'),
 ('users/__landing_other','{"uid":"__landing_other","role":"student","email":"other@example.invalid"}'),
 ('organizations/__landing_org','{"orgName":"Landing Organization","adminUid":"","currentAcademicYear":"2026-2027"}'),
 ('memberships/__landing_member','{"organizationId":"__landing_org","studentId":"__landing_student","role":"officer","position":"Secretary","status":"approved","officerTerm":"2026-2027"}');
insert into bbco_private.onboarding_accounts(uid) values ('__landing_student'),('__landing_other');
insert into bbco_private.coordinators(email,firebase_uid) values ('landing-coordinator@example.invalid','__landing_coordinator');
do $$
declare
    actor jsonb := '{"uid":"__landing_student","email":"landing@example.invalid","email_verified":true}';
    other_actor jsonb := '{"uid":"__landing_other","email":"other@example.invalid","email_verified":true}';
    access jsonb;
begin
    access := public.bbco_access(actor,'{}');
    perform pg_temp.landing_assert(access->'officerOrganizations'->0->>'id'='__landing_org','approved current officer is reported');
    perform pg_temp.landing_assert(jsonb_array_length(access->'organizations')=0,'Officer is not granted President access');
    perform pg_temp.landing_assert(access->>'emailVerified'='true' and access->>'onboardingComplete'='true','existing completion state retained');
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(other_actor,'{}')->'officerOrganizations')=0,'another Student cannot inherit officer assignment');
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor||'{"email_verified":false}','{}')->'officerOrganizations')=0,'unverified account has no Officer landing');
    update public.bbco_documents set data=data||'{"status":"pending"}' where path='memberships/__landing_member';
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor,'{}')->'officerOrganizations')=0,'pending appointment does not route to Officer');
    update public.bbco_documents set data=data||'{"status":"approved","officerTerm":"2025-2026"}' where path='memberships/__landing_member';
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor,'{}')->'officerOrganizations')=0,'past term is excluded');
    update public.bbco_documents set data=data||'{"officerTerm":"2026-2027","position":""}' where path='memberships/__landing_member';
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor,'{}')->'officerOrganizations')=0,'blank appointment is excluded');
    update public.bbco_documents set data=data||'{"position":"Secretary","officerTerm":""}' where path='memberships/__landing_member';
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor,'{}')->'officerOrganizations')=1,'existing legacy term convention is preserved');
    update public.bbco_documents set data=data||'{"adminUid":"__landing_student"}' where path='organizations/__landing_org';
    access:=public.bbco_access(actor,'{}');
    perform pg_temp.landing_assert(access->'organizations'->0->>'id'='__landing_org','current President assignment retained');
    update public.bbco_documents set data=data||'{"role":"member"}' where path='memberships/__landing_member';
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor,'{}')->'officerOrganizations')=0,'revoked appointment is removed immediately');
    delete from bbco_private.onboarding_accounts where uid='__landing_student';
    perform pg_temp.landing_assert(jsonb_array_length(public.bbco_access(actor,'{}')->'officerOrganizations')=0,'incomplete onboarding cannot open Officer home');
    access:=public.bbco_access('{"uid":"__landing_coordinator","email":"landing-coordinator@example.invalid","email_verified":true}','{}');
    perform pg_temp.landing_assert(access->>'coordinator'='true','Coordinator access is preserved');
    perform pg_temp.landing_assert(not has_function_privilege('authenticated','public.bbco_access(jsonb,jsonb)','execute'),'client cannot supply another actor to access RPC');
end;
$$;
select 'automatic workspace landing checks passed' as result;
