-- Applicant-supplied forms must never preselect an officer role for a later legacy approval.
alter function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) rename to can_write_before_officer_fields;
create function bbco_private.can_write(p_actor jsonb,p_path text,p_old jsonb,p_new jsonb,p_writes jsonb)
returns boolean language plpgsql stable security invoker set search_path = '' as $$
declare protected_key text;
begin
    if p_path ~ '^memberships/[^/]+$' and p_new is not null
        and p_new->>'studentId'=p_actor->>'uid'
        and not coalesce(bbco_private.is_coordinator(p_actor),false)
        and not coalesce(bbco_private.manages(p_actor,p_new->>'organizationId'),false) then
        if coalesce(p_new->>'role','member')<>'member' or coalesce(p_new->>'position','')<>''
            or coalesce(p_new->>'officerTerm','')<>'' then return false; end if;
        foreach protected_key in array array['reviewedBy','reviewedAt','approvedAt','managerMessage','messageAt','rejectionReason'] loop
            if p_new ? protected_key and (p_new->protected_key) is distinct from (p_old->protected_key) then return false; end if;
        end loop;
    end if;
    return bbco_private.can_write_before_officer_fields(p_actor,p_path,p_old,p_new,p_writes);
end;
$$;
revoke all on function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) from public,anon,authenticated;
grant execute on function bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb) to service_role;
