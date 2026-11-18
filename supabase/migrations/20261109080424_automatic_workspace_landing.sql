-- Keep onboarding and Coordinator/President access intact; report only the caller's current Officer assignments.
alter function public.bbco_access(jsonb,jsonb) rename to bbco_access_before_workspace_landing;
create function public.bbco_access(p_actor jsonb,p_request jsonb) returns jsonb
language plpgsql stable security invoker set search_path = '' as $$
declare
    access jsonb := public.bbco_access_before_workspace_landing(p_actor,p_request);
    officers jsonb := '[]'::jsonb;
begin
    if access @> '{"emailVerified":true,"onboardingComplete":true}'::jsonb then
        select coalesce(jsonb_agg(jsonb_build_object('id',split_part(o.path,'/',2),
            'name',coalesce(nullif(o.data->>'orgName',''),nullif(o.data->>'organizationName',''),'Organization'))
            order by coalesce(o.data->>'orgName',o.data->>'organizationName'),o.path),'[]'::jsonb)
        into officers from public.bbco_documents o
        where o.collection_path='organizations'
            and bbco_private.active_officer(p_actor,split_part(o.path,'/',2));
    end if;
    return access || jsonb_build_object('officerOrganizations',officers);
end;
$$;
revoke all on function public.bbco_access(jsonb,jsonb),public.bbco_access_before_workspace_landing(jsonb,jsonb)
    from public,anon,authenticated;
grant execute on function public.bbco_access(jsonb,jsonb),public.bbco_access_before_workspace_landing(jsonb,jsonb)
    to service_role;
