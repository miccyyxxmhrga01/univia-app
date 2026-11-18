-- Run after 20261108040000_organization_access.sql inside BEGIN/ROLLBACK. Nothing is committed.
create function pg_temp.access_assert(ok boolean, label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Access check failed: %', label; end if; end;
$$;
create function pg_temp.access_denied(p_actor jsonb, p_request jsonb, p_code text, label text) returns void language plpgsql as $$
begin
    perform public.bbco_organization_access(p_actor, p_request);
    raise exception 'Access check failed (allowed): %', label using errcode = 'XX000';
exception when others then
    if sqlstate <> p_code then raise exception 'Access check failed: % (got % %)', label, sqlstate, sqlerrm; end if;
end;
$$;
insert into public.bbco_documents(path, data) values
 ('users/__acc_first', '{"uid":"__acc_first","email":"first@example.invalid","role":"student","fullName":"First President"}'),
 ('users/__acc_second', '{"uid":"__acc_second","email":"second@example.invalid","role":"student","firstName":"Second","lastName":"President"}'),
 ('users/__acc_unverified', '{"uid":"__acc_unverified","email":"unverified@example.invalid","role":"student"}'),
 ('organizations/__acc_org', '{"orgName":"Access Org","adminUid":""}');
insert into bbco_private.onboarding_accounts(uid) values ('__acc_first'), ('__acc_second');
insert into bbco_private.coordinators(email, firebase_uid) values ('acc-coordinator@example.invalid', '__acc_coordinator');

do $$
declare
    coordinator jsonb := '{"uid":"__acc_coordinator","email":"acc-coordinator@example.invalid","email_verified":true}';
    first jsonb := '{"uid":"__acc_first","email":"first@example.invalid","email_verified":true}';
    reply jsonb; alert_path text; alert_data jsonb; org_data jsonb;
begin
    perform pg_temp.access_denied(first, '{"command":"history","organizationId":"__acc_org"}', '42501', 'students cannot use access tools');
    perform pg_temp.access_denied(coordinator, '{"command":"grant","organizationId":"__acc_org"}', '22023', 'unknown command fails closed');
    perform pg_temp.access_denied(coordinator, '{"command":"assign","organizationId":"__acc_org","userId":"__acc_unverified","expectedCurrent":""}', '22023', 'unverified accounts cannot be assigned');
    perform pg_temp.access_denied(coordinator, '{"command":"assign","organizationId":"__acc_org","userId":"__acc_missing","expectedCurrent":""}', '22023', 'unregistered accounts cannot be assigned');
    perform pg_temp.access_denied(coordinator, '{"command":"remove","organizationId":"__acc_org","expectedCurrent":""}', '22023', 'nothing to remove');

    reply := public.bbco_organization_access(coordinator, '{"command":"assign","organizationId":"__acc_org","userId":"__acc_first","expectedCurrent":""}');
    perform pg_temp.access_assert(reply->>'action' = 'organization.president_assigned', 'first assignment');
    perform pg_temp.access_assert(bbco_private.manages(first, '__acc_org'), 'assigned President manages the organization');
    perform pg_temp.access_assert((public.bbco_access(first, '{}')->'organizations'->0->>'id') = '__acc_org', 'access response lists the organization');
    perform pg_temp.access_assert(exists (select 1 from public.bbco_documents where collection_path = 'notifications'
        and data->>'userId' = '__acc_first' and data->>'type' = 'organization_access'), 'new President notified');
    select path,data into alert_path,alert_data from public.bbco_documents where collection_path='notifications'
        and data->>'userId'='__acc_first' and data->>'type'='organization_access';
    perform pg_temp.access_assert(alert_data->>'read'='false' and alert_data->>'organizationId'='__acc_org'
        and alert_data->>'message' like '%Tap this notification%', 'actionable unread Student notification');
    perform pg_temp.access_assert(bbco_private.can_read(first,alert_path,alert_data), 'recipient can read assignment');
    perform pg_temp.access_assert(not bbco_private.can_read('{"uid":"__acc_second","email":"second@example.invalid","email_verified":true}',alert_path,alert_data), 'other students cannot read assignment');
    perform pg_temp.access_assert(bbco_private.can_write(first,alert_path,alert_data,alert_data||'{"read":true}','[]'), 'recipient can mark read');
    perform pg_temp.access_assert(not bbco_private.can_write(first,alert_path,alert_data,alert_data||'{"userId":"__acc_second"}','[]'), 'cannot redirect assignment alert');
    perform pg_temp.access_assert(not bbco_private.can_write(first,'notifications/__acc_forged',null,alert_data,'[]'), 'President cannot forge assignment notification');
    perform pg_temp.access_assert(not bbco_private.can_write(coordinator,'notifications/__acc_forged',null,alert_data,'[]'), 'Coordinator must use the audited assignment command');
    perform pg_temp.access_assert(not has_function_privilege('authenticated','public.bbco_organization_access(jsonb,jsonb)','execute'), 'client cannot impersonate Coordinator RPC actor');
    org_data:=bbco_private.document('organizations/__acc_org');
    perform pg_temp.access_assert(bbco_private.can_write(coordinator,'organizations/__acc_org',org_data,org_data||'{"orgName":"Coordinator edited Org"}', '[]'),'Coordinator can edit organization profile');
    perform pg_temp.access_assert(bbco_private.can_write(first,'organizations/__acc_org',org_data,org_data||'{"orgName":"Renamed Org","organizationName":"Renamed Org","avatarUrl":"https://example.invalid/logo.jpg","coverUrl":"https://example.invalid/cover.jpg"}','[]'), 'assigned President can edit name and public photos');
    perform pg_temp.access_assert(not bbco_private.can_write('{"uid":"__acc_second","email":"second@example.invalid","email_verified":true}','organizations/__acc_org',org_data,org_data||'{"orgName":"Forged Org"}','[]'), 'other student cannot edit organization');
    perform public.bbco_commit(first,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(
        jsonb_build_object('op','update','path',alert_path,'data','{"read":true}'::jsonb))));
    perform pg_temp.access_assert(bbco_private.document(alert_path)->>'read'='true','read status is persisted by the authenticated commit');
    perform public.bbco_commit(first,jsonb_build_object('request_id',gen_random_uuid(),'writes',jsonb_build_array(
        jsonb_build_object('op','update','path','organizations/__acc_org','data',
            '{"orgName":"Renamed Org","organizationName":"Renamed Org","avatarUrl":"https://example.invalid/logo.jpg","coverUrl":"https://example.invalid/cover.jpg"}'::jsonb))));
    perform pg_temp.access_assert(bbco_private.document('organizations/__acc_org')->>'orgName'='Renamed Org'
        and bbco_private.document('organizations/__acc_org')->>'adminUid'='__acc_first'
        and bbco_private.document('users/__acc_first')->>'role'='student','profile edits save without changing access or Student permissions');
    perform pg_temp.access_denied(coordinator, '{"command":"assign","organizationId":"__acc_org","userId":"__acc_first","expectedCurrent":"__acc_first"}', '22023', 'already President');
    perform pg_temp.access_denied(coordinator, '{"command":"assign","organizationId":"__acc_org","userId":"__acc_second","expectedCurrent":""}', '40001', 'stale screen cannot overwrite');

    reply := public.bbco_organization_access(coordinator, '{"command":"assign","organizationId":"__acc_org","userId":"__acc_second","expectedCurrent":"__acc_first","reason":"New term"}');
    perform pg_temp.access_assert(reply->>'action' = 'organization.president_replaced' and reply->>'currentName' = 'Second President', 'replacement transfers access');
    perform pg_temp.access_assert(not bbco_private.manages(first, '__acc_org'), 'previous President loses access');
    org_data:=bbco_private.document('organizations/__acc_org');
    perform pg_temp.access_assert(not bbco_private.can_write(first,'organizations/__acc_org',org_data,org_data||'{"coverUrl":"https://example.invalid/revoked.jpg"}','[]'), 'revoked President cannot change photos');
    perform pg_temp.access_assert(exists (select 1 from public.bbco_documents where collection_path = 'notifications'
        and data->>'userId' = '__acc_first' and data->>'title' = 'President access transferred'), 'previous President notified');

    reply := public.bbco_organization_access(coordinator, '{"command":"remove","organizationId":"__acc_org","expectedCurrent":"__acc_second"}');
    perform pg_temp.access_assert(bbco_private.document('organizations/__acc_org')->>'adminUid' = '', 'removal clears access');
    reply := public.bbco_organization_access(coordinator, '{"command":"history","organizationId":"__acc_org"}');
    perform pg_temp.access_assert(jsonb_array_length(reply->'history') = 3 and reply->'history'->0->>'action' = 'organization.president_removed'
        and reply->'history'->1->>'reason' = 'New term' and reply->'history'->1->>'previous' = 'First President'
        and reply->'history'->1->>'next' = 'Second President', 'history kept with names and reason');

    -- Generic writes cannot change President access, even for the Coordinator.
    begin
        perform public.bbco_commit(coordinator, jsonb_build_object('request_id', gen_random_uuid(), 'writes', jsonb_build_array(jsonb_build_object(
            'op','update','path','organizations/__acc_org','data','{"adminUid":"__acc_first"}'::jsonb))));
        raise exception 'Access check failed: generic adminUid change allowed' using errcode = 'XX000';
    exception when insufficient_privilege then null;
    end;
    -- Creating an organization without a President is still allowed.
    perform public.bbco_commit(coordinator, jsonb_build_object('request_id', gen_random_uuid(), 'writes', jsonb_build_array(jsonb_build_object(
        'op','set','path','organizations/__acc_new','data','{"orgName":"New Org","adminUid":""}'::jsonb))));
    perform pg_temp.access_assert(bbco_private.document('organizations/__acc_new') is not null, 'organization created without President');
end;
$$;
select 'organization access checks passed' as result;
