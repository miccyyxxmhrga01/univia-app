-- Add typed process labels and versioned, privately stored campus templates.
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
    if exists (select 1 from jsonb_object_keys(p_schema) k where k not in ('instructions', 'fields', 'documents', 'settings', 'processLabel', 'resources')) then
        return 'The form contains unsupported settings.'; end if;
    if coalesce(jsonb_typeof(p_schema->'instructions'), 'string') <> 'string' or length(coalesce(p_schema->>'instructions', '')) > 4000 then
        return 'Instructions must be text of up to 4000 characters.'; end if;
    if coalesce(jsonb_typeof(p_schema->'fields'), 'array') <> 'array' or coalesce(jsonb_typeof(p_schema->'documents'), 'array') <> 'array'
        or coalesce(jsonb_typeof(p_schema->'settings'), 'object') <> 'object' then return 'The form structure is invalid.'; end if;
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

alter table bbco_private.storage_objects drop constraint storage_objects_purpose_check;
alter table bbco_private.storage_objects add constraint storage_objects_purpose_check
    check (purpose in ('membership', 'campus_template'));

alter function public.bbco_storage(jsonb,jsonb) rename to bbco_storage_before_form_templates;
create function public.bbco_storage(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text:=p_actor->>'uid'; file_name text:=btrim(coalesce(p_request->>'fileName',''));
    extension text; object_path text; item bbco_private.storage_objects%rowtype;
begin
    if coalesce(uid,'')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if p_request->>'command'='upload' and p_request->>'purpose'='campus_template' then
        if not coalesce(bbco_private.is_coordinator(p_actor),false) then
            raise exception 'Only the Coordinator can upload campus templates.' using errcode='42501'; end if;
        if uid !~ '^[A-Za-z0-9_-]{1,128}$' or length(file_name) not between 1 and 200 then
            raise exception 'Choose a named document.' using errcode='22023'; end if;
        extension:=lower(substring(file_name from '\.([A-Za-z0-9]{1,8})$'));
        if extension='jpeg' then extension:='jpg'; end if;
        if bbco_private.document_mime(extension) is null then
            raise exception 'This file type is not accepted.' using errcode='22023'; end if;
        if (select count(*) from bbco_private.storage_objects s where s.owner_uid=uid and s.created_at>now()-interval '1 hour')>=60 then
            raise exception 'Too many uploads in the last hour. Try again later.' using errcode='22023'; end if;
        object_path:='campus_template/campus/'||uid||'/'||gen_random_uuid()::text||'.'||extension;
        insert into bbco_private.storage_objects(path,owner_uid,purpose,file_name) values(object_path,uid,'campus_template',file_name);
        return jsonb_build_object('command','upload','path',object_path,'ref','storage://univia-documents/'||object_path,
            'contentType',bbco_private.document_mime(extension));
    end if;
    if p_request->>'command'='download' then
        select * into item from bbco_private.storage_objects s
            where 'storage://univia-documents/'||s.path=p_request->>'ref' and s.purpose='campus_template';
        if item.path is not null then
            if not coalesce(bbco_private.is_coordinator(p_actor),false) and not exists (
                select 1 from bbco_private.process_definitions d join bbco_private.process_versions v
                    on v.definition_id=d.id and v.version=d.current_version
                where d.scope='campus' and d.status='active'
                  and v.schema->'resources' @> jsonb_build_array(jsonb_build_object('url',p_request->>'ref'))) then
                raise exception 'This template is not currently published.' using errcode='42501'; end if;
            return jsonb_build_object('command','download','path',item.path,'fileName',item.file_name);
        end if;
    end if;
    return public.bbco_storage_before_form_templates(p_actor,p_request);
end;
$$;

-- Readers see only the current published snapshot, never the author's mutable draft.
alter function public.bbco_process(jsonb,jsonb) rename to bbco_process_before_form_templates;
create function public.bbco_process(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    command text:=p_request->>'command'; coordinator boolean:=coalesce(bbco_private.is_coordinator(p_actor),false);
    def bbco_private.process_definitions%rowtype; published bbco_private.process_versions%rowtype;
    rows jsonb; summary jsonb;
begin
    if coalesce(p_actor->>'uid','')='' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode='42501'; end if;
    if command='save_draft' and coalesce(p_request->'draft'->'resources','[]'::jsonb)<>'[]'::jsonb then
        if p_request ? 'id' then
            select * into def from bbco_private.process_definitions d where d.id::text=p_request->>'id';
        end if;
        if not coordinator or coalesce(nullif(p_request->>'organizationId',''),def.organization_id,'')<>'' then
            raise exception 'Only the Coordinator can attach campus templates.' using errcode='42501'; end if;
    end if;
    if not coordinator and command='list' and coalesce(p_request->>'organizationId','')='' then
        select coalesce(jsonb_agg(bbco_private.process_summary(d)||jsonb_build_object(
            'title',v.title,'description',v.description,'processLabel',coalesce(v.schema->>'processLabel',''),
            'hasUnpublishedChanges',false) order by v.title),'[]'::jsonb) into rows
        from bbco_private.process_definitions d join bbco_private.process_versions v
            on v.definition_id=d.id and v.version=d.current_version where d.scope='campus' and d.status='active';
        return jsonb_build_object('definitions',rows,'mayEdit',false);
    end if;
    if not coordinator and command in ('get','version') then
        select * into def from bbco_private.process_definitions d where d.id::text=p_request->>'id';
        if def.scope='campus' then
            if def.status<>'active' or def.current_version=0 then
                raise exception 'This form is not currently published.' using errcode='42501'; end if;
            select * into published from bbco_private.process_versions v where v.definition_id=def.id and v.version=def.current_version;
            if command='version' then
                if p_request ? 'version' and p_request->>'version'<>def.current_version::text then
                    raise exception 'Only the current published version is available.' using errcode='42501'; end if;
                return jsonb_build_object('form',bbco_private.process_version_json(published));
            end if;
            summary:=bbco_private.process_summary(def)||jsonb_build_object('title',published.title,'description',published.description,
                'processLabel',coalesce(published.schema->>'processLabel',''),'hasUnpublishedChanges',false,'draft',published.schema);
            return jsonb_build_object('definition',summary,'mayEdit',false,
                'versions',jsonb_build_array(bbco_private.process_version_json(published)));
        end if;
    end if;
    return public.bbco_process_before_form_templates(p_actor,p_request);
end;
$$;

revoke all on function public.bbco_storage(jsonb,jsonb),public.bbco_storage_before_form_templates(jsonb,jsonb),
    public.bbco_process(jsonb,jsonb),public.bbco_process_before_form_templates(jsonb,jsonb) from public,anon,authenticated;
grant execute on function public.bbco_storage(jsonb,jsonb),public.bbco_storage_before_form_templates(jsonb,jsonb),
    public.bbco_process(jsonb,jsonb),public.bbco_process_before_form_templates(jsonb,jsonb) to service_role;

CREATE OR REPLACE FUNCTION bbco_private.process_summary(p_def bbco_private.process_definitions)
 RETURNS jsonb
 LANGUAGE sql
 STABLE
 SET search_path TO ''
AS $function$
    select jsonb_build_object('id', p_def.id, 'scope', p_def.scope, 'organizationId', p_def.organization_id,
        'kind', p_def.kind, 'processLabel', coalesce(p_def.draft->>'processLabel', ''), 'title', p_def.title, 'description', p_def.description, 'status', p_def.status,
        'currentVersion', p_def.current_version, 'updatedAt', bbco_private.epoch_ms(p_def.updated_at),
        'hasUnpublishedChanges', p_def.current_version = 0 or not exists (
            select 1 from bbco_private.process_versions v where v.definition_id = p_def.id and v.version = p_def.current_version
              and v.title = p_def.title and v.description = p_def.description and v.schema = p_def.draft));
$function$;
