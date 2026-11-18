-- Application data was reset separately after a reviewed local backup.
-- Future schema bootstraps must not clear any application data.
comment on table public.bbco_documents is
    'Univia application data: profiles, organizations, applications, memberships, posts, events, files, renewals, notifications and chat. Client access uses the Supabase Auth-validated bbco-data function.';
