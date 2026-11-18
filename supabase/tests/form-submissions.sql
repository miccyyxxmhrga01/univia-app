-- Run after 20261107173000_form_submissions.sql inside BEGIN/ROLLBACK.
-- No fixture, form, membership, notification or audit record is committed.
create function pg_temp.submit_assert(ok boolean, label text) returns void language plpgsql as $$
begin if ok is not true then raise exception 'Submission check failed: %', label; end if; end;
$$;
create function pg_temp.submit_denied(p_actor jsonb, p_request jsonb, p_code text, label text) returns void language plpgsql as $$
begin
    perform public.bbco_process(p_actor, p_request);
    raise exception 'Submission check failed (allowed): %', label using errcode = 'XX000';
exception when others then
    if sqlstate <> p_code then raise exception 'Submission check failed: % (got % %)', label, sqlstate, sqlerrm; end if;
end;
$$;
create function pg_temp.commit_denied(p_actor jsonb, p_path text, p_data jsonb, label text) returns void language plpgsql as $$
begin
    perform public.bbco_commit(p_actor, jsonb_build_object('request_id', gen_random_uuid(),
        'writes', jsonb_build_array(jsonb_build_object('op', 'set', 'path', p_path, 'data', p_data))));
    raise exception 'Submission check failed (allowed): %', label using errcode = 'XX000';
exception when others then
    if sqlstate <> '42501' then raise exception 'Submission check failed: % (got % %)', label, sqlstate, sqlerrm; end if;
end;
$$;
insert into public.bbco_documents(path, data) values
 ('users/__sub_president', '{"uid":"__sub_president","email":"sub-president@example.invalid","role":"student","fullName":"Sub President"}'),
 ('users/__sub_student', '{"uid":"__sub_student","email":"sub-student@example.invalid","role":"student","firstName":"Ana","lastName":"Reyes"}'),
 ('organizations/__sub_org', '{"orgName":"Submission Org","shortCode":"SUB","adviserName":"Adviser","adminUid":"__sub_president","recruitmentOpen":true}'),
 ('organizations/__sub_plain', '{"orgName":"Plain Org","adminUid":"__sub_president","recruitmentOpen":true}');
insert into bbco_private.onboarding_accounts(uid) values ('__sub_president'), ('__sub_student');

do $$
declare
    president jsonb := '{"uid":"__sub_president","email":"sub-president@example.invalid","email_verified":true}';
    student jsonb := '{"uid":"__sub_student","email":"sub-student@example.invalid","email_verified":true}';
    schema jsonb := '{"instructions":"Apply.","fields":[
        {"id":"question_1","type":"paragraph","label":"Why join?","required":true,"maxLength":200},
        {"id":"question_2","type":"dropdown","label":"Year level","required":true,"options":["1st","2nd"]},
        {"id":"question_3","type":"number","label":"GWA","required":false,"min":1,"max":5},
        {"id":"question_4","type":"checkboxes","label":"Interests","required":false,"options":["Coding","Design"]},
        {"id":"question_5","type":"consent","label":"I follow the rules.","required":true}],
        "documents":[{"id":"document_1","title":"Proof of enrollment","required":true,"formats":["pdf","jpg"],"signatories":[]},
                     {"id":"document_2","title":"Portfolio","required":false,"formats":["pdf"],"signatories":[]}],
        "settings":{"allowRevisions":true}}';
    good_answers jsonb := '{"question_1":"I like coding.","question_2":"2nd","question_3":1.75,"question_4":["Design","Coding"],"question_5":true}';
    good_docs jsonb := '[{"requirementId":"document_1","title":"ignored","fileName":"COR.JPEG","url":"https://res.cloudinary.com/demo/image/upload/v1/cor.jpg"}]';
    form_id text; reply jsonb; request jsonb; membership jsonb;
begin
    reply := public.bbco_process(president, jsonb_build_object('command','save_draft','organizationId','__sub_org','kind','membership',
        'title','Membership Application','draft', schema));
    form_id := reply->'definition'->>'id';
    perform public.bbco_process(president, jsonb_build_object('command','publish','id',form_id));
    request := jsonb_build_object('command','submit_membership','organizationId','__sub_org','definitionId',form_id,'version',1,
        'answers', good_answers, 'documents', good_docs, 'note', 'Hello');

    -- The form view tells applicants what they can do.
    reply := public.bbco_process(student, '{"command":"membership_form","organizationId":"__sub_org"}');
    perform pg_temp.submit_assert((reply->'form'->>'version')::int = 1 and reply->'unavailable' = 'null'::jsonb and reply->'existing' = 'null'::jsonb,
        'membership form is offered to an eligible student');
    perform pg_temp.submit_assert(public.bbco_process(student, '{"command":"membership_form","organizationId":"__sub_plain"}')->'form' = 'null'::jsonb,
        'organizations without a form report none');

    -- Generic writes cannot skip the active form.
    perform pg_temp.commit_denied(student, 'memberships/__sub_student___sub_org',
        '{"studentId":"__sub_student","organizationId":"__sub_org","status":"pending"}', 'generic application bypassing the form');
    perform pg_temp.commit_denied(student, 'memberships/__sub_student___sub_plain',
        '{"studentId":"__sub_student","organizationId":"__sub_plain","status":"pending","answers":{"x":"forged"}}', 'forged answers on a formless organization');

    -- Validation against the published version.
    perform pg_temp.submit_denied(student, request || '{"version":2}', '40001', 'stale version rejected');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers - 'question_1'), '22023', 'missing required answer');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || '{"question_2":"5th"}'), '22023', 'option outside the list');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || '{"question_3":9}'), '22023', 'number above maximum');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || '{"question_3":"2"}'), '22023', 'number sent as text');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || '{"question_4":["Coding","Coding"]}'), '22023', 'duplicate checkbox choices');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || '{"question_5":false}'), '22023', 'consent not given');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || '{"extra":"x"}'), '22023', 'unknown answer key');
    perform pg_temp.submit_denied(student, request || jsonb_build_object('answers', good_answers || jsonb_build_object('question_1', repeat('a', 201))), '22023', 'answer longer than limit');
    perform pg_temp.submit_denied(student, request || '{"documents":[]}', '22023', 'missing required document');
    perform pg_temp.submit_denied(student, request || '{"documents":[{"requirementId":"document_1","fileName":"cor.exe","url":"https://res.cloudinary.com/demo/raw/upload/cor.exe"}]}', '22023', 'file type not accepted');
    perform pg_temp.submit_denied(student, request || '{"documents":[{"requirementId":"document_1","fileName":"cor.pdf","url":"https://example.com/cor.pdf"}]}', '22023', 'files must come from the upload service');
    perform pg_temp.submit_denied(student, request || '{"documents":[{"requirementId":"document_9","fileName":"cor.pdf","url":"https://res.cloudinary.com/demo/cor.pdf"}]}', '22023', 'unknown document requirement');

    -- Successful submission stores answers bound to the version.
    reply := public.bbco_process(student, request);
    perform pg_temp.submit_assert(reply->>'status' = 'pending', 'valid application accepted');
    membership := bbco_private.document('memberships/__sub_student___sub_org');
    perform pg_temp.submit_assert(membership->>'status' = 'pending' and membership->>'fullName' = 'Ana Reyes'
        and membership->>'organizationName' = 'Submission Org' and membership->>'applicationNote' = 'Hello', 'membership record created');
    perform pg_temp.submit_assert(membership->'form'->>'definitionId' = form_id and (membership->'form'->>'version')::int = 1, 'submission bound to version 1');
    perform pg_temp.submit_assert(membership->'answers' = good_answers, 'raw answers stored');
    perform pg_temp.submit_assert(membership->'answerSummary'->3->>'answer' = 'Design, Coding' and membership->'answerSummary'->4->>'answer' = 'Acknowledged'
        and membership->'answerSummary'->2->>'answer' = '1.75', 'readable answer summary stored');
    perform pg_temp.submit_assert(membership->'submittedDocuments'->0->>'title' = 'Proof of enrollment'
        and jsonb_array_length(membership->'submittedDocuments') = 1, 'document titles come from the published version');
    perform pg_temp.submit_assert(exists (select 1 from public.bbco_documents where collection_path = 'notifications'
        and data->>'organizationId' = '__sub_org' and data->>'recipientRole' = 'admin' and data->>'studentId' = '__sub_student'), 'President notified');
    perform pg_temp.submit_assert(exists (select 1 from bbco_private.audit_log where target = 'memberships/__sub_student___sub_org'
        and action = 'membership.submitted'), 'submission audited');
    perform pg_temp.submit_denied(student, request, '22023', 'pending application cannot be resubmitted');

    -- Nobody can rewrite submitted answers through generic writes.
    perform pg_temp.commit_denied(president, 'memberships/__sub_student___sub_org',
        membership || '{"answers":{"question_1":"Edited"}}', 'President cannot alter answers');

    -- Revision: the President requests changes, the student resubmits through the form.
    perform public.bbco_org_workflow(president, jsonb_build_object('command','review_application','membershipId','__sub_student___sub_org',
        'decision','revision','remarks','Upload a clearer COR.'));
    reply := public.bbco_process(student, '{"command":"membership_form","organizationId":"__sub_org"}');
    perform pg_temp.submit_assert(reply->'existing'->>'status' = 'revision' and reply->'existing'->>'feedback' = 'Upload a clearer COR.'
        and reply->'existing'->'answers' = good_answers and reply->'unavailable' = 'null'::jsonb, 'revision returns previous answers and feedback');
    reply := public.bbco_process(student, request || jsonb_build_object('answers', good_answers || '{"question_1":"Updated reason."}'));
    membership := bbco_private.document('memberships/__sub_student___sub_org');
    perform pg_temp.submit_assert(membership->>'status' = 'pending' and membership->'answers'->>'question_1' = 'Updated reason.'
        and not membership ? 'rejectionReason', 'revision resubmitted as pending');

    -- A new version applies to new submissions only.
    perform public.bbco_process(president, jsonb_build_object('command','save_draft','id',form_id,'title','Membership Application',
        'draft', jsonb_set(schema, '{fields,0,label}', '"Why do you want to join?"')));
    perform public.bbco_process(president, jsonb_build_object('command','publish','id',form_id));
    perform pg_temp.submit_assert((bbco_private.document('memberships/__sub_student___sub_org')->'form'->>'version')::int = 1
        and bbco_private.document('memberships/__sub_student___sub_org')->'answerSummary'->0->>'label' = 'Why join?', 'existing submission keeps version 1');

    -- Availability rules.
    update public.bbco_documents set data = data || '{"recruitmentOpen":false}' where path = 'organizations/__sub_org';
    delete from public.bbco_documents where path = 'memberships/__sub_student___sub_org';
    perform pg_temp.submit_assert(public.bbco_process(student, '{"command":"membership_form","organizationId":"__sub_org"}')->>'unavailable'
        = 'Recruitment is closed for this organization.', 'closed recruitment reported');
    perform pg_temp.submit_denied(student, request || '{"version":2}', '22023', 'closed recruitment rejected');
    update public.bbco_documents set data = data || '{"recruitmentOpen":true}' where path = 'organizations/__sub_org';
    perform public.bbco_process(president, jsonb_build_object('command','save_draft','id',form_id,'title','Membership Application',
        'draft', jsonb_set(schema, '{settings}', jsonb_build_object('deadline', to_char(bbco_private.manila_today() - 1, 'YYYY-MM-DD')))));
    perform public.bbco_process(president, jsonb_build_object('command','publish','id',form_id));
    perform pg_temp.submit_denied(student, request || '{"version":3}', '22023', 'deadline passed');

    -- Organizations without a form keep the existing application flow.
    perform public.bbco_commit(student, jsonb_build_object('request_id', gen_random_uuid(), 'writes', jsonb_build_array(jsonb_build_object(
        'op','set','path','memberships/__sub_student___sub_plain','data','{"studentId":"__sub_student","organizationId":"__sub_plain","status":"pending"}'::jsonb))));
    perform pg_temp.submit_assert(bbco_private.document('memberships/__sub_student___sub_plain')->>'status' = 'pending', 'formless organizations unchanged');
end;
$$;
select 'form submission checks passed' as result;
