-- Photos in conversations (user request 2026-11-17: "add the + button for sending photos").
-- Photos go to the private univia-documents bucket like membership files: bbco_storage authorizes each
-- upload and download, bbco-data signs a short-lived link. A member may upload only into a conversation
-- they can read, and may open a photo only while they can still read the conversation it was sent to.
-- For chat photos, storage_objects.organization_id holds the conversation (room) id.

alter table bbco_private.storage_objects drop constraint storage_objects_purpose_check;
alter table bbco_private.storage_objects add constraint storage_objects_purpose_check
    check (purpose in ('membership', 'campus_template', 'chat_photo'));

-- The same test the conversation's messages use (members, the President, officer rooms, managers' room).
create function bbco_private.chat_room_reader(p_actor jsonb, p_room text) returns boolean
language sql stable security invoker set search_path = '' as $$
    select coalesce(p_room, '') ~ '^[A-Za-z0-9_-]{1,128}$'
        and coalesce(bbco_private.can_read(p_actor, 'chats/' || p_room || '/messages/photo', null), false);
$$;

alter function public.bbco_storage(jsonb, jsonb) rename to bbco_storage_before_chat_photos;
create function public.bbco_storage(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare
    uid text := p_actor->>'uid'; room text := coalesce(p_request->>'room', '');
    extension text := lower(coalesce(p_request->>'extension', 'jpg')); object_path text;
    item bbco_private.storage_objects%rowtype;
begin
    if p_request->>'command' = 'upload' and p_request->>'purpose' = 'chat_photo' then
        if coalesce(uid, '') = '' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor) then
            raise exception 'Verified account access is required.' using errcode = '42501'; end if;
        if uid !~ '^[A-Za-z0-9_-]{1,128}$' or not bbco_private.chat_room_reader(p_actor, room) then
            raise exception 'Only members of this chat can send photos here.' using errcode = '42501'; end if;
        if extension = 'jpeg' then extension := 'jpg'; end if;
        if extension not in ('jpg', 'png') then
            raise exception 'Send a JPG or PNG photo.' using errcode = '22023'; end if;
        if (select count(*) from bbco_private.storage_objects s where s.owner_uid = uid and s.purpose = 'chat_photo'
                and s.created_at > now() - interval '1 hour') >= 120 then
            raise exception 'Too many photos in the last hour. Try again later.' using errcode = '22023'; end if;
        object_path := 'chat_photo/' || room || '/' || uid || '/' || gen_random_uuid()::text || '.' || extension;
        insert into bbco_private.storage_objects (path, owner_uid, purpose, organization_id, file_name)
            values (object_path, uid, 'chat_photo', room, 'photo.' || extension);
        return jsonb_build_object('command', 'upload', 'path', object_path,
            'ref', 'storage://univia-documents/' || object_path, 'contentType', bbco_private.document_mime(extension));
    end if;
    if p_request->>'command' = 'download' then
        select * into item from bbco_private.storage_objects s
            where 'storage://univia-documents/' || s.path = p_request->>'ref' and s.purpose = 'chat_photo';
        if item.path is not null then
            if coalesce(uid, '') = '' or not bbco_private.verified_email(p_actor) or not bbco_private.onboarding_done(p_actor)
                or not bbco_private.chat_room_reader(p_actor, item.organization_id) then
                raise exception 'You do not have access to this photo.' using errcode = '42501'; end if;
            return jsonb_build_object('command', 'download', 'path', item.path, 'fileName', item.file_name);
        end if;
    end if;
    return public.bbco_storage_before_chat_photos(p_actor, p_request);
end;
$$;

revoke all on function bbco_private.chat_room_reader(jsonb, text), public.bbco_storage(jsonb, jsonb),
    public.bbco_storage_before_chat_photos(jsonb, jsonb) from public, anon, authenticated;
grant execute on function bbco_private.chat_room_reader(jsonb, text), public.bbco_storage(jsonb, jsonb),
    public.bbco_storage_before_chat_photos(jsonb, jsonb) to service_role;
