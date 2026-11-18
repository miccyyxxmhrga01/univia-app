-- Run after 20261108045000_private_documents.sql inside BEGIN/ROLLBACK. Nothing is committed.
create function pg_temp.doc_assert(ok boolean, label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Private document check failed: %', label; end if; end;
$$;
create function pg_temp.doc_denied(p_actor jsonb, p_request jsonb, p_code text, label text, p_rpc text default 'storage') returns void language plpgsql as $$
begin
    if p_rpc = 'storage' then perform public.bbco_storage(p_actor, p_request); else perform public.bbco_process(p_actor, p_request); end if;
    raise exception 'Private document check failed (allowed): %', label using errcode = 'XX000';
exception when others then
    if sqlstate <> p_code then raise exception 'Private document check failed: % (got % %)', label, sqlstate, sqlerrm; end if;
end;
$$;
insert into public.bbco_documents(path, data) values
 ('users/__doc_president', '{"uid":"__doc_president","email":"doc-president@example.invalid","role":"student","fullName":"Doc President"}'),
 ('users/__doc_student', '{"uid":"__doc_student","email":"doc-student@example.invalid","role":"student","fullName":"Doc Student"}'),
 ('users/__doc_other', '{"uid":"__doc_other","email":"doc-other@example.invalid","role":"student","fullName":"Doc Other"}'),
 ('organizations/__doc_org', '{"orgName":"Doc Org","adminUid":"__doc_president","recruitmentOpen":true}');
insert into bbco_private.onboarding_accounts(uid) values ('__doc_president'), ('__doc_student'), ('__doc_other');
insert into bbco_private.coordinators(email, firebase_uid) values ('doc-coordinator@example.invalid', '__doc_coordinator');

do $$
declare
    coordinator jsonb := '{"uid":"__doc_coordinator","email":"doc-coordinator@example.invalid","email_verified":true}';
    president jsonb := '{"uid":"__doc_president","email":"doc-president@example.invalid","email_verified":true}';
    student jsonb := '{"uid":"__doc_student","email":"doc-student@example.invalid","email_verified":true}';
    other jsonb := '{"uid":"__doc_other","email":"doc-other@example.invalid","email_verified":true}';
    unverified jsonb := '{"uid":"__doc_student","email":"doc-student@example.invalid","email_verified":false}';
    upload jsonb; other_upload jsonb; form_id text; request jsonb;
begin
    perform pg_temp.doc_assert(not (select public from storage.buckets where id = 'univia-documents'), 'bucket is private');
    perform pg_temp.doc_assert(not exists (select 1 from pg_policies where schemaname = 'storage' and tablename = 'objects'
        and coalesce(qual, '') || coalesce(with_check, '') like '%univia-documents%'), 'no direct mobile storage policies');

    perform pg_temp.doc_denied(unverified, '{"command":"upload","purpose":"membership","organizationId":"__doc_org","fileName":"cor.pdf"}', '42501', 'unverified upload');
    perform pg_temp.doc_denied(student, '{"command":"upload","purpose":"renewal","organizationId":"__doc_org","fileName":"cor.pdf"}', '22023', 'unsupported purpose');
    perform pg_temp.doc_denied(student, '{"command":"upload","purpose":"membership","organizationId":"__doc_org","fileName":"virus.exe"}', '22023', 'unsupported file type');
    perform pg_temp.doc_denied(student, '{"command":"upload","purpose":"membership","organizationId":"__doc_missing","fileName":"cor.pdf"}', 'P0002', 'unknown organization');

    upload := public.bbco_storage(student, '{"command":"upload","purpose":"membership","organizationId":"__doc_org","fileName":"My COR.JPEG"}');
    perform pg_temp.doc_assert(upload->>'path' ~ '^membership/__doc_org/__doc_student/[0-9a-f-]{36}\.jpg$'
        and upload->>'ref' = 'storage://univia-documents/' || (upload->>'path') and upload->>'contentType' = 'image/jpeg', 'upload path issued to the owner');
    other_upload := public.bbco_storage(other, '{"command":"upload","purpose":"membership","organizationId":"__doc_org","fileName":"other.pdf"}');

    -- Downloads depend on who owns or reviews the file, not on which record mentions it.
    perform pg_temp.doc_assert(public.bbco_storage(student, jsonb_build_object('command','download','ref',upload->>'ref'))->>'fileName' = 'My COR.JPEG', 'owner can download');
    perform pg_temp.doc_assert(public.bbco_storage(president, jsonb_build_object('command','download','ref',upload->>'ref'))->>'path' = upload->>'path', 'organization President can download');
    perform pg_temp.doc_assert(public.bbco_storage(coordinator, jsonb_build_object('command','download','ref',upload->>'ref'))->>'path' = upload->>'path', 'Coordinator can download');
    perform pg_temp.doc_denied(other, jsonb_build_object('command','download','ref',upload->>'ref'), '42501', 'another student cannot download');
    perform pg_temp.doc_denied(student, '{"command":"download","ref":"storage://univia-documents/membership/__doc_org/__doc_student/00000000-0000-4000-8000-000000000000.pdf"}', 'P0002', 'unissued path');
    perform pg_temp.doc_denied(student, '{"command":"download","ref":"https://res.cloudinary.com/demo/x.pdf"}', '22023', 'non-private link');

    -- Membership submissions accept only private files the applicant uploaded for this organization.
    form_id := public.bbco_process(president, '{"command":"save_draft","organizationId":"__doc_org","kind":"membership","title":"Membership Application","draft":{"fields":[],"documents":[{"id":"document_1","title":"Proof of enrollment","required":true,"formats":["pdf","jpg"],"signatories":[]}]}}')->'definition'->>'id';
    perform public.bbco_process(president, jsonb_build_object('command','publish','id',form_id));
    request := jsonb_build_object('command','submit_membership','organizationId','__doc_org','definitionId',form_id,'version',1,'answers','{}'::jsonb);
    perform pg_temp.doc_denied(student, request || jsonb_build_object('documents', jsonb_build_array(jsonb_build_object(
        'requirementId','document_1','fileName','other.pdf','url',other_upload->>'ref'))), '22023', 'someone else''s file rejected', 'process');
    perform pg_temp.doc_denied(student, request || jsonb_build_object('documents', jsonb_build_array(jsonb_build_object(
        'requirementId','document_1','fileName','cor.pdf','url','storage://univia-documents/membership/__doc_org/__doc_student/00000000-0000-4000-8000-000000000000.pdf'))), '22023', 'fabricated file rejected', 'process');
    perform public.bbco_process(student, request || jsonb_build_object('documents', jsonb_build_array(jsonb_build_object(
        'requirementId','document_1','fileName','My COR.JPEG','url',upload->>'ref'))));
    perform pg_temp.doc_assert(bbco_private.document('memberships/__doc_student___doc_org')->'submittedDocuments'->0->>'url' = upload->>'ref', 'private reference stored');
    perform pg_temp.doc_assert(bbco_private.form_documents_error('{"documents":[{"id":"d","title":"D","required":true,"formats":["pdf"]}]}',
        jsonb_build_array(jsonb_build_object('requirementId','d','fileName','x.pdf','url',other_upload->>'ref'))) is not null, 'unverified private references rejected elsewhere');
    perform pg_temp.doc_assert(bbco_private.form_documents_error('{"documents":[{"id":"d","title":"D","required":true,"formats":["pdf"]}]}',
        '[{"requirementId":"d","fileName":"x.pdf","url":"https://res.cloudinary.com/demo/x.pdf"}]') is null, 'existing Cloudinary links still accepted');
end;
$$;
select 'private document checks passed' as result;
