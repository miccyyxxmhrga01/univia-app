-- Run inside BEGIN/ROLLBACK after google_membership_forms. No fixtures are committed.
create function pg_temp.google_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Google form check failed: %',label; end if; end;
$$;
create function pg_temp.google_denied(actor jsonb,request jsonb,code text,label text) returns void language plpgsql as $$
begin
    perform public.bbco_process(actor,request);
    raise exception 'Unexpected Google form access: %',label using errcode='XX000';
exception when others then
    if sqlstate<>code then raise exception 'Google form check failed: % (%: %)',label,sqlstate,sqlerrm; end if;
end;
$$;
insert into public.bbco_documents(path,data) values
 ('users/__google_president','{"uid":"__google_president","email":"president@google-form.invalid","role":"student"}'),
 ('users/__google_student','{"uid":"__google_student","email":"student@google-form.invalid","role":"student","studentId":"2026-1234","fullName":"Form Test"}'),
 ('users/__google_other','{"uid":"__google_other","email":"other@google-form.invalid","role":"student"}'),
 ('organizations/__google_org','{"orgName":"Google Form Test","adminUid":"__google_president","recruitmentOpen":true}');
insert into bbco_private.onboarding_accounts(uid) values('__google_president'),('__google_student'),('__google_other');
do $$
declare
    president jsonb:='{"uid":"__google_president","email":"president@google-form.invalid","email_verified":true}';
    student jsonb:='{"uid":"__google_student","email":"student@google-form.invalid","email_verified":true}';
    other_actor jsonb:='{"uid":"__google_other","email":"other@google-form.invalid","email_verified":true}';
    schema jsonb:='{"googleFormUrl":"https://forms.gle/Fixture123","fields":[{"id":"google_form_submitted","type":"consent","label":"I have submitted the Google Form for this application.","required":true}],"documents":[],"settings":{}}';
    id text; reply jsonb; request jsonb; membership jsonb; bad text;
begin
    perform pg_temp.google_assert(not has_function_privilege('authenticated','public.bbco_process(jsonb,jsonb)','execute'),'RPC remains service-only');
    perform pg_temp.google_denied(student,jsonb_build_object('command','save_draft','organizationId','__google_org','kind','membership','title','Join Google Test','draft',schema),'42501','student cannot configure forms');
    perform pg_temp.google_denied(other_actor,jsonb_build_object('command','save_draft','organizationId','__google_org','kind','membership','title','Join Google Test','draft',schema),'42501','another user cannot configure the organization');
    perform pg_temp.google_denied(president,jsonb_build_object('command','save_draft','organizationId','__google_org','kind','custom','title','Join Google Test','draft',schema),'22023','Google form must be a membership application');
    foreach bad in array array['http://forms.gle/Fixture123','https://forms.gle.evil.invalid/Fixture123','https://docs.google.com/forms/d/Fixture/edit','javascript:alert(1)','https://docs.google.com@evil.invalid/forms/d/Fixture/viewform'] loop
        perform pg_temp.google_assert(bbco_private.process_schema_error(schema||jsonb_build_object('googleFormUrl',bad)) is not null,'unsafe URL rejected: '||bad);
    end loop;
    perform pg_temp.google_assert(bbco_private.process_schema_error(schema||'{"fields":[]}') is not null,'confirmation cannot be removed');
    perform pg_temp.google_assert(bbco_private.process_schema_error(schema||'{"googleFormUrl":"https://docs.google.com/forms/d/e/Form123/viewform?edit2=secret"}') is not null,'response edit link is rejected');
    perform pg_temp.google_assert(bbco_private.process_schema_error(schema||'{"googleFormUrl":"https://docs.google.com/forms/d/e/Form123/viewform?%65dit2=secret"}') is not null,'encoded response edit parameter is rejected');
    perform pg_temp.google_assert(bbco_private.process_schema_error(jsonb_set(schema,'{fields,0,required}','false')) is not null,'confirmation cannot be made optional');
    reply:=public.bbco_process(president,jsonb_build_object('command','save_draft','organizationId','__google_org','kind','membership','title','Join Google Test','draft',schema));
    id:=reply->'definition'->>'id';
    perform public.bbco_process(president,jsonb_build_object('command','publish','id',id));
    reply:=public.bbco_process(student,'{"command":"membership_form","organizationId":"__google_org"}');
    perform pg_temp.google_assert(reply->'form'->'schema'->>'googleFormUrl'='https://forms.gle/Fixture123','student receives the organization link');
    request:=jsonb_build_object('command','submit_membership','organizationId','__google_org','definitionId',id,'version',1,'answers','{}'::jsonb,'documents','[]'::jsonb);
    perform pg_temp.google_denied(student,request,'22023','must explicitly confirm Google submission');
    perform pg_temp.google_denied(student,request||'{"answers":{"google_form_submitted":"true"}}','22023','text is not a consent boolean');
    reply:=public.bbco_process(student,request||'{"answers":{"google_form_submitted":true},"googleFormUrl":"https://example.invalid/forged","status":"approved","role":"officer"}');
    membership:=bbco_private.document('memberships/__google_student___google_org');
    perform pg_temp.google_assert(reply->>'status'='pending' and membership->>'status'='pending','confirmation creates pending request only');
    perform pg_temp.google_assert(membership->'form'->>'googleFormUrl'='https://forms.gle/Fixture123','review uses server-pinned link');
    perform pg_temp.google_assert(membership->'answers'->'google_form_submitted'='true'::jsonb,'applicant declaration is recorded');
    perform pg_temp.google_assert(membership->>'role' is distinct from 'officer','application grants no officer role');
    perform pg_temp.google_denied(student,request||'{"answers":{"google_form_submitted":true}}','22023','duplicate pending applications remain denied');
    schema:=schema||'{"googleFormUrl":"https://docs.google.com/forms/d/e/NextForm/viewform"}';
    perform public.bbco_process(president,jsonb_build_object('command','save_draft','id',id,'kind','membership','title','Join Google Test','draft',schema));
    perform public.bbco_process(president,jsonb_build_object('command','publish','id',id));
    perform pg_temp.google_assert(bbco_private.document('memberships/__google_student___google_org')->'form'->>'googleFormUrl'='https://forms.gle/Fixture123','later link changes do not rewrite submitted applications');
    perform pg_temp.google_denied(other_actor,request||'{"answers":{"google_form_submitted":true}}','40001','stale versions are rejected');
end;
$$;
