-- Officer access is a current approved membership/term, never a client account-role flag.
create function bbco_private.active_officer(p_actor jsonb,p_org text) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.onboarding_done(p_actor) and exists (
        select 1 from public.bbco_documents m where m.collection_path='memberships'
          and m.data->>'studentId'=p_actor->>'uid' and m.data->>'organizationId'=p_org
          and m.data->>'status'='approved' and m.data->>'role'='officer'
          and coalesce(m.data->>'position','')<>'' and bbco_private.officer_term_active(
            m.data->>'officerTerm',bbco_private.document('organizations/'||p_org)->>'currentAcademicYear'));
$$;
create function bbco_private.document_reviewer(p_actor jsonb,p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.active_officer(p_actor,p_data->>'organizationId')
      and coalesce(p_data->'reviewing'->>'cancelled','false')<>'true'
      and exists (select 1 from jsonb_array_elements(coalesce(p_data->'reviewing'->'required','[]'::jsonb)) r
        join public.bbco_documents m on m.collection_path='memberships'
          and m.data->>'organizationId'=p_data->>'organizationId' and m.data->>'studentId'=p_actor->>'uid'
          and m.data->>'status'='approved' and m.data->>'role'='officer'
        where r->>'userId'=p_actor->>'uid' and r->>'position'=m.data->>'position'
          and bbco_private.officer_term_active(m.data->>'officerTerm',bbco_private.document('organizations/'||(p_data->>'organizationId'))->>'currentAcademicYear')
          and coalesce(r->>'term','')=coalesce(m.data->>'officerTerm',''));
$$;
create function bbco_private.review_blocks_signing(p_actor jsonb,p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select coalesce(p_data->'reviewing'->>'cancelled','false')<>'true' and exists (
        select 1 from jsonb_array_elements(coalesce(p_data->'reviewing'->'required','[]'::jsonb)) r
        where r->>'userId'=p_actor->>'uid' and r->>'status'<>'reviewed');
$$;

alter function bbco_private.can_read(jsonb,text,jsonb) rename to can_read_before_officer_workspace;
create function bbco_private.can_read(p_actor jsonb,p_path text,p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.can_read_before_officer_workspace(p_actor,p_path,p_data)
      or (p_path ~ '^(organizationDocuments|renewalRequirements)/[^/]+$'
        and bbco_private.active_officer(p_actor,p_data->>'organizationId'));
$$;
alter function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) rename to can_write_before_officer_workspace;
create function bbco_private.can_write(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb)
returns boolean language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^(organizationDocuments|renewalRequirements)/[^/]+$' then
        if (p_old->'reviewing') is distinct from (p_new->'reviewing') then return false; end if;
        if p_old->'reviewing' is not null and (p_new is null or
            (p_old->'fileUrl') is distinct from (p_new->'fileUrl') or
            (p_old->'documentUrl') is distinct from (p_new->'documentUrl') or
            (p_old->'organizationId') is distinct from (p_new->'organizationId')) then return false; end if;
    end if;
    return bbco_private.can_write_before_officer_workspace(p_actor,p_path,p_old,p_new,p_writes);
end;
$$;

alter function public.bbco_org_workflow(jsonb,jsonb) rename to bbco_org_workflow_before_officer_workspace;
create function public.bbco_org_workflow(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    command text:=p_request->>'command'; uid text:=p_actor->>'uid'; record_path text:=p_request->>'path';
    doc jsonb; org text; organization jsonb; result jsonb; member jsonb; entry jsonb;
    required jsonb:='[]'; updated jsonb:='[]'; reviewing jsonb; member_id text; ids jsonb;
    now_ms bigint:=floor(extract(epoch from clock_timestamp())*1000); due_at bigint;
    description text:=btrim(coalesce(p_request->>'description','')); category text:=coalesce(p_request->>'documentCategory','Organization');
    decision text:=p_request->>'decision'; remarks text:=btrim(coalesce(p_request->>'remarks','')); found_reviewer boolean:=false; review_changed boolean:=false;
begin
    if command not in ('document_info','request_signatures','sign_document','request_reviews','review_document','cancel_reviews') then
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
create or replace function bbco_private.optional_notification_allowed(p_actor jsonb,p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select coalesce((bbco_private.document('users/' || (p_actor->>'uid'))->'notificationPreferences'->
        (case p_data->>'type'
            when 'announcement' then 'announcements' when 'organization_post' then 'announcements'
            when 'event' then 'events' when 'event_reminder' then 'events' when 'upcoming_event' then 'events'
            when 'membership_application' then 'updates' when 'membership_approved' then 'updates'
            when 'membership_rejected' then 'updates' when 'membership_removed' then 'updates'
            when 'document_signature' then 'updates' when 'document_review' then 'updates' when 'document_review_result' then 'updates'
            when 'campus_activity' then 'activities' else null end)) <> 'false'::jsonb,true);
$$;
revoke all on function public.bbco_org_workflow(jsonb,jsonb),public.bbco_org_workflow_before_officer_workspace(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_org_workflow(jsonb,jsonb),public.bbco_org_workflow_before_officer_workspace(jsonb,jsonb) to service_role;
revoke all on function bbco_private.active_officer(jsonb,text),bbco_private.document_reviewer(jsonb,jsonb),bbco_private.review_blocks_signing(jsonb,jsonb),bbco_private.can_read(jsonb,text,jsonb),bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) from public,anon,authenticated;
grant execute on function bbco_private.active_officer(jsonb,text),bbco_private.document_reviewer(jsonb,jsonb),bbco_private.review_blocks_signing(jsonb,jsonb),bbco_private.can_read(jsonb,text,jsonb),bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) to service_role;
