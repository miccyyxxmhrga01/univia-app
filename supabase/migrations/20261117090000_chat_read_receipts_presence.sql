-- Chat read receipts and active members (user request 2026-11-17).
-- Each member keeps one record per conversation, chats/{room}/readers/{uid}, holding only when they last
-- read the conversation (readAt) and when they last had it open (activeAt). Only that member can write it;
-- everyone who can read the conversation can read it. Messages and their rules are unchanged.

create or replace function bbco_private.valid_path(p_path text) returns boolean
language sql immutable set search_path = '' as $$
    select case
        when p_path ~ '^(users|organizations|adminApplications|memberships|posts|events|settings|notifications|organizationFolders|organizationDocuments|organizationRenewals|renewalRequirements)/[^/]+$' then true
        when p_path ~ '^posts/[^/]+/(comments|likes)/[^/]+$' then true
        when p_path ~ '^chats/[^/]+/(messages|readers)/[^/]+$' then true
        when p_path ~ '^notificationDismissals/[^/]+/items/[^/]+$' then true
        else false end;
$$;

-- A reader time is absent, null (cleared when the member leaves the conversation) or a stored timestamp.
create function bbco_private.chat_reader_time(p_value jsonb) returns boolean
language sql immutable security invoker set search_path = '' as $$
    select p_value is null or jsonb_typeof(p_value) = 'null' or (
        jsonb_typeof(p_value) = 'object' and p_value->>'__type' = 'timestamp'
        and jsonb_typeof(p_value->'seconds') = 'number'
        and (p_value - array['__type', 'seconds', 'nanoseconds']) = '{}'::jsonb);
$$;

-- Ordinary rooms already allow members to read every record under chats/{organization}; officer rooms
-- grant their messages through officer_room, so their reader records need the same grant.
alter function bbco_private.can_read(jsonb, text, jsonb) rename to can_read_before_chat_readers;
create function bbco_private.can_read(p_actor jsonb, p_path text, p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.can_read_before_chat_readers(p_actor, p_path, p_data)
        or (p_path ~ '^chats/officers_[^/]+/readers/[^/]+$'
            and bbco_private.officer_room(p_actor, split_part(p_path, '/', 2)));
$$;

alter function bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb) rename to can_write_before_chat_readers;
create function bbco_private.can_write(p_actor jsonb, p_path text, p_old jsonb, p_new jsonb, p_writes jsonb)
returns boolean language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^chats/[^/]+/readers/[^/]+$' then
        -- Only the member's own record, only in a conversation they can read, and only the two times.
        return split_part(p_path, '/', 4) = p_actor->>'uid'
            and bbco_private.can_read(p_actor, p_path, coalesce(p_new, p_old))
            and (p_new is null or (
                p_new->>'uid' = p_actor->>'uid'
                and (p_new - array['uid', 'readAt', 'activeAt']) = '{}'::jsonb
                and bbco_private.chat_reader_time(p_new->'readAt')
                and bbco_private.chat_reader_time(p_new->'activeAt')));
    end if;
    return bbco_private.can_write_before_chat_readers(p_actor, p_path, p_old, p_new, p_writes);
end;
$$;

revoke all on function bbco_private.chat_reader_time(jsonb),
    bbco_private.can_read(jsonb, text, jsonb),
    bbco_private.can_read_before_chat_readers(jsonb, text, jsonb),
    bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb),
    bbco_private.can_write_before_chat_readers(jsonb, text, jsonb, jsonb, jsonb) from public, anon, authenticated;
grant execute on function bbco_private.chat_reader_time(jsonb),
    bbco_private.can_read(jsonb, text, jsonb),
    bbco_private.can_read_before_chat_readers(jsonb, text, jsonb),
    bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb),
    bbco_private.can_write_before_chat_readers(jsonb, text, jsonb, jsonb, jsonb) to service_role;
