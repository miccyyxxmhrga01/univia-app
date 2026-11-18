-- Run inside BEGIN/ROLLBACK after the officer migration; no sample data is committed.
create function pg_temp.officer_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Officer check failed: %',label; end if; end;
$$;
insert into public.bbco_documents(path,data) values
 ('users/__officer_manager','{"uid":"__officer_manager","role":"student","email":"officer-manager@workspace.invalid"}'),
 ('users/__officer_current','{"uid":"__officer_current","role":"student","email":"current-officer@workspace.invalid"}'),
 ('users/__officer_other','{"uid":"__officer_other","role":"student","email":"other-officer@workspace.invalid"}'),
 ('users/__officer_stale','{"uid":"__officer_stale","role":"student","email":"stale-officer@workspace.invalid"}'),
 ('users/__officer_student','{"uid":"__officer_student","role":"student","email":"ordinary-student@workspace.invalid"}'),
 ('organizations/__officer_org','{"orgName":"Officer Layout Organization","adminUid":"__officer_manager","currentAcademicYear":"2026-2027"}'),
 ('memberships/__officer_current___officer_org','{"studentId":"__officer_current","organizationId":"__officer_org","status":"approved","role":"officer","position":"Secretary","officerTerm":"2026-2027"}'),
 ('memberships/__officer_other___officer_org','{"studentId":"__officer_other","organizationId":"__officer_org","status":"approved","role":"officer","position":"Treasurer","officerTerm":"2026-2027"}'),
 ('memberships/__officer_stale___officer_org','{"studentId":"__officer_stale","organizationId":"__officer_org","status":"approved","role":"officer","position":"Auditor","officerTerm":"2025-2026"}'),
 ('organizationDocuments/__officer_file','{"organizationId":"__officer_org","fileName":"Officer review.pdf","fileUrl":"https://example.invalid/review.pdf"}'),
 ('organizationDocuments/__officer_second','{"organizationId":"__officer_org","fileName":"Second review.pdf","fileUrl":"https://example.invalid/second.pdf"}'),
 ('organizationDocuments/__officer_elsewhere','{"organizationId":"__other_org","fileName":"Other organization.pdf","fileUrl":"https://example.invalid/other.pdf"}');
insert into bbco_private.onboarding_accounts(uid) values ('__officer_manager'),('__officer_current'),('__officer_other'),('__officer_stale'),('__officer_student');
do $$
declare
 manager jsonb:='{"uid":"__officer_manager","email":"officer-manager@workspace.invalid","email_verified":true}';
 officer jsonb:='{"uid":"__officer_current","email":"current-officer@workspace.invalid","email_verified":true}';
 other_officer jsonb:='{"uid":"__officer_other","email":"other-officer@workspace.invalid","email_verified":true}';
 stale jsonb:='{"uid":"__officer_stale","email":"stale-officer@workspace.invalid","email_verified":true}';
 student jsonb:='{"uid":"__officer_student","email":"ordinary-student@workspace.invalid","email_verified":true}';
 path text:='organizationDocuments/__officer_file'; doc jsonb; result jsonb; review_id text; sign_id text; responded_at text; count_before bigint;
 signature text:=encode(decode('89504e470d0a1a0a0000000d49484452000002d0000000b40000000000000000','hex'),'base64');
begin
 perform pg_temp.officer_assert(not has_function_privilege('authenticated','public.bbco_org_workflow(jsonb,jsonb)','execute'),'workflow remains service-only');
 perform pg_temp.officer_assert(bbco_private.active_officer(officer,'__officer_org'),'current officer has access');
 perform pg_temp.officer_assert(not bbco_private.active_officer(stale,'__officer_org'),'past-term officer has no active access');
 perform pg_temp.officer_assert(not bbco_private.active_officer(student,'__officer_org'),'profile role is insufficient');
 doc:=bbco_private.document(path);
 perform pg_temp.officer_assert(bbco_private.can_read(officer,path,doc),'current officer can read organization files');
 perform pg_temp.officer_assert(not bbco_private.can_read(student,path,doc),'ordinary Student cannot read officer files');
 perform pg_temp.officer_assert(not bbco_private.can_read(stale,path,doc),'past-term officer cannot read officer files');
 perform pg_temp.officer_assert(not bbco_private.can_read(officer,'organizationDocuments/__officer_elsewhere',bbco_private.document('organizationDocuments/__officer_elsewhere')),'officer cannot read other organization files');
 perform pg_temp.officer_assert(not bbco_private.can_write(officer,path,doc,doc||'{"status":"approved"}','[]'),'officer cannot become a document manager');
 begin
  perform public.bbco_org_workflow(officer,jsonb_build_object('command','request_reviews','path',path,'officerIds',jsonb_build_array('__officer_current___officer_org')));
  raise exception 'Expected officer assignment denial';
 exception when insufficient_privilege then null; end;
 begin
  perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_reviews','path',path,'officerIds',jsonb_build_array('__officer_stale___officer_org')));
  raise exception 'Expected expired officer denial';
 exception when invalid_parameter_value then null; end;
 begin
  perform public.bbco_org_workflow(manager,jsonb_build_object('path',path,'officerIds',jsonb_build_array('__officer_current___officer_org')));
  raise exception 'Expected missing command validation';
 exception when invalid_parameter_value then null; end;
 perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_reviews','path',path,'description','Review the financial statement.','dueAt',floor(extract(epoch from now())*1000)+86400000,'documentCategory','Reports','officerIds',jsonb_build_array('__officer_current___officer_org')));
 doc:=bbco_private.document(path);review_id:=doc->'reviewing'->>'requestId';
 perform pg_temp.officer_assert(doc->>'documentCategory'='Reports' and doc->'reviewing'->>'description'='Review the financial statement.','assignment metadata is persisted');
 perform pg_temp.officer_assert(doc->'reviewing'->>'requestedBy'='__officer_manager','assignment is bound to the manager');
 result:=public.bbco_org_workflow(officer,jsonb_build_object('command','document_info','path',path));
 perform pg_temp.officer_assert((result->>'mayReview')::boolean and not (result->>'mayManage')::boolean,'assigned reviewer has review access only');
 result:=public.bbco_org_workflow(other_officer,jsonb_build_object('command','document_info','path',path));
 perform pg_temp.officer_assert(not (result->>'mayReview')::boolean,'other officer cannot review an unassigned task');
 perform pg_temp.officer_assert(not bbco_private.can_write(manager,path,doc,jsonb_set(doc,'{reviewing,required}','[]'),'[]'),'manager cannot forge review results');
 perform pg_temp.officer_assert(not bbco_private.can_write(manager,path,doc,doc||'{"fileUrl":"https://example.invalid/replaced.pdf"}','[]'),'reviewed file cannot silently change');
 begin
  perform public.bbco_org_workflow(other_officer,jsonb_build_object('command','review_document','path',path,'requestId',review_id,'decision','reviewed','userId','__officer_current'));
  raise exception 'Expected reviewer spoof denial';
 exception when insufficient_privilege then null; end;
 begin
  perform public.bbco_org_workflow(officer,jsonb_build_object('command','review_document','path',path,'requestId','stale','decision','reviewed'));
  raise exception 'Expected stale review denial';
 exception when serialization_failure then null; end;
 begin
  perform public.bbco_org_workflow(officer,jsonb_build_object('command','review_document','path',path,'requestId',review_id,'decision','rejected','remarks',''));
  raise exception 'Expected rejection reason validation';
 exception when invalid_parameter_value then null; end;
 perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_signatures','path',path,'description','Sign after reviewing.','officerIds',jsonb_build_array('__officer_current___officer_org')));
 doc:=bbco_private.document(path);sign_id:=doc->'signing'->>'requestId';
 begin
  perform public.bbco_org_workflow(officer,jsonb_build_object('command','sign_document','path',path,'requestId',sign_id,'signaturePng',signature));
  raise exception 'Expected review before signature validation';
 exception when invalid_parameter_value then null; end;
 perform public.bbco_org_workflow(officer,jsonb_build_object('command','review_document','path',path,'requestId',review_id,'decision','reviewed','remarks','Checked requirements.','userId','forged-manager'));
 doc:=bbco_private.document(path);responded_at:=doc->'reviewing'->'required'->0->>'respondedAt';
 perform pg_temp.officer_assert(doc->'reviewing'->'required'->0->>'reviewedBy'='__officer_current','review identity comes from authenticated actor');
 select count(*) into count_before from public.bbco_documents where collection_path='notifications' and data->>'type'='document_review_result';
 perform public.bbco_org_workflow(officer,jsonb_build_object('command','review_document','path',path,'requestId',review_id,'decision','reviewed','remarks','Checked requirements.'));
 perform pg_temp.officer_assert(bbco_private.document(path)->'reviewing'->'required'->0->>'respondedAt'=responded_at,'retry preserves the original review timestamp');
 perform pg_temp.officer_assert((select count(*) from public.bbco_documents where collection_path='notifications' and data->>'type'='document_review_result')=count_before,'retry does not duplicate notifications');
 begin
  perform public.bbco_org_workflow(officer,jsonb_build_object('command','review_document','path',path,'requestId',review_id,'decision','rejected','remarks','Changed my mind.'));
  raise exception 'Expected recorded review immutability';
 exception when serialization_failure then null; end;
 perform public.bbco_org_workflow(officer,jsonb_build_object('command','sign_document','path',path,'requestId',sign_id,'signaturePng',signature));
 doc:=bbco_private.document(path);
 perform pg_temp.officer_assert(doc->'signing'->'required'->1->>'signedBy'='__officer_current','reviewed officer can record the required signature');
 perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_reviews','path','organizationDocuments/__officer_second','officerIds',jsonb_build_array('__officer_current___officer_org','__officer_other___officer_org')));
 doc:=bbco_private.document('organizationDocuments/__officer_second');review_id:=doc->'reviewing'->>'requestId';
 perform public.bbco_org_workflow(officer,jsonb_build_object('command','review_document','path','organizationDocuments/__officer_second','requestId',review_id,'decision','rejected','remarks','Please correct the totals.'));
 perform public.bbco_org_workflow(manager,jsonb_build_object('command','cancel_reviews','path','organizationDocuments/__officer_second'));
 doc:=bbco_private.document('organizationDocuments/__officer_second');
 perform pg_temp.officer_assert(doc->'reviewing'->>'cancelled'='true' and exists(select 1 from jsonb_array_elements(doc->'reviewing'->'required') r where r->>'status'='rejected'),'cancellation preserves review decisions');
 update public.bbco_documents d set data=d.data||'{"role":"member"}' where d.path='memberships/__officer_current___officer_org';
 perform pg_temp.officer_assert(not bbco_private.can_read(officer,path,bbco_private.document(path)),'removed officer loses document access');
 begin
  perform public.bbco_org_workflow(officer,jsonb_build_object('command','document_info','path',path));
  raise exception 'Expected revoked reader denial';
 exception when insufficient_privilege then null; end;
 perform pg_temp.officer_assert(exists(select 1 from public.bbco_documents where collection_path='notifications' and data->>'userId'='__officer_current' and data->>'type'='document_review'),'assigned officer receives a real review notification');
 perform pg_temp.officer_assert(exists(select 1 from public.bbco_documents where collection_path='notifications' and data->>'userId'='__officer_manager' and data->>'type'='document_review_result'),'manager receives a real review result');
end;
$$;
