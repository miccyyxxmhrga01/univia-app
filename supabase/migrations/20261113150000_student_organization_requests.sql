-- Students request new organizations again (user decision 2026-11-13, reversing 20261108161714's request block).
-- The Coordinator approves or rejects. Creating the organization record stays Coordinator-only: approval creates it,
-- then bbco_organization_access assigns the applicant as President (audited and notified).
-- Replaces only the Coordinator-only wrapper, renamed to can_write_before_assignment_alerts by 20261109044534.
create or replace function bbco_private.can_write_before_assignment_alerts(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb) returns boolean
language plpgsql stable set search_path = '' as $$
declare
    coordinator boolean := coalesce(bbco_private.is_coordinator(p_actor),false) and coalesce(bbco_private.verified_email(p_actor),false);
begin
    if p_path ~ '^adminApplications/[^/]+$' and not coordinator then
        -- A verified student files (or refiles after a rejection or revision request) only their own pending request.
        -- Review fields stay the Coordinator's: no status other than pending, no organization link, no rejection reason.
        if p_new is null
            or not coalesce(bbco_private.verified_email(p_actor),false)
            or coalesce(p_new->>'uid','') <> coalesce(p_actor->>'uid','-')
            or coalesce(p_new->>'status','') <> 'pending'
            or coalesce(p_new->>'organizationId','') <> ''
            or coalesce(p_new->>'rejectionReason','') <> ''
            or jsonb_typeof(p_new->'organizationName') is distinct from 'string'
            or length(btrim(p_new->>'organizationName')) not between 2 and 150
            or (p_new->>'organizationName') !~ '[^[:space:]]'
            or (p_old is not null and (coalesce(p_old->>'uid','') <> coalesce(p_actor->>'uid','-')
                or coalesce(p_old->>'status','') not in ('rejected','revision'))) then
            return false;
        end if;
    end if;
    if p_path ~ '^organizations/[^/]+$' and p_old is null and p_new is not null then
        if not coordinator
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
