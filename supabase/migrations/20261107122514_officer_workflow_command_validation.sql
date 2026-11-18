-- A missing command must fail closed instead of falling through to review assignment.
create or replace function public.bbco_org_workflow(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    command text:=p_request->>'command'; uid text:=p_actor->>'uid'; record_path text:=p_request->>'path';
    doc jsonb; org text; organization jsonb; result jsonb; member jsonb; entry jsonb;
    required jsonb:='[]'; updated jsonb:='[]'; reviewing jsonb; member_id text; ids jsonb;
    now_ms bigint:=floor(extract(epoch from clock_timestamp())*1000); due_at bigint;
    description text:=btrim(coalesce(p_request->>'description','')); category text:=coalesce(p_request->>'documentCategory','Organization');
    decision text:=p_request->>'decision'; remarks text:=btrim(coalesce(p_request->>'remarks','')); found_reviewer boolean:=false; review_changed boolean:=false;
begin
    if command is null or command not in ('document_info','request_signatures','sign_document','request_reviews','review_document','cancel_reviews') then
        return public.bbco_org_workflow_before_officer_workspace(p_actor,p_request);
    end if;
    if coalesce(uid,'')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if record_path is null or record_path !~ '^(organizationDocuments|renewalRequirements)/[^/]+$' then
        raise exception 'Invalid document.' using errcode='22023'; end if;
    perform pg_advisory_xact_lock(hashtextextended(record_path,0));
    select d.data into doc from public.bbco_documents d where d.path=record_path for update;
    if doc is null then raise exception 'This document is unavailable.' using errcode='P0002'; end if;
    org:=doc->>'organizationId'; organization:=bbco_private.document('organizations/'||org);
    if command='document_info' then
        if not coalesce(bbco_private.can_read(p_actor,record_path,doc),false) then
            raise exception 'Document access denied.' using errcode='42501'; end if;
        return jsonb_build_object('document',doc,'currentOfficerTerm',organization->>'currentAcademicYear',
            'mayManage',coalesce(bbco_private.manages(p_actor,org),false) or bbco_private.is_coordinator(p_actor),
            'maySign',bbco_private.document_signer(p_actor,doc) and not bbco_private.review_blocks_signing(p_actor,doc),
            'mayReview',bbco_private.document_reviewer(p_actor,doc),'userId',uid);
    end if;
    if command='sign_document' then
        if bbco_private.review_blocks_signing(p_actor,doc) then
            raise exception 'Complete your assigned review before signing.' using errcode='22023'; end if;
        return public.bbco_org_workflow_before_officer_workspace(p_actor,p_request);
    end if;
    if command in ('request_signatures','request_reviews') then
        if length(description)>1000 then raise exception 'Use a description of at most 1000 characters.' using errcode='22023'; end if;
        if coalesce(p_request->>'dueAt','0') !~ '^[0-9]{1,13}$' then raise exception 'Choose a valid due date.' using errcode='22023'; end if;
        due_at:=coalesce((p_request->>'dueAt')::bigint,0);
        if due_at>4102444800000 then raise exception 'Choose a valid due date.' using errcode='22023'; end if;
    end if;
    if command='request_signatures' then
        if coalesce((doc->>'archived')::boolean,false) then raise exception 'Archived documents cannot receive new requests.' using errcode='22023'; end if;
        result:=public.bbco_org_workflow_before_officer_workspace(p_actor,p_request);
        doc:=result->'document';
        doc:=jsonb_set(doc,'{signing}',doc->'signing'||jsonb_build_object('description',description,'dueAt',due_at));
    elsif command='review_document' then
        if coalesce((doc->>'archived')::boolean,false) or not bbco_private.document_reviewer(p_actor,doc) then
            raise exception 'Only an active assigned officer can record this review.' using errcode='42501'; end if;
        reviewing:=doc->'reviewing';
        if reviewing->>'requestId' is distinct from p_request->>'requestId' then
            raise exception 'This review request changed. Reopen the document.' using errcode='40001'; end if;
        if decision is null or decision not in ('reviewed','rejected') or length(remarks)>2000 or (decision='rejected' and remarks='') then
            raise exception 'Choose a review decision and include a reason for rejection.' using errcode='22023'; end if;
        for entry in select * from jsonb_array_elements(reviewing->'required') loop
            if entry->>'userId'=uid and bbco_private.document_reviewer(p_actor,jsonb_set(doc,'{reviewing,required}',jsonb_build_array(entry))) then
                found_reviewer:=true;
                if entry->>'status'='pending' then review_changed:=true;entry:=entry||jsonb_build_object('status',decision,'remarks',remarks,'respondedAt',now_ms,'reviewedBy',uid);
                elsif entry->>'status' is distinct from decision or coalesce(entry->>'remarks','')<>remarks then
                    raise exception 'Your review is already recorded. A changed document needs a new version.' using errcode='40001'; end if;
            end if;
            updated:=updated||jsonb_build_array(entry);
        end loop;
        if not found_reviewer then raise exception 'Review assignment unavailable.' using errcode='42501'; end if;
        if not review_changed then return jsonb_build_object('ok',true,'document',doc); end if;
        doc:=jsonb_set(doc,'{reviewing}',reviewing||jsonb_build_object('required',updated));
        if coalesce(reviewing->>'requestedBy','')<>'' and reviewing->>'requestedBy'<>uid then
            insert into public.bbco_documents(path,data) values ('notifications/'||gen_random_uuid()::text,
                jsonb_build_object('userId',reviewing->>'requestedBy','recipientRole','admin','organizationId',org,
                    'type','document_review_result','referenceId',record_path,'title','Officer review updated',
                    'message','An assigned officer recorded a document review.','read',false,
                    'createdAt',jsonb_build_object('__type','timestamp','milliseconds',now_ms)));
        end if;
    else
        if not (coalesce(bbco_private.manages(p_actor,org),false) or bbco_private.is_coordinator(p_actor)) then
            raise exception 'Organization manager access required.' using errcode='42501'; end if;
        if command='cancel_reviews' then
            if doc->'reviewing' is null or not exists(select 1 from jsonb_array_elements(doc->'reviewing'->'required') r where r->>'status'='pending') then
                raise exception 'Only an incomplete review request can be cancelled.' using errcode='22023'; end if;
            doc:=jsonb_set(doc,'{reviewing}',doc->'reviewing'||jsonb_build_object('cancelled',true,'cancelledBy',uid,'cancelledAt',now_ms));
        else
            if coalesce((doc->>'archived')::boolean,false) or doc->'reviewing' is not null then
                raise exception 'This file already has a review request or is archived. Upload a new version.' using errcode='40001'; end if;
            if coalesce(nullif(doc->>'fileUrl',''),doc->>'documentUrl','') !~ '^https://' then raise exception 'Upload the document first.' using errcode='22023'; end if;
            ids:=coalesce(p_request->'officerIds','[]');
            if jsonb_typeof(ids)<>'array' or jsonb_array_length(ids) not between 1 and 12 then raise exception 'Select one to twelve current officers.' using errcode='22023'; end if;
            for member_id in select distinct value from jsonb_array_elements_text(ids) loop
                member:=bbco_private.document('memberships/'||member_id);
                if member->>'organizationId' is distinct from org or member->>'status' is distinct from 'approved' or member->>'role' is distinct from 'officer'
                    or coalesce(member->>'position','')='' or not bbco_private.officer_term_active(member->>'officerTerm',organization->>'currentAcademicYear')
                    or coalesce(bbco_private.document('users/'||(member->>'studentId'))->>'role','') not in ('student','admin') then
                    raise exception 'Only current approved officers can review this document.' using errcode='22023'; end if;
                required:=required||jsonb_build_array(jsonb_build_object('userId',member->>'studentId','position',member->>'position','term',coalesce(member->>'officerTerm',''),'status','pending'));
            end loop;
            if category not in ('Organization','Renewal','Activity','Reports') then raise exception 'Choose a valid document category.' using errcode='22023'; end if;
            doc:=doc||jsonb_build_object('documentCategory',case when split_part(record_path,'/',1)='renewalRequirements' then 'Renewal' else category end,
                'reviewing',jsonb_build_object('requestId',gen_random_uuid()::text,'requestedBy',uid,'requestedAt',now_ms,
                    'fileUrl',coalesce(nullif(doc->>'fileUrl',''),doc->>'documentUrl'),'description',description,'dueAt',due_at,'required',required));
            for entry in select * from jsonb_array_elements(required) loop
                insert into public.bbco_documents(path,data) values ('notifications/'||gen_random_uuid()::text,
                    jsonb_build_object('userId',entry->>'userId','organizationId',org,'type','document_review','referenceId',record_path,
                        'title','Document review assigned','message','Your organization assigned a document review to you.',
                        'createdAt',jsonb_build_object('__type','timestamp','milliseconds',now_ms),'read',false));
            end loop;
        end if;
    end if;
    update public.bbco_documents d set data=doc,version=nextval('bbco_private.document_version'),updated_at=now() where d.path=record_path;
    return jsonb_build_object('ok',true,'document',doc);
end;
$$;
