-- Run after the migration inside BEGIN/ROLLBACK. No fixture or notification is committed.
create function pg_temp.workspace_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Workspace check failed: %',label; end if; end;
$$;
insert into public.bbco_documents(path,data) values
 ('users/__workspace_manager', '{"uid":"__workspace_manager","email":"manager@example.invalid","role":"student","fullName":"Layout Manager"}'),
 ('users/__workspace_officer', '{"uid":"__workspace_officer","email":"officer@example.invalid","role":"student","fullName":"Layout Officer"}'),
 ('users/__workspace_student', '{"uid":"__workspace_student","email":"student@example.invalid","role":"student","fullName":"Layout Student"}'),
 ('organizations/__workspace_org', '{"orgName":"Layout Organization","adminUid":"__workspace_manager","currentAcademicYear":"2026-2027","category":"normal"}'),
 ('memberships/__workspace_officer___workspace_org', '{"organizationId":"__workspace_org","studentId":"__workspace_officer","status":"approved","role":"officer","position":"Treasurer","officerTerm":"2026-2027"}'),
 ('memberships/__workspace_student___workspace_org', '{"organizationId":"__workspace_org","studentId":"__workspace_student","status":"pending","role":"member"}'),
 ('organizationDocuments/__workspace_file', '{"organizationId":"__workspace_org","fileName":"Layout check.pdf","fileUrl":"https://example.invalid/layout.pdf","status":"uploaded"}');
insert into bbco_private.onboarding_accounts(uid) values ('__workspace_manager'),('__workspace_officer'),('__workspace_student');
insert into bbco_private.coordinators(email,firebase_uid) values ('coordinator@example.invalid','__workspace_coordinator');
do $$
declare
    manager jsonb:='{"uid":"__workspace_manager","email":"manager@example.invalid","email_verified":true}';
    officer jsonb:='{"uid":"__workspace_officer","email":"officer@example.invalid","email_verified":true}';
    student jsonb:='{"uid":"__workspace_student","email":"student@example.invalid","email_verified":true}';
    coordinator jsonb:='{"uid":"__workspace_coordinator","email":"coordinator@example.invalid","email_verified":true}';
    path text:='organizationDocuments/__workspace_file'; old_data jsonb; doc jsonb; request_id text;
    signature text:=encode(decode('89504e470d0a1a0a0000000d49484452000002d0000000b40000000000000000','hex'),'base64');
begin
    perform pg_temp.workspace_assert(not has_function_privilege('anon','public.bbco_org_workflow(jsonb,jsonb)','execute'),'anonymous RPC denied');
    perform pg_temp.workspace_assert(not has_function_privilege('authenticated','public.bbco_org_workflow(jsonb,jsonb)','execute'),'direct actor forgery denied');
    begin
        perform public.bbco_org_workflow(student,jsonb_build_object('command','review_application','membershipId','__workspace_student___workspace_org','decision','approved'));
        raise exception 'Expected permission denial';
    exception when insufficient_privilege then null; end;
    begin
        perform public.bbco_org_workflow(manager,jsonb_build_object('command','review_application','organizationId','other_org','membershipId','__workspace_student___workspace_org','decision','approved'));
        raise exception 'Expected organization mismatch denial';
    exception when insufficient_privilege then null; end;
    begin
        perform public.bbco_org_workflow(manager,'{"command":"assign_officer","membershipId":"__workspace_student___workspace_org","position":"Secretary","term":"2026-2027"}');
        raise exception 'Expected pending-member denial';
    exception when invalid_parameter_value then null; end;
    perform public.bbco_org_workflow(manager,'{"command":"review_application","membershipId":"__workspace_student___workspace_org","decision":"revision","remarks":"Please upload the missing form."}');
    doc:=bbco_private.document('memberships/__workspace_student___workspace_org');
    perform pg_temp.workspace_assert(doc->>'status'='revision' and doc->>'reviewedBy'='__workspace_manager','revision saved with actor');
    perform pg_temp.workspace_assert(bbco_private.can_write(student,'memberships/__workspace_student___workspace_org',doc,doc||'{"status":"pending"}', '[]'),'student can resubmit revision');
    perform pg_temp.workspace_assert(not bbco_private.can_write(student,'memberships/__workspace_student___workspace_org',doc,doc||'{"status":"pending","role":"officer","position":"President"}', '[]'),'applicant cannot preselect officer privileges');
    perform pg_temp.workspace_assert(not bbco_private.can_write(student,'memberships/__workspace_student___workspace_org',doc,doc||'{"status":"pending","reviewedBy":"forged-manager"}', '[]'),'applicant cannot forge review identity');
    perform pg_temp.workspace_assert(bbco_private.can_write(student,'memberships/__workspace_student___workspace_org',doc,'{"status":"pending","studentId":"__workspace_student","organizationId":"__workspace_org","submittedDocuments":[],"applicationNote":"Corrected form"}', '[]'),'actual replacement form can resubmit revision');

    begin
        perform public.bbco_commit(student,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(jsonb_build_object('op','update','path','memberships/__workspace_student___workspace_org','data','{"status":"pending","role":"officer","position":"President"}'::jsonb))));
        raise exception 'Expected generic commit officer forgery denial';
    exception when insufficient_privilege then null; end;
    perform public.bbco_commit(student,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(jsonb_build_object('op','set','path','memberships/__workspace_student___workspace_org','data','{"status":"pending","studentId":"__workspace_student","organizationId":"__workspace_org","submittedDocuments":[],"applicationNote":"Corrected form"}'::jsonb))));
    perform pg_temp.workspace_assert(bbco_private.document('memberships/__workspace_student___workspace_org')->>'status'='pending','replacement form is actually committed before review');
    perform public.bbco_org_workflow(manager,'{"command":"review_application","membershipId":"__workspace_student___workspace_org","decision":"approved","remarks":"Approved."}');
    perform public.bbco_org_workflow(manager,'{"command":"assign_officer","membershipId":"__workspace_student___workspace_org","position":"Secretary","term":"2026-2027"}');
    doc:=bbco_private.document('memberships/__workspace_student___workspace_org');
    perform pg_temp.workspace_assert(doc->>'role'='officer' and jsonb_array_length(doc->'officerHistory')=1,'officer assigned with history');
    perform pg_temp.workspace_assert(not bbco_private.is_admin(student),'officer position never grants manager permissions');
    perform pg_temp.workspace_assert(not bbco_private.can_write(manager,'memberships/__workspace_student___workspace_org',doc,doc||'{"officerHistory":[]}','[]'),'client cannot forge officer history');
    perform pg_temp.workspace_assert(bbco_private.officer_term_active('2026-2027','2026 – 2027'),'academic year punctuation is normalized');
    update public.bbco_documents d set data=d.data||'{"officerTerm":"2025-2026"}' where d.path='memberships/__workspace_officer___workspace_org';
    begin
        perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_signatures','path',path,'officerIds',jsonb_build_array('__workspace_officer___workspace_org')));
        raise exception 'Expected expired-term officer denial';
    exception when invalid_parameter_value then null; end;
    update public.bbco_documents d set data=d.data||'{"officerTerm":"2026-2027"}' where d.path='memberships/__workspace_officer___workspace_org';
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_signatures','path',path,'officerIds',jsonb_build_array('__workspace_officer___workspace_org'),'includeCoordinator',true));
    doc:=bbco_private.document(path);request_id:=doc->'signing'->>'requestId';
    perform pg_temp.workspace_assert(jsonb_array_length(doc->'signing'->'required')=3,'manager officer and coordinator requested');
    perform pg_temp.workspace_assert(bbco_private.document_signer(officer,doc),'current officer is eligible');
    perform pg_temp.workspace_assert(not bbco_private.document_signer(student,doc),'unrequested student cannot sign');
    perform pg_temp.workspace_assert(bbco_private.can_read(student,path,doc),'current approved officer can read organization documents');
    perform pg_temp.workspace_assert(bbco_private.can_read(officer,path,doc),'requested officer can read document');
    perform pg_temp.workspace_assert(not bbco_private.can_write(manager,path,doc,jsonb_set(doc,'{signing,required}','[]'),'[]'),'manager cannot forge signing state');
    perform pg_temp.workspace_assert(not bbco_private.can_write(coordinator,path,doc,jsonb_set(doc,'{signing,required}','[]'),'[]'),'Coordinator cannot forge signing state');
    perform pg_temp.workspace_assert(not bbco_private.can_write(manager,path,doc,doc||'{"fileUrl":"https://example.invalid/replaced.pdf"}','[]'),'requested file cannot silently change');
    begin
        perform public.bbco_org_workflow(student,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'userId','__workspace_manager','signaturePng',signature));
        raise exception 'Expected signer spoof denial';
    exception when insufficient_privilege then null; end;
    begin
        perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId','stale','signaturePng',signature));
        raise exception 'Expected stale request denial';
    exception when serialization_failure then null; end;
    begin
        perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature,'pageNumber',0));
        raise exception 'Expected invalid page denial';
    exception when invalid_parameter_value then null; end;
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature));
    doc:=bbco_private.document(path);
    perform pg_temp.workspace_assert(doc->'signing'->'required'->0->>'signedBy'='__workspace_manager','signed identity comes from actor');
    perform pg_temp.workspace_assert(doc->'signing'->'required'->0->>'signedEmail'='manager@example.invalid','signed email comes from actor');
    perform pg_temp.workspace_assert(bbco_private.officer_room(officer,'officers___workspace_org'),'officer room allows active officer');
    update public.bbco_documents d set data=d.data||'{"role":"member"}' where d.path='memberships/__workspace_officer___workspace_org';
    perform pg_temp.workspace_assert(not bbco_private.officer_room(officer,'officers___workspace_org'),'removed officer loses room access');
    begin
        perform public.bbco_org_workflow(officer,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature));
        raise exception 'Expected revoked signer denial';
    exception when insufficient_privilege then null; end;
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','cancel_signatures','path',path));
    doc:=bbco_private.document(path);
    perform pg_temp.workspace_assert(doc->'signing'->>'cancelled'='true','incomplete request can be cancelled');
    perform pg_temp.workspace_assert(doc->'signing'->'required'->0->>'status'='signed','cancellation preserves recorded signatures');
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','archive_document','path',path));
    perform pg_temp.workspace_assert(bbco_private.document(path)->>'archived'='true','archive retains record');
    update public.bbco_documents d set data=d.data||'{"role":"officer"}' where d.path='memberships/__workspace_officer___workspace_org';
    path:='organizationDocuments/__workspace_complete';
    insert into public.bbco_documents(path,data) values ('organizationDocuments/__workspace_complete','{"organizationId":"__workspace_org","fileName":"Complete signing.pdf","fileUrl":"https://example.invalid/complete.pdf"}');
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_signatures','path',path,'officerIds',jsonb_build_array('__workspace_officer___workspace_org'),'includeCoordinator',true));
    request_id:=bbco_private.document(path)->'signing'->>'requestId';
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature));
    perform public.bbco_org_workflow(officer,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature));
    perform public.bbco_org_workflow(coordinator,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature));
    doc:=bbco_private.document(path);
    perform pg_temp.workspace_assert((select count(*)=3 from jsonb_array_elements(doc->'signing'->'required') signer where signer->>'status'='signed'),'all requested signatures are persisted');
    perform pg_temp.workspace_assert(doc->'signing'->'required'->2->>'signedBy'='__workspace_coordinator','Coordinator attestation uses trusted account');
    perform pg_temp.workspace_assert(exists(select 1 from public.bbco_documents where collection_path='notifications' and data->>'userId'='__workspace_student'),'application updates produce private notification');
end;
$$;
