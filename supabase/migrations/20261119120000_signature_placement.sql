-- A signer may choose where the drawn signature goes on the page. The spot is stored on that signer's recorded
-- entry as fractions of the displayed page ({"x":0..1,"y":0..1}, the centre of the signature). document_info
-- advertises the capability; without it the app keeps placing signatures in the page footer.
alter function public.bbco_org_workflow(jsonb,jsonb) rename to bbco_org_workflow_before_signature_placement;
create function public.bbco_org_workflow(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    command text := p_request->>'command'; record_path text := p_request->>'path'; spot jsonb := p_request->'placement';
    before_doc jsonb; result jsonb; doc jsonb; entry jsonb; previous jsonb; updated jsonb := '[]'; slot bigint;
    spot_x numeric; spot_y numeric; placed boolean := false;
begin
    if command='document_info' then
        return public.bbco_org_workflow_before_signature_placement(p_actor,p_request)||jsonb_build_object('signaturePlacement',true);
    end if;
    if command is distinct from 'sign_document' or spot is null or jsonb_typeof(spot)='null'
        or record_path is null or record_path !~ '^(organizationDocuments|renewalRequirements)/[^/]+$' then
        return public.bbco_org_workflow_before_signature_placement(p_actor,p_request);
    end if;
    if jsonb_typeof(spot)<>'object' or jsonb_typeof(spot->'x') is distinct from 'number' or jsonb_typeof(spot->'y') is distinct from 'number' then
        raise exception 'Choose where to place your signature.' using errcode='22023'; end if;
    spot_x := (spot->>'x')::numeric; spot_y := (spot->>'y')::numeric;
    if spot_x<0 or spot_x>1 or spot_y<0 or spot_y>1 then
        raise exception 'Choose a spot on the page for your signature.' using errcode='22023'; end if;
    perform pg_advisory_xact_lock(hashtextextended(record_path,0));
    select d.data into before_doc from public.bbco_documents d where d.path=record_path for update;
    -- Every signing rule (signer, request, image, page) is still enforced by the existing workflow.
    result := public.bbco_org_workflow_before_signature_placement(p_actor,p_request);
    select d.data into doc from public.bbco_documents d where d.path=record_path for update;
    -- Only the entries this call signed get the spot; earlier signatures keep theirs.
    for entry, slot in select e.value, e.ordinality from jsonb_array_elements(coalesce(doc->'signing'->'required','[]'::jsonb)) with ordinality e loop
        previous := before_doc->'signing'->'required'->(slot::integer-1);
        if entry->>'status'='signed' and previous->>'status' is distinct from 'signed' then
            entry := entry||jsonb_build_object('placement',jsonb_build_object('x',round(spot_x,4),'y',round(spot_y,4)));
            placed := true;
        end if;
        updated := updated||jsonb_build_array(entry);
    end loop;
    if not placed then return result; end if;
    doc := jsonb_set(doc,'{signing,required}',updated);
    update public.bbco_documents d set data=doc,version=nextval('bbco_private.document_version'),updated_at=now() where d.path=record_path;
    return jsonb_build_object('ok',true,'document',doc);
end;
$$;
revoke all on function public.bbco_org_workflow(jsonb,jsonb),public.bbco_org_workflow_before_signature_placement(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_org_workflow(jsonb,jsonb),public.bbco_org_workflow_before_signature_placement(jsonb,jsonb) to service_role;
