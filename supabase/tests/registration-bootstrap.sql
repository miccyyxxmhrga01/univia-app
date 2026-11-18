-- Local Postgres test fixture only. Storage service behavior requires integration testing in Supabase.
create schema storage;
create schema auth;
create schema vault;
create table vault.secrets(id uuid primary key);
create view vault.decrypted_secrets as select id, ''::text as decrypted_secret from vault.secrets;
create table storage.buckets(id text primary key, name text, public boolean, file_size_limit bigint, allowed_mime_types text[]);
create table storage.objects(bucket_id text, name text, owner_id text);
alter table storage.objects enable row level security;
grant usage on schema storage, auth to authenticated, service_role;
grant select on storage.objects to service_role;
create function storage.foldername(text) returns text[] language sql immutable as $$ select string_to_array($1, '/'); $$;
create function auth.uid() returns uuid language sql stable as $$ select null::uuid; $$;
create function auth.jwt() returns jsonb language sql stable as $$ select '{}'::jsonb; $$;
