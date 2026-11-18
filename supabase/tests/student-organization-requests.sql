-- Run inside BEGIN/ROLLBACK after 20261113150000_student_organization_requests. No committed fixtures.
create function pg_temp.req_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Student organization request check failed: %',label; end if; end; $$;
create function pg_temp.req_write(actor jsonb,path text,data jsonb,operation text default 'set') returns void language sql as $$
    select public.bbco_commit(actor,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(
        jsonb_build_object('op',operation,'path',path,'data',data))));
$$;
create function pg_temp.req_denied(actor jsonb,path text,data jsonb,label text,operation text default 'set') returns void language plpgsql as $$
begin
    perform pg_temp.req_write(actor,path,data,operation);
    raise exception 'Unexpected write access: %',label;
exception when insufficient_privilege then null; end; $$;

insert into public.bbco_documents(path,data) values
    ('users/__req_student','{"uid":"__req_student","role":"student","email":"req-student@example.invalid","fullName":"Request Student"}'),
    ('users/__req_other','{"uid":"__req_other","role":"student","email":"req-other@example.invalid"}'),
    ('adminApplications/__req_rejected','{"uid":"__req_student","email":"req-student@example.invalid","role":"admin","status":"rejected","organizationName":"Earlier Request","rejectionReason":"Missing documents"}');
insert into bbco_private.onboarding_accounts(uid) values('__req_student'),('__req_other');
insert into bbco_private.coordinators(email,firebase_uid) values('req-coordinator@example.invalid','__req_coordinator');
set local role service_role;
do $$
declare
    coordinator jsonb := '{"uid":"__req_coordinator","email":"req-coordinator@example.invalid","email_verified":true}';
    student jsonb := '{"uid":"__req_student","email":"req-student@example.invalid","email_verified":true}';
    other jsonb := '{"uid":"__req_other","email":"req-other@example.invalid","email_verified":true}';
    request jsonb := '{"uid":"__req_student","email":"req-student@example.invalid","fullName":"Request Student","role":"admin","status":"pending",
        "organizationName":"Robotics Club","organizationDescription":"Builds robots","organizationId":"","rejectionReason":""}';
begin
    -- A verified student files their own pending request.
    perform pg_temp.req_write(student,'adminApplications/__req_new',request);
    perform pg_temp.req_assert(bbco_private.document('adminApplications/__req_new')->>'status'='pending','student files own request');

    -- Everything else stays closed to students.
    perform pg_temp.req_denied(null,'adminApplications/__req_anon',request,'signed-out request');
    perform pg_temp.req_denied(student||'{"email_verified":false}','adminApplications/__req_unverified',request,'unverified request');
    perform pg_temp.req_denied(other,'adminApplications/__req_forged',request,'request for another account');
    perform pg_temp.req_denied(student,'adminApplications/__req_approved',request||'{"status":"approved"}','self-approval');
    perform pg_temp.req_denied(student,'adminApplications/__req_linked',request||'{"organizationId":"org_x"}','organization link');
    perform pg_temp.req_denied(student,'adminApplications/__req_reason',request||'{"rejectionReason":"x"}','review field');
    perform pg_temp.req_denied(student,'adminApplications/__req_blank',request||'{"organizationName":"  "}','blank name');
    perform pg_temp.req_denied(student,'adminApplications/__req_new',request||'{"organizationName":"Renamed While Pending"}','edit while pending');
    perform pg_temp.req_denied(other,'adminApplications/__req_rejected',request||'{"uid":"__req_other"}','takeover of another request');
    perform pg_temp.req_denied(student,'organizations/__req_direct','{"orgName":"Direct Organization","adminUid":""}','direct organization creation');
    perform pg_temp.req_denied(student,'adminApplications/__req_new',null,'student delete','delete');

    -- A rejected request can be refiled as pending by its owner.
    perform pg_temp.req_write(student,'adminApplications/__req_rejected',request||'{"organizationName":"Earlier Request"}');
    perform pg_temp.req_assert(bbco_private.document('adminApplications/__req_rejected')->>'status'='pending','owner refiles rejected request');

    -- The Coordinator approves: the request is marked approved, the organization is created, the applicant becomes President.
    perform public.bbco_commit(coordinator,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(
        jsonb_build_object('op','update','path','adminApplications/__req_new','data','{"status":"approved","organizationId":"org___req_new","rejectionReason":""}'::jsonb),
        jsonb_build_object('op','set','path','organizations/org___req_new','data','{"organizationId":"org___req_new","orgName":"Robotics Club","adminUid":"","memberCount":0,"category":"normal","applicationId":"__req_new"}'::jsonb))));
    perform pg_temp.req_assert(bbco_private.document('adminApplications/__req_new')->>'status'='approved','Coordinator approves');
    perform public.bbco_organization_access(coordinator,'{"command":"assign","organizationId":"org___req_new","userId":"__req_student","expectedCurrent":""}');
    perform pg_temp.req_assert(bbco_private.manages(student,'org___req_new'),'applicant becomes President after approval');

    -- The Coordinator can still reject with a reason.
    perform pg_temp.req_write(coordinator,'adminApplications/__req_rejected','{"status":"rejected","rejectionReason":"Duplicate"}','update');
    perform pg_temp.req_assert(bbco_private.document('adminApplications/__req_rejected')->>'rejectionReason'='Duplicate','Coordinator rejects');
end $$;
reset role;
