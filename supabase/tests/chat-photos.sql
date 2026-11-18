-- Run inside BEGIN/ROLLBACK after 20261117110000_chat_photos; no fixture or storage row is committed.
create function pg_temp.photo_assert(ok boolean, label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Chat photo check failed: %', label; end if; end;
$$;
create function pg_temp.photo_error(actor jsonb, request jsonb) returns text language plpgsql as $$
begin
    perform public.bbco_storage(actor, request);
    return 'none';
exception when others then return sqlstate;
end;
$$;

insert into public.bbco_documents(path, data) values
 ('users/__photo_manager', '{"uid":"__photo_manager","role":"student","email":"photo-manager@example.invalid"}'),
 ('users/__photo_member', '{"uid":"__photo_member","role":"student","email":"photo-member@example.invalid"}'),
 ('users/__photo_other', '{"uid":"__photo_other","role":"student","email":"photo-other@example.invalid"}'),
 ('users/__photo_officer', '{"uid":"__photo_officer","role":"student","email":"photo-officer@example.invalid"}'),
 ('users/__photo_pending', '{"uid":"__photo_pending","role":"student","email":"photo-pending@example.invalid"}'),
 ('organizations/__photo_org', '{"orgName":"Photo Check Organization","adminUid":"__photo_manager","currentAcademicYear":"2026-2027"}'),
 ('memberships/__photo_member___photo_org', '{"studentId":"__photo_member","organizationId":"__photo_org","status":"approved","role":"member"}'),
 ('memberships/__photo_other___photo_org', '{"studentId":"__photo_other","organizationId":"__photo_org","status":"approved","role":"member"}'),
 ('memberships/__photo_officer___photo_org', '{"studentId":"__photo_officer","organizationId":"__photo_org","status":"approved","role":"officer","position":"Secretary","officerTerm":"2026-2027"}'),
 ('memberships/__photo_pending___photo_org', '{"studentId":"__photo_pending","organizationId":"__photo_org","status":"pending","role":"member"}');
insert into bbco_private.onboarding_accounts(uid) values
 ('__photo_manager'), ('__photo_member'), ('__photo_other'), ('__photo_officer'), ('__photo_pending');

do $$
declare
    manager jsonb := '{"uid":"__photo_manager","email":"photo-manager@example.invalid","email_verified":true}';
    member jsonb := '{"uid":"__photo_member","email":"photo-member@example.invalid","email_verified":true}';
    other jsonb := '{"uid":"__photo_other","email":"photo-other@example.invalid","email_verified":true}';
    officer jsonb := '{"uid":"__photo_officer","email":"photo-officer@example.invalid","email_verified":true}';
    pending jsonb := '{"uid":"__photo_pending","email":"photo-pending@example.invalid","email_verified":true}';
    unverified jsonb := '{"uid":"__photo_member","email":"photo-member@example.invalid","email_verified":false}';
    reply jsonb; ref text; officer_ref text;
begin
    -- A member uploads into their organization's chat; the reference names the room and the sender.
    reply := public.bbco_storage(member, '{"command":"upload","purpose":"chat_photo","room":"__photo_org","extension":"jpeg"}');
    ref := reply->>'ref';
    perform pg_temp.photo_assert(ref ~ '^storage://univia-documents/chat_photo/__photo_org/__photo_member/[0-9a-f-]{36}\.jpg$', 'member upload reference');
    perform pg_temp.photo_assert(reply->>'contentType' = 'image/jpeg', 'jpeg content type');
    perform pg_temp.photo_assert(exists (select 1 from bbco_private.storage_objects s where 'storage://univia-documents/' || s.path = ref
        and s.purpose = 'chat_photo' and s.organization_id = '__photo_org' and s.owner_uid = '__photo_member'), 'upload is recorded');

    -- Everyone in the conversation can open it; the President too.
    reply := public.bbco_storage(other, jsonb_build_object('command', 'download', 'ref', ref));
    perform pg_temp.photo_assert(reply->>'path' = substring(ref from 28), 'another member opens the photo');
    reply := public.bbco_storage(manager, jsonb_build_object('command', 'download', 'ref', ref));
    perform pg_temp.photo_assert(reply->>'command' = 'download', 'the President opens the photo');

    -- People outside the conversation, unverified sessions and odd files are refused.
    perform pg_temp.photo_assert(pg_temp.photo_error(pending, jsonb_build_object('command', 'download', 'ref', ref)) = '42501', 'pending applicant cannot open');
    perform pg_temp.photo_assert(pg_temp.photo_error(unverified, jsonb_build_object('command', 'download', 'ref', ref)) = '42501', 'unverified session cannot open');
    perform pg_temp.photo_assert(pg_temp.photo_error(pending, '{"command":"upload","purpose":"chat_photo","room":"__photo_org"}') = '42501', 'pending applicant cannot upload');
    perform pg_temp.photo_assert(pg_temp.photo_error(member, '{"command":"upload","purpose":"chat_photo","room":"__photo_org","extension":"gif"}') = '22023', 'only jpg or png');
    perform pg_temp.photo_assert(pg_temp.photo_error(member, '{"command":"upload","purpose":"chat_photo","room":"../__photo_org"}') = '42501', 'room names cannot leave their folder');
    perform pg_temp.photo_assert(pg_temp.photo_error(member, '{"command":"upload","purpose":"chat_photo","room":"__other_org"}') = '42501', 'not a member of that room');

    -- Officer rooms: officers upload and open; ordinary members cannot.
    reply := public.bbco_storage(officer, '{"command":"upload","purpose":"chat_photo","room":"officers___photo_org","extension":"png"}');
    officer_ref := reply->>'ref';
    perform pg_temp.photo_assert(reply->>'contentType' = 'image/png', 'officer room upload');
    perform pg_temp.photo_assert(pg_temp.photo_error(member, jsonb_build_object('command', 'download', 'ref', officer_ref)) = '42501', 'members cannot open officer-room photos');
    perform pg_temp.photo_assert(pg_temp.photo_error(member, '{"command":"upload","purpose":"chat_photo","room":"officers___photo_org"}') = '42501', 'members cannot upload to the officer room');
    reply := public.bbco_storage(manager, jsonb_build_object('command', 'download', 'ref', officer_ref));
    perform pg_temp.photo_assert(reply->>'command' = 'download', 'the President opens officer-room photos');

    -- Other storage requests still reach the earlier rules.
    perform pg_temp.photo_assert(pg_temp.photo_error(member, '{"command":"download","ref":"storage://univia-documents/membership/x/y/00000000-0000-0000-0000-000000000000.pdf"}') = 'P0002', 'unknown files fall through');
    raise notice 'chat-photos: all checks passed';
end;
$$;
