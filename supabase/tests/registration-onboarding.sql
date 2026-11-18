begin;
create function pg_temp.check_registration(value boolean, label text) returns void language plpgsql as $$
begin if value is not true then raise exception 'FAIL: %', label; end if; end; $$;
create function pg_temp.save_profile(actor jsonb, profile jsonb) returns void language sql as $$
    select public.bbco_commit(actor, jsonb_build_object('request_id', gen_random_uuid(), 'writes',
        jsonb_build_array(jsonb_build_object('op','set','path','users/' || (actor->>'uid'),'data',profile))));
$$;
set local role service_role;
do $$
declare
    actor jsonb := '{"uid":"registration-student","email":"bal_123456@bisu.edu.ph","email_verified":true}';
    other_actor jsonb := '{"uid":"registration-other","email":"bal_999999@bisu.edu.ph","email_verified":true}';
    profile jsonb := '{"uid":"registration-student","email":"bal_123456@bisu.edu.ph","role":"student","firstName":"Ada","lastName":"Student","fullName":"Ada Student","studentId":"123456","college":"College of Computing and Information Sciences","course":"Bachelor of Science in Computer Science","yearLevel":"1st Year"}';
    access jsonb;
begin
    perform pg_temp.check_registration((public.bbco_registration_config(null,'{}')->>'minimumPasswordLength')::int >= 8, 'public configuration');
    access := public.bbco_access(actor, '{}');
    perform pg_temp.check_registration(access->'onboardingComplete' = 'false', 'new account incomplete');
    begin perform pg_temp.save_profile(actor || '{"email_verified":false}', profile); raise exception 'Unverified profile accepted';
        exception when insufficient_privilege then null; end;
    begin perform pg_temp.save_profile(actor, profile || '{"role":"admin"}'); raise exception 'Privileged role accepted';
        exception when insufficient_privilege then null; end;
    begin perform pg_temp.save_profile(actor, profile || '{"onboardingComplete":true}'); raise exception 'Forged onboarding accepted';
        exception when insufficient_privilege then null; end;
    begin perform public.bbco_complete_registration(actor, '{}'); raise exception 'Missing profile accepted';
        exception when insufficient_privilege then null; end;
    perform pg_temp.save_profile(actor, profile);
    access := public.bbco_access(actor, '{}');
    perform pg_temp.check_registration(access->'profileComplete' = 'true' and access->'onboardingComplete' = 'false', 'profile then personalize');
    perform pg_temp.check_registration(bbco_private.can_read(actor, 'organizations/any', '{}') = false, 'protected read blocked');
    perform pg_temp.check_registration(bbco_private.can_write(actor, 'memberships/any', null, '{}', '[]') = false, 'protected write blocked');
    perform pg_temp.check_registration(bbco_private.can_read(actor, 'users/another', profile) = false, 'private profile denied');
    -- Temporarily remove email-ID coupling only inside this rolled-back test to isolate uniqueness.
    reset role;
    update bbco_private.registration_settings set config = jsonb_set(config, '{emailStudentTemplate}', '""');
    set local role service_role;
    begin perform pg_temp.save_profile(other_actor, profile || jsonb_build_object('uid','registration-other','email','bal_999999@bisu.edu.ph'));
        raise exception 'Duplicate Student ID accepted'; exception when unique_violation then null; end;
    begin perform public.bbco_complete_registration(actor, '{"interests":["Unknown interest"]}'); raise exception 'Invalid interests accepted';
        exception when invalid_parameter_value then null; end;
    access := public.bbco_complete_registration(actor, '{}');
    perform pg_temp.check_registration(access->'onboardingComplete' = 'true', 'skip optional completes account');
    perform pg_temp.check_registration(public.bbco_complete_registration(actor, '{}')->'onboardingComplete' = 'true', 'idempotent completion');
    perform pg_temp.check_registration(bbco_private.can_read(actor, 'organizations/any', '{}'), 'completed student can browse');
    perform pg_temp.check_registration(not bbco_private.is_admin(actor) and not bbco_private.is_coordinator(actor), 'Student cannot self-promote');
    perform pg_temp.save_profile(actor, profile || '{"notificationPreferences":{"announcements":false,"updates":false,"events":false,"activities":false}}');
    perform pg_temp.check_registration(not bbco_private.can_read(actor, 'notifications/optional', '{"userId":"registration-student","type":"announcement"}'), 'optional notifications disabled');
    perform pg_temp.check_registration(bbco_private.can_read(actor, 'notifications/security', '{"userId":"registration-student","type":"security"}'), 'security notifications stay enabled');
    begin perform pg_temp.save_profile(actor, profile || '{"firstName":""}'); raise exception 'Completed account cleared required profile';
        exception when insufficient_privilege then null; end;
end;
$$;
reset role;
do $$ begin
    if has_function_privilege('authenticated','public.bbco_complete_registration(jsonb,jsonb)','execute') then raise exception 'Direct completion RPC exposed'; end if;
    if has_table_privilege('authenticated','bbco_private.onboarding_accounts','insert') then raise exception 'Completion table exposed'; end if;
end; $$;
rollback;
