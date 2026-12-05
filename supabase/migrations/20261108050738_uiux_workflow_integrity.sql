-- UI decisions use the policy of the submitted version, never the owner's current draft.
create function bbco_private.submission_schema(p_record jsonb) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select v.schema from bbco_private.process_versions v
    where v.definition_id::text = p_record->'form'->>'definitionId'
      and v.version::text = p_record->'form'->>'version';
$$;

alter function public.bbco_org_workflow(jsonb,jsonb) rename to bbco_org_workflow_before_uiux;
create function public.bbco_org_workflow(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text := p_actor->>'uid'; command text := p_request->>'command';
    record_path text; doc jsonb; org text; settings jsonb; next_status text; stage text;
    decision text := p_request->>'decision'; remarks text := btrim(coalesce(p_request->>'remarks',''));
    manager boolean; coordinator boolean; now_ms bigint := bbco_private.epoch_ms(clock_timestamp());
begin
    if command in ('request_signatures','sign_document') then
        doc:=bbco_private.document(p_request->>'path');
        if coalesce(bbco_private.can_read(p_actor,p_request->>'path',doc),false) and (coalesce(doc->>'fileName','') ~* '[.](docx?|xlsx?|pptx?|jpe?g|png|txt)$' or coalesce(nullif(doc->>'fileUrl',''),doc->>'documentUrl','') ~* '[.](docx?|xlsx?|pptx?|jpe?g|png|txt)([?#].*)?$') then
            raise exception 'Digital signing requires a PDF. Review this file in its original app, or upload a PDF before requesting signatures.' using errcode='22023'; end if;
    end if;
    if command is distinct from 'review_application' then return public.bbco_org_workflow_before_uiux(p_actor,p_request); end if;
    if coalesce(uid,'')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if coalesce(p_request->>'membershipId','')='' or p_request->>'membershipId' ~ '/' then
        raise exception 'Invalid membership.' using errcode='22023'; end if;
    record_path := 'memberships/' || (p_request->>'membershipId');
    perform pg_advisory_xact_lock(hashtextextended(record_path,0));
    select d.data into doc from public.bbco_documents d where d.path=record_path for update;
    if doc is null then raise exception 'This application is unavailable.' using errcode='P0002'; end if;
    org := doc->>'organizationId'; manager := coalesce(bbco_private.manages(p_actor,org),false);
    coordinator := coalesce(bbco_private.is_coordinator(p_actor),false);
    if not (manager or coordinator) or (coalesce(p_request->>'organizationId','')<>'' and p_request->>'organizationId'<>org) then
        raise exception 'Organization access denied.' using errcode='42501'; end if;
    if coalesce(doc->>'status','') not in ('pending','revision') then
        raise exception 'This application has already been reviewed.' using errcode='40001'; end if;
    if decision is null or decision not in ('approved','rejected','revision') or length(remarks)>2000
        or (decision in ('rejected','revision') and remarks='') then
        raise exception 'Choose a decision and include the reason or requested corrections.' using errcode='22023'; end if;
    settings := coalesce(bbco_private.submission_schema(doc)->'settings','{}');
    if decision='revision' and not coalesce((settings->>'allowRevisions')::boolean,true) then
        raise exception 'This submitted form does not allow revision requests. Approve or reject with a reason.' using errcode='22023'; end if;
    if doc->>'approvalStage'='coordinator' and not coordinator then
        raise exception 'This application is awaiting the Coordinator. You can still send the applicant a message.' using errcode='42501'; end if;
    if coordinator and decision='approved' and coalesce((settings->>'requiresCoordinatorApproval')::boolean,false)
        and doc->>'approvalStage' is distinct from 'coordinator' then
        raise exception 'The organization President must approve this application first.' using errcode='22023'; end if;
    next_status := decision;
    stage := 'complete';
    if decision='approved' and not coordinator and coalesce((settings->>'requiresCoordinatorApproval')::boolean,false) then
        next_status := 'pending'; stage := 'coordinator';
    elsif decision='revision' then stage := 'applicant'; end if;
    if next_status='approved' then
        perform pg_advisory_xact_lock(hashtextextended('organization-members:'||org,0));
        perform pg_advisory_xact_lock(hashtextextended('student-memberships:'||(doc->>'studentId'),0));
        if (select count(*) from public.bbco_documents m where m.collection_path='memberships'
            and m.data->>'studentId'=doc->>'studentId' and m.data->>'status'='approved' and m.path<>record_path)>=3 then
            raise exception 'This student has reached the organization membership limit.' using errcode='22023'; end if;
        if coalesce((bbco_private.document('organizations/'||org)->>'recruitmentLimit')::numeric,0)>0
            and (select count(*) from public.bbco_documents m where m.collection_path='memberships'
                and m.data->>'organizationId'=org and m.data->>'status'='approved' and m.path<>record_path)
                >= (bbco_private.document('organizations/'||org)->>'recruitmentLimit')::numeric then
            raise exception 'The organization membership limit has been reached.' using errcode='22023'; end if;
    end if;
    doc := doc || jsonb_build_object('status',next_status,'approvalStage',stage,'role','member',
        'managerMessage',remarks,'rejectionReason',case when decision='approved' then '' else remarks end,
        'reviewedBy',uid,'reviewedAtMillis',now_ms);
    if not coordinator then doc := doc || jsonb_build_object('managerDecision',decision,'managerReviewedBy',uid,'managerReviewedAt',now_ms); end if;
    update public.bbco_documents d set data=doc,version=nextval('bbco_private.document_version'),updated_at=now() where d.path=record_path;
    insert into public.bbco_documents(path,data) values ('notifications/'||gen_random_uuid()::text,
        jsonb_build_object('userId',doc->>'studentId','organizationId',org,'type','membership_application','referenceId',split_part(record_path,'/',2),
            'title','Application update','message',case when stage='coordinator' then 'Your President approved your application. It is awaiting the Coordinator.'
                when remarks<>'' then remarks else 'Your membership application has been approved.' end,
            'createdAt',jsonb_build_object('__type','timestamp','milliseconds',now_ms),'read',false));
    if stage='coordinator' then
        insert into public.bbco_documents(path,data) values ('notifications/'||gen_random_uuid()::text,
            jsonb_build_object('recipientRole','superadmin','organizationId',org,'type','membership_application','referenceId',split_part(record_path,'/',2),
                'title','Membership awaiting your decision','message','An organization President approved a membership application requiring your final decision.',
                'createdAt',jsonb_build_object('__type','timestamp','milliseconds',now_ms),'read',false));
    end if;
    perform bbco_private.audit(p_actor,'membership.reviewed',record_path,org,jsonb_build_object('decision',decision,'status',next_status,'stage',stage));
    return jsonb_build_object('ok',true,'document',doc);
end;
$$;

alter function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) rename to can_write_before_uiux;
create function bbco_private.can_write(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb) returns boolean
language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^organizationRenewals/[^/]+$' and p_new->>'status' in ('approved','rejected','revision')
        and (p_new->>'status') is distinct from (p_old->>'status') and coalesce(p_old->>'status','')<>'pending' then return false; end if;
    if p_path ~ '^(adminApplications|organizationRenewals)/[^/]+$' and p_new is not null then
        if p_old->'form' is not null and ((p_new->'form') is distinct from (p_old->'form')
            or (p_new->'answers') is distinct from (p_old->'answers') or (p_new->'answerSummary') is distinct from (p_old->'answerSummary')
            or (p_new->'submittedDocuments') is distinct from (p_old->'submittedDocuments')) then return false; end if;
        if p_new->>'status'='pending' and (p_old is null or p_old->>'status' not in ('pending','approved'))
            and exists(select 1 from bbco_private.process_definitions d where d.scope='campus' and d.status='active'
                and d.kind=case when p_path like 'adminApplications/%' then 'organization_registration' else 'organization_renewal' end) then return false; end if;
        if p_new->>'status'='revision' and not coalesce((bbco_private.submission_schema(p_old)->'settings'->>'allowRevisions')::boolean,true) then return false; end if;
        if p_path like 'organizationRenewals/%' and p_old->'form' is not null and p_new->>'status'='approved' then
            if not coalesce(bbco_private.is_coordinator(p_actor),false) or p_old->>'status'<>'pending' then return false; end if;
            if exists(select 1 from jsonb_array_elements(bbco_private.submission_schema(p_old)->'documents') requirement
                where coalesce((requirement->>'required')::boolean,true) and not exists(select 1 from public.bbco_documents r
                    where r.collection_path='renewalRequirements' and not coalesce((r.data->>'archived')::boolean,false) and r.data->>'organizationId'=p_old->>'organizationId'
                    and r.data->>'academicYear'=p_old->>'academicYear' and r.data->>'requirementId'=requirement->>'id' and coalesce(r.data->>'fileUrl','')<>'')) then return false; end if;
            if exists(select 1 from public.bbco_documents r, lateral jsonb_array_elements(coalesce(r.data->'signing'->'required','[]')) signer
                where r.collection_path='renewalRequirements' and not coalesce((r.data->>'archived')::boolean,false) and r.data->>'organizationId'=p_old->>'organizationId'
                and r.data->>'academicYear'=p_old->>'academicYear' and coalesce(r.data->'signing'->>'cancelled','false')<>'true' and signer->>'status'<>'signed') then return false; end if;
            return bbco_private.can_write_before_workspace(p_actor,p_path,p_old,p_new,p_writes);
        end if;
    end if;
    if p_path ~ '^memberships/[^/]+$' and p_new->>'status'='approved' and coalesce(p_old->>'status','')<>'approved'
        and exists(select 1 from bbco_private.process_definitions d join bbco_private.process_versions v on v.definition_id=d.id and v.version=d.current_version
            where d.scope='organization' and d.organization_id=p_new->>'organizationId' and d.kind='membership' and d.status='active'
                and coalesce((v.schema->'settings'->>'requiresCoordinatorApproval')::boolean,false)) then return false; end if;
    if p_path ~ '^memberships/[^/]+$' and p_new is not null
        and current_setting('bbco.form_submission',true) is distinct from p_path
        and not coalesce((p_old->>'studentId'=p_actor->>'uid' and p_old->>'status' in ('revision','rejected') and p_new->>'status'='pending'
            and p_new->'approvalStage' is null and p_new->'managerDecision' is null and p_new->'managerReviewedBy' is null and p_new->'managerReviewedAt' is null),false) then
        if (p_new->'approvalStage') is distinct from (p_old->'approvalStage')
            or (p_new->'managerDecision') is distinct from (p_old->'managerDecision')
            or (p_new->'managerReviewedBy') is distinct from (p_old->'managerReviewedBy')
            or (p_new->'managerReviewedAt') is distinct from (p_old->'managerReviewedAt') then return false; end if;
        if p_old->>'status' in ('pending','revision') and p_new->>'status' in ('approved','rejected','revision')
            and (p_new->>'status') is distinct from (p_old->>'status') then return false; end if;
    end if;
    return bbco_private.can_write_before_uiux(p_actor,p_path,p_old,p_new,p_writes);
end;
$$;

-- Expose the immutable settings with the submitted form, including older submissions.
update public.bbco_documents d set data=jsonb_set(d.data,'{form}',d.data->'form'||jsonb_build_object('settings',v.schema->'settings')),
    version=nextval('bbco_private.document_version'),updated_at=now()
from bbco_private.process_versions v where d.collection_path='memberships'
    and d.data->'form'->>'definitionId'=v.definition_id::text and d.data->'form'->>'version'=v.version::text;

revoke all on function bbco_private.submission_schema(jsonb),public.bbco_org_workflow(jsonb,jsonb),
    public.bbco_org_workflow_before_uiux(jsonb,jsonb),bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_write_before_uiux(jsonb,text,jsonb,jsonb,jsonb) from public,anon,authenticated;
grant execute on function bbco_private.submission_schema(jsonb),public.bbco_org_workflow(jsonb,jsonb),
    public.bbco_org_workflow_before_uiux(jsonb,jsonb),bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_write_before_uiux(jsonb,text,jsonb,jsonb,jsonb) to service_role;

-- Keep the submitted policy visible to every review surface, including legacy views.
alter function public.bbco_process(jsonb,jsonb) rename to bbco_process_before_uiux;
create function public.bbco_process(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare reply jsonb; record_path text; doc jsonb;
begin
    reply := public.bbco_process_before_uiux(p_actor,p_request);
    if p_request->>'command'='submit_membership' then
        record_path := 'memberships/'||(reply->>'membershipId');
        select data into doc from public.bbco_documents d where d.path=record_path;
        update public.bbco_documents d set data=jsonb_set(doc,'{form}',doc->'form'||jsonb_build_object('settings',coalesce(bbco_private.submission_schema(doc)->'settings','{}'))),
            version=nextval('bbco_private.document_version'),updated_at=now() where d.path=record_path;
    end if;
    return reply;
end;
$$;
revoke all on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_uiux(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_uiux(jsonb,jsonb) to service_role;

-- Published campus registration/renewal forms use the same validated submission renderer.
alter function public.bbco_process(jsonb,jsonb) rename to bbco_process_before_campus_uiux;
create function public.bbco_process(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text:=p_actor->>'uid'; command text:=p_request->>'command'; process_kind text:=p_request->>'kind'; org text:=p_request->>'organizationId';
    def bbco_private.process_definitions%rowtype; published bbco_private.process_versions%rowtype;
    organization jsonb; profile jsonb; existing jsonb; existing_path text; target_year text; current_year text;
    docs jsonb; answers jsonb; next_data jsonb; form jsonb; problem text; note text; name text; description text;
    file jsonb; old_file jsonb; requirement jsonb; idx integer; file_path text;
    now_value jsonb:=jsonb_build_object('__type','timestamp','milliseconds',bbco_private.epoch_ms(now()));
begin
    if coalesce(command,'') not in ('campus_form','submit_campus') then
        return public.bbco_process_before_campus_uiux(p_actor,p_request); end if;
    if coalesce(uid,'')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if coalesce(process_kind,'') not in ('organization_registration','organization_renewal') then
        raise exception 'Choose a supported campus process.' using errcode='22023'; end if;
    profile:=bbco_private.document('users/'||uid);
    if process_kind='organization_registration' then
        if coalesce(profile->>'role','') not in ('student','admin') then raise exception 'A registered Student account is required.' using errcode='42501'; end if;
        perform pg_advisory_xact_lock(hashtextextended('campus-registration:'||uid,0));
        select d.path,d.data into existing_path,existing from public.bbco_documents d where d.collection_path='adminApplications' and d.data->>'uid'=uid
            and d.data->>'status' in ('pending','revision','rejected') order by d.updated_at desc limit 1 for update;
        existing_path:=coalesce(existing_path,'adminApplications/'||gen_random_uuid()::text);
    else
        if coalesce(org,'')='' or org ~ '/' or not coalesce(bbco_private.manages(p_actor,org),false) then
            raise exception 'Organization manager access is required.' using errcode='42501'; end if;
        organization:=bbco_private.document('organizations/'||org);
        current_year:=coalesce(organization->>'currentAcademicYear',organization->>'academicYear');
        if coalesce(current_year,'') !~ '^[0-9]{4}-[0-9]{4}$' then raise exception 'The Coordinator must set the organization academic year first.' using errcode='22023'; end if;
        target_year:=((left(current_year,4)::integer)+1)::text||'-'||((right(current_year,4)::integer)+1)::text;
        existing_path:='organizationRenewals/'||org||'_'||target_year;
        perform pg_advisory_xact_lock(hashtextextended(existing_path,0));
        select d.data into existing from public.bbco_documents d where d.path=existing_path for update;
    end if;
    select * into def from bbco_private.process_definitions d where d.scope='campus' and d.kind=process_kind and d.status='active';
    if def.id is not null then select * into published from bbco_private.process_versions v where v.definition_id=def.id and v.version=def.current_version; end if;
    problem:=case when existing->>'status' in ('pending','approved') then 'This request is already submitted. Track its review before submitting again.' else bbco_private.form_window_error(published.schema) end;
    if command='campus_form' then
        return jsonb_build_object('organizationName',coalesce(organization->>'orgName',''),'academicYear',target_year,'form',case when def.id is null then null else bbco_private.process_version_json(published) end,
            'unavailable',problem,'existing',case when existing is null then null else jsonb_build_object('id',split_part(existing_path,'/',2),'status',existing->>'status','form',existing->'form',
                'answers',existing->'answers','documents',existing->'submittedDocuments','note',existing->>'applicationNote','feedback',existing->>'rejectionReason',
                'organizationName',existing->>'organizationName','organizationDescription',existing->>'organizationDescription') end);
    end if;
    if def.id is null or (p_request->>'definitionId') is distinct from def.id::text or (p_request->>'version') is distinct from def.current_version::text then
        raise exception 'This form changed. Reload it and review your answers before submitting.' using errcode='40001'; end if;
    if problem is not null then raise exception '%',problem using errcode='22023'; end if;
    answers:=coalesce(p_request->'answers','{}');docs:=coalesce(p_request->'documents','[]');note:=btrim(coalesce(p_request->>'note',''));
    problem:=coalesce(bbco_private.form_answers_error(published.schema,answers),bbco_private.form_documents_error(published.schema,docs));
    if problem is not null then raise exception '%',problem using errcode='22023'; end if;
    if length(note)>2000 then raise exception 'The message must be at most 2000 characters.' using errcode='22023'; end if;
    form:=jsonb_build_object('definitionId',def.id,'version',def.current_version,'title',published.title,'settings',published.schema->'settings','schema',published.schema);
    next_data:=jsonb_build_object('status','pending','applicationNote',note,'answers',answers,'answerSummary',bbco_private.form_answer_summary(published.schema,answers),
        'form',form,'submittedDocuments',bbco_private.form_documents(published.schema,docs),'submittedAt',now_value,'updatedAt',now_value,'rejectionReason','');
    if process_kind='organization_registration' then
        name:=btrim(coalesce(p_request->>'organizationName',''));description:=btrim(coalesce(p_request->>'organizationDescription',''));
        if length(name) not between 2 and 150 or length(description) not between 1 and 5000 then
            raise exception 'Enter an organization name (2 to 150 characters) and description (up to 5000 characters).' using errcode='22023'; end if;
        next_data:=next_data||jsonb_build_object('applicationId',split_part(existing_path,'/',2),'uid',uid,'role','admin','email',p_actor->>'email',
            'fullName',coalesce(profile->>'fullName',concat_ws(' ',profile->>'firstName',profile->>'lastName')),'username',coalesce(profile->>'username',''),
            'organizationName',name,'organizationDescription',description,'organizationId','','createdAt',coalesce(existing->'createdAt',now_value),
            'documents',(select coalesce(jsonb_agg(jsonb_build_object('key',f->>'requirementId','label',f->>'title','fileName',f->>'fileName','url',f->>'url')),'[]') from jsonb_array_elements(next_data->'submittedDocuments') f));
    else
        -- Preserve signed/reviewed history; only cancelled assignments may change their file.
        if exists(select 1 from public.bbco_documents d where d.collection_path='renewalRequirements' and d.data->>'organizationId'=org and d.data->>'academicYear'=target_year
            and not coalesce((d.data->>'archived')::boolean,false)
            and ((d.data->'signing' is not null and coalesce(d.data->'signing'->>'cancelled','false')<>'true')
                or (d.data->'reviewing' is not null and coalesce(d.data->'reviewing'->>'cancelled','false')<>'true'))
            and not exists(select 1 from jsonb_array_elements(next_data->'submittedDocuments') f
                where f->>'requirementId'=d.data->>'requirementId' and f->>'url'=d.data->>'fileUrl')) then
            raise exception 'A changed or removed document has active reviews or signatures. Keep that file, or ask the Coordinator to cancel its assignments before replacing it.' using errcode='22023'; end if;
        update public.bbco_documents d set data=d.data||'{"archived":true}',version=nextval('bbco_private.document_version'),updated_at=now()
            where d.collection_path='renewalRequirements' and d.data->>'organizationId'=org and d.data->>'academicYear'=target_year;
        for requirement,idx in select value,ordinality::integer from jsonb_array_elements(published.schema->'documents') with ordinality loop
            select value into file from jsonb_array_elements(next_data->'submittedDocuments') where value->>'requirementId'=requirement->>'id';
            if file is not null then
                file_path:='renewalRequirements/'||org||'_'||target_year||'_'||(requirement->>'id');
                old_file:=bbco_private.document(file_path);
                if old_file is not null and old_file->>'fileUrl' is distinct from file->>'url' then
                    insert into public.bbco_documents(path,data) values(file_path||'_history_'||gen_random_uuid()::text,old_file||'{"archived":true}');
                    old_file:=null;
                end if;
                insert into public.bbco_documents(path,data) values(file_path,coalesce(old_file,'{}')||jsonb_build_object('requirementId',requirement->>'id','requirementNumber',idx,
                    'requirementName',requirement->>'title','fileName',file->>'fileName','fileUrl',file->>'url','organizationId',org,'organizationName',organization->>'orgName',
                    'academicYear',target_year,'uploadedBy',uid,'uploadedAt',now_value,'status','uploaded','form',form,'documentCategory','Renewal','archived',false))
                on conflict(path) do update set data=excluded.data,version=nextval('bbco_private.document_version'),updated_at=now();
            end if;
        end loop;
        next_data:=next_data||jsonb_build_object('renewalId',split_part(existing_path,'/',2),'organizationId',org,'organizationName',organization->>'orgName',
            'organizationShortCode',organization->>'shortCode','adminUid',uid,'academicYear',target_year,'previousAcademicYear',current_year,'submittedBy',uid);
    end if;
    insert into public.bbco_documents as d(path,data) values(existing_path,next_data) on conflict(path) do update set data=excluded.data,version=nextval('bbco_private.document_version'),updated_at=now();
    insert into public.bbco_documents(path,data) values('notifications/'||gen_random_uuid()::text,jsonb_build_object('recipientRole','superadmin','organizationId',org,
        'type',case when process_kind='organization_registration' then 'organization_application' else 'renewal' end,'referenceId',split_part(existing_path,'/',2),
        'title','Campus request submitted','message',coalesce(next_data->>'organizationName','Organization')||' submitted a '||published.title||' request.','createdAt',now_value,'read',false));
    perform bbco_private.audit(p_actor,'campus.submitted',existing_path,org,jsonb_build_object('definitionId',def.id,'version',def.current_version));
    return jsonb_build_object('id',split_part(existing_path,'/',2),'status','pending');
end;
$$;
revoke all on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_campus_uiux(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_campus_uiux(jsonb,jsonb) to service_role;
