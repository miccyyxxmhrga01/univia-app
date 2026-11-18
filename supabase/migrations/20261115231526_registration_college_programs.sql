-- Keep the catalog in the existing private settings consumed by registration_config.
update bbco_private.registration_settings
set config = config || '{
  "colleges": ["College of Computing and Information Sciences", "College of Technology and Allied Sciences", "College of Criminal Justice"],
  "programs": ["Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology", "Bachelor of Science in Electrical Technology", "Bachelor of Science in Food Technology", "Bachelor of Science in Electronics Technology", "Bachelor of Science in Criminology"],
  "programsByCollege": {
    "College of Computing and Information Sciences": ["Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"],
    "College of Technology and Allied Sciences": ["Bachelor of Science in Electrical Technology", "Bachelor of Science in Food Technology", "Bachelor of Science in Electronics Technology"],
    "College of Criminal Justice": ["Bachelor of Science in Criminology"]
  }
}'::jsonb
where id;

create or replace function bbco_private.profile_ready(p_actor jsonb, profile jsonb) returns boolean
language plpgsql stable security invoker set search_path = '' as $$
declare config jsonb; key text; student_id text; previous_profile jsonb;
begin
    if not bbco_private.verified_email(p_actor) or not bbco_private.bisu_email(p_actor->>'email') then return false; end if;
    if profile->>'uid' is distinct from p_actor->>'uid' or lower(profile->>'email') is distinct from lower(p_actor->>'email')
        or profile->>'role' is distinct from 'student' then return false; end if;
    select s.config into config from bbco_private.registration_settings s where id;
    foreach key in array array['firstName','lastName','studentId','college','course','yearLevel'] loop
        if jsonb_typeof(profile->key) is distinct from 'string' or length(btrim(profile->>key)) not between 1 and 160
            or (profile->>key) !~ '[^[:space:]]' then return false; end if;
    end loop;
    student_id := btrim(profile->>'studentId');
    if student_id <> profile->>'studentId' or student_id !~ (config->>'studentIdPattern') then return false; end if;
    if coalesce(config->>'emailStudentTemplate', '') <> '' and lower(p_actor->>'email') <>
        lower(replace(config->>'emailStudentTemplate', '{studentId}', student_id)) then return false; end if;
    if not coalesce((config->'programsByCollege'->(profile->>'college')) ? (profile->>'course'), false) then
        -- Completed accounts can keep their existing academic labels when editing unrelated profile fields.
        previous_profile := bbco_private.document('users/' || (p_actor->>'uid'));
        if not bbco_private.onboarding_done(p_actor)
            or profile->>'college' is distinct from previous_profile->>'college'
            or profile->>'course' is distinct from previous_profile->>'course' then return false; end if;
    end if;
    return (config->'years') ? (profile->>'yearLevel');
end;
$$;

-- CREATE OR REPLACE preserves the function's existing service-only grants.
revoke all on function bbco_private.profile_ready(jsonb,jsonb) from public, anon, authenticated;
grant execute on function bbco_private.profile_ready(jsonb,jsonb) to service_role;
