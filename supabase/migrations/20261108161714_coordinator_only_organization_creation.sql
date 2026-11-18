-- Coordinator-only organization creation; preserve existing organizations and request history.
alter function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) rename to can_write_before_coordinator_creation;
create function bbco_private.can_write(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb) returns boolean
language plpgsql stable security invoker set search_path = '' as $$
begin
    if p_path ~ '^adminApplications/[^/]+$'
        and not (coalesce(bbco_private.is_coordinator(p_actor),false) and bbco_private.verified_email(p_actor)) then
        return false;
    end if;
    if p_path ~ '^organizations/[^/]+$' and p_old is null and p_new is not null then
        if not (coalesce(bbco_private.is_coordinator(p_actor),false) and bbco_private.verified_email(p_actor))
            or jsonb_typeof(p_new->'orgName') is distinct from 'string'
            or length(btrim(p_new->>'orgName')) not between 2 and 150
            or (p_new->>'orgName') !~ '[^[:space:]]'
            or (p_new ? 'description' and (jsonb_typeof(p_new->'description') is distinct from 'string'
                or length(p_new->>'description') > 5000)) then
            return false;
        end if;
    end if;
    return bbco_private.can_write_before_coordinator_creation(p_actor,p_path,p_old,p_new,p_writes);
end;
$$;

-- Old clients must not bypass the policy through configured campus registration forms.
alter function public.bbco_process(jsonb,jsonb) rename to bbco_process_before_coordinator_creation;
create function public.bbco_process(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
begin
    if p_request->>'command' in ('campus_form','submit_campus')
        and p_request->>'kind' = 'organization_registration'
        and not (coalesce(bbco_private.is_coordinator(p_actor),false) and bbco_private.verified_email(p_actor)) then
        raise exception 'Only the Coordinator can create organizations.' using errcode = '42501';
    end if;
    return public.bbco_process_before_coordinator_creation(p_actor,p_request);
end;
$$;
revoke all on function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_write_before_coordinator_creation(jsonb,text,jsonb,jsonb,jsonb),
    public.bbco_process(jsonb,jsonb),public.bbco_process_before_coordinator_creation(jsonb,jsonb) from public,anon,authenticated;
grant execute on function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_write_before_coordinator_creation(jsonb,text,jsonb,jsonb,jsonb),
    public.bbco_process(jsonb,jsonb),public.bbco_process_before_coordinator_creation(jsonb,jsonb) to service_role;
