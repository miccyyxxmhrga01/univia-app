-- Run inside BEGIN/ROLLBACK after the Coordinator-only creation migration. No committed fixtures.
create function pg_temp.creation_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Organization creation check failed: %',label; end if; end; $$;
create function pg_temp.creation_write(actor jsonb,path text,data jsonb,operation text default 'set') returns void language sql as $$
    select public.bbco_commit(actor,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(
        jsonb_build_object('op',operation,'path',path,'data',data))));
$$;
create function pg_temp.creation_denied(actor jsonb,path text,data jsonb,operation text default 'set') returns void language plpgsql as $$
begin
    perform pg_temp.creation_write(actor,path,data,operation);
    raise exception 'Unexpected write access: %',path;
exception when insufficient_privilege then null; end; $$;

insert into public.bbco_documents(path,data) values
    ('users/__creation_student','{"uid":"__creation_student","role":"student","email":"creation-student@example.invalid"}'),
    ('users/__creation_manager','{"uid":"__creation_manager","role":"student","email":"creation-manager@example.invalid"}'),
    ('users/__creation_officer','{"uid":"__creation_officer","role":"student","email":"creation-officer@example.invalid"}'),
    ('organizations/__creation_existing','{"orgName":"Existing Organization","adminUid":"__creation_manager","currentAcademicYear":"2026-2027"}'),
    ('memberships/__creation_officer','{"organizationId":"__creation_existing","studentId":"__creation_officer","role":"officer","position":"Secretary","status":"approved","officerTerm":"2026-2027"}'),
    ('adminApplications/__creation_history','{"uid":"__creation_student","email":"creation-student@example.invalid","role":"admin","status":"rejected","organizationName":"Historical request"}');
insert into bbco_private.onboarding_accounts(uid) values('__creation_student'),('__creation_manager'),('__creation_officer');
insert into bbco_private.coordinators(email,firebase_uid) values('creation-coordinator@example.invalid','__creation_coordinator');
set local role service_role;
do $$
declare
    coordinator jsonb := '{"uid":"__creation_coordinator","email":"creation-coordinator@example.invalid","email_verified":true}';
    student jsonb := '{"uid":"__creation_student","email":"creation-student@example.invalid","email_verified":true}';
    manager jsonb := '{"uid":"__creation_manager","email":"creation-manager@example.invalid","email_verified":true}';
    officer jsonb := '{"uid":"__creation_officer","email":"creation-officer@example.invalid","email_verified":true}';
    actor jsonb; command text; name jsonb;
begin
    foreach actor in array array[null::jsonb,student,manager,officer,
        student||'{"coordinator":true,"role":"superadmin"}',coordinator||'{"email_verified":false}'] loop
        perform pg_temp.creation_denied(actor,'organizations/__creation_denied','{"orgName":"Unauthorized Organization","adminUid":""}');
        foreach command in array array['campus_form','submit_campus'] loop
            begin
                perform public.bbco_process(actor,jsonb_build_object('command',command,'kind','organization_registration'));
                raise exception 'Unexpected registration-form access';
            exception when insufficient_privilege then null; end;
        end loop;
    end loop;
    foreach name in array array['null'::jsonb,'4'::jsonb,'""'::jsonb,'"A"'::jsonb,to_jsonb(repeat('x',151)),to_jsonb(E'\t\t'::text)] loop
        perform pg_temp.creation_denied(coordinator,'organizations/__creation_invalid',jsonb_build_object('orgName',name,'adminUid',''));
    end loop;
    perform pg_temp.creation_denied(coordinator,'organizations/__creation_invalid',
        jsonb_build_object('orgName','Valid Name','description',repeat('x',5001),'adminUid',''));
    perform pg_temp.creation_write(coordinator,'organizations/__creation_added',
        '{"organizationId":"__creation_added","orgName":"Coordinator Created Organization","description":"Campus organization","adminUid":"","memberCount":0,"category":"normal"}');
    perform pg_temp.creation_assert(bbco_private.document('organizations/__creation_added')->>'orgName'='Coordinator Created Organization','Coordinator creates directly');
    perform pg_temp.creation_assert(bbco_private.document('organizations/__creation_added')->>'adminUid'='','creation does not promote or assign anyone');
    perform public.bbco_organization_access(coordinator,
        '{"command":"assign","organizationId":"__creation_added","userId":"__creation_student","expectedCurrent":""}');
    perform pg_temp.creation_assert(bbco_private.manages(student,'__creation_added'),'existing President assignment still works');
    perform pg_temp.creation_write(manager,'organizations/__creation_existing','{"description":"Updated by its President"}','update');
    perform pg_temp.creation_assert(bbco_private.document('organizations/__creation_existing')->>'description'='Updated by its President','President can manage existing organization');
    perform pg_temp.creation_denied(student,'adminApplications/__creation_new',
        '{"uid":"__creation_student","email":"creation-student@example.invalid","role":"admin","status":"pending"}');
    -- Since 20261113150000 a student may refile their own request as pending, but never approve it.
    perform pg_temp.creation_denied(student,'adminApplications/__creation_history','{"status":"approved"}','update');
    perform pg_temp.creation_assert(bbco_private.document('adminApplications/__creation_history')->>'status'='rejected','history is preserved');
    perform pg_temp.creation_assert(not has_function_privilege('authenticated','public.bbco_process(jsonb,jsonb)','execute')
        and not has_function_privilege('anon','public.bbco_process_before_coordinator_creation(jsonb,jsonb)','execute'),'mobile roles cannot forge RPC actors');
end;
$$;
reset role;
select 'Coordinator-only organization creation checks passed' as result;
