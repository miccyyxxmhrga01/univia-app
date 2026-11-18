-- Private storage for submitted documents. Files live in the private univia-documents bucket and
-- records hold storage://univia-documents/<path> references. bbco-data signs short-lived upload and
-- download links only after bbco_storage authorizes the request. Mobile roles get no direct access.
-- Existing Cloudinary links keep working; this slice covers membership form uploads.

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('univia-documents', 'univia-documents', false, 26214400, array[
    'application/pdf', 'application/msword', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.ms-excel', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'application/vnd.ms-powerpoint', 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    'image/jpeg', 'image/png', 'text/plain'])
on conflict (id) do update set public = false, file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

-- Every issued upload path, its owner and its purpose. Download rights derive from this row,
-- never from whichever record happens to mention the path.
create table bbco_private.storage_objects (
    path text primary key check (path ~ '^[a-z_]+/[A-Za-z0-9_-]{1,128}/[A-Za-z0-9_-]{1,128}/[0-9a-f-]{36}\.[a-z0-9]{1,8}$'),
    owner_uid text not null,
    purpose text not null check (purpose in ('membership')),
    organization_id text,
    file_name text not null check (length(file_name) between 1 and 255),
    created_at timestamptz not null default now()
);
create index storage_objects_owner_idx on bbco_private.storage_objects (owner_uid, created_at desc);
alter table bbco_private.storage_objects enable row level security;
revoke all on bbco_private.storage_objects from public, anon, authenticated;
create policy bbco_server_access on bbco_private.storage_objects for all to service_role using (true) with check (true);
grant select, insert on bbco_private.storage_objects to service_role;

create function bbco_private.document_mime(p_extension text) returns text
language sql immutable security invoker set search_path = '' as $$
    select case p_extension
        when 'pdf' then 'application/pdf' when 'doc' then 'application/msword'
        when 'docx' then 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
        when 'xls' then 'application/vnd.ms-excel'
        when 'xlsx' then 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
        when 'ppt' then 'application/vnd.ms-powerpoint'
        when 'pptx' then 'application/vnd.openxmlformats-officedocument.presentationml.presentation'
        when 'jpg' then 'image/jpeg' when 'png' then 'image/png' when 'txt' then 'text/plain' end;
$$;

create function public.bbco_storage(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text := p_actor->>'uid';
    command text := p_request->>'command';
    org text := nullif(btrim(coalesce(p_request->>'organizationId', '')), '');
    file_name text := btrim(coalesce(p_request->>'fileName', ''));
    extension text; object_path text; ref text; item bbco_private.storage_objects%rowtype;
begin
    if coalesce(uid, '') = '' or not bbco_private.onboarding_done(p_actor) then
        raise exception 'Verified account access is required.' using errcode = '42501'; end if;
    if command is null or command not in ('upload', 'download') then
        raise exception 'Unknown document action.' using errcode = '22023'; end if;

    if command = 'upload' then
        if p_request->>'purpose' is distinct from 'membership' then
            raise exception 'Choose a supported upload.' using errcode = '22023'; end if;
        if org is null or org !~ '^[A-Za-z0-9_-]{1,128}$' or bbco_private.document('organizations/' || org) is null then
            raise exception 'This organization is unavailable.' using errcode = 'P0002'; end if;
        if uid !~ '^[A-Za-z0-9_-]{1,128}$' then raise exception 'This account cannot upload documents.' using errcode = '22023'; end if;
        if length(file_name) not between 1 and 255 then raise exception 'The file needs a name.' using errcode = '22023'; end if;
        extension := lower(substring(file_name from '\.([A-Za-z0-9]{1,8})$'));
        if extension = 'jpeg' then extension := 'jpg'; end if;
        if bbco_private.document_mime(extension) is null then
            raise exception 'This file type is not accepted.' using errcode = '22023'; end if;
        if (select count(*) from bbco_private.storage_objects s
                where s.owner_uid = uid and s.created_at > now() - interval '1 hour') >= 60 then
            raise exception 'Too many uploads in the last hour. Try again later.' using errcode = '22023'; end if;
        object_path := 'membership/' || org || '/' || uid || '/' || gen_random_uuid()::text || '.' || extension;
        insert into bbco_private.storage_objects (path, owner_uid, purpose, organization_id, file_name)
        values (object_path, uid, 'membership', org, file_name);
        return jsonb_build_object('command', 'upload', 'path', object_path,
            'ref', 'storage://univia-documents/' || object_path, 'contentType', bbco_private.document_mime(extension));
    end if;

    ref := coalesce(p_request->>'ref', '');
    if ref not like 'storage://univia-documents/%' then raise exception 'Invalid document link.' using errcode = '22023'; end if;
    select * into item from bbco_private.storage_objects s where s.path = substring(ref from 28);
    if item.path is null then raise exception 'This document is unavailable.' using errcode = 'P0002'; end if;
    if not (bbco_private.is_coordinator(p_actor) or item.owner_uid = uid
        or (item.purpose = 'membership' and coalesce(bbco_private.manages(p_actor, item.organization_id), false))) then
        raise exception 'You do not have access to this document.' using errcode = '42501'; end if;
    return jsonb_build_object('command', 'download', 'path', item.path, 'fileName', item.file_name);
end;
$$;

-- Form validation accepts a private reference only after the submitting command has verified
-- that the applicant owns it (transaction-local list). Other submission paths are unchanged.
create or replace function bbco_private.form_documents_error(p_schema jsonb, p_documents jsonb) returns text
language plpgsql stable security invoker set search_path = '' as $$
declare item jsonb; requirement jsonb; extension text; verified jsonb;
begin
    verified := coalesce(nullif(current_setting('bbco.verified_storage_refs', true), ''), '[]')::jsonb;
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
        if coalesce(item->>'url', '') like 'storage://univia-documents/%' then
            if not (verified ? (item->>'url')) then return format('Upload "%s" again.', left(requirement->>'title', 80)); end if;
        elsif coalesce(item->>'url', '') !~ '^https://res\.cloudinary\.com/[^[:space:]]+$' or length(item->>'url') > 2048 then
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

alter function public.bbco_process(jsonb, jsonb) rename to bbco_process_before_storage;
create function public.bbco_process(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare item jsonb; refs jsonb := '[]'::jsonb; object bbco_private.storage_objects%rowtype; reply jsonb;
begin
    if p_request->>'command' is distinct from 'submit_membership' then
        return public.bbco_process_before_storage(p_actor, p_request);
    end if;
    for item in select value from jsonb_array_elements(
            case when jsonb_typeof(p_request->'documents') = 'array' then p_request->'documents' else '[]'::jsonb end) loop
        if jsonb_typeof(item) = 'object' and coalesce(item->>'url', '') like 'storage://univia-documents/%' then
            select * into object from bbco_private.storage_objects s where s.path = substring(item->>'url' from 28);
            if object.path is null or object.owner_uid is distinct from p_actor->>'uid' or object.purpose <> 'membership'
                or object.organization_id is distinct from p_request->>'organizationId' then
                raise exception 'Upload your documents again.' using errcode = '22023'; end if;
            refs := refs || to_jsonb(item->>'url');
        end if;
    end loop;
    perform set_config('bbco.verified_storage_refs', refs::text, true);
    reply := public.bbco_process_before_storage(p_actor, p_request);
    perform set_config('bbco.verified_storage_refs', '', true);
    return reply;
end;
$$;

revoke all on function bbco_private.document_mime(text), bbco_private.form_documents_error(jsonb, jsonb),
    public.bbco_storage(jsonb, jsonb), public.bbco_process(jsonb, jsonb), public.bbco_process_before_storage(jsonb, jsonb)
    from public, anon, authenticated;
grant execute on function bbco_private.document_mime(text), bbco_private.form_documents_error(jsonb, jsonb),
    public.bbco_storage(jsonb, jsonb), public.bbco_process(jsonb, jsonb), public.bbco_process_before_storage(jsonb, jsonb)
    to service_role;
