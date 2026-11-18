-- Preserve the existing audited assignment command and permissions. Notifications belong to the Student account.
CREATE OR REPLACE FUNCTION public.bbco_organization_access(p_actor jsonb, p_request jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
declare
    uid text := p_actor->>'uid';
    command text := p_request->>'command';
    org text := nullif(btrim(coalesce(p_request->>'organizationId', '')), '');
    org_path text; organization jsonb; current_uid text; target text := ''; target_profile jsonb;
    action text; org_name text; reason text; history jsonb;
    now_value jsonb := jsonb_build_object('__type', 'timestamp', 'seconds', floor(extract(epoch from now())),
        'nanoseconds', (extract(microseconds from now())::bigint % 1000000) * 1000);
begin
    if coalesce(uid, '') = '' or not bbco_private.verified_email(p_actor) or not bbco_private.is_coordinator(p_actor) then
        raise exception 'Coordinator access is required.' using errcode = '42501'; end if;
    if command is null or command not in ('history', 'assign', 'remove') then
        raise exception 'Unknown access action.' using errcode = '22023'; end if;
    if org is null or org ~ '/' then raise exception 'Choose an organization.' using errcode = '22023'; end if;
    org_path := 'organizations/' || org;
    if command <> 'history' then perform pg_advisory_xact_lock(hashtextextended(org_path, 0)); end if;
    select d.data into organization from public.bbco_documents d where d.path = org_path;
    if organization is null then raise exception 'This organization is unavailable.' using errcode = 'P0002'; end if;
    current_uid := coalesce(organization->>'adminUid', '');
    org_name := coalesce(nullif(organization->>'orgName', ''), 'the organization');

    if command = 'history' then
        select coalesce(jsonb_agg(jsonb_build_object('action', a.action, 'at', bbco_private.epoch_ms(a.created_at),
                'by', bbco_private.person_name(a.actor_uid), 'previous', bbco_private.person_name(a.details->>'previous'),
                'next', bbco_private.person_name(a.details->>'next'), 'reason', coalesce(a.details->>'reason', ''))
                order by a.created_at desc, a.id desc), '[]'::jsonb) into history
        from (select * from bbco_private.audit_log l where l.target = org_path and l.action like 'organization.president_%'
              order by l.created_at desc, l.id desc limit 50) a;
        return jsonb_build_object('currentUserId', current_uid, 'currentName', bbco_private.person_name(current_uid),
            'assignedAt', case when jsonb_typeof(organization->'managerAssignedAt'->'seconds') = 'number'
                then ((organization->'managerAssignedAt'->>'seconds')::numeric * 1000)::bigint end,
            'history', history);
    end if;

    if (p_request->>'expectedCurrent') is null or (p_request->>'expectedCurrent') <> current_uid then
        raise exception 'This organization''s President changed. Reload and try again.' using errcode = '40001'; end if;
    reason := btrim(coalesce(p_request->>'reason', ''));
    if length(reason) > 500 then raise exception 'The reason must be at most 500 characters.' using errcode = '22023'; end if;

    if command = 'assign' then
        target := btrim(coalesce(p_request->>'userId', ''));
        if target = '' or target ~ '/' then raise exception 'Choose a registered account.' using errcode = '22023'; end if;
        target_profile := bbco_private.document('users/' || target);
        if target_profile is null or coalesce(target_profile->>'role', '') not in ('student', 'admin') then
            raise exception 'Only registered Student accounts can be assigned.' using errcode = '22023'; end if;
        if not exists (select 1 from bbco_private.onboarding_accounts o where o.uid = target) then
            raise exception 'This account hasn''t finished verification and registration yet.' using errcode = '22023'; end if;
        if target = current_uid then
            raise exception 'This account is already the President of %.', org_name using errcode = '22023'; end if;
        action := case when current_uid = '' then 'organization.president_assigned' else 'organization.president_replaced' end;
    else
        if current_uid = '' then raise exception '% has no assigned President.', org_name using errcode = '22023'; end if;
        action := 'organization.president_removed';
    end if;

    update public.bbco_documents d set data = d.data || jsonb_build_object('adminUid', target, 'managerAssignedBy', uid, 'managerAssignedAt', now_value),
        version = nextval('bbco_private.document_version'), updated_at = now()
    where d.path = org_path;

    if target <> '' then
        insert into public.bbco_documents (path, data) values ('notifications/' || gen_random_uuid()::text, jsonb_build_object(
            'userId', target, 'organizationId', org, 'organizationName', org_name, 'type', 'organization_access', 'read', false,
            'createdAt', now_value, 'title', 'President access granted',
            'message', 'Your Coordinator assigned you as President of ' || org_name || '. Tap this notification to open your President workspace. You can also find it in Profile > Workspaces & tools.'));
    end if;
    if current_uid <> '' then
        insert into public.bbco_documents (path, data) values ('notifications/' || gen_random_uuid()::text, jsonb_build_object(
            'userId', current_uid, 'organizationId', org, 'organizationName', org_name, 'type', 'organization_access', 'read', false,
            'createdAt', now_value, 'title', case when target = '' then 'President access removed' else 'President access transferred' end,
            'message', 'Your President access to ' || org_name || case when target = '' then ' was removed' else ' was transferred to another account' end
                || '. Your Student features are unchanged.'));
    end if;
    perform bbco_private.audit(p_actor, action, org_path, org,
        jsonb_build_object('previous', current_uid, 'next', target, 'reason', reason));
    return jsonb_build_object('currentUserId', target, 'currentName', bbco_private.person_name(target), 'action', action);
end;
$function$;

-- Correct the old navigation hint without duplicating notifications or changing their read state.
update public.bbco_documents set data = jsonb_set(data, '{message}', to_jsonb(
    'Your Coordinator assigned you as President of ' || (data->>'organizationName') ||
    '. Tap this notification to open your President workspace. You can also find it in Profile > Workspaces & tools.')),
    version = nextval('bbco_private.document_version'), updated_at = now()
where collection_path = 'notifications' and data->>'type' = 'organization_access'
    and data->>'title' = 'President access granted'
    and data->>'message' = 'You can now manage ' || (data->>'organizationName') ||
        ' from Profile ' || chr(8594) || ' Settings ' || chr(8594) || ' Password & Security ' || chr(8594) || ' Manage Organization.';

-- Assignment notifications are issued only by the trusted access command. Recipients may mark them read.
alter function bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb) rename to can_write_before_assignment_alerts;
create function bbco_private.can_write(p_actor jsonb, p_path text, p_old jsonb, p_new jsonb, p_writes jsonb)
returns boolean language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^notifications/[^/]+$' and
        (p_old->>'type' = 'organization_access' or p_new->>'type' = 'organization_access') then
        return p_old is not null and p_new is not null and p_old->>'userId' = p_actor->>'uid'
            and bbco_private.can_read(p_actor, p_path, p_old)
            and jsonb_typeof(p_new->'read') = 'boolean' and (p_new - 'read') = (p_old - 'read');
    end if;
    return bbco_private.can_write_before_assignment_alerts(p_actor, p_path, p_old, p_new, p_writes);
end;
$$;
revoke all on function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_write_before_assignment_alerts(jsonb,text,jsonb,jsonb,jsonb) from public, anon, authenticated;
grant execute on function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_write_before_assignment_alerts(jsonb,text,jsonb,jsonb,jsonb) to service_role;
