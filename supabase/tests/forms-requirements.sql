-- Run after 20261107151000_forms_and_requirements.sql inside BEGIN/ROLLBACK.
-- No fixture, form or audit record is committed.
create function pg_temp.forms_assert(ok boolean, label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Forms check failed: %', label; end if; end;
$$;
create function pg_temp.forms_denied(p_actor jsonb, p_request jsonb, p_code text, label text) returns void language plpgsql as $$
begin
    perform public.bbco_process(p_actor, p_request);
    raise exception 'Forms check failed (allowed): %', label using errcode = 'XX000';
exception when others then
    if sqlstate <> p_code then raise exception 'Forms check failed: % (got % %)', label, sqlstate, sqlerrm; end if;
end;
$$;
insert into public.bbco_documents(path, data) values
 ('users/__forms_president', '{"uid":"__forms_president","email":"president@example.invalid","role":"student","firstName":"Forms","lastName":"President"}'),
 ('users/__forms_other', '{"uid":"__forms_other","email":"other@example.invalid","role":"student"}'),
 ('users/__forms_student', '{"uid":"__forms_student","email":"student@example.invalid","role":"student"}'),
 ('organizations/__forms_org', '{"orgName":"Forms Organization","adminUid":"__forms_president"}'),
 ('organizations/__forms_org_b', '{"orgName":"Other Organization","adminUid":"__forms_other"}');
insert into bbco_private.onboarding_accounts(uid) values ('__forms_president'), ('__forms_other'), ('__forms_student');
insert into bbco_private.coordinators(email, firebase_uid) values ('forms-coordinator@example.invalid', '__forms_coordinator');

do $$
declare
    coordinator jsonb := '{"uid":"__forms_coordinator","email":"forms-coordinator@example.invalid","email_verified":true}';
    president jsonb := '{"uid":"__forms_president","email":"president@example.invalid","email_verified":true}';
    other jsonb := '{"uid":"__forms_other","email":"other@example.invalid","email_verified":true}';
    student jsonb := '{"uid":"__forms_student","email":"student@example.invalid","email_verified":true}';
    unverified jsonb := '{"uid":"__forms_student","email":"student@example.invalid","email_verified":false}';
    membership jsonb := '{"instructions":"Tell us about yourself.","fields":[
        {"id":"motivation","type":"paragraph","label":"Why do you want to join?","required":true,"maxLength":1000},
        {"id":"year","type":"dropdown","label":"Year level","required":true,"options":["1st","2nd","3rd","4th"]}],
        "documents":[{"id":"enrollment","title":"Proof of enrollment","required":true,"formats":["pdf","jpg","png"],"signatories":[]}],
        "settings":{"allowRevisions":true,"opensAt":"2026-01-01","deadline":"2026-12-31"}}';
    reply jsonb; form_id text; form_updated text; renewal_id text; version_one jsonb;
begin
    -- Seeded campus renewal mirrors the six existing requirements.
    reply := public.bbco_process(student, '{"command":"published","kind":"organization_renewal"}');
    perform pg_temp.forms_assert(jsonb_array_length(reply->'form'->'schema'->'documents') = 6, 'seeded renewal has six documents');
    perform pg_temp.forms_assert((reply->'form'->>'version')::int = 1, 'seeded renewal is version 1');
    renewal_id := reply->'form'->>'definitionId';

    -- Account and scope checks.
    perform pg_temp.forms_denied(unverified, '{"command":"list"}', '42501', 'unverified account');
    perform pg_temp.forms_denied(student, '{"command":"nonsense"}', '22023', 'unknown command fails closed');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','kind','organization_renewal','title','Renewal',
        'draft', membership), '42501', 'President cannot create campus processes');
    perform pg_temp.forms_denied(student, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', membership), '42501', 'student cannot create organization forms');
    perform pg_temp.forms_denied(other, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', membership), '42501', 'another President cannot create forms for this organization');
    perform pg_temp.forms_denied(coordinator, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', membership), '42501', 'Coordinator cannot edit organization-owned forms');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','organization_renewal',
        'title','Membership','draft', membership), '22023', 'organization scope rejects campus process types');

    -- Schema validation.
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', '{"fields":[],"documents":[]}'::jsonb), '22023', 'empty form rejected');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', '{"fields":[{"id":"a","type":"dropdown","label":"Pick","options":["One"]}]}'::jsonb), '22023', 'dropdown needs two options');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', '{"fields":[{"id":"a","type":"short_text","label":"A"},{"id":"a","type":"date","label":"B"}]}'::jsonb), '22023', 'duplicate identifiers rejected');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', '{"documents":[{"id":"d","title":"File","required":true,"formats":["exe"]}]}'::jsonb), '22023', 'unsupported file format rejected');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', '{"fields":[{"id":"a","type":"short_text","label":"A","script":"x"}]}'::jsonb), '22023', 'unknown field keys rejected');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership','draft', '{"fields":[{"id":"a","type":"short_text","label":"A"}],"settings":{"opensAt":"2026-05-01","deadline":"2026-04-01"}}'::jsonb), '22023', 'deadline before opening rejected');

    -- Draft, publish and versioning by the organization's President.
    reply := public.bbco_process(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Membership Application','description','Join us','draft', membership));
    form_id := reply->'definition'->>'id';
    perform pg_temp.forms_assert(reply->'definition'->>'status' = 'draft', 'new form starts as draft');
    perform pg_temp.forms_assert((public.bbco_process(student, '{"command":"published","kind":"membership","organizationId":"__forms_org"}')->'form') = 'null'::jsonb,
        'unpublished draft is not visible to students');
    perform pg_temp.forms_denied(student, jsonb_build_object('command','get','id',form_id), '42501', 'students cannot read drafts');
    perform pg_temp.forms_assert((public.bbco_process(coordinator, jsonb_build_object('command','get','id',form_id))->>'mayEdit')::boolean = false,
        'Coordinator can view but not edit organization forms');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','set_status','id',form_id,'status','active'), '22023', 'cannot activate before publishing');

    reply := public.bbco_process(president, jsonb_build_object('command','publish','id',form_id));
    perform pg_temp.forms_assert((reply->'definition'->>'currentVersion')::int = 1 and reply->'definition'->>'status' = 'active', 'publish creates active version 1');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','publish','id',form_id), '22023', 'publishing without changes rejected');
    version_one := public.bbco_process(student, '{"command":"published","kind":"membership","organizationId":"__forms_org"}')->'form';
    perform pg_temp.forms_assert(version_one->'schema' = membership, 'students receive the published version');

    form_updated := reply->'definition'->>'updatedAt';
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','id',form_id,'title','Membership Application',
        'draft', membership, 'updatedAt', '1'), '40001', 'stale draft save rejected');
    reply := public.bbco_process(president, jsonb_build_object('command','save_draft','id',form_id,'title','Membership Application',
        'updatedAt', form_updated, 'draft', jsonb_set(membership, '{fields,0,required}', 'false')));
    perform pg_temp.forms_assert((reply->'definition'->>'hasUnpublishedChanges')::boolean, 'edited draft reports unpublished changes');
    perform pg_temp.forms_assert((public.bbco_process(student, '{"command":"published","kind":"membership","organizationId":"__forms_org"}')->'form'->'schema') = membership,
        'saving a draft does not change the published version');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','id',form_id,'kind','custom','title','Membership Application',
        'draft', membership), '22023', 'process type is fixed after publishing');
    reply := public.bbco_process(president, jsonb_build_object('command','publish','id',form_id));
    perform pg_temp.forms_assert((reply->'definition'->>'currentVersion')::int = 2, 'second publish creates version 2');
    perform pg_temp.forms_assert((public.bbco_process(president, jsonb_build_object('command','version','id',form_id,'version',1))->'form'->'schema') = membership,
        'version 1 keeps its original requirements');
    perform pg_temp.forms_assert(jsonb_array_length(public.bbco_process(president, jsonb_build_object('command','get','id',form_id))->'versions') = 2,
        'version history lists both versions');

    -- Immutable history.
    begin
        update bbco_private.process_versions set schema = '{}' where definition_id = form_id::uuid;
        raise exception 'Forms check failed: published versions were editable' using errcode = 'XX000';
    exception when insufficient_privilege then null;
    end;
    begin
        delete from bbco_private.audit_log where target = 'process/' || form_id;
        raise exception 'Forms check failed: audit log was deletable' using errcode = 'XX000';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.forms_assert((select count(*) from bbco_private.audit_log where target = 'process/' || form_id) = 4,
        'create, save, and both publishes are audited');

    -- One active form per process type.
    reply := public.bbco_process(president, jsonb_build_object('command','save_draft','organizationId','__forms_org','kind','membership',
        'title','Second Membership Form','draft', membership));
    perform pg_temp.forms_denied(president, jsonb_build_object('command','publish','id',reply->'definition'->>'id'), '23505',
        'second active membership form rejected');
    perform public.bbco_process(president, jsonb_build_object('command','set_status','id',form_id,'status','inactive'));
    perform pg_temp.forms_assert((public.bbco_process(student, '{"command":"published","kind":"membership","organizationId":"__forms_org"}')->'form') = 'null'::jsonb,
        'inactive form is hidden from students');
    perform public.bbco_process(president, jsonb_build_object('command','publish','id',reply->'definition'->>'id'));
    perform public.bbco_process(president, jsonb_build_object('command','set_status','id',form_id,'status','archived'));
    perform pg_temp.forms_denied(president, jsonb_build_object('command','save_draft','id',form_id,'title','Membership Application','draft', membership),
        '22023', 'archived forms are read-only');
    reply := public.bbco_process(president, jsonb_build_object('command','set_status','id',form_id,'status','restore'));
    perform pg_temp.forms_assert(reply->'definition'->>'status' = 'inactive', 'restored published form is inactive');

    -- Coordinator campus ownership.
    perform pg_temp.forms_assert((public.bbco_process(coordinator, '{"command":"list"}')->>'mayEdit')::boolean, 'Coordinator manages campus forms');
    perform pg_temp.forms_assert(not (public.bbco_process(president, '{"command":"list"}')->>'mayEdit')::boolean, 'President cannot manage campus forms');
    perform pg_temp.forms_denied(president, jsonb_build_object('command','set_status','id',renewal_id,'status','inactive'), '42501',
        'President cannot deactivate campus renewal');
    reply := public.bbco_process(coordinator, jsonb_build_object('command','save_draft','id',renewal_id,'title','Organization Renewal',
        'draft', '{"fields":[{"id":"adviser","type":"short_text","label":"Adviser name","required":true}],"documents":[{"id":"report","title":"Accomplishment Report","required":true,"formats":["pdf"],"signatories":["President","Secretary"]}]}'::jsonb));
    reply := public.bbco_process(coordinator, jsonb_build_object('command','publish','id',renewal_id));
    perform pg_temp.forms_assert((reply->'definition'->>'currentVersion')::int = 2, 'Coordinator publishes renewal version 2');
    perform pg_temp.forms_assert(jsonb_array_length(public.bbco_process(coordinator, jsonb_build_object('command','version','id',renewal_id,'version',1))->'form'->'schema'->'documents') = 6,
        'renewal version 1 keeps all six original requirements');
    perform pg_temp.forms_denied(other, jsonb_build_object('command','get','id',form_id), '42501', 'other Presidents cannot read this organization''s drafts');
end;
$$;
select 'forms and requirements checks passed' as result;
