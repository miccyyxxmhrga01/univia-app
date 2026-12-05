-- 20261108050738 (uiux) was deployed on 2026-11-20, after 20261108161714 and 20261113150000, so its wrappers
-- landed above theirs. This restores the registration rules that were live before it:
-- 1. Only the Coordinator opens or submits the campus organization-registration form (161714's guard, which
--    050738's campus handler would otherwise bypass).
-- 2. Students keep filing their own new-organization requests directly (20261113150000). The app has no
--    student registration-form path, so 050738's "use the published form" rule must not block those requests
--    if the Coordinator publishes a registration form. Renewal and membership rules from 050738 stay in force.
alter function public.bbco_process(jsonb,jsonb) rename to bbco_process_before_registration_guard;
create function public.bbco_process(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
begin
    if p_request->>'command' in ('campus_form','submit_campus')
        and p_request->>'kind' = 'organization_registration'
        and not (coalesce(bbco_private.is_coordinator(p_actor),false) and bbco_private.verified_email(p_actor)) then
        raise exception 'Only the Coordinator can create organizations.' using errcode = '42501';
    end if;
    return public.bbco_process_before_registration_guard(p_actor,p_request);
end;
$$;

alter function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) rename to can_write_before_registration_guard;
create function bbco_private.can_write(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb) returns boolean
language plpgsql stable security invoker set search_path = '' as $$
begin
    -- A student's own form-less request: skip only the uiux published-form rule. Everything below it, including
    -- 20261113150000's request validation, still decides.
    if p_path ~ '^adminApplications/[^/]+$' and p_new is not null and p_new->>'status' = 'pending'
        and p_new->'form' is null and (p_old is null or p_old->'form' is null)
        and not coalesce(bbco_private.is_coordinator(p_actor),false) then
        return bbco_private.can_write_before_uiux(p_actor,p_path,p_old,p_new,p_writes);
    end if;
    return bbco_private.can_write_before_registration_guard(p_actor,p_path,p_old,p_new,p_writes);
end;
$$;
revoke all on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_registration_guard(jsonb,jsonb),
    bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),bbco_private.can_write_before_registration_guard(jsonb,text,jsonb,jsonb,jsonb)
    from public,anon,authenticated;
grant execute on function public.bbco_process(jsonb,jsonb),public.bbco_process_before_registration_guard(jsonb,jsonb),
    bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),bbco_private.can_write_before_registration_guard(jsonb,text,jsonb,jsonb,jsonb)
    to service_role;
