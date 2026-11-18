-- Applicants submit configured forms. Each submission is validated against, and bound to,
-- the exact published version. Membership applications to an organization with an active
-- membership form must use the validated command; organizations without one keep the
-- existing application flow unchanged.

create function bbco_private.manila_today() returns date
language sql stable security invoker set search_path = '' as $$
    select (now() at time zone 'Asia/Manila')::date;
$$;

-- Returns null while the form accepts submissions.
create function bbco_private.form_window_error(p_schema jsonb) returns text
language sql stable security invoker set search_path = '' as $$
    select case
        when coalesce(p_schema->'settings'->>'opensAt', '') <> ''
            and bbco_private.manila_today() < (p_schema->'settings'->>'opensAt')::date
            then 'This form opens on ' || to_char((p_schema->'settings'->>'opensAt')::date, 'FMMonth FMDD, YYYY') || '.'
        when coalesce(p_schema->'settings'->>'deadline', '') <> ''
            and bbco_private.manila_today() > (p_schema->'settings'->>'deadline')::date
            then 'The deadline for this form has passed.'
    end;
$$;

-- Returns null when the answers satisfy the published questions.
create function bbco_private.form_answers_error(p_schema jsonb, p_answers jsonb) returns text
language plpgsql stable security invoker set search_path = '' as $$
declare field jsonb; answer jsonb; label text; kind text; blank boolean; amount numeric;
begin
    if p_answers is null or jsonb_typeof(p_answers) <> 'object' then return 'The answers are invalid.'; end if;
    if length(p_answers::text) > 200000 then return 'The answers are too long.'; end if;
    if exists (select 1 from jsonb_object_keys(p_answers) k where not exists (
            select 1 from jsonb_array_elements(coalesce(p_schema->'fields', '[]')) f where f->>'id' = k)) then
        return 'The answers do not match this form. Reopen it and try again.'; end if;
    for field in select value from jsonb_array_elements(coalesce(p_schema->'fields', '[]')) loop
        label := left(field->>'label', 80); kind := field->>'type'; answer := p_answers->(field->>'id');
        if answer = 'null'::jsonb then answer := null; end if;
        blank := answer is null
            or (jsonb_typeof(answer) = 'string' and btrim(answer #>> '{}') = '')
            or (jsonb_typeof(answer) = 'array' and jsonb_array_length(answer) = 0)
            or (kind = 'consent' and answer = 'false'::jsonb);
        if blank then
            if coalesce((field->>'required')::boolean, true) then
                return case when kind = 'consent' then format('Acknowledge "%s".', label) else format('Answer "%s".', label) end;
            end if;
            continue;
        end if;
        case kind
        when 'short_text', 'paragraph' then
            if jsonb_typeof(answer) <> 'string' or length(answer #>> '{}') >
                coalesce((field->>'maxLength')::integer, case when kind = 'paragraph' then 5000 else 500 end) then
                return format('The answer to "%s" is too long.', label); end if;
        when 'number' then
            if jsonb_typeof(answer) <> 'number' then return format('Enter a number for "%s".', label); end if;
            amount := (answer #>> '{}')::numeric;
            if field ? 'min' and amount < (field->>'min')::numeric then return format('"%s" must be at least %s.', label, field->>'min'); end if;
            if field ? 'max' and amount > (field->>'max')::numeric then return format('"%s" must be at most %s.', label, field->>'max'); end if;
        when 'date' then
            if jsonb_typeof(answer) <> 'string' or (answer #>> '{}') !~ '^\d{4}-\d{2}-\d{2}$' then
                return format('Choose a valid date for "%s".', label); end if;
            begin
                perform (answer #>> '{}')::date;
            exception when others then
                return format('Choose a valid date for "%s".', label);
            end;
        when 'dropdown', 'multiple_choice' then
            if jsonb_typeof(answer) <> 'string' or not ((field->'options') ? (answer #>> '{}')) then
                return format('Choose one of the options for "%s".', label); end if;
        when 'checkboxes' then
            if jsonb_typeof(answer) <> 'array'
                or exists (select 1 from jsonb_array_elements(answer) v where jsonb_typeof(v) <> 'string' or not ((field->'options') ? (v #>> '{}')))
                or (select count(distinct v #>> '{}') from jsonb_array_elements(answer) v) <> jsonb_array_length(answer) then
                return format('Choose from the listed options for "%s".', label); end if;
        when 'consent' then
            if answer <> 'true'::jsonb then return format('Acknowledge "%s".', label); end if;
        else
            return 'This form contains an unsupported question.';
        end case;
    end loop;
    return null;
end;
$$;

-- Returns null when every required document is attached with an accepted file type.
create function bbco_private.form_documents_error(p_schema jsonb, p_documents jsonb) returns text
language plpgsql stable security invoker set search_path = '' as $$
declare item jsonb; requirement jsonb; extension text;
begin
    if p_documents is null or jsonb_typeof(p_documents) <> 'array' or jsonb_array_length(p_documents) > 30 then
        return 'The attached documents are invalid.'; end if;
    if (select count(distinct d->>'requirementId') from jsonb_array_elements(p_documents) d) <> jsonb_array_length(p_documents) then
        return 'Attach one file per document requirement.'; end if;
    for item in select value from jsonb_array_elements(p_documents) loop
        if jsonb_typeof(item) <> 'object'
            or exists (select 1 from jsonb_object_keys(item) k where k not in ('requirementId', 'title', 'fileName', 'url')) then
            return 'The attached documents are invalid.'; end if;
        select value into requirement from jsonb_array_elements(coalesce(p_schema->'documents', '[]'))
        where value->>'id' = item->>'requirementId';
        if requirement is null then return 'An attached document does not belong to this form. Reopen it and try again.'; end if;
        if coalesce(item->>'url', '') !~ '^https://res\.cloudinary\.com/[^[:space:]]+$' or length(item->>'url') > 2048 then
            return format('Upload "%s" again.', left(requirement->>'title', 80)); end if;
        if length(coalesce(item->>'fileName', '')) not between 1 and 255 then
            return format('The file for "%s" needs a name.', left(requirement->>'title', 80)); end if;
        extension := lower(substring(item->>'fileName' from '\.([A-Za-z0-9]{1,8})$'));
        if extension = 'jpeg' then extension := 'jpg'; end if;
        if extension is null or not ((requirement->'formats') ? extension) then
            return format('"%s" accepts only %s files.', left(requirement->>'title', 80),
                (select string_agg(upper(f #>> '{}'), ', ') from jsonb_array_elements(requirement->'formats') f)); end if;
    end loop;
    select r.value into requirement from jsonb_array_elements(coalesce(p_schema->'documents', '[]')) r
    where coalesce((r.value->>'required')::boolean, true)
      and not exists (select 1 from jsonb_array_elements(p_documents) d where d->>'requirementId' = r.value->>'id')
    limit 1;
    if requirement is not null then return format('Attach "%s".', left(requirement->>'title', 80)); end if;
    return null;
end;
$$;

-- Canonical documents in form order, titled from the published version.
create function bbco_private.form_documents(p_schema jsonb, p_documents jsonb) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('requirementId', r.value->>'id', 'title', r.value->>'title',
            'fileName', d.value->>'fileName', 'url', d.value->>'url') order by r.ordinality), '[]'::jsonb)
    from jsonb_array_elements(coalesce(p_schema->'documents', '[]')) with ordinality r
    join jsonb_array_elements(p_documents) d on d.value->>'requirementId' = r.value->>'id';
$$;

-- A read-only snapshot of question labels and answers for reviewers.
create function bbco_private.form_answer_summary(p_schema jsonb, p_answers jsonb) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select coalesce(jsonb_agg(jsonb_build_object('id', f.value->>'id', 'label', f.value->>'label', 'type', f.value->>'type',
        'answer', case
            when a.answer is null or a.answer = 'null'::jsonb then ''
            when f.value->>'type' = 'checkboxes' then coalesce((select string_agg(v.value #>> '{}', ', ' order by v.ordinality)
                from jsonb_array_elements(a.answer) with ordinality v), '')
            when f.value->>'type' = 'consent' then case when a.answer = 'true'::jsonb then 'Acknowledged' else '' end
            else a.answer #>> '{}' end) order by f.ordinality), '[]'::jsonb)
    from jsonb_array_elements(coalesce(p_schema->'fields', '[]')) with ordinality f
    cross join lateral (select p_answers->(f.value->>'id') as answer) a;
$$;

-- Why this student cannot apply now, or null.
create function bbco_private.membership_unavailable(p_actor jsonb, p_org text, p_existing jsonb) returns text
language sql stable security invoker set search_path = '' as $$
    select case
        when p_existing->>'status' = 'approved' then 'You are already a member of this organization.'
        when p_existing->>'status' = 'pending' then 'Your application is pending review.'
        when coalesce(bbco_private.document('users/' || (p_actor->>'uid'))->>'role', '') not in ('student', 'admin')
            then 'Complete your student profile before applying.'
        when not coalesce((bbco_private.document('organizations/' || p_org)->>'recruitmentOpen')::boolean, true)
            then 'Recruitment is closed for this organization.'
        when coalesce((bbco_private.document('organizations/' || p_org)->>'recruitmentLimit')::numeric, 0) > 0
            and (select count(*) from public.bbco_documents m where m.collection_path = 'memberships'
                and m.data->>'organizationId' = p_org and m.data->>'status' = 'approved')
                >= (bbco_private.document('organizations/' || p_org)->>'recruitmentLimit')::numeric
            then 'This organization has reached its member limit.'
        when (select count(*) from public.bbco_documents m where m.collection_path = 'memberships'
                and m.path <> 'memberships/' || (p_actor->>'uid') || '_' || p_org
                and m.data->>'studentId' = p_actor->>'uid' and m.data->>'status' in ('pending', 'approved')) >= 3
            then 'You can join or apply to at most 3 organizations.'
    end;
$$;

-- Generic writes cannot bypass an active membership form or alter submitted answers.
alter function bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb) rename to can_write_before_forms;
create function bbco_private.can_write(p_actor jsonb, p_path text, p_old jsonb, p_new jsonb, p_writes jsonb)
returns boolean language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^memberships/[^/]+$' and p_new is not null
        and coalesce(current_setting('bbco.form_submission', true), '') is distinct from p_path then
        if (p_new->'answers') is distinct from (p_old->'answers')
            or (p_new->'answerSummary') is distinct from (p_old->'answerSummary')
            or (p_new->'form') is distinct from (p_old->'form') then return false; end if;
        if p_new->>'studentId' = p_actor->>'uid'
            and not coalesce(bbco_private.is_coordinator(p_actor), false)
            and not coalesce(bbco_private.manages(p_actor, p_new->>'organizationId'), false)
            and exists (select 1 from bbco_private.process_definitions d where d.scope = 'organization'
                and d.organization_id = p_new->>'organizationId' and d.kind = 'membership' and d.status = 'active') then
            return false;
        end if;
    end if;
    return bbco_private.can_write_before_forms(p_actor, p_path, p_old, p_new, p_writes);
end;
$$;

alter function public.bbco_process(jsonb, jsonb) rename to bbco_process_before_submissions;
create function public.bbco_process(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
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
        'form', jsonb_build_object('definitionId', def.id, 'version', def.current_version, 'title', published.title),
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
$$;

revoke all on function bbco_private.manila_today(), bbco_private.form_window_error(jsonb), bbco_private.form_answers_error(jsonb, jsonb),
    bbco_private.form_documents_error(jsonb, jsonb), bbco_private.form_documents(jsonb, jsonb), bbco_private.form_answer_summary(jsonb, jsonb),
    bbco_private.membership_unavailable(jsonb, text, jsonb), bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb),
    public.bbco_process(jsonb, jsonb), public.bbco_process_before_submissions(jsonb, jsonb) from public, anon, authenticated;
grant execute on function bbco_private.manila_today(), bbco_private.form_window_error(jsonb), bbco_private.form_answers_error(jsonb, jsonb),
    bbco_private.form_documents_error(jsonb, jsonb), bbco_private.form_documents(jsonb, jsonb), bbco_private.form_answer_summary(jsonb, jsonb),
    bbco_private.membership_unavailable(jsonb, text, jsonb), bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb),
    public.bbco_process(jsonb, jsonb), public.bbco_process_before_submissions(jsonb, jsonb) to service_role;
