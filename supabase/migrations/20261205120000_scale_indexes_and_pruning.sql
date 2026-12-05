-- Scale readiness for 5,000+ users:
-- 1. Partial expression indexes for notifications & campus posts sorted newest-first.
-- 2. Automatic pruning function for old notifications (90 days) & expired write receipts (7 days).

create index if not exists bbco_notif_user_created_idx
    on public.bbco_documents ((data->>'userId'), bbco_private.sort_value(data->'createdAt') desc)
    where collection_path = 'notifications';

create index if not exists bbco_notif_role_created_idx
    on public.bbco_documents ((data->>'recipientRole'), bbco_private.sort_value(data->'createdAt') desc)
    where collection_path = 'notifications';

create index if not exists bbco_notif_org_created_idx
    on public.bbco_documents ((data->>'organizationId'), bbco_private.sort_value(data->'createdAt') desc)
    where collection_path = 'notifications';

create index if not exists bbco_posts_created_idx
    on public.bbco_documents (bbco_private.sort_value(data->'createdAt') desc)
    where collection_path = 'posts';

create index if not exists bbco_notif_updated_idx
    on public.bbco_documents (updated_at)
    where collection_path = 'notifications';

create or replace function bbco_private.prune_old_notifications(
    p_max_age interval default interval '90 days'
) returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
    deleted_notifications integer := 0;
begin
    delete from public.bbco_documents
    where collection_path = 'notifications'
      and updated_at < now() - p_max_age;
    get diagnostics deleted_notifications = row_count;

    delete from bbco_private.write_receipts
    where created_at < now() - interval '7 days';

    return deleted_notifications;
end;
$$;

revoke all on function bbco_private.prune_old_notifications(interval) from public, anon, authenticated;
grant execute on function bbco_private.prune_old_notifications(interval) to service_role;

-- Schedule daily cleanup at 03:00 UTC if pg_cron is installed on this Supabase project.
do $$
declare
    existing_job bigint;
begin
    if exists (select 1 from pg_extension where extname = 'pg_cron') then
        select jobid into existing_job from cron.job where jobname = 'univia-prune-notifications' limit 1;
        if existing_job is not null then
            perform cron.unschedule(existing_job);
        end if;
        perform cron.schedule(
            'univia-prune-notifications',
            '0 3 * * *',
            'select bbco_private.prune_old_notifications();'
        );
    end if;
exception when others then
    null;
end;
$$;
