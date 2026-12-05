-- Run inside BEGIN/ROLLBACK after 20261108050738, 20261108063204 and 20261120010000. No committed fixtures.
create function pg_temp.guard_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Registration guard check failed: %',label; end if; end; $$;
create function pg_temp.guard_process_denied(actor jsonb,request jsonb,code text) returns void language plpgsql as $$
begin perform public.bbco_process(actor,request);raise exception 'Unexpected process access' using errcode='XX000';
exception when others then if sqlstate<>code then raise exception 'Expected %, received %: %',code,sqlstate,sqlerrm; end if; end; $$;
insert into public.bbco_documents(path,data) values
 ('users/__guard_student','{"uid":"__guard_student","role":"student","email":"guard-student@example.invalid","fullName":"Guard Student"}'),
 ('users/__guard_manager','{"uid":"__guard_manager","role":"student","email":"guard-manager@example.invalid","fullName":"Guard President"}'),
 ('users/__guard_coordinator','{"uid":"__guard_coordinator","role":"student","email":"guard-coordinator@example.invalid","fullName":"Guard Coordinator"}'),
 ('organizations/__guard_org','{"orgName":"Guard Org","adminUid":"__guard_manager","currentAcademicYear":"2025-2026"}');
insert into bbco_private.onboarding_accounts(uid) values('__guard_student'),('__guard_manager');
insert into bbco_private.coordinators(email,firebase_uid) values('guard-coordinator@example.invalid','__guard_coordinator');
do $$
declare
    student jsonb:='{"uid":"__guard_student","email":"guard-student@example.invalid","email_verified":true}';
    manager jsonb:='{"uid":"__guard_manager","email":"guard-manager@example.invalid","email_verified":true}';
    coordinator jsonb:='{"uid":"__guard_coordinator","email":"guard-coordinator@example.invalid","email_verified":true}';
    request jsonb:='{"uid":"__guard_student","email":"guard-student@example.invalid","fullName":"Guard Student","role":"admin","status":"pending",
        "organizationName":"Guard Robotics","organizationDescription":"Builds robots","organizationId":"","rejectionReason":""}';
    schema jsonb:='{"fields":[{"id":"purpose","type":"short_text","label":"Purpose","required":true}],"documents":[],"settings":{"allowRevisions":true}}';
    reply jsonb; campus_id text;
begin
    perform pg_temp.guard_assert(not has_function_privilege('authenticated','public.bbco_process(jsonb,jsonb)','execute'),'direct process RPC stays denied');
    perform pg_temp.guard_assert(not has_function_privilege('authenticated','bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb)','execute'),'write policy stays private');
    -- The Coordinator publishes a campus registration form; only the Coordinator may open or submit it.
    reply:=public.bbco_process(coordinator,jsonb_build_object('command','save_draft','kind','organization_registration','title','Guard Registration','draft',schema));
    campus_id:=reply->'definition'->>'id';perform public.bbco_process(coordinator,jsonb_build_object('command','publish','id',campus_id));
    perform pg_temp.guard_process_denied(student,'{"command":"campus_form","kind":"organization_registration"}','42501');
    perform pg_temp.guard_process_denied(student,jsonb_build_object('command','submit_campus','kind','organization_registration','definitionId',campus_id,'version',1,
        'organizationName','Bypass','organizationDescription','x','answers','{"purpose":"x"}'::jsonb,'documents','[]'::jsonb),'42501');
    perform pg_temp.guard_process_denied(coordinator||'{"email_verified":false}','{"command":"campus_form","kind":"organization_registration"}','42501');
    reply:=public.bbco_process(coordinator,'{"command":"campus_form","kind":"organization_registration"}');
    perform pg_temp.guard_assert(reply->'form'->>'definitionId'=campus_id,'Coordinator still gets the registration form');
    -- Students' own direct requests still work with a registration form published (20261113150000 decides).
    perform pg_temp.guard_assert(bbco_private.can_write(student,'adminApplications/__guard_new',null,request,'[]'),'student files own request with a form published');
    perform pg_temp.guard_assert(not bbco_private.can_write(student,'adminApplications/__guard_other',null,request||'{"uid":"__guard_manager"}','[]'),'request for someone else still denied');
    perform pg_temp.guard_assert(not bbco_private.can_write(student,'adminApplications/__guard_approved',null,request||'{"status":"approved"}','[]'),'self-approval still denied');
    perform pg_temp.guard_assert(not bbco_private.can_write(student,'adminApplications/__guard_form',null,request||jsonb_build_object('form',jsonb_build_object('definitionId',campus_id)),'[]'),'a forged form submission is not exempt');
    -- Renewal keeps 050738's rule: with an active renewal form, a direct pending renewal is refused.
    -- (Production already has one active renewal form; only one may be active per process.)
    if not exists(select 1 from bbco_private.process_definitions d where d.scope='campus' and d.kind='organization_renewal' and d.status='active') then
        reply:=public.bbco_process(coordinator,jsonb_build_object('command','save_draft','kind','organization_renewal','title','Guard Renewal','draft',schema));
        perform public.bbco_process(coordinator,jsonb_build_object('command','publish','id',reply->'definition'->>'id'));
    end if;
    perform pg_temp.guard_assert(not bbco_private.can_write(manager,'organizationRenewals/__guard_org_2026-2027',null,
        '{"organizationId":"__guard_org","academicYear":"2026-2027","status":"pending"}','[]'),'direct renewal bypass of the published form stays denied');
end;
$$;
