-- Classification is explicit metadata; it never changes the document's review/signature state.
alter function public.bbco_org_workflow(jsonb,jsonb) rename to bbco_org_workflow_before_classification;
create function public.bbco_org_workflow(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    record_path text:=p_request->>'path'; uid text:=p_actor->>'uid'; doc jsonb;
    purpose text:=p_request->>'purpose'; org text;
begin
    if p_request->>'command' is distinct from 'classify_document' then
        return public.bbco_org_workflow_before_classification(p_actor,p_request); end if;
    if coalesce(uid,'')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if coalesce(record_path,'') !~ '^organizationDocuments/[^/]+$' then
        raise exception 'Choose an organization document.' using errcode='22023'; end if;
    perform pg_advisory_xact_lock(hashtextextended(record_path,0));
    select d.data into doc from public.bbco_documents d where d.path=record_path for update;
    if doc is null then raise exception 'This document is unavailable.' using errcode='P0002'; end if;
    org:=doc->>'organizationId';
    if not (coalesce(bbco_private.manages(p_actor,org),false) or coalesce(bbco_private.is_coordinator(p_actor),false)) then
        raise exception 'Organization manager access is required.' using errcode='42501'; end if;
    if coalesce(purpose,'') not in ('officer_list','general') or coalesce((doc->>'archived')::boolean,false) then
        raise exception 'Choose a purpose for an active organization document.' using errcode='22023'; end if;
    doc:=doc||jsonb_build_object('documentPurpose',purpose,'purposeClassifiedBy',uid,'purposeClassifiedAt',bbco_private.epoch_ms(now()));
    update public.bbco_documents d set data=doc,version=nextval('bbco_private.document_version'),updated_at=now() where d.path=record_path;
    perform bbco_private.audit(p_actor,'document.classified',record_path,org,jsonb_build_object('purpose',purpose));
    return jsonb_build_object('ok',true,'document',doc);
end;
$$;
revoke all on function public.bbco_org_workflow(jsonb,jsonb),public.bbco_org_workflow_before_classification(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_org_workflow(jsonb,jsonb),public.bbco_org_workflow_before_classification(jsonb,jsonb) to service_role;
