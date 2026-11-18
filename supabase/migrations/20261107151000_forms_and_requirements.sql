-- Configurable forms and requirements.
-- Coordinators own campus processes (registration, renewal, official documents).
-- Organization Presidents (organizations.adminUid) own their organization's processes.
-- Definitions are edited as drafts. Every publish creates an immutable version, so
-- future submissions keep the exact requirements they were created under.
-- All access goes through the service-only bbco_process RPC behind bbco-data.

create table bbco_private.process_definitions (
    id uuid primary key default gen_random_uuid(),
    scope text not null check (scope in ('campus', 'organization')),
    organization_id text,
    kind text not null check (kind in ('organization_registration', 'organization_renewal', 'organization_documents',
        'membership', 'officer_application', 'custom')),
    title text not null check (length(btrim(title)) between 3 and 120),
    description text not null default '' check (length(description) <= 2000),
    draft jsonb not null check (jsonb_typeof(draft) = 'object'),
    status text not null default 'draft' check (status in ('draft', 'active', 'inactive', 'archived')),
    current_version integer not null default 0 check (current_version >= 0),
    created_by text not null,
    created_at timestamptz not null default now(),
    updated_by text not null,
    updated_at timestamptz not null default now(),
    check ((scope = 'campus' and organization_id is null
            and kind in ('organization_registration', 'organization_renewal', 'organization_documents', 'custom'))
        or (scope = 'organization' and coalesce(organization_id, '') <> ''
            and kind in ('membership', 'officer_application', 'custom'))),
    check (status <> 'draft' or current_version = 0),
    check (status not in ('active', 'inactive') or current_version > 0)
);
-- One active form per process type and owner; custom forms may run side by side.
create unique index process_one_active_kind on bbco_private.process_definitions
    (scope, coalesce(organization_id, ''), kind) where status = 'active' and kind <> 'custom';
create index process_definitions_org_idx on bbco_private.process_definitions (organization_id, status);

create table bbco_private.process_versions (
    definition_id uuid not null references bbco_private.process_definitions (id),
    version integer not null check (version > 0),
    kind text not null,
    title text not null,
    description text not null,
    schema jsonb not null check (jsonb_typeof(schema) = 'object'),
    published_by text not null,
    published_at timestamptz not null default now(),
    primary key (definition_id, version)
);

create table bbco_private.audit_log (
    id bigint generated always as identity primary key,
    actor_uid text not null,
    action text not null,
    target text not null,
    organization_id text,
    details jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);
create index audit_log_target_idx on bbco_private.audit_log (target, created_at desc);
create index audit_log_org_idx on bbco_private.audit_log (organization_id, created_at desc);

create function bbco_private.reject_history_change() returns trigger
language plpgsql set search_path = '' as $$
begin
    raise exception 'Published versions and audit records cannot be changed.' using errcode = '42501';
end;
$$;
create trigger process_versions_immutable before update or delete on bbco_private.process_versions
    for each row execute function bbco_private.reject_history_change();
create trigger audit_log_append_only before update or delete on bbco_private.audit_log
    for each row execute function bbco_private.reject_history_change();

alter table bbco_private.process_definitions enable row level security;
alter table bbco_private.process_versions enable row level security;
alter table bbco_private.audit_log enable row level security;
revoke all on bbco_private.process_definitions, bbco_private.process_versions, bbco_private.audit_log
    from public, anon, authenticated;
create policy bbco_server_access on bbco_private.process_definitions for all to service_role using (true) with check (true);
create policy bbco_server_access on bbco_private.process_versions for all to service_role using (true) with check (true);
create policy bbco_server_access on bbco_private.audit_log for all to service_role using (true) with check (true);
grant select, insert, update on bbco_private.process_definitions to service_role;
grant select, insert on bbco_private.process_versions, bbco_private.audit_log to service_role;
grant usage on sequence bbco_private.audit_log_id_seq to service_role;

create function bbco_private.audit(p_actor jsonb, p_action text, p_target text, p_org text, p_details jsonb)
returns void language sql volatile security invoker set search_path = '' as $$
    insert into bbco_private.audit_log (actor_uid, action, target, organization_id, details)
    values (p_actor->>'uid', p_action, p_target, nullif(p_org, ''), coalesce(p_details, '{}'::jsonb));
$$;

-- Returns null for a valid schema, otherwise a message suitable for the form author.
create function bbco_private.process_schema_error(p_schema jsonb) returns text
language plpgsql stable security invoker set search_path = '' as $$
declare
    item jsonb; settings jsonb; ids text[] := '{}'; label text;
    field_types text[] := array['short_text', 'paragraph', 'number', 'date', 'dropdown', 'multiple_choice', 'checkboxes', 'consent'];
    file_formats text[] := array['pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'jpg', 'png', 'txt'];
    opens date; deadline date;
begin
    if p_schema is null or jsonb_typeof(p_schema) <> 'object' then return 'The form is invalid.'; end if;
    if length(p_schema::text) > 200000 then return 'The form is too large.'; end if;
    if exists (select 1 from jsonb_object_keys(p_schema) k where k not in ('instructions', 'fields', 'documents', 'settings')) then
        return 'The form contains unsupported settings.'; end if;
    if coalesce(jsonb_typeof(p_schema->'instructions'), 'string') <> 'string' or length(coalesce(p_schema->>'instructions', '')) > 4000 then
        return 'Instructions must be text of up to 4000 characters.'; end if;
    if coalesce(jsonb_typeof(p_schema->'fields'), 'array') <> 'array' or coalesce(jsonb_typeof(p_schema->'documents'), 'array') <> 'array'
        or coalesce(jsonb_typeof(p_schema->'settings'), 'object') <> 'object' then return 'The form structure is invalid.'; end if;
    if jsonb_array_length(coalesce(p_schema->'fields', '[]')) > 60 then return 'A form can have at most 60 questions.'; end if;
    if jsonb_array_length(coalesce(p_schema->'documents', '[]')) > 30 then return 'A form can have at most 30 document requirements.'; end if;
    if jsonb_array_length(coalesce(p_schema->'fields', '[]')) + jsonb_array_length(coalesce(p_schema->'documents', '[]')) = 0 then
        return 'Add at least one question or document requirement.'; end if;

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
$$;

create function bbco_private.may_edit_process(p_actor jsonb, p_scope text, p_org text) returns boolean
language sql stable security invoker set search_path = '' as $$
    select case p_scope
        when 'campus' then bbco_private.is_coordinator(p_actor)
        when 'organization' then coalesce(bbco_private.manages(p_actor, p_org), false)
        else false end;
$$;

-- Coordinators can see every definition for oversight. Organization definitions stay editable only by their President.
create function bbco_private.may_view_process(p_actor jsonb, p_scope text, p_org text) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.is_coordinator(p_actor) or bbco_private.may_edit_process(p_actor, p_scope, p_org);
$$;

create function bbco_private.epoch_ms(p_time timestamptz) returns bigint
language sql immutable security invoker set search_path = '' as $$
    select floor(extract(epoch from p_time) * 1000)::bigint;
$$;

create function bbco_private.process_summary(p_def bbco_private.process_definitions) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select jsonb_build_object('id', p_def.id, 'scope', p_def.scope, 'organizationId', p_def.organization_id,
        'kind', p_def.kind, 'title', p_def.title, 'description', p_def.description, 'status', p_def.status,
        'currentVersion', p_def.current_version, 'updatedAt', bbco_private.epoch_ms(p_def.updated_at),
        'hasUnpublishedChanges', p_def.current_version = 0 or not exists (
            select 1 from bbco_private.process_versions v where v.definition_id = p_def.id and v.version = p_def.current_version
              and v.title = p_def.title and v.description = p_def.description and v.schema = p_def.draft));
$$;

create function bbco_private.process_version_json(p_version bbco_private.process_versions) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select jsonb_build_object('definitionId', p_version.definition_id, 'version', p_version.version, 'kind', p_version.kind,
        'title', p_version.title, 'description', p_version.description, 'schema', p_version.schema,
        'publishedAt', bbco_private.epoch_ms(p_version.published_at), 'publishedBy', p_version.published_by,
        'publishedByName', coalesce(nullif(btrim(concat_ws(' ', u.data->>'firstName', u.data->>'lastName')), ''),
            nullif(u.data->>'fullName', ''), case when p_version.published_by = 'system' then 'UNIVIA' else 'Coordinator' end))
    from (select 1) one left join public.bbco_documents u on u.path = 'users/' || p_version.published_by;
$$;

create function public.bbco_process(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text := p_actor->>'uid';
    command text := p_request->>'command';
    org text := nullif(btrim(coalesce(p_request->>'organizationId', '')), '');
    def bbco_private.process_definitions%rowtype;
    latest bbco_private.process_versions%rowtype;
    def_id uuid; schema_error text; target text; next_title text; next_description text; next_kind text;
    next_scope text; next_draft jsonb; conflict_title text; result jsonb;
begin
    if coalesce(uid, '') = '' or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode = '42501'; end if;
    if command is null or command not in ('list', 'get', 'version', 'save_draft', 'publish', 'set_status', 'published') then
        raise exception 'Unknown forms action.' using errcode = '22023'; end if;

    if p_request ? 'id' and coalesce(p_request->>'id', '') <> '' then
        if (p_request->>'id') !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
            raise exception 'Invalid form.' using errcode = '22023'; end if;
        def_id := (p_request->>'id')::uuid;
    end if;

    if command = 'list' then
        if org is null then
            select coalesce(jsonb_agg(bbco_private.process_summary(d) order by d.kind, d.title), '[]'::jsonb) into result
            from bbco_private.process_definitions d
            where d.scope = 'campus' and (bbco_private.is_coordinator(p_actor) or d.status = 'active');
        else
            select coalesce(jsonb_agg(bbco_private.process_summary(d) order by d.kind, d.title), '[]'::jsonb) into result
            from bbco_private.process_definitions d
            where d.scope = 'organization' and d.organization_id = org
              and (bbco_private.may_view_process(p_actor, 'organization', org) or d.status = 'active');
        end if;
        return jsonb_build_object('definitions', result,
            'mayEdit', bbco_private.may_edit_process(p_actor, case when org is null then 'campus' else 'organization' end, org));
    end if;

    if command = 'published' then
        if def_id is not null then
            select * into def from bbco_private.process_definitions d where d.id = def_id and d.status = 'active';
        else
            select * into def from bbco_private.process_definitions d
            where d.status = 'active' and d.kind = p_request->>'kind' and d.kind <> 'custom'
              and ((org is null and d.scope = 'campus') or (org is not null and d.scope = 'organization' and d.organization_id = org));
        end if;
        if def.id is null then return jsonb_build_object('form', null); end if;
        select * into latest from bbco_private.process_versions v where v.definition_id = def.id and v.version = def.current_version;
        return jsonb_build_object('form', bbco_private.process_version_json(latest));
    end if;

    if command in ('get', 'version', 'publish', 'set_status') or (command = 'save_draft' and def_id is not null) then
        if def_id is null then raise exception 'Choose a form.' using errcode = '22023'; end if;
        if command in ('get', 'version') then
            select * into def from bbco_private.process_definitions d where d.id = def_id;
        else
            select * into def from bbco_private.process_definitions d where d.id = def_id for update;
        end if;
        if def.id is null then raise exception 'This form is unavailable.' using errcode = 'P0002'; end if;
    end if;

    if command = 'get' then
        if not bbco_private.may_view_process(p_actor, def.scope, def.organization_id) then
            raise exception 'You do not have access to this form.' using errcode = '42501'; end if;
        select coalesce(jsonb_agg(jsonb_build_object('version', v.version, 'title', v.title,
                'publishedAt', bbco_private.epoch_ms(v.published_at), 'publishedByName', bbco_private.process_version_json(v)->'publishedByName')
                order by v.version desc), '[]'::jsonb) into result
        from bbco_private.process_versions v where v.definition_id = def.id;
        return jsonb_build_object('definition', bbco_private.process_summary(def) || jsonb_build_object('draft', def.draft),
            'versions', result, 'mayEdit', bbco_private.may_edit_process(p_actor, def.scope, def.organization_id));
    end if;

    if command = 'version' then
        if not bbco_private.may_view_process(p_actor, def.scope, def.organization_id) then
            raise exception 'You do not have access to this form.' using errcode = '42501'; end if;
        select * into latest from bbco_private.process_versions v
        where v.definition_id = def.id and v.version = coalesce(nullif(p_request->>'version', '')::integer, def.current_version);
        if latest.definition_id is null then raise exception 'This version is unavailable.' using errcode = 'P0002'; end if;
        return jsonb_build_object('form', bbco_private.process_version_json(latest));
    end if;

    -- Everything below changes data and needs the owner's authority.
    if command = 'save_draft' then
        next_title := btrim(coalesce(p_request->>'title', ''));
        next_description := btrim(coalesce(p_request->>'description', ''));
        next_draft := p_request->'draft';
        if length(next_title) not between 3 and 120 then raise exception 'Enter a title of 3 to 120 characters.' using errcode = '22023'; end if;
        if length(next_description) > 2000 then raise exception 'The description must be up to 2000 characters.' using errcode = '22023'; end if;
        schema_error := bbco_private.process_schema_error(next_draft);
        if schema_error is not null then raise exception '%', schema_error using errcode = '22023'; end if;

        if def.id is null then
            next_scope := case when org is null then 'campus' else 'organization' end;
            next_kind := coalesce(p_request->>'kind', '');
            if not bbco_private.may_edit_process(p_actor, next_scope, org) then
                raise exception 'You cannot create forms here.' using errcode = '42501'; end if;
            if (next_scope = 'campus' and next_kind not in ('organization_registration', 'organization_renewal', 'organization_documents', 'custom'))
                or (next_scope = 'organization' and next_kind not in ('membership', 'officer_application', 'custom')) then
                raise exception 'Choose a valid process type.' using errcode = '22023'; end if;
            if next_scope = 'organization' and bbco_private.document('organizations/' || org) is null then
                raise exception 'This organization is unavailable.' using errcode = 'P0002'; end if;
            insert into bbco_private.process_definitions (scope, organization_id, kind, title, description, draft, created_by, updated_by)
            values (next_scope, org, next_kind, next_title, next_description, next_draft, uid, uid) returning * into def;
            perform bbco_private.audit(p_actor, 'form.created', 'process/' || def.id, def.organization_id,
                jsonb_build_object('kind', def.kind, 'title', def.title));
        else
            if not bbco_private.may_edit_process(p_actor, def.scope, def.organization_id) then
                raise exception 'You cannot edit this form.' using errcode = '42501'; end if;
            if def.status = 'archived' then raise exception 'Restore this form before editing it.' using errcode = '22023'; end if;
            if p_request ? 'updatedAt' and (p_request->>'updatedAt') is distinct from bbco_private.epoch_ms(def.updated_at)::text then
                raise exception 'This form was changed elsewhere. Reopen it to see the latest draft.' using errcode = '40001'; end if;
            next_kind := coalesce(nullif(p_request->>'kind', ''), def.kind);
            if next_kind <> def.kind and def.current_version > 0 then
                raise exception 'The process type cannot change after publishing.' using errcode = '22023'; end if;
            if (def.scope = 'campus' and next_kind not in ('organization_registration', 'organization_renewal', 'organization_documents', 'custom'))
                or (def.scope = 'organization' and next_kind not in ('membership', 'officer_application', 'custom')) then
                raise exception 'Choose a valid process type.' using errcode = '22023'; end if;
            update bbco_private.process_definitions set kind = next_kind, title = next_title, description = next_description,
                draft = next_draft, updated_by = uid, updated_at = clock_timestamp()
            where id = def.id returning * into def;
            perform bbco_private.audit(p_actor, 'form.draft_saved', 'process/' || def.id, def.organization_id,
                jsonb_build_object('title', def.title));
        end if;
        return jsonb_build_object('definition', bbco_private.process_summary(def) || jsonb_build_object('draft', def.draft));
    end if;

    if not bbco_private.may_edit_process(p_actor, def.scope, def.organization_id) then
        raise exception 'You cannot change this form.' using errcode = '42501'; end if;
    perform pg_advisory_xact_lock(hashtextextended('process-kind:' || def.scope || ':' || coalesce(def.organization_id, '') || ':' || def.kind, 0));

    if command = 'publish' then
        if def.status = 'archived' then raise exception 'Restore this form before publishing it.' using errcode = '22023'; end if;
        schema_error := bbco_private.process_schema_error(def.draft);
        if schema_error is not null then raise exception '%', schema_error using errcode = '22023'; end if;
        if exists (select 1 from bbco_private.process_versions v where v.definition_id = def.id and v.version = def.current_version
                and v.title = def.title and v.description = def.description and v.schema = def.draft) then
            raise exception 'There are no changes since version %.', def.current_version using errcode = '22023'; end if;
        if def.kind <> 'custom' then
            select d.title into conflict_title from bbco_private.process_definitions d
            where d.id <> def.id and d.status = 'active' and d.scope = def.scope and d.kind = def.kind
              and coalesce(d.organization_id, '') = coalesce(def.organization_id, '');
            if conflict_title is not null then
                raise exception '"%" is already the active form for this process. Deactivate it first.', conflict_title using errcode = '23505'; end if;
        end if;
        insert into bbco_private.process_versions (definition_id, version, kind, title, description, schema, published_by)
        values (def.id, def.current_version + 1, def.kind, def.title, def.description, def.draft, uid);
        update bbco_private.process_definitions set current_version = current_version + 1, status = 'active',
            updated_by = uid, updated_at = clock_timestamp()
        where id = def.id returning * into def;
        perform bbco_private.audit(p_actor, 'form.published', 'process/' || def.id, def.organization_id,
            jsonb_build_object('version', def.current_version, 'title', def.title));
        return jsonb_build_object('definition', bbco_private.process_summary(def) || jsonb_build_object('draft', def.draft));
    end if;

    -- set_status
    target := p_request->>'status';
    if target is null or target not in ('active', 'inactive', 'archived', 'restore') then
        raise exception 'Choose a valid status.' using errcode = '22023'; end if;
    if target = 'restore' then
        if def.status <> 'archived' then raise exception 'Only archived forms can be restored.' using errcode = '22023'; end if;
        target := case when def.current_version > 0 then 'inactive' else 'draft' end;
    elsif target in ('active', 'inactive') then
        if def.current_version = 0 then raise exception 'Publish this form first.' using errcode = '22023'; end if;
        if def.status = 'archived' then raise exception 'Restore this form first.' using errcode = '22023'; end if;
    end if;
    if target = 'active' and def.kind <> 'custom' then
        select d.title into conflict_title from bbco_private.process_definitions d
        where d.id <> def.id and d.status = 'active' and d.scope = def.scope and d.kind = def.kind
          and coalesce(d.organization_id, '') = coalesce(def.organization_id, '');
        if conflict_title is not null then
            raise exception '"%" is already the active form for this process. Deactivate it first.', conflict_title using errcode = '23505'; end if;
    end if;
    if target = def.status then
        return jsonb_build_object('definition', bbco_private.process_summary(def) || jsonb_build_object('draft', def.draft)); end if;
    update bbco_private.process_definitions set status = target, updated_by = uid, updated_at = clock_timestamp()
    where id = def.id returning * into def;
    perform bbco_private.audit(p_actor, 'form.status_changed', 'process/' || def.id, def.organization_id,
        jsonb_build_object('status', def.status));
    return jsonb_build_object('definition', bbco_private.process_summary(def) || jsonb_build_object('draft', def.draft));
end;
$$;

-- Version 1 of the campus renewal requirements mirrors the six documents the app
-- already requires, so the Coordinator starts from the current policy.
do $$
declare
    renewal jsonb := jsonb_build_object(
        'instructions', 'Upload every required document for the academic year you are renewing. Documents must be complete and signed where indicated.',
        'fields', '[]'::jsonb,
        'documents', (select jsonb_agg(jsonb_build_object('id', 'requirement_' || n, 'title', title, 'description', '', 'required', true,
                'formats', '["pdf","doc","docx","xls","xlsx","ppt","pptx","jpg","png","txt"]'::jsonb, 'signatories', '[]'::jsonb) order by n)
            from unnest(array['Student Organization Accreditation Form', 'Accomplishment Report', 'Copy of Constitutional and By Laws',
                'Updated List of Members', 'Annual Work Plan of Activities', 'Financial Statement']) with ordinality as t(title, n)),
        'settings', jsonb_build_object('allowRevisions', true, 'requiresCoordinatorApproval', true));
    created uuid;
begin
    if bbco_private.process_schema_error(renewal) is not null then
        raise exception 'Seed renewal form is invalid: %', bbco_private.process_schema_error(renewal); end if;
    insert into bbco_private.process_definitions (scope, kind, title, description, draft, status, current_version, created_by, updated_by)
    values ('campus', 'organization_renewal', 'Organization Renewal',
        'Requirements each organization submits to renew its recognition for the next academic year.', renewal, 'active', 1, 'system', 'system')
    returning id into created;
    insert into bbco_private.process_versions (definition_id, version, kind, title, description, schema, published_by)
    select id, 1, kind, title, description, draft, 'system' from bbco_private.process_definitions where id = created;
    insert into bbco_private.audit_log (actor_uid, action, target, details)
    values ('system', 'form.published', 'process/' || created, '{"version":1,"title":"Organization Renewal","seeded":true}');
end;
$$;

revoke all on function bbco_private.reject_history_change(), bbco_private.audit(jsonb, text, text, text, jsonb),
    bbco_private.process_schema_error(jsonb), bbco_private.may_edit_process(jsonb, text, text),
    bbco_private.may_view_process(jsonb, text, text), bbco_private.epoch_ms(timestamptz),
    bbco_private.process_summary(bbco_private.process_definitions), bbco_private.process_version_json(bbco_private.process_versions)
    from public, anon, authenticated;
grant execute on function bbco_private.audit(jsonb, text, text, text, jsonb),
    bbco_private.process_schema_error(jsonb), bbco_private.may_edit_process(jsonb, text, text),
    bbco_private.may_view_process(jsonb, text, text), bbco_private.epoch_ms(timestamptz),
    bbco_private.process_summary(bbco_private.process_definitions), bbco_private.process_version_json(bbco_private.process_versions)
    to service_role;
revoke all on function public.bbco_process(jsonb, jsonb) from public, anon, authenticated;
grant execute on function public.bbco_process(jsonb, jsonb) to service_role;

comment on table bbco_private.process_definitions is 'Configurable forms and requirements. Campus scope: Coordinator. Organization scope: assigned President.';
comment on table bbco_private.process_versions is 'Immutable published form versions referenced by submissions.';
comment on table bbco_private.audit_log is 'Append-only record of administrative actions.';
