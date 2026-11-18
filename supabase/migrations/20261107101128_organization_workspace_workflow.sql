-- Extend the existing document store. Auth identities and manager assignment remain server-owned.
create or replace function bbco_private.optional_notification_allowed(p_actor jsonb,p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select coalesce((bbco_private.document('users/' || (p_actor->>'uid'))->'notificationPreferences'->
        (case p_data->>'type'
            when 'announcement' then 'announcements' when 'organization_post' then 'announcements'
            when 'event' then 'events' when 'event_reminder' then 'events' when 'upcoming_event' then 'events'
            when 'membership_application' then 'updates' when 'membership_approved' then 'updates'
            when 'membership_rejected' then 'updates' when 'membership_removed' then 'updates'
            when 'document_signature' then 'updates'
            when 'campus_activity' then 'activities' else null end)) <> 'false'::jsonb,true);
$$;
create function bbco_private.officer_term_active(p_term text,p_current text) returns boolean
language sql immutable security invoker set search_path = '' as $$
    select coalesce(p_term,'')='' or coalesce(p_current,'')='' or
        replace(translate(p_term,'–—','--'),' ','')=replace(translate(p_current,'–—','--'),' ','');
$$;
create function bbco_private.officer_room(p_actor jsonb,p_room text) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.onboarding_done(p_actor) and left(p_room,9)='officers_' and (
        bbco_private.is_coordinator(p_actor) or bbco_private.manages(p_actor,substring(p_room from 10)) or exists (
            select 1 from public.bbco_documents m where m.collection_path='memberships'
              and m.data->>'organizationId'=substring(p_room from 10) and m.data->>'studentId'=p_actor->>'uid'
              and m.data->>'status'='approved' and m.data->>'role'='officer'
              and bbco_private.officer_term_active(m.data->>'officerTerm',bbco_private.document('organizations/'||substring(p_room from 10))->>'currentAcademicYear')));
$$;
create function bbco_private.document_signer(p_actor jsonb, p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.onboarding_done(p_actor) and coalesce(p_data->'signing'->>'cancelled','false')<>'true' and exists (
        select 1 from jsonb_array_elements(coalesce(p_data->'signing'->'required','[]'::jsonb)) s
        where (s->>'kind'='coordinator' and bbco_private.is_coordinator(p_actor))
           or (s->>'userId'=p_actor->>'uid' and (
                (s->>'kind'='manager' and bbco_private.manages(p_actor,p_data->>'organizationId')) or
                (s->>'kind'='officer' and exists (select 1 from public.bbco_documents m
                    where m.collection_path='memberships' and m.data->>'organizationId'=p_data->>'organizationId'
                      and m.data->>'studentId'=p_actor->>'uid' and m.data->>'status'='approved'
                      and m.data->>'role'='officer' and m.data->>'position'=s->>'position'
                      and bbco_private.officer_term_active(m.data->>'officerTerm',bbco_private.document('organizations/'||(p_data->>'organizationId'))->>'currentAcademicYear')
                      and coalesce(m.data->>'officerTerm','')=coalesce(s->>'term','')))))
    );
$$;

alter function bbco_private.can_read(jsonb,text,jsonb) rename to can_read_before_workspace;
create function bbco_private.can_read(p_actor jsonb,p_path text,p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.can_read_before_workspace(p_actor,p_path,p_data) or
        (p_path ~ '^chats/officers_[^/]+/messages/[^/]+$' and
         bbco_private.officer_room(p_actor,split_part(p_path,'/',2))) or
        (p_path ~ '^(organizationDocuments|renewalRequirements)/[^/]+$'
         and bbco_private.document_signer(p_actor,p_data));
$$;

alter function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) rename to can_write_before_workspace;
create function bbco_private.can_write(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb)
returns boolean language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^chats/officers_[^/]+/messages/[^/]+$' then
        return bbco_private.officer_room(p_actor,split_part(p_path,'/',2))
            and coalesce(p_new,p_old)->>'senderId'=p_actor->>'uid'
            and (p_old is null or p_new is null or p_new->>'senderId'=p_old->>'senderId');
    end if;
    if p_path ~ '^organizationRenewals/[^/]+$' and p_new->>'status' in ('pending','approved') then
        if (select count(distinct r.data->>'requirementNumber') from public.bbco_documents r
            where r.collection_path='renewalRequirements' and r.data->>'organizationId'=p_new->>'organizationId'
                and r.data->>'academicYear'=p_new->>'academicYear' and r.data->>'requirementNumber' in ('1','2','3','4','5','6')
                and coalesce(r.data->>'fileUrl','')<>'')<6 then return false; end if;
        if exists (select 1 from public.bbco_documents r,
            lateral jsonb_array_elements(coalesce(r.data->'signing'->'required','[]'::jsonb)) s
            where r.collection_path='renewalRequirements' and r.data->>'organizationId'=p_new->>'organizationId'
                and r.data->>'academicYear'=p_new->>'academicYear' and s->>'status'<>'signed'
                and coalesce(r.data->'signing'->>'cancelled','false')<>'true'
                and (p_new->>'status'='approved' or s->>'kind'<>'coordinator')) then return false; end if;
    end if;
    if p_path ~ '^(organizationDocuments|renewalRequirements)/[^/]+$' then
        if (p_new->'signing') is distinct from (p_old->'signing')
            or (p_new->'archived') is distinct from (p_old->'archived') then return false; end if;
        if p_old->'signing' is not null and (p_new is null or
            (p_new->'fileUrl') is distinct from (p_old->'fileUrl') or
            (p_new->'documentUrl') is distinct from (p_old->'documentUrl') or
            (p_new->'organizationId') is distinct from (p_old->'organizationId')) then return false; end if;
    end if;
    if p_path ~ '^memberships/[^/]+$' and
        (p_new->'officerHistory') is distinct from (p_old->'officerHistory') then return false; end if;
    if p_path ~ '^memberships/[^/]+$' and p_old->>'status'='revision' and p_new->>'status'='pending'
        and p_old->>'studentId'=p_actor->>'uid' then
        return bbco_private.can_write_before_workspace(p_actor,p_path,p_old||'{"status":"rejected"}'::jsonb,p_new,p_writes);
    end if;
    return bbco_private.can_write_before_workspace(p_actor,p_path,p_old,p_new,p_writes);
end;
$$;

create function public.bbco_org_workflow(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text := p_actor->>'uid'; command text := p_request->>'command';
    org text := p_request->>'organizationId'; record_path text; record_data jsonb; organization jsonb; profile jsonb;
    next_data jsonb; required jsonb; signing jsonb; entry jsonb; updated jsonb := '[]';
    manager boolean; coordinator boolean; now_ms bigint := floor(extract(epoch from clock_timestamp())*1000);
    position text; term text; reason text; decision text; student text; member jsonb;
    member_id text; signer_ids jsonb; signature text; raw_signature bytea; found_signer boolean := false;
begin
    if coalesce(uid,'')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if command in ('document_info','request_signatures','cancel_signatures','sign_document','archive_document') then
        record_path:=p_request->>'path';
        if record_path is null or record_path !~ '^(organizationDocuments|renewalRequirements)/[^/]+$' then
            raise exception 'Invalid document.' using errcode='22023'; end if;
    elsif command in ('review_application','assign_officer','message_applicant') then
        member_id:=p_request->>'membershipId';
        if coalesce(member_id,'')='' or member_id ~ '/' then raise exception 'Invalid membership.' using errcode='22023'; end if;
        record_path:='memberships/'||member_id;
    else raise exception 'Unknown organization action.' using errcode='22023'; end if;
    perform pg_advisory_xact_lock(hashtextextended(record_path,0));
    select d.data into record_data from public.bbco_documents d where d.path=record_path for update;
    if record_data is null then raise exception 'This record is unavailable.' using errcode='P0002'; end if;
    if coalesce(org,'')<>'' and org<>record_data->>'organizationId' then raise exception 'Organization access denied.' using errcode='42501'; end if;
    org:=record_data->>'organizationId'; organization:=bbco_private.document('organizations/'||org);
    manager:=coalesce(bbco_private.manages(p_actor,org),false); coordinator:=bbco_private.is_coordinator(p_actor);
    if command='document_info' then
        if not (manager or coordinator or bbco_private.document_signer(p_actor,record_data)) then
            raise exception 'Document access denied.' using errcode='42501'; end if;
        return jsonb_build_object('document',record_data,'currentOfficerTerm',organization->>'currentAcademicYear','mayManage',manager or coordinator,
            'maySign',bbco_private.document_signer(p_actor,record_data),'userId',uid);
    end if;
    if command='sign_document' then
        if not bbco_private.document_signer(p_actor,record_data) or coalesce((record_data->>'archived')::boolean,false) then
            raise exception 'You are not an active required signer.' using errcode='42501'; end if;
        signing:=record_data->'signing';
        if signing->>'requestId' is distinct from p_request->>'requestId' then
            raise exception 'This signature request changed. Reopen the document.' using errcode='40001'; end if;
        signature:=p_request->>'signaturePng';
        if signature is null or length(signature)>100000 or signature !~ '^iVBORw0KGgo[A-Za-z0-9+/=\r\n]+$' then
            raise exception 'Draw a valid signature.' using errcode='22023'; end if;
        raw_signature:=decode(signature,'base64');
        if octet_length(raw_signature)<32 or substring(raw_signature from 1 for 8)<>decode('89504e470d0a1a0a','hex') then
            raise exception 'Invalid signature image.' using errcode='22023'; end if;
        if substring(raw_signature from 13 for 4)<>decode('49484452','hex')
            or substring(raw_signature from 17 for 8)<>decode('000002d0000000b4','hex') then
            raise exception 'Invalid signature image dimensions.' using errcode='22023'; end if;
        if coalesce(p_request->>'pageNumber','1') !~ '^[0-9]{1,2}$'
            or coalesce((p_request->>'pageNumber')::integer,1) not between 1 and 60 then
            raise exception 'Invalid signature page.' using errcode='22023'; end if;
        for entry in select * from jsonb_array_elements(signing->'required') loop
            if (entry->>'kind'='coordinator' and coordinator) or (entry->>'userId'=uid and entry->>'kind'<>'coordinator') then
                found_signer:=true;
                if entry->>'status'<>'signed' then
                    entry:=entry||jsonb_build_object('status','signed','signedBy',uid,'signedEmail',p_actor->>'email',
                        'signedAt',now_ms,'pageNumber',coalesce((p_request->>'pageNumber')::integer,1),'signaturePng',signature);
                end if;
            end if;
            updated:=updated||jsonb_build_array(entry);
        end loop;
        if not found_signer then raise exception 'Signature request unavailable.' using errcode='42501'; end if;
        next_data:=record_data||jsonb_build_object('signing',signing||jsonb_build_object('required',updated));
    else
        if not (manager or coordinator) then raise exception 'Organization manager access required.' using errcode='42501'; end if;
        if command='request_signatures' then
            if record_data->'signing' is not null then raise exception 'This document already has a signature request. Upload a new version to change it.' using errcode='40001'; end if;
            if coalesce(nullif(record_data->>'fileUrl',''),record_data->>'documentUrl','') !~ '^https://' then raise exception 'Upload the document first.' using errcode='22023'; end if;
            if coalesce(organization->>'adminUid','')='' then raise exception 'Assign an organization manager first.' using errcode='22023'; end if;
            required:=jsonb_build_array(jsonb_build_object('kind','manager','userId',organization->>'adminUid',
                'position','Organization Manager','status','pending'));
            signer_ids:=coalesce(p_request->'officerIds','[]'::jsonb);
            if jsonb_typeof(signer_ids)<>'array' or jsonb_array_length(signer_ids)>12 then raise exception 'Select up to twelve officers.' using errcode='22023'; end if;
            for member_id in select distinct value from jsonb_array_elements_text(signer_ids) loop
                member:=bbco_private.document('memberships/'||member_id);
                if member->>'organizationId' is distinct from org or member->>'status' is distinct from 'approved'
                    or member->>'role' is distinct from 'officer' or coalesce(member->>'position','')=''
                    or coalesce(bbco_private.document('users/'||(member->>'studentId'))->>'role','') not in ('student','admin')
                    or not bbco_private.officer_term_active(member->>'officerTerm',organization->>'currentAcademicYear') then
                    raise exception 'Only current approved officers can be required signers.' using errcode='22023'; end if;
                if member->>'studentId'<>organization->>'adminUid' then
                    required:=required||jsonb_build_array(jsonb_build_object('kind','officer','userId',member->>'studentId',
                        'position',member->>'position','term',coalesce(member->>'officerTerm',''),'status','pending'));
                end if;
            end loop;
            if coalesce((p_request->>'includeCoordinator')::boolean,false) then
                required:=required||jsonb_build_array(jsonb_build_object('kind','coordinator','position','Coordinator','status','pending'));
            end if;
            next_data:=record_data||jsonb_build_object('signing',jsonb_build_object('requestId',gen_random_uuid()::text,
                'requestedBy',uid,'requestedAt',now_ms,'fileUrl',coalesce(record_data->>'fileUrl',record_data->>'documentUrl'),'required',required));
        elsif command='cancel_signatures' then
            if record_data->'signing' is null or not exists (select 1 from jsonb_array_elements(record_data->'signing'->'required') s where s->>'status'<>'signed') then
                raise exception 'Only an incomplete signature request can be cancelled.' using errcode='22023'; end if;
            next_data:=record_data||jsonb_build_object('signing',record_data->'signing'||jsonb_build_object('cancelled',true,'cancelledBy',uid,'cancelledAt',now_ms));
        elsif command='archive_document' then
            if split_part(record_path,'/',1)<>'organizationDocuments' then raise exception 'Renewal requirements remain with their renewal packet.' using errcode='22023'; end if;
            next_data:=record_data||jsonb_build_object('archived',true,'archivedBy',uid,'archivedAt',now_ms);
        elsif command='assign_officer' then
            if record_data->>'status' is distinct from 'approved' then raise exception 'Approve the member before assigning an office.' using errcode='22023'; end if;
            if coalesce(bbco_private.document('users/'||(record_data->>'studentId'))->>'role','') not in ('student','admin') then
                raise exception 'This membership has no registered student account.' using errcode='22023'; end if;
            position:=btrim(coalesce(p_request->>'position','')); term:=btrim(coalesce(p_request->>'term',''));
            if length(position)>80 then raise exception 'Use a position of at most 80 characters.' using errcode='22023'; end if;
            if position<>'' then
                if term !~ '^[0-9]{4}-[0-9]{4}$' then raise exception 'Choose a valid academic year.' using errcode='22023'; end if;
                if substring(term,6,4)::integer<>substring(term,1,4)::integer+1 then raise exception 'Choose a valid academic year.' using errcode='22023'; end if;
            end if;
            if record_data->>'position'=position and coalesce(record_data->>'officerTerm','')=term then return jsonb_build_object('ok',true); end if;
            next_data:=record_data||jsonb_build_object('role',case when position='' then 'member' else 'officer' end,
                'position',position,'officerTerm',case when position='' then '' else term end,
                'officerHistory',coalesce(record_data->'officerHistory','[]'::jsonb)||jsonb_build_array(jsonb_build_object(
                    'position',position,'term',term,'assignedBy',uid,'assignedAt',now_ms)));
        elsif command in ('review_application','message_applicant') then
            reason:=btrim(coalesce(p_request->>'remarks','')); decision:=p_request->>'decision';
            if length(reason)>2000 then raise exception 'Remarks must be at most 2000 characters.' using errcode='22023'; end if;
            if command='message_applicant' then
                if reason='' then raise exception 'Enter a message.' using errcode='22023'; end if;
                next_data:=record_data||jsonb_build_object('managerMessage',reason,'messageAt',now_ms,'messageBy',uid);
            else
                if coalesce(record_data->>'status','') not in ('pending','revision') then raise exception 'This application was already reviewed.' using errcode='40001'; end if;
                if decision is null or decision not in ('approved','rejected','revision') then raise exception 'Invalid decision.' using errcode='22023'; end if;
                if decision in ('rejected','revision') and reason='' then raise exception 'Add a reason or requested correction.' using errcode='22023'; end if;
                if decision='approved' then
                    perform pg_advisory_xact_lock(hashtextextended('organization-members:'||org,0));
                    perform pg_advisory_xact_lock(hashtextextended('student-memberships:'||(record_data->>'studentId'),0));
                    if (select count(*) from public.bbco_documents m where m.collection_path='memberships'
                        and m.data->>'studentId'=record_data->>'studentId' and m.data->>'status'='approved' and m.path<>record_path)>=3 then
                        raise exception 'This student has reached the organization membership limit.' using errcode='22023'; end if;
                    if coalesce((organization->>'recruitmentLimit')::numeric,0)>0 and
                        (select count(*) from public.bbco_documents m where m.collection_path='memberships'
                            and m.data->>'organizationId'=org and m.data->>'status'='approved' and m.path<>record_path)>=(organization->>'recruitmentLimit')::numeric then
                        raise exception 'The organization membership limit has been reached.' using errcode='22023'; end if;
                end if;
                next_data:=record_data||jsonb_build_object('status',decision,'role','member','rejectionReason',reason,'managerMessage',reason,
                    'reviewedBy',uid,'reviewedAtMillis',now_ms);
            end if;
        end if;
    end if;
    if next_data is null then raise exception 'Action could not complete.' using errcode='22023'; end if;
    update public.bbco_documents d set data=next_data,version=nextval('bbco_private.document_version'),updated_at=now() where d.path=record_path;
    -- Existing in-app notification delivery; no external email is sent by this workflow.
    if command in ('review_application','message_applicant','assign_officer') then
        student:=record_data->>'studentId';
        if coalesce(student,'')<>'' then
            insert into public.bbco_documents(path,data) values ('notifications/'||gen_random_uuid()::text,
                jsonb_build_object('userId',student,'organizationId',org,'type','membership_application',
                    'title',case when command='assign_officer' then 'Officer assignment updated' else 'Application update' end,
                    'message',case when command='assign_officer' then 'Your organization officer assignment has changed.'
                        else coalesce(nullif(reason,''),'Your membership application has been approved.') end,
                    'createdAt',jsonb_build_object('__type','timestamp','milliseconds',now_ms),'read',false));
        end if;
    end if;
    if command='request_signatures' then
        for entry in select * from jsonb_array_elements(next_data->'signing'->'required') loop
            if entry->>'kind'<>'coordinator' then
                insert into public.bbco_documents(path,data) values ('notifications/'||gen_random_uuid()::text,
                    jsonb_build_object('userId',entry->>'userId','organizationId',org,'type','document_signature',
                        'title','Document signature requested','message','Your organization requested your signature on a submitted document.',
                        'referenceId',record_path,'createdAt',jsonb_build_object('__type','timestamp','milliseconds',now_ms),'read',false));
            end if;
        end loop;
    end if;
    return jsonb_build_object('ok',true,'document',next_data);
end;
$$;
revoke all on function public.bbco_org_workflow(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_org_workflow(jsonb,jsonb) to service_role;
revoke all on function bbco_private.document_signer(jsonb,jsonb) from public,anon,authenticated;
grant execute on function bbco_private.document_signer(jsonb,jsonb) to service_role;
revoke all on function bbco_private.officer_room(jsonb,text) from public,anon,authenticated;
grant execute on function bbco_private.officer_room(jsonb,text) to service_role;
revoke all on function bbco_private.can_read(jsonb,text,jsonb),bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) from public,anon,authenticated;
grant execute on function bbco_private.can_read(jsonb,text,jsonb),bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) to service_role;

revoke all on function bbco_private.officer_term_active(text,text) from public,anon,authenticated;
grant execute on function bbco_private.officer_term_active(text,text) to service_role;
