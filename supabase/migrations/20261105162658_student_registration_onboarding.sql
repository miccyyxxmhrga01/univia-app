-- Extends the existing document API. No user, organization or membership records are removed.
-- Only the Auth-validated Edge Function calls these RPCs as service_role.
create table bbco_private.registration_settings (
    id boolean primary key default true check (id), config jsonb not null
);
alter table bbco_private.registration_settings enable row level security;
revoke all on bbco_private.registration_settings from public, anon, authenticated;
grant select on bbco_private.registration_settings to service_role;
insert into bbco_private.registration_settings(config) values ('{
  "emailDomains": ["bisu.edu.ph"], "studentIdPattern": "^[0-9]+$",
  "emailStudentTemplate": "bal_{studentId}@bisu.edu.ph", "minimumPasswordLength": 8,
  "passwordRequirements": "", "colleges": [],
  "programs": ["BS in Criminology", "BS in Computer Science", "BS in Electrical Technology", "BS in Electronics Technology", "BS in Food Preparation Services Technology", "BS in Information Technology"],
  "years": ["1st Year", "2nd Year", "3rd Year", "4th Year"],
  "interests": ["Technology", "Academics", "Sports", "Music", "Arts & Culture", "Leadership", "Volunteering", "Gaming"],
  "termsUrl": "", "privacyUrl": "",
  "avatarPublicBaseUrl": "https://cwruxuwcoxldpyseavbb.supabase.co/storage/v1/object/public/univia-avatars/"
}'::jsonb);

create table bbco_private.onboarding_accounts (
    uid text primary key, completed_at timestamptz not null default now(),
    preferences jsonb not null default '{}'::jsonb,
    legacy_account boolean not null default false
);
alter table bbco_private.onboarding_accounts enable row level security;
revoke all on bbco_private.onboarding_accounts from public, anon, authenticated;
grant select, insert on bbco_private.onboarding_accounts to service_role;
-- Preserve existing working accounts. New registrations always require the new flow.
insert into bbco_private.onboarding_accounts(uid, legacy_account)
select id, true from public.bbco_documents where collection_path = 'users' and data->>'role' in ('student', 'admin');

create table bbco_private.student_id_claims(student_id text primary key, uid text not null);
alter table bbco_private.student_id_claims enable row level security;
revoke all on bbco_private.student_id_claims from public, anon, authenticated;
grant select, insert on bbco_private.student_id_claims to service_role;
-- Historical duplicates are preserved. The unique claim prevents any new duplicate.
insert into bbco_private.student_id_claims(student_id, uid)
select distinct on (btrim(data->>'studentId')) btrim(data->>'studentId'), id from public.bbco_documents
where collection_path = 'users' and coalesce(btrim(data->>'studentId'), '') <> '' order by btrim(data->>'studentId'), path;
-- Generated id is not available in a BEFORE trigger; use the path for the claim.
create function bbco_private.claim_student_id() returns trigger
language plpgsql security invoker set search_path = '' as $$
declare claimed text; uid text := split_part(new.path, '/', 2);
begin
    if new.path like 'users/%' and new.data->>'role' = 'student' and coalesce(new.data->>'studentId', '') <> ''
        and (tg_op = 'INSERT' or (new.data->>'studentId') is distinct from (old.data->>'studentId')) then
        insert into bbco_private.student_id_claims(student_id, uid) values (btrim(new.data->>'studentId'), uid) on conflict do nothing;
        select c.uid into claimed from bbco_private.student_id_claims c where c.student_id = btrim(new.data->>'studentId');
        if claimed is distinct from uid then raise exception 'Student ID is already in use.' using errcode = '23505'; end if;
    end if;
    return new;
end;
$$;
create trigger bbco_student_id_claim before insert or update on public.bbco_documents for each row execute function bbco_private.claim_student_id();

-- Auth ownership comes solely from Supabase Auth, never from a profile or legacy OTP column.
create or replace function bbco_private.verified_email(p_actor jsonb) returns boolean
language sql immutable security invoker set search_path = '' as $$ select coalesce(p_actor->'email_verified' = 'true'::jsonb, false); $$;

create or replace function bbco_private.bisu_email(p_email text) returns boolean
language sql stable security invoker set search_path = '' as $$
    select coalesce(p_email ~ '^[^[:space:]@]+@[^[:space:]@]+[.][^[:space:]@]+$' and
        (jsonb_array_length(config->'emailDomains') = 0 or (config->'emailDomains') ? split_part(lower(p_email), '@', 2)), false)
    from bbco_private.registration_settings where id;
$$;
create function bbco_private.onboarding_done(p_actor jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select bbco_private.verified_email(p_actor) and (bbco_private.is_coordinator(p_actor) or exists (
        select 1 from bbco_private.onboarding_accounts where uid = p_actor->>'uid'));
$$;
create function bbco_private.profile_ready(p_actor jsonb, profile jsonb) returns boolean
language plpgsql stable security invoker set search_path = '' as $$
declare config jsonb; key text; student_id text;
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
    if jsonb_array_length(config->'programs') > 0 and not (config->'programs') ? (profile->>'course') then return false; end if;
    if jsonb_array_length(config->'colleges') > 0 and not (config->'colleges') ? (profile->>'college') then return false; end if;
    return (config->'years') ? (profile->>'yearLevel');
end;
$$;

create function bbco_private.optional_notification_allowed(p_actor jsonb, p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select coalesce((bbco_private.document('users/' || (p_actor->>'uid'))->'notificationPreferences'->
        (case p_data->>'type'
            when 'announcement' then 'announcements' when 'organization_post' then 'announcements'
            when 'event' then 'events' when 'event_reminder' then 'events' when 'upcoming_event' then 'events'
            when 'membership_application' then 'updates' when 'membership_approved' then 'updates'
            when 'membership_rejected' then 'updates' when 'membership_removed' then 'updates'
            when 'campus_activity' then 'activities' else null end)) <> 'false'::jsonb, true);
$$;
alter function bbco_private.can_read(jsonb, text, jsonb) rename to can_read_before_onboarding;
create function bbco_private.can_read(p_actor jsonb, p_path text, p_data jsonb) returns boolean
language sql stable security invoker set search_path = '' as $$
    select (p_path = 'users/' || (p_actor->>'uid') or bbco_private.onboarding_done(p_actor))
        and bbco_private.can_read_before_onboarding(p_actor, p_path, p_data)
        and (split_part(p_path, '/', 1) <> 'notifications' or bbco_private.optional_notification_allowed(p_actor, p_data));
$$;
alter function bbco_private.can_write(jsonb, text, jsonb, jsonb, jsonb) rename to can_write_before_onboarding;
create function bbco_private.can_write(p_actor jsonb, p_path text, p_old jsonb, p_new jsonb, p_writes jsonb) returns boolean
language plpgsql stable security invoker set search_path = '' as $$
begin
    if not bbco_private.verified_email(p_actor) then return false; end if;
    if p_path = 'users/' || (p_actor->>'uid') and not bbco_private.is_coordinator(p_actor) then
        if p_new is null then return false; end if;
        if (p_new - array['onboardingComplete','onboarding_completed','emailVerified','email_verified']) is distinct from p_new then return false; end if;
        if not exists (select 1 from bbco_private.onboarding_accounts where uid = p_actor->>'uid' and legacy_account)
            and not bbco_private.profile_ready(p_actor, p_new) then return false; end if;
    elsif not bbco_private.onboarding_done(p_actor) then return false;
    end if;
    return bbco_private.can_write_before_onboarding(p_actor, p_path, p_old, p_new, p_writes);
end;
$$;

alter function public.bbco_access(jsonb, jsonb) rename to bbco_access_before_onboarding;
create function public.bbco_access(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql stable security invoker set search_path = '' as $$
begin
    return public.bbco_access_before_onboarding(p_actor, p_request) || jsonb_build_object(
        'profileComplete', bbco_private.onboarding_done(p_actor) or bbco_private.profile_ready(p_actor, bbco_private.document('users/' || (p_actor->>'uid'))),
        'onboardingComplete', bbco_private.onboarding_done(p_actor));
end;
$$;
create function public.bbco_registration_config(p_actor jsonb, p_request jsonb) returns jsonb
language sql stable security invoker set search_path = '' as $$
    select config - 'avatarPublicBaseUrl' from bbco_private.registration_settings where id;
$$;
create function public.bbco_complete_registration(p_actor jsonb, p_request jsonb) returns jsonb
language plpgsql volatile security invoker set search_path = '' as $$
declare profile jsonb; config jsonb; interests jsonb; notifications jsonb; avatar text; key text;
begin
    if coalesce(p_actor->>'uid', '') = '' or not bbco_private.verified_email(p_actor) then
        raise exception 'Verified sign-in required.' using errcode = '42501'; end if;
    select data into profile from public.bbco_documents where path = 'users/' || (p_actor->>'uid') for update;
    if bbco_private.onboarding_done(p_actor) then return public.bbco_access(p_actor, '{}'); end if;
    if not bbco_private.profile_ready(p_actor, profile) then raise exception 'Complete your student profile.' using errcode = '42501'; end if;
    select s.config into config from bbco_private.registration_settings s where id;
    interests := coalesce(p_request->'interests', '[]'::jsonb);
    notifications := coalesce(p_request->'notifications', '{"announcements":true,"events":true,"updates":true,"activities":true}'::jsonb);
    if jsonb_typeof(interests) is distinct from 'array' then raise exception 'Invalid interests.' using errcode = '22023'; end if;
    if jsonb_array_length(interests) > 32 or exists (select 1 from jsonb_array_elements(interests) i
        where jsonb_typeof(i) <> 'string' or not (config->'interests') ? (i #>> '{}')) then
        raise exception 'Invalid interests.' using errcode = '22023'; end if;
    if jsonb_typeof(notifications) is distinct from 'object' then raise exception 'Invalid preferences.' using errcode = '22023'; end if;
    foreach key in array array['announcements','events','updates','activities'] loop
        if jsonb_typeof(notifications->key) is distinct from 'boolean' then raise exception 'Invalid preferences.' using errcode = '22023'; end if;
    end loop;
    notifications := notifications - array(select jsonb_object_keys(notifications) except select unnest(array['announcements','events','updates','activities']));
    avatar := p_request->>'avatarUrl';
    if avatar is not null then
        if left(avatar, length(config->>'avatarPublicBaseUrl')) <> config->>'avatarPublicBaseUrl' or not exists (
            select 1 from storage.objects where bucket_id = 'univia-avatars' and name = substring(avatar from length(config->>'avatarPublicBaseUrl') + 1)
                and owner_id = p_actor->>'auth_id') then raise exception 'Invalid profile photo.' using errcode = '42501'; end if;
        profile := profile || jsonb_build_object('profileImageUrl', avatar);
    end if;
    update public.bbco_documents set data = profile || jsonb_build_object('interests', interests, 'notificationPreferences', notifications),
        version = nextval('bbco_private.document_version'), updated_at = now() where path = 'users/' || (p_actor->>'uid');
    insert into bbco_private.onboarding_accounts(uid, preferences) values (p_actor->>'uid', jsonb_build_object('interests', interests, 'notifications', notifications)) on conflict do nothing;
    return public.bbco_access(p_actor, '{}');
end;
$$;

revoke all on function bbco_private.claim_student_id(), bbco_private.onboarding_done(jsonb), bbco_private.profile_ready(jsonb,jsonb), bbco_private.optional_notification_allowed(jsonb,jsonb),
    bbco_private.can_read(jsonb,text,jsonb), bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_read_before_onboarding(jsonb,text,jsonb), bbco_private.can_write_before_onboarding(jsonb,text,jsonb,jsonb,jsonb)
    from public, anon, authenticated;
grant execute on function bbco_private.claim_student_id(), bbco_private.onboarding_done(jsonb), bbco_private.profile_ready(jsonb,jsonb), bbco_private.optional_notification_allowed(jsonb,jsonb),
    bbco_private.can_read(jsonb,text,jsonb), bbco_private.can_write(jsonb,text,jsonb,jsonb,jsonb),
    bbco_private.can_read_before_onboarding(jsonb,text,jsonb), bbco_private.can_write_before_onboarding(jsonb,text,jsonb,jsonb,jsonb) to service_role;
revoke all on function public.bbco_access(jsonb,jsonb), public.bbco_access_before_onboarding(jsonb,jsonb),
    public.bbco_registration_config(jsonb,jsonb), public.bbco_complete_registration(jsonb,jsonb) from public, anon, authenticated;
grant execute on function public.bbco_access(jsonb,jsonb), public.bbco_registration_config(jsonb,jsonb), public.bbco_complete_registration(jsonb,jsonb) to service_role;

insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
values ('univia-avatars', 'univia-avatars', true, 2097152, array['image/jpeg']) on conflict (id) do nothing;
create policy univia_avatar_insert on storage.objects for insert to authenticated
with check (bucket_id = 'univia-avatars' and (storage.foldername(name))[1] = (select auth.uid())::text
    and coalesce((auth.jwt()->>'is_anonymous')::boolean, false) = false);
create policy univia_avatar_select_own on storage.objects for select to authenticated
using (bucket_id = 'univia-avatars' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy univia_avatar_delete_own on storage.objects for delete to authenticated
using (bucket_id = 'univia-avatars' and (storage.foldername(name))[1] = (select auth.uid())::text);
