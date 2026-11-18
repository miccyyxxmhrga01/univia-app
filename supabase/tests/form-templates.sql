-- Execute after the form-template migration inside BEGIN/ROLLBACK. No fixtures are committed.
create function pg_temp.template_assert(ok boolean,label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Template check failed: %',label; end if; end;
$$;
create function pg_temp.template_denied(actor jsonb,request jsonb,code text,label text,storage_call boolean default false)
returns void language plpgsql as $$
begin
    if storage_call then perform public.bbco_storage(actor,request); else perform public.bbco_process(actor,request); end if;
    raise exception 'Unexpected template access: %',label using errcode='XX000';
exception when others then
    if sqlstate<>code then raise exception 'Template check failed: % (%: %)',label,sqlstate,sqlerrm; end if;
end;
$$;
insert into public.bbco_documents(path,data) values
 ('users/__template_student','{"uid":"__template_student","email":"student@template.invalid","role":"student"}'),
 ('users/__template_manager','{"uid":"__template_manager","email":"manager@template.invalid","role":"student"}'),
 ('organizations/__template_org','{"orgName":"Template Test","adminUid":"__template_manager"}');
insert into bbco_private.onboarding_accounts(uid) values('__template_student'),('__template_manager');
insert into bbco_private.coordinators(email,firebase_uid) values('coordinator@template.invalid','__template_coordinator');
do $$
declare
    coordinator jsonb:='{"uid":"__template_coordinator","email":"coordinator@template.invalid","email_verified":true}';
    student jsonb:='{"uid":"__template_student","email":"student@template.invalid","email_verified":true}';
    manager jsonb:='{"uid":"__template_manager","email":"manager@template.invalid","email_verified":true}';
    upload jsonb; second_upload jsonb; missing_upload jsonb; draft jsonb; reply jsonb; id text;
begin
    perform pg_temp.template_assert(not has_function_privilege('authenticated','public.bbco_storage(jsonb,jsonb)','execute')
        and not has_function_privilege('authenticated','public.bbco_process(jsonb,jsonb)','execute'),'RPCs remain service-only');
    perform pg_temp.template_denied(student,'{"command":"upload","purpose":"campus_template","fileName":"Guide.pdf"}','42501','student cannot upload templates',true);
    perform pg_temp.template_denied(manager,'{"command":"upload","purpose":"campus_template","fileName":"Guide.pdf"}','42501','manager cannot upload campus templates',true);
    perform pg_temp.template_denied(coordinator,'{"command":"upload","purpose":"campus_template","fileName":"Guide.exe"}','22023','unsupported template file',true);
    upload:=public.bbco_storage(coordinator,'{"command":"upload","purpose":"campus_template","fileName":"Guide.pdf"}');
    perform pg_temp.template_assert(upload->>'path' like 'campus_template/campus/__template_coordinator/%','server issues scoped path');
    draft:=jsonb_build_object('fields','[]'::jsonb,'documents','[]'::jsonb,'settings','{}'::jsonb,'processLabel','Campus Clearance',
        'resources',jsonb_build_array(jsonb_build_object('fileName','Guide.pdf','url',upload->>'ref')));
    perform pg_temp.template_denied(coordinator,jsonb_build_object('command','save_draft','kind','custom','title','Campus Guide','draft',draft),'22023','upload must finish before saving');
    insert into storage.objects(bucket_id,name) values('univia-documents',upload->>'path');
    perform pg_temp.template_denied(manager,jsonb_build_object('command','save_draft','organizationId','__template_org','kind','custom','title','Campus Guide','draft',draft),'42501','cannot attach template to own organization form');
    reply:=public.bbco_process(coordinator,jsonb_build_object('command','save_draft','kind','custom','title','Campus Guide','draft',draft));
    id:=reply->'definition'->>'id';
    perform pg_temp.template_assert(reply->'definition'->>'processLabel'='Campus Clearance','custom name is saved');
    perform pg_temp.template_denied(student,jsonb_build_object('command','download','ref',upload->>'ref'),'42501','draft file stays private',true);
    perform pg_temp.template_denied(student,jsonb_build_object('command','get','id',id),'42501','draft form stays private');
    perform public.bbco_process(coordinator,jsonb_build_object('command','publish','id',id));
    reply:=public.bbco_process(manager,jsonb_build_object('command','get','id',id));
    perform pg_temp.template_assert(reply->>'mayEdit'='false' and reply->'definition'->'draft'=draft,'manager sees read-only published snapshot');
    perform pg_temp.template_assert(public.bbco_storage(student,jsonb_build_object('command','download','ref',upload->>'ref'))->>'path'=upload->>'path','published file can be downloaded');
    perform pg_temp.template_denied(student,jsonb_build_object('command','save_draft','id',id,'kind','custom','title','Forged Edit','draft',draft),'42501','readers cannot edit');
    second_upload:=public.bbco_storage(coordinator,'{"command":"upload","purpose":"campus_template","fileName":"Next.pdf"}');
    insert into storage.objects(bucket_id,name) values('univia-documents',second_upload->>'path');
    draft:=draft||jsonb_build_object('processLabel','Unpublished Name','resources',jsonb_build_array(jsonb_build_object('fileName','Next.pdf','url',second_upload->>'ref')));
    perform public.bbco_process(coordinator,jsonb_build_object('command','save_draft','id',id,'kind','custom','title','Secret Draft','draft',draft));
    reply:=public.bbco_process(student,jsonb_build_object('command','get','id',id));
    perform pg_temp.template_assert(reply->'definition'->>'title'='Campus Guide' and reply->'definition'->>'processLabel'='Campus Clearance','draft title and process name are not leaked');
    reply:=public.bbco_process(manager,'{"command":"list"}');
    perform pg_temp.template_assert(exists(select 1 from jsonb_array_elements(reply->'definitions') d where d->>'id'=id and d->>'title'='Campus Guide'),'list also uses published snapshot');
    perform pg_temp.template_denied(student,jsonb_build_object('command','download','ref',second_upload->>'ref'),'42501','new unpublished file stays private',true);
    perform public.bbco_process(coordinator,jsonb_build_object('command','publish','id',id));
    perform pg_temp.template_denied(student,jsonb_build_object('command','version','id',id,'version',1),'42501','readers cannot obtain older hidden versions');
    perform pg_temp.template_assert(public.bbco_process(coordinator,jsonb_build_object('command','version','id',id,'version',1))->'form'->>'title'='Campus Guide','published history remains immutable');
    perform pg_temp.template_denied(student,jsonb_build_object('command','download','ref',upload->>'ref'),'42501','replaced template is no longer shared',true);
    perform public.bbco_process(coordinator,jsonb_build_object('command','set_status','id',id,'status','inactive'));
    perform pg_temp.template_denied(student,jsonb_build_object('command','download','ref',second_upload->>'ref'),'42501','deactivation revokes new links',true);
    perform pg_temp.template_assert(bbco_private.process_schema_error(draft||'{"processLabel":"x"}') is not null,'short process name rejected');
    perform pg_temp.template_assert(bbco_private.process_schema_error(draft||'{"resources":[{"fileName":"Guide.pdf","url":"https://example.invalid/guide.pdf"}]}') is not null,'unissued external resource rejected');
    perform pg_temp.template_assert(bbco_private.process_schema_error(draft||jsonb_build_object('resources',(draft->'resources')||(draft->'resources'))) is not null,'duplicate resources rejected');
end;
$$;
