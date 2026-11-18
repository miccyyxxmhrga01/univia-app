-- Run inside BEGIN/ROLLBACK after 20261117090000_chat_read_receipts_presence; no fixture is committed.
create function pg_temp.chat_assert(ok boolean, label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Chat reader check failed: %', label; end if; end;
$$;
create function pg_temp.chat_set(actor jsonb, path text, data jsonb, op text default 'set') returns void language plpgsql as $$
begin
    perform public.bbco_commit(actor, jsonb_build_object('request_id', gen_random_uuid(), 'writes',
        jsonb_build_array(jsonb_build_object('op', op, 'path', path, 'data', data, 'merge', true))));
end;
$$;
create function pg_temp.chat_denied(actor jsonb, path text, data jsonb, op text default 'set') returns boolean language plpgsql as $$
begin
    perform pg_temp.chat_set(actor, path, data, op);
    return false;
exception when insufficient_privilege or invalid_parameter_value then return true;
end;
$$;
create function pg_temp.chat_read_denied(actor jsonb, path text) returns boolean language plpgsql as $$
begin
    perform public.bbco_read(actor, jsonb_build_object('path', path));
    return false;
exception when insufficient_privilege then return true;
end;
$$;

insert into public.bbco_documents(path, data) values
 ('users/__chat_manager', '{"uid":"__chat_manager","role":"student","email":"chat-manager@example.invalid"}'),
 ('users/__chat_member', '{"uid":"__chat_member","role":"student","email":"chat-member@example.invalid"}'),
 ('users/__chat_other', '{"uid":"__chat_other","role":"student","email":"chat-other@example.invalid"}'),
 ('users/__chat_officer', '{"uid":"__chat_officer","role":"student","email":"chat-officer@example.invalid"}'),
 ('users/__chat_pending', '{"uid":"__chat_pending","role":"student","email":"chat-pending@example.invalid"}'),
 ('organizations/__chat_org', '{"orgName":"Chat Check Organization","adminUid":"__chat_manager","currentAcademicYear":"2026-2027"}'),
 ('memberships/__chat_member___chat_org', '{"studentId":"__chat_member","organizationId":"__chat_org","status":"approved","role":"member","fullName":"Chat Member"}'),
 ('memberships/__chat_other___chat_org', '{"studentId":"__chat_other","organizationId":"__chat_org","status":"approved","role":"member","fullName":"Chat Other"}'),
 ('memberships/__chat_officer___chat_org', '{"studentId":"__chat_officer","organizationId":"__chat_org","status":"approved","role":"officer","position":"Secretary","officerTerm":"2026-2027","fullName":"Chat Officer"}'),
 ('memberships/__chat_pending___chat_org', '{"studentId":"__chat_pending","organizationId":"__chat_org","status":"pending","role":"member","fullName":"Chat Pending"}');
insert into bbco_private.onboarding_accounts(uid) values
 ('__chat_manager'), ('__chat_member'), ('__chat_other'), ('__chat_officer'), ('__chat_pending');

do $$
declare
    manager jsonb := '{"uid":"__chat_manager","email":"chat-manager@example.invalid","email_verified":true}';
    member jsonb := '{"uid":"__chat_member","email":"chat-member@example.invalid","email_verified":true}';
    other jsonb := '{"uid":"__chat_other","email":"chat-other@example.invalid","email_verified":true}';
    officer jsonb := '{"uid":"__chat_officer","email":"chat-officer@example.invalid","email_verified":true}';
    pending jsonb := '{"uid":"__chat_pending","email":"chat-pending@example.invalid","email_verified":true}';
    now_stamp jsonb := '{"__op":"timestamp"}';
    room text := 'chats/__chat_org';
    officers text := 'chats/officers___chat_org';
    saved jsonb; records jsonb;
begin
    -- A member records reading and being active with server times.
    perform pg_temp.chat_set(member, room || '/readers/__chat_member',
        jsonb_build_object('uid', '__chat_member', 'readAt', now_stamp, 'activeAt', now_stamp));
    saved := bbco_private.document(room || '/readers/__chat_member');
    perform pg_temp.chat_assert(saved->'readAt'->>'__type' = 'timestamp' and saved->'activeAt'->>'__type' = 'timestamp',
        'server times are stored');
    -- Leaving clears only the active time.
    perform pg_temp.chat_set(member, room || '/readers/__chat_member', jsonb_build_object('uid', '__chat_member', 'activeAt', null));
    saved := bbco_private.document(room || '/readers/__chat_member');
    perform pg_temp.chat_assert(saved->'activeAt' = 'null'::jsonb and saved->'readAt'->>'__type' = 'timestamp', 'leaving clears the active time');

    -- Other members (and the President) can see it, one record or the whole conversation.
    records := public.bbco_read(other, jsonb_build_object('path', room || '/readers/__chat_member'));
    perform pg_temp.chat_assert(jsonb_array_length(records->'documents') = 1, 'members read each other''s receipts');
    records := public.bbco_read(manager, jsonb_build_object('collection', room || '/readers'));
    perform pg_temp.chat_assert(jsonb_array_length(records->'documents') = 1, 'the President lists receipts');
    perform pg_temp.chat_set(manager, room || '/readers/__chat_manager',
        jsonb_build_object('uid', '__chat_manager', 'readAt', now_stamp));

    -- Nobody writes someone else's record, extra fields, another uid or a made-up time.
    perform pg_temp.chat_assert(pg_temp.chat_denied(member, room || '/readers/__chat_other',
        jsonb_build_object('uid', '__chat_other', 'readAt', now_stamp)), 'another member''s record is denied');
    perform pg_temp.chat_assert(pg_temp.chat_denied(manager, room || '/readers/__chat_member',
        jsonb_build_object('uid', '__chat_member', 'readAt', now_stamp)), 'the President cannot write a member''s record');
    perform pg_temp.chat_assert(pg_temp.chat_denied(member, room || '/readers/__chat_member',
        jsonb_build_object('uid', '__chat_member', 'text', 'hello')), 'extra fields are denied');
    perform pg_temp.chat_assert(pg_temp.chat_denied(other, room || '/readers/__chat_other',
        jsonb_build_object('uid', '__chat_member', 'readAt', now_stamp)), 'a different uid is denied');
    perform pg_temp.chat_assert(pg_temp.chat_denied(other, room || '/readers/__chat_other',
        jsonb_build_object('uid', '__chat_other', 'readAt', '2099-01-01')), 'a text time is denied');
    perform pg_temp.chat_assert(pg_temp.chat_denied(member, room || '/readers/__chat_member/extra/x',
        jsonb_build_object('uid', '__chat_member')), 'deeper paths stay invalid');

    -- People outside the conversation can neither write nor read receipts.
    perform pg_temp.chat_assert(pg_temp.chat_denied(pending, room || '/readers/__chat_pending',
        jsonb_build_object('uid', '__chat_pending', 'readAt', now_stamp)), 'a pending applicant cannot write');
    perform pg_temp.chat_assert(pg_temp.chat_read_denied(pending, room || '/readers/__chat_member'), 'a pending applicant cannot read');

    -- Officer rooms: officers and the President only.
    perform pg_temp.chat_set(officer, officers || '/readers/__chat_officer',
        jsonb_build_object('uid', '__chat_officer', 'readAt', now_stamp, 'activeAt', now_stamp));
    records := public.bbco_read(manager, jsonb_build_object('path', officers || '/readers/__chat_officer'));
    perform pg_temp.chat_assert(jsonb_array_length(records->'documents') = 1, 'the President reads officer receipts');
    perform pg_temp.chat_assert(pg_temp.chat_read_denied(member, officers || '/readers/__chat_officer'), 'members cannot read officer receipts');
    perform pg_temp.chat_assert(pg_temp.chat_denied(member, officers || '/readers/__chat_member',
        jsonb_build_object('uid', '__chat_member', 'readAt', now_stamp)), 'members cannot join officer receipts');

    -- Messages keep their rules.
    perform pg_temp.chat_set(member, room || '/messages/__chat_message',
        jsonb_build_object('senderId', '__chat_member', 'text', 'Hello', 'createdAt', now_stamp));
    perform pg_temp.chat_assert(pg_temp.chat_denied(other, room || '/messages/__chat_forged',
        jsonb_build_object('senderId', '__chat_member', 'text', 'Forged')), 'messages still need the sender''s own id');
    perform pg_temp.chat_assert(pg_temp.chat_denied(other, room || '/messages/__chat_message',
        jsonb_build_object('pinned', true), 'update'), 'others still cannot edit a message');

    -- A member can remove their own record.
    perform public.bbco_commit(member, jsonb_build_object('request_id', gen_random_uuid(), 'writes',
        jsonb_build_array(jsonb_build_object('op', 'delete', 'path', room || '/readers/__chat_member'))));
    perform pg_temp.chat_assert(bbco_private.document(room || '/readers/__chat_member') is null, 'own record removed');
    raise notice 'chat-readers: all checks passed';
end;
$$;
