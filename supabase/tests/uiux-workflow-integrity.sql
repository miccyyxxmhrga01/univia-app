-- Run inside BEGIN/ROLLBACK after the UI/UX migration; fixtures never commit.
create function pg_temp.ui_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'UI workflow check failed: %',label; end if; end; $$;
create function pg_temp.ui_denied(actor jsonb,request jsonb,code text) returns void language plpgsql as $$
begin perform public.bbco_org_workflow(actor,request);raise exception 'Unexpected approval' using errcode='XX000';
exception when others then if sqlstate<>code then raise exception 'Expected %, received %: %',code,sqlstate,sqlerrm; end if; end; $$;
create function pg_temp.ui_process_denied(actor jsonb,request jsonb,code text) returns void language plpgsql as $$
begin perform public.bbco_process(actor,request);raise exception 'Unexpected submission' using errcode='XX000';
exception when others then if sqlstate<>code then raise exception 'Expected %, received %: %',code,sqlstate,sqlerrm; end if; end; $$;
insert into public.bbco_documents(path,data) values
 ('users/__ui_manager','{"uid":"__ui_manager","role":"student","email":"ui-manager@example.invalid","fullName":"President"}'),
 ('users/__ui_student','{"uid":"__ui_student","role":"student","email":"ui-student@example.invalid","fullName":"Applicant"}'),
 ('users/__ui_coordinator','{"uid":"__ui_coordinator","role":"student","email":"ui-coordinator@example.invalid","fullName":"Coordinator"}'),
 ('organizations/__ui_org','{"orgName":"UI Test Org","adminUid":"__ui_manager","currentAcademicYear":"2025-2026","recruitmentOpen":true}');
insert into bbco_private.onboarding_accounts(uid) values('__ui_manager'),('__ui_student');
insert into bbco_private.coordinators(email,firebase_uid) values('ui-coordinator@example.invalid','__ui_coordinator');
do $$
declare
 manager jsonb:='{"uid":"__ui_manager","email":"ui-manager@example.invalid","email_verified":true}';
 student jsonb:='{"uid":"__ui_student","email":"ui-student@example.invalid","email_verified":true}';
 coordinator jsonb:='{"uid":"__ui_coordinator","email":"ui-coordinator@example.invalid","email_verified":true}';
 schema jsonb:='{"fields":[{"id":"note","type":"short_text","label":"Note","required":false}],"documents":[],"settings":{"allowRevisions":false,"requiresCoordinatorApproval":true}}';
 id text; reply jsonb; doc jsonb; request jsonb; campus_id text;
begin
 reply:=public.bbco_process(manager,jsonb_build_object('command','save_draft','organizationId','__ui_org','kind','membership','title','Policy Form','draft',schema));
 id:=reply->'definition'->>'id';perform public.bbco_process(manager,jsonb_build_object('command','publish','id',id));
 request:=jsonb_build_object('command','submit_membership','organizationId','__ui_org','definitionId',id,'version',1,'answers','{}'::jsonb,'documents','[]'::jsonb);
 perform public.bbco_process(student,request);
 doc:=bbco_private.document('memberships/__ui_student___ui_org');
 perform pg_temp.ui_assert(doc->'form'->'settings'=schema->'settings','submitted policy is exposed in canonical record');
 request:='{"command":"review_application","membershipId":"__ui_student___ui_org","decision":"approved"}';
 perform pg_temp.ui_denied(student,request,'42501');perform pg_temp.ui_denied(coordinator,request,'22023');
 perform public.bbco_org_workflow(manager,request);
 doc:=bbco_private.document('memberships/__ui_student___ui_org');
 perform pg_temp.ui_assert(doc->>'status'='pending' and doc->>'approvalStage'='coordinator','President approval does not grant membership');
 perform pg_temp.ui_assert(not bbco_private.can_write(manager,'memberships/__ui_student___ui_org',doc,doc||'{"status":"approved"}','[]'),'generic approval cannot bypass coordinator');
 perform pg_temp.ui_assert(not bbco_private.can_write(student,'memberships/__ui_student___ui_org',doc,doc||'{"approvalStage":"complete"}','[]'),'student cannot forge stage');
 perform pg_temp.ui_denied(manager,request,'42501');
 perform pg_temp.ui_denied(coordinator,request||'{"decision":"revision","remarks":"Please correct"}','22023');
 -- Publishing changed policy cannot rewrite a previous applicant's terms.
 schema:=jsonb_set(schema,'{settings,requiresCoordinatorApproval}','false');
 perform public.bbco_process(manager,jsonb_build_object('command','save_draft','id',id,'organizationId','__ui_org','kind','membership','title','Policy Form','draft',schema));
 perform public.bbco_process(manager,jsonb_build_object('command','publish','id',id));
 perform public.bbco_org_workflow(coordinator,request);
 perform pg_temp.ui_assert(bbco_private.document('memberships/__ui_student___ui_org')->>'status'='approved','Coordinator final decision grants membership');
 perform pg_temp.ui_denied(coordinator,request,'40001');

 -- Configured campus registration validates answers and stores its exact requirements.
 schema:='{"fields":[{"id":"purpose","type":"short_text","label":"Purpose","required":true}],"documents":[],"settings":{"allowRevisions":true}}';
 reply:=public.bbco_process(coordinator,jsonb_build_object('command','save_draft','kind','organization_registration','title','Registration Test','draft',schema));
 campus_id:=reply->'definition'->>'id';perform public.bbco_process(coordinator,jsonb_build_object('command','publish','id',campus_id));
 perform pg_temp.ui_process_denied(student,'{"command":"campus_form","kind":"organization_registration"}','42501');
 perform pg_temp.ui_process_denied(student,'{"command":"submit_campus","kind":"organization_registration"}','42501');
 reply:=public.bbco_process(coordinator,'{"command":"campus_form","kind":"organization_registration"}');
 perform pg_temp.ui_assert(reply->'form'->>'definitionId'=campus_id,'configured campus form is offered');
 perform pg_temp.ui_process_denied(coordinator,jsonb_build_object('command','submit_campus','kind','organization_registration','definitionId',campus_id,'version',0),'40001');
 perform pg_temp.ui_process_denied(coordinator,jsonb_build_object('command','submit_campus','kind','organization_registration','definitionId',campus_id,'version',1,'answers','{}'::jsonb),'22023');
 perform pg_temp.ui_process_denied(student,'{"command":"campus_form","kind":"organization_renewal","organizationId":"__ui_org"}','42501');
 reply:=public.bbco_process(coordinator,jsonb_build_object('command','submit_campus','kind','organization_registration','definitionId',campus_id,'version',1,
    'organizationName','Test Organization','organizationDescription','Student organization','answers','{"purpose":"Serve students"}'::jsonb,'documents','[]'::jsonb));
 doc:=bbco_private.document('adminApplications/'||(reply->>'id'));
 perform pg_temp.ui_assert(doc->'form'->>'version'='1' and jsonb_array_length(doc->'answerSummary')=1 and doc->>'role'='admin','campus registration persists schema and answers without changing account role');
 perform pg_temp.ui_assert(bbco_private.document('users/__ui_student')->>'role'='student','registration does not promote applicant');

 -- Two configured renewal documents replace the legacy six-document assumption.
 select d.id::text into id from bbco_private.process_definitions d where d.scope='campus' and d.kind='organization_renewal' and d.status='active';
 perform public.bbco_process(coordinator,jsonb_build_object('command','set_status','id',id,'status','inactive'));
 schema:='{"fields":[],"documents":[{"id":"report","title":"Report","formats":["pdf"],"required":true,"signatories":[]},{"id":"budget","title":"Budget","formats":["pdf"],"required":false,"signatories":[]}],"settings":{"allowRevisions":true}}';
 reply:=public.bbco_process(coordinator,jsonb_build_object('command','save_draft','kind','organization_renewal','title','Renewal Test','draft',schema));
 id:=reply->'definition'->>'id';perform public.bbco_process(coordinator,jsonb_build_object('command','publish','id',id));
 reply:=public.bbco_process(manager,jsonb_build_object('command','submit_campus','kind','organization_renewal','organizationId','__ui_org','definitionId',id,'version',1,'answers','{}'::jsonb,
    'documents','[{"requirementId":"report","fileName":"report.pdf","url":"https://res.cloudinary.com/demo/raw/upload/report.pdf"}]'::jsonb));
 doc:=bbco_private.document('organizationRenewals/'||(reply->>'id'));
 perform pg_temp.ui_assert(doc->>'academicYear'='2026-2027' and jsonb_array_length(doc->'submittedDocuments')=1,'renewal stores selected requirements and derived year');
 perform pg_temp.ui_assert(bbco_private.can_write(coordinator,'organizationRenewals/'||(reply->>'id'),doc,doc||'{"status":"approved"}','[]'),'configured renewal can approve with optional document omitted');
 perform pg_temp.ui_assert(not bbco_private.can_write(manager,'organizationRenewals/'||(reply->>'id'),doc,doc||'{"status":"approved"}','[]'),'manager cannot approve own renewal');
 -- Revision resubmission preserves unchanged signing state and archives replaced cancelled files.
 perform public.bbco_org_workflow(manager,'{"command":"request_signatures","path":"renewalRequirements/__ui_org_2026-2027_report","officerIds":[],"includeCoordinator":true}');
 perform pg_temp.ui_assert(not bbco_private.can_write(coordinator,'organizationRenewals/'||(reply->>'id'),doc,doc||'{"status":"approved"}','[]'),'incomplete signatures still block configured renewal approval');
 perform public.bbco_commit(coordinator,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(jsonb_build_object('op','update','path','organizationRenewals/'||(reply->>'id'),'data','{"status":"revision","rejectionReason":"Correct the report"}'::jsonb))));
 request:=jsonb_build_object('command','submit_campus','kind','organization_renewal','organizationId','__ui_org','definitionId',id,'version',1,'answers','{}'::jsonb,
    'documents','[{"requirementId":"report","fileName":"report.pdf","url":"https://res.cloudinary.com/demo/raw/upload/report.pdf"}]'::jsonb);
 reply:=public.bbco_process(manager,request);
 perform pg_temp.ui_assert(bbco_private.document('renewalRequirements/__ui_org_2026-2027_report')->'signing' is not null,'unchanged file keeps its existing signature request');
 perform public.bbco_commit(coordinator,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(jsonb_build_object('op','update','path','organizationRenewals/'||(reply->>'id'),'data','{"status":"revision","rejectionReason":"Replace the report"}'::jsonb))));
 request:=jsonb_set(request,'{documents,0,url}','"https://res.cloudinary.com/demo/raw/upload/report-v2.pdf"');
 perform pg_temp.ui_process_denied(manager,request,'22023');
 perform public.bbco_org_workflow(manager,'{"command":"cancel_signatures","path":"renewalRequirements/__ui_org_2026-2027_report"}');
 reply:=public.bbco_process(manager,request);
 perform pg_temp.ui_assert(bbco_private.document('renewalRequirements/__ui_org_2026-2027_report')->'signing' is null,'replacement does not inherit a signature for another file');
 perform pg_temp.ui_assert(exists(select 1 from public.bbco_documents d where d.path like 'renewalRequirements/__ui_org_2026-2027_report_history_%' and d.data->>'archived'='true' and d.data->'signing'->>'cancelled'='true'),'cancelled signature history is archived instead of deleted');
 perform public.bbco_commit(coordinator,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(jsonb_build_object('op','update','path','organizationRenewals/'||(reply->>'id'),'data','{"status":"approved"}'::jsonb))));
 perform pg_temp.ui_assert(bbco_private.document('organizationRenewals/'||(reply->>'id'))->>'status'='approved','configured renewal approval succeeds through actual commit');
 perform pg_temp.ui_assert(not bbco_private.can_write(manager,'adminApplications/__bypass',null,'{"uid":"__ui_manager","role":"admin","status":"pending","email":"ui-manager@example.invalid"}','[]'),'generic registration cannot bypass a configured form');
 perform pg_temp.ui_assert(not bbco_private.can_write(student,'memberships/__spoof',null,'{"status":"pending","studentId":"__ui_student","organizationId":"__ui_org","approvalStage":"coordinator"}','[]'),'new applications cannot forge a coordinator stage');
 perform pg_temp.ui_assert(not bbco_private.can_write(coordinator,'organizationRenewals/'||(reply->>'id'),doc||'{"status":"approved"}',doc||'{"status":"revision"}','[]'),'a stale revision decision cannot overwrite an approved renewal');
 insert into public.bbco_documents(path,data) values('organizationDocuments/__ui_png','{"organizationId":"__ui_org","fileName":"Scan","fileUrl":"","documentUrl":"https://res.cloudinary.com/demo/image/upload/scan.png"}');
 perform pg_temp.ui_denied(manager,'{"command":"request_signatures","path":"organizationDocuments/__ui_png"}','22023');
 perform pg_temp.ui_assert(not has_function_privilege('authenticated','public.bbco_process(jsonb,jsonb)','execute'),'process RPC remains service-only');
end; $$;
