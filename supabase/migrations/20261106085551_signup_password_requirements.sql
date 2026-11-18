-- Match the signup checklist. Preserve any stronger configured character groups or length.
-- This private configuration remains writable only by trusted database administration.
do $$
declare changed integer;
begin
    update bbco_private.registration_settings
    set config = jsonb_set(
        jsonb_set(config, '{minimumPasswordLength}',
            to_jsonb(greatest(coalesce((config->>'minimumPasswordLength')::integer, 8), 8))),
        '{passwordRequirements}',
        to_jsonb(concat_ws(':', nullif(config->>'passwordRequirements', ''),
            'abcdefghijklmnopqrstuvwxyz', 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', '0123456789')))
    where id = true;
    get diagnostics changed = row_count;
    if changed <> 1 then
        raise exception 'Expected exactly one registration settings record.';
    end if;
end;
$$;
