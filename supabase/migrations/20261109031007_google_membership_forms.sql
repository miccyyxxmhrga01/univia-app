-- Google Forms are external membership questionnaires, not verified response receipts.
alter function public.bbco_process(jsonb,jsonb) rename to bbco_process_before_google_forms;
create function public.bbco_process(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    def bbco_private.process_definitions%rowtype; org text; process_kind text; scope text;
begin
    if p_request->>'command'='save_draft' and p_request->'draft' ? 'googleFormUrl' then
        if coalesce(p_actor->>'uid','')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
            raise exception 'Verified account access is required.' using errcode='42501'; end if;
        if p_request ? 'id' then
            select * into def from bbco_private.process_definitions d where d.id::text=p_request->>'id';
            org:=def.organization_id;scope:=def.scope;
        else
            org:=nullif(btrim(coalesce(p_request->>'organizationId','')),'');scope:=case when org is null then 'campus' else 'organization' end;
        end if;
        process_kind:=coalesce(nullif(p_request->>'kind',''),def.kind,'');
        if scope is distinct from 'organization' or process_kind<>'membership' then
            raise exception 'Google Forms are supported for organization membership applications.' using errcode='22023'; end if;
        if not coalesce(bbco_private.may_edit_process(p_actor,'organization',org),false) then
            raise exception 'Only this organization''s President can configure its Google Form.' using errcode='42501'; end if;
    end if;
    return public.bbco_process_before_google_forms(p_actor,p_request);
end;
$$;
revoke all on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_google_forms(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_google_forms(jsonb,jsonb) to service_role;
CREATE OR REPLACE FUNCTION bbco_private.process_schema_error(p_schema jsonb)
 RETURNS text
 LANGUAGE plpgsql
 STABLE
 SET search_path TO ''
AS $function$
declare
    item jsonb; settings jsonb; ids text[] := '{}'; label text;
    field_types text[] := array['short_text', 'paragraph', 'number', 'date', 'dropdown', 'multiple_choice', 'checkboxes', 'consent'];
    file_formats text[] := array['pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'jpg', 'png', 'txt'];
    opens date; deadline date;
begin
    if p_schema is null or jsonb_typeof(p_schema) <> 'object' then return 'The form is invalid.'; end if;
    if length(p_schema::text) > 200000 then return 'The form is too large.'; end if;
    if exists (select 1 from jsonb_object_keys(p_schema) k where k not in ('instructions', 'fields', 'documents', 'settings', 'processLabel', 'resources', 'googleFormUrl')) then
        return 'The form contains unsupported settings.'; end if;
    if coalesce(jsonb_typeof(p_schema->'instructions'), 'string') <> 'string' or length(coalesce(p_schema->>'instructions', '')) > 4000 then
        return 'Instructions must be text of up to 4000 characters.'; end if;
    if coalesce(jsonb_typeof(p_schema->'fields'), 'array') <> 'array' or coalesce(jsonb_typeof(p_schema->'documents'), 'array') <> 'array'
        or coalesce(jsonb_typeof(p_schema->'settings'), 'object') <> 'object' then return 'The form structure is invalid.'; end if;
    if p_schema ? 'googleFormUrl' then
        if jsonb_typeof(p_schema->'googleFormUrl') is distinct from 'string'
            or length(btrim(p_schema->>'googleFormUrl')) > 2048
            or p_schema->>'googleFormUrl' ~ '[[:cntrl:]]'
            or p_schema->>'googleFormUrl' ~* '[?&](edit2|edit_requested)(=|&|$)'
            or p_schema->>'googleFormUrl' ~ '[?&][^=&?]*%|;'
            or btrim(p_schema->>'googleFormUrl') !~ '^https://(forms\.gle/[A-Za-z0-9_-]+|docs\.google\.com/forms/(u/[0-9]+/)?d/(e/)?[A-Za-z0-9_-]+/viewform)/?(\?[^[:space:]#]*)?$' then
            return 'Paste a published Google Form responder link. Edit links are not accepted.'; end if;
        if not exists(select 1 from jsonb_array_elements(coalesce(p_schema->'fields','[]')) f
            where f->>'id'='google_form_submitted' and f->>'type'='consent' and f->'required'='true'::jsonb
              and f->>'label'='I have submitted the Google Form for this application.') then
            return 'Google Form applications require the submission confirmation.'; end if;
    end if;
    if jsonb_array_length(coalesce(p_schema->'fields', '[]')) > 60 then return 'A form can have at most 60 questions.'; end if;
    if jsonb_array_length(coalesce(p_schema->'documents', '[]')) > 30 then return 'A form can have at most 30 document requirements.'; end if;
    if p_schema ? 'processLabel' and (jsonb_typeof(p_schema->'processLabel') is distinct from 'string'
        or length(btrim(p_schema->>'processLabel')) not between 2 and 80 or p_schema->>'processLabel' ~ '[[:cntrl:]]') then
        return 'Enter a process type of 2 to 80 characters.'; end if;
    if coalesce(jsonb_typeof(p_schema->'resources'), 'array') <> 'array' then return 'Reference documents must be a list.'; end if;
    if jsonb_array_length(coalesce(p_schema->'resources', '[]')) > 10 then return 'Attach at most 10 reference documents.'; end if;
    if (select count(distinct r->>'url') from jsonb_array_elements(coalesce(p_schema->'resources', '[]')) r)
        <> jsonb_array_length(coalesce(p_schema->'resources', '[]')) then return 'Reference documents must be different.'; end if;
    for item in select value from jsonb_array_elements(coalesce(p_schema->'resources', '[]')) loop
        if jsonb_typeof(item) <> 'object' then return 'Choose valid uploaded reference documents.'; end if;
        if exists (select 1 from jsonb_object_keys(item) k where k not in ('fileName', 'url'))
            or jsonb_typeof(item->'fileName') is distinct from 'string' or length(btrim(item->>'fileName')) not between 1 and 200
            or jsonb_typeof(item->'url') is distinct from 'string' then return 'Choose valid uploaded reference documents.'; end if;
        if not exists (select 1 from bbco_private.storage_objects s join storage.objects o
            on o.bucket_id = 'univia-documents' and o.name = s.path
            where s.purpose = 'campus_template' and s.file_name = item->>'fileName'
              and 'storage://univia-documents/' || s.path = item->>'url') then
            return 'Finish uploading each reference document before saving.'; end if;
    end loop;
    if jsonb_array_length(coalesce(p_schema->'fields', '[]')) + jsonb_array_length(coalesce(p_schema->'documents', '[]'))
        + jsonb_array_length(coalesce(p_schema->'resources', '[]')) = 0 then
        return 'Add at least one question, document requirement or reference document.'; end if;
    for item in select value from jsonb_array_elements(coalesce(p_schema->'fields', '[]')) loop
        if jsonb_typeof(item) <> 'object' then return 'Every question must be complete.'; end if;
        label := left(coalesce(item->>'label', ''), 60);
        if exists (select 1 from jsonb_object_keys(item) k where k not in ('id', 'type', 'label', 'help', 'required', 'options', 'min', 'max', 'maxLength')) then
            return format('Question "%s" contains unsupported settings.', label); end if;
        if coalesce(item->>'id', '') !~ '^[a-z][a-z0-9_]{0,39}$' or (item->>'id') = any(ids) then
            return 'Each question needs a unique identifier.'; end if;
        ids := ids || (item->>'id');
        if jsonb_typeof(item->'type') is distinct from 'string' or not ((item->>'type') = any(field_types)) then
            return format('Question "%s" has an unsupported type.', label); end if;
        if jsonb_typeof(item->'label') is distinct from 'string' or length(btrim(item->>'label')) not between 1 and 200 then
            return 'Every question needs a label of up to 200 characters.'; end if;
        if coalesce(jsonb_typeof(item->'help'), 'string') <> 'string' or length(coalesce(item->>'help', '')) > 500 then
            return format('Help text for "%s" must be up to 500 characters.', label); end if;
        if coalesce(jsonb_typeof(item->'required'), 'boolean') <> 'boolean' then
            return format('Question "%s" has an invalid required setting.', label); end if;
        if (item->>'type') in ('dropdown', 'multiple_choice', 'checkboxes') then
            if jsonb_typeof(item->'options') is distinct from 'array' or jsonb_array_length(item->'options') not between 2 and 30 then
                return format('Question "%s" needs 2 to 30 options.', label); end if;
            if exists (select 1 from jsonb_array_elements(item->'options') o
                    where jsonb_typeof(o) <> 'string' or length(btrim(o #>> '{}')) not between 1 and 100) then
                return format('Options for "%s" must be 1 to 100 characters.', label); end if;
            if (select count(distinct lower(btrim(o #>> '{}'))) from jsonb_array_elements(item->'options') o) <> jsonb_array_length(item->'options') then
                return format('Options for "%s" must all be different.', label); end if;
        elsif item ? 'options' then
            return format('Question "%s" cannot have options.', label);
        end if;
        if (item ? 'min' or item ? 'max') and (item->>'type') <> 'number' then
            return format('Only number questions can have limits ("%s").', label); end if;
        if coalesce(jsonb_typeof(item->'min'), 'number') <> 'number' or coalesce(jsonb_typeof(item->'max'), 'number') <> 'number'
            or (item ? 'min' and item ? 'max' and (item->>'min')::numeric > (item->>'max')::numeric) then
            return format('Number limits for "%s" are invalid.', label); end if;
        if item ? 'maxLength' and ((item->>'type') not in ('short_text', 'paragraph') or jsonb_typeof(item->'maxLength') <> 'number'
            or (item->>'maxLength')::numeric not between 1 and 5000 or (item->>'maxLength')::numeric <> trunc((item->>'maxLength')::numeric)) then
            return format('The length limit for "%s" is invalid.', label); end if;
    end loop;
    for item in select value from jsonb_array_elements(coalesce(p_schema->'documents', '[]')) loop
        if jsonb_typeof(item) <> 'object' then return 'Every document requirement must be complete.'; end if;
        label := left(coalesce(item->>'title', ''), 60);
        if exists (select 1 from jsonb_object_keys(item) k where k not in ('id', 'title', 'description', 'required', 'formats', 'signatories')) then
            return format('Document "%s" contains unsupported settings.', label); end if;
        if coalesce(item->>'id', '') !~ '^[a-z][a-z0-9_]{0,39}$' or (item->>'id') = any(ids) then
            return 'Each document requirement needs a unique identifier.'; end if;
        ids := ids || (item->>'id');
        if jsonb_typeof(item->'title') is distinct from 'string' or length(btrim(item->>'title')) not between 1 and 200 then
            return 'Every document requirement needs a title of up to 200 characters.'; end if;
        if coalesce(jsonb_typeof(item->'description'), 'string') <> 'string' or length(coalesce(item->>'description', '')) > 500 then
            return format('The description for "%s" must be up to 500 characters.', label); end if;
        if coalesce(jsonb_typeof(item->'required'), 'boolean') <> 'boolean' then
            return format('Document "%s" has an invalid required setting.', label); end if;
        if jsonb_typeof(item->'formats') is distinct from 'array' or jsonb_array_length(item->'formats') = 0
            or exists (select 1 from jsonb_array_elements(item->'formats') f where jsonb_typeof(f) <> 'string' or not ((f #>> '{}') = any(file_formats)))
            or (select count(distinct f #>> '{}') from jsonb_array_elements(item->'formats') f) <> jsonb_array_length(item->'formats') then
            return format('Choose the accepted file formats for "%s".', label); end if;
        if coalesce(jsonb_typeof(item->'signatories'), 'array') <> 'array' or jsonb_array_length(coalesce(item->'signatories', '[]')) > 10
            or exists (select 1 from jsonb_array_elements(coalesce(item->'signatories', '[]')) s
                where jsonb_typeof(s) <> 'string' or length(btrim(s #>> '{}')) not between 1 and 60)
            or (select count(distinct lower(btrim(s #>> '{}'))) from jsonb_array_elements(coalesce(item->'signatories', '[]')) s)
                <> jsonb_array_length(coalesce(item->'signatories', '[]')) then
            return format('Signatories for "%s" must be up to 10 different positions.', label); end if;
    end loop;
    settings := coalesce(p_schema->'settings', '{}'::jsonb);
    if exists (select 1 from jsonb_object_keys(settings) k where k not in ('opensAt', 'deadline', 'allowRevisions', 'requiresCoordinatorApproval')) then
        return 'The form contains unsupported settings.'; end if;
    if coalesce(jsonb_typeof(settings->'allowRevisions'), 'boolean') <> 'boolean'
        or coalesce(jsonb_typeof(settings->'requiresCoordinatorApproval'), 'boolean') <> 'boolean' then
        return 'Review settings are invalid.'; end if;
    begin
        if settings ? 'opensAt' then
            if jsonb_typeof(settings->'opensAt') <> 'string' or (settings->>'opensAt') !~ '^\d{4}-\d{2}-\d{2}$' then return 'The opening date is invalid.'; end if;
            opens := (settings->>'opensAt')::date;
        end if;
        if settings ? 'deadline' then
            if jsonb_typeof(settings->'deadline') <> 'string' or (settings->>'deadline') !~ '^\d{4}-\d{2}-\d{2}$' then return 'The deadline is invalid.'; end if;
            deadline := (settings->>'deadline')::date;
        end if;
    exception when others then
        return 'Dates must be valid calendar dates.';
    end;
    if opens is not null and deadline is not null and deadline < opens then return 'The deadline must be on or after the opening date.'; end if;
    return null;
end;
$function$;

CREATE OR REPLACE FUNCTION public.bbco_process_before_storage(p_actor jsonb, p_request jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
declare
    uid text := p_actor->>'uid';
    command text := p_request->>'command';
    org text := nullif(btrim(coalesce(p_request->>'organizationId', '')), '');
    organization jsonb; profile jsonb; existing jsonb; next_data jsonb; documents jsonb; answers jsonb;
    def bbco_private.process_definitions%rowtype; published bbco_private.process_versions%rowtype;
    record_path text; problem text; note text; full_name text;
    now_value jsonb := jsonb_build_object('__type', 'timestamp', 'seconds', floor(extract(epoch from now())),
        'nanoseconds', (extract(microseconds from now())::bigint % 1000000) * 1000);
begin
    if coalesce(command, '') not in ('membership_form', 'submit_membership') then
        return public.bbco_process_before_submissions(p_actor, p_request);
    end if;
    if coalesce(uid, '') = '' or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode = '42501'; end if;
    if org is null or org ~ '/' then raise exception 'Choose an organization.' using errcode = '22023'; end if;
    organization := bbco_private.document('organizations/' || org);
    if organization is null then raise exception 'This organization is unavailable.' using errcode = 'P0002'; end if;
    record_path := 'memberships/' || uid || '_' || org;
    if command = 'submit_membership' then
        -- Same lock keys as generic commits, so limits stay safe against simultaneous requests.
        perform pg_advisory_xact_lock(hashtextextended(keys.lock_key, 0))
        from (select unnest(array['actor:' || uid, record_path]) as lock_key order by 1) keys;
    end if;
    select * into def from bbco_private.process_definitions d
    where d.scope = 'organization' and d.organization_id = org and d.kind = 'membership' and d.status = 'active';
    if def.id is not null then
        select * into published from bbco_private.process_versions v where v.definition_id = def.id and v.version = def.current_version;
    end if;
    existing := bbco_private.document(record_path);
    if command = 'membership_form' then
        return jsonb_build_object(
            'organizationName', coalesce(organization->>'orgName', 'Organization'),
            'form', case when def.id is null then null else bbco_private.process_version_json(published) end,
            'unavailable', coalesce(bbco_private.membership_unavailable(p_actor, org, existing),
                case when def.id is null then null else bbco_private.form_window_error(published.schema) end),
            'existing', case when existing is null then null else jsonb_build_object(
                'status', existing->>'status', 'form', existing->'form', 'answers', coalesce(existing->'answers', '{}'::jsonb),
                'documents', coalesce(existing->'submittedDocuments', '[]'::jsonb), 'note', coalesce(existing->>'applicationNote', ''),
                'feedback', coalesce(nullif(existing->>'managerMessage', ''), existing->>'rejectionReason', '')) end);
    end if;
    -- submit_membership
    if def.id is null then
        raise exception 'This organization no longer uses an application form. Reopen the application.' using errcode = '40001'; end if;
    if (p_request->>'definitionId') is distinct from def.id::text or (p_request->>'version') is distinct from def.current_version::text then
        raise exception 'This application form was updated. Review the latest version and submit again.' using errcode = '40001'; end if;
    problem := coalesce(bbco_private.membership_unavailable(p_actor, org, existing), bbco_private.form_window_error(published.schema));
    if problem is not null then raise exception '%', problem using errcode = '22023'; end if;
    answers := coalesce(p_request->'answers', '{}'::jsonb);
    documents := coalesce(p_request->'documents', '[]'::jsonb);
    problem := coalesce(bbco_private.form_answers_error(published.schema, answers), bbco_private.form_documents_error(published.schema, documents));
    if problem is not null then raise exception '%', problem using errcode = '22023'; end if;
    note := btrim(coalesce(p_request->>'note', ''));
    if length(note) > 2000 then raise exception 'The message must be at most 2000 characters.' using errcode = '22023'; end if;
    profile := bbco_private.document('users/' || uid);
    full_name := coalesce(nullif(btrim(profile->>'fullName'), ''),
        nullif(btrim(concat_ws(' ', profile->>'firstName', profile->>'lastName')), ''), 'A student');
    next_data := jsonb_build_object('studentId', uid, 'fullName', full_name, 'organizationId', org,
        'organizationName', coalesce(organization->>'orgName', ''), 'shortCode', coalesce(organization->>'shortCode', ''),
        'adviserName', coalesce(organization->>'adviserName', ''), 'status', 'pending', 'applicationNote', note,
        'submittedDocuments', bbco_private.form_documents(published.schema, documents),
        'answers', answers, 'answerSummary', bbco_private.form_answer_summary(published.schema, answers),
        'form', jsonb_build_object('definitionId', def.id, 'version', def.current_version, 'title', published.title,
            'googleFormUrl', coalesce(published.schema->>'googleFormUrl','')),
        'dateApplied', now_value, 'submittedAtMillis', bbco_private.epoch_ms(now()));
    -- Every existing membership rule still applies to the validated record.
    perform set_config('bbco.form_submission', record_path, true);
    if bbco_private.can_write(p_actor, record_path, existing, next_data,
            jsonb_build_array(jsonb_build_object('op', 'set', 'path', record_path))) is not true then
        perform set_config('bbco.form_submission', '', true);
        raise exception 'You can''t apply to this organization right now.' using errcode = '42501';
    end if;
    perform set_config('bbco.form_submission', '', true);
    insert into public.bbco_documents as d (path, data) values (record_path, next_data)
    on conflict (path) do update set data = excluded.data, version = nextval('bbco_private.document_version'), updated_at = now();
    insert into public.bbco_documents (path, data) values ('notifications/' || gen_random_uuid()::text,
        jsonb_build_object('organizationId', org, 'organizationName', coalesce(organization->>'orgName', ''),
            'title', 'New Membership Application', 'message', full_name || ' applied to join ' || coalesce(organization->>'orgName', 'your organization') || '.',
            'type', 'membership_application', 'recipientRole', 'admin', 'read', false, 'createdAt', now_value,
            'referenceId', uid || '_' || org, 'studentId', uid, 'actorId', uid));
    perform bbco_private.audit(p_actor, 'membership.submitted', record_path, org,
        jsonb_build_object('definitionId', def.id, 'version', def.current_version, 'resubmission', existing is not null));
    return jsonb_build_object('membershipId', uid || '_' || org, 'status', 'pending', 'version', def.current_version);
end;
$function$;
