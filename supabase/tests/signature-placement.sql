-- Run after 20261119120000_signature_placement inside BEGIN/ROLLBACK. No fixture or notification is committed.
create function pg_temp.placement_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Signature placement check failed: %',label; end if; end;
$$;
insert into public.bbco_documents(path,data) values
 ('users/__place_manager', '{"uid":"__place_manager","email":"place-manager@example.invalid","role":"student","fullName":"Placement Manager"}'),
 ('users/__place_officer', '{"uid":"__place_officer","email":"place-officer@example.invalid","role":"student","fullName":"Placement Officer"}'),
 ('organizations/__place_org', '{"orgName":"Placement Organization","adminUid":"__place_manager","currentAcademicYear":"2026-2027","category":"normal"}'),
 ('memberships/__place_officer___place_org', '{"organizationId":"__place_org","studentId":"__place_officer","status":"approved","role":"officer","position":"Secretary","officerTerm":"2026-2027"}'),
 ('organizationDocuments/__place_file', '{"organizationId":"__place_org","fileName":"Placement check.pdf","fileUrl":"https://example.invalid/placement.pdf","status":"approved"}');
insert into bbco_private.onboarding_accounts(uid) values ('__place_manager'),('__place_officer');
do $$
declare
    manager jsonb:='{"uid":"__place_manager","email":"place-manager@example.invalid","email_verified":true}';
    officer jsonb:='{"uid":"__place_officer","email":"place-officer@example.invalid","email_verified":true}';
    path text:='organizationDocuments/__place_file'; doc jsonb; info jsonb; request_id text;
    signature text:=encode(decode('89504e470d0a1a0a0000000d49484452000002d0000000b40000000000000000','hex'),'base64');
begin
    perform pg_temp.placement_assert(not has_function_privilege('authenticated','public.bbco_org_workflow(jsonb,jsonb)','execute'),'direct RPC stays denied');
    perform pg_temp.placement_assert(not has_function_privilege('authenticated','public.bbco_org_workflow_before_signature_placement(jsonb,jsonb)','execute'),'wrapped RPC stays denied');
    info:=public.bbco_org_workflow(manager,jsonb_build_object('command','document_info','path',path));
    perform pg_temp.placement_assert((info->>'signaturePlacement')::boolean and (info->>'mayManage')::boolean,'document_info advertises placement and keeps access fields');
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','request_signatures','path',path,'officerIds',jsonb_build_array('__place_officer___place_org')));
    request_id:=bbco_private.document(path)->'signing'->>'requestId';
    begin
        perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature,'placement',jsonb_build_object('x',1.5,'y',0.2)));
        raise exception 'Expected off-page placement denial';
    exception when invalid_parameter_value then null; end;
    begin
        perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature,'placement',jsonb_build_object('x','0.5','y',0.2)));
        raise exception 'Expected non-numeric placement denial';
    exception when invalid_parameter_value then null; end;
    perform pg_temp.placement_assert(bbco_private.document(path)->'signing'->'required'->0->>'status'='pending','rejected placement records no signature');
    begin
        perform public.bbco_org_workflow(officer,jsonb_build_object('command','sign_document','path',path,'requestId','stale','signaturePng',signature,'placement',jsonb_build_object('x',0.5,'y',0.5)));
        raise exception 'Expected stale request denial through the wrapper';
    exception when serialization_failure then null; end;
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature,'pageNumber',1,'placement',jsonb_build_object('x',0.7,'y',0.82)));
    doc:=bbco_private.document(path);
    perform pg_temp.placement_assert(doc->'signing'->'required'->0->>'status'='signed' and doc->'signing'->'required'->0->>'signedBy'='__place_manager','manager signature recorded');
    perform pg_temp.placement_assert((doc->'signing'->'required'->0->'placement'->>'x')::numeric=0.7 and (doc->'signing'->'required'->0->'placement'->>'y')::numeric=0.82,'manager spot stored');
    perform pg_temp.placement_assert(doc->'signing'->'required'->1->'placement' is null and doc->'signing'->'required'->1->>'status'='pending','unsigned officer has no spot');
    perform public.bbco_org_workflow(manager,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature,'placement',jsonb_build_object('x',0.1,'y',0.1)));
    perform pg_temp.placement_assert((bbco_private.document(path)->'signing'->'required'->0->'placement'->>'x')::numeric=0.7,'a recorded signature cannot be moved afterwards');
    perform public.bbco_org_workflow(officer,jsonb_build_object('command','sign_document','path',path,'requestId',request_id,'signaturePng',signature));
    doc:=bbco_private.document(path);
    perform pg_temp.placement_assert(doc->'signing'->'required'->1->>'status'='signed' and doc->'signing'->'required'->1->'placement' is null,'signing without a spot still works (page footer)');
    perform pg_temp.placement_assert((doc->'signing'->'required'->0->'placement'->>'y')::numeric=0.82,'other signers keep their spots');
    perform pg_temp.placement_assert(not bbco_private.can_write(manager,path,doc,jsonb_set(doc,'{signing,required,0,placement}','{"x":0.1,"y":0.1}'),'[]'),'clients cannot move a recorded signature directly');
end;
$$;
