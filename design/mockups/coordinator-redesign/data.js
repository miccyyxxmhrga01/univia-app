/* Sample data for the Coordinator redesign mockup.
   Every person, record and count here is fictional and exists only in this prototype.
   Counts on screen are derived from these records, so they stay consistent after demo decisions. */
(function () {
  const POS = ['President', 'Vice President', 'Secretary', 'Treasurer', 'Auditor', 'Public Information Officer', 'Business Manager'];
  const POOL = ['Jerome Tan', 'Lea Bautista', 'Clarisse Gamboa', 'Jomar Pepito', 'Lyka Salas', 'Renz Aparece', 'Mae Olaivar', 'Vince Lacang',
    'Angel Tumulak', 'Carl Boiser', 'Jessa Cempron', 'Rey Ligan', 'Grace Lumapas', 'Dennis Ayuban', 'Hannah Bernal', 'Mark Uy',
    'Kevin Abella', 'Rose Ann Lim', 'Lorie Galvez', 'Paul Remolador', 'Nina Cabahug', 'Aldrin Polinar', 'Faith Ramirez', 'Edgar Sumalinog'];

  const orgs = [
    { id: 'css', name: 'Computer Science Society', code: 'CSS', members: 128, base: 'active', color: '#4338CA', registered: '2024-10-10', lastRenewal: '2026-03-10',
      desc: 'Peer tutoring, coding workshops and the annual campus hackathon for computing students.',
      officerList: [['Paolo Cruz', 'President'], ['Janelle Ramos', 'Vice President'], ['Mika Villanueva', 'Secretary'], ['Kevin Abella', 'Treasurer'], ['Rose Ann Lim', 'Auditor'], ['Jerome Tan', 'Public Information Officer'], ['Lea Bautista', 'Business Manager']],
      president: { name: 'Paolo Cruz', sid: '2022-00418', since: '2026-06-03' },
      events: [{ t: 'Code Camp 2026', d: 'Nov 22, 2026', time: '8:00 AM', v: 'Computer Laboratory 2' }, { t: 'Hackathon kickoff', d: 'Dec 3, 2026', time: '1:00 PM', v: 'Function Hall' }] },
    { id: 'its', name: 'Information Technology Society', code: 'ITS', members: 96, base: 'active', color: '#0E7490', registered: '2024-10-12', lastRenewal: '2026-03-14', officers: 6,
      desc: 'Network and systems clinics, certification study groups and campus tech-support drives.' },
    { id: 'sdg', name: 'Student Developers Guild', code: 'SDG', members: 87, base: 'renewal', color: '#7C3AED', registered: '2025-01-20', lastRenewal: '2025-03-28',
      desc: 'Builds small apps for campus offices and runs weekend build sessions for beginners.',
      officerList: [['Arvin Sarmiento', 'President'], ['Bea Castillo', 'Vice President'], ['Joshua Ocampo', 'Secretary'], ['Shaira Flores', 'Treasurer'], ['Ivan Torralba', 'Auditor'], ['Hannah Bernal', 'Public Information Officer']],
      president: { name: 'Arvin Sarmiento', sid: '2023-00752', since: '2026-06-10' } },
    { id: 'mcc', name: 'Multimedia Creators Club', code: 'MCC', members: 64, base: 'active', color: '#BE185D', registered: '2024-11-04', lastRenewal: '2026-03-20', officers: 5,
      desc: 'Photography, video and design for campus events, plus the yearly student film showcase.',
      events: [{ t: 'Campus Film Fest', d: 'Dec 5, 2026', time: '1:00 PM', v: 'Audio-Visual Room' }] },
    { id: 'gds', name: 'Game Dev Society', code: 'GDS', members: 52, base: 'renewal', color: '#B45309', registered: '2025-02-02', lastRenewal: '2025-03-30', officers: 5,
      desc: 'Game jams, playtesting nights and a shared library of student-made games.' },
    { id: 'feo', name: 'Future Educators Organization', code: 'FEO', members: 143, base: 'active', color: '#15803D', registered: '2024-09-18', lastRenewal: '2026-03-08', officers: 7,
      desc: 'Prepares future teachers through demo-teaching clinics and community reading programs.' },
    { id: 'jbm', name: 'Junior Business Managers', code: 'JBM', members: 77, base: 'active', color: '#1D4ED8', registered: '2024-09-25', lastRenewal: '2026-03-12', officers: 5,
      desc: 'Business plan competitions, the campus bazaar and entrepreneurship talks.' },
    { id: 'hms', name: 'Hospitality Management Society', code: 'HMS', members: 58, base: 'renewal', color: '#9333EA', registered: '2025-01-15', lastRenewal: '2025-04-02', officers: 4,
      desc: 'Culinary demos, events management practice and hotel immersion preparation.' },
    { id: 'esc', name: 'Environmental Science Circle', code: 'ESC', members: 41, base: 'active', color: '#0F766E', registered: '2024-10-30', lastRenewal: '2026-03-18', officers: 4,
      desc: 'Tree planting, river clean-ups and campus waste segregation monitoring.' },
    { id: 'cmc', name: 'Campus Ministry Circle', code: 'CMC', members: 36, base: 'inactive', color: '#C2410C', registered: '2023-08-21', lastRenewal: '2024-03-15', officers: 0,
      desc: 'Faith formation and campus outreach. Inactive since its last renewal lapsed.' },
    { id: 'dfc', name: 'Debate and Forensics Club', code: 'DFC', members: 29, base: 'active', color: '#4F46E5', registered: '2025-02-11', lastRenewal: '2026-03-25',
      desc: 'Parliamentary debate training and inter-campus forensics competitions.',
      officerList: [['Trisha Mendoza', 'President'], ['Nico Gonzaga', 'Vice President'], ['Kim Abella', 'Secretary'], ['Faith Ramirez', 'Treasurer']],
      president: { name: 'Trisha Mendoza', sid: '2023-01560', since: '2026-06-15' } },
    { id: 'pae', name: 'Performing Arts Ensemble', code: 'PAE', members: 45, base: 'unknown', color: '#A21CAF', registered: '', lastRenewal: '', officers: 3,
      desc: 'Theater, dance and choir performances for campus and community events.' },
    { id: 'aty', name: 'Agri-Tech Youth Club', code: 'ATY', members: 33, base: 'active', color: '#047857', registered: '2025-01-28', lastRenewal: '2026-03-27',
      desc: 'Hands-on farm technology projects and agri-entrepreneurship mentoring.',
      officerList: [['Ralph Dizon', 'President'], ['Mae Olaivar', 'Vice President'], ['Carl Boiser', 'Secretary'], ['Jessa Cempron', 'Treasurer'], ['Rey Ligan', 'Auditor']],
      president: { name: 'Ralph Dizon', sid: '2022-00931', since: '2026-11-09' } }
  ];

  // Fill officer lists and Presidents for organizations without explicit ones.
  orgs.forEach((o, i) => {
    if (!o.officerList) o.officerList = Array.from({ length: o.officers || 0 }, (_, k) => [POOL[(i * 5 + k) % POOL.length], POS[k]]);
    o.officerList = o.officerList.map(([name, pos]) => ({ name, pos }));
    if (!o.president && o.officerList.length) o.president = { name: o.officerList[0].name, sid: `202${2 + (i % 3)}-0${(1000 + i * 137) % 9000}`, since: '2026-06-20' };
    if (!o.president) o.president = null;
    if (!o.events) o.events = [];
    o.ay = '2026–2027';
  });

  const requests = [
    { id: 'rn-sdg', type: 'renewal', org: 'sdg', submitted: '2026-11-10', ay: '2026–2027', by: 'Arvin Sarmiento, President' },
    { id: 'rn-gds', type: 'renewal', org: 'gds', submitted: '2026-11-09', ay: '2026–2027', by: 'Angel Tumulak, President' },
    { id: 'rn-hms', type: 'renewal', org: 'hms', submitted: '2026-11-04', ay: '2026–2027', by: 'Lorie Galvez, President' },
    { id: 'ap-rac', type: 'application', name: 'Robotics and Automation Club', code: 'RAC', submitted: '2026-11-11', by: 'Clarisse Gamboa',
      adviser: 'Engr. Liza Sarmiento', proposedMembers: 24,
      purpose: 'Build and program small robots for campus automation projects and prepare teams for regional robotics competitions.',
      files: [['Letter of intent.pdf', '310 KB'], ['Proposed constitution.pdf', '1.4 MB'], ['List of founding members.pdf', '420 KB']] },
    { id: 'ac-mcc', type: 'activity', org: 'mcc', title: 'Campus Film Fest', date: 'Dec 5, 2026', time: '1:00 PM – 6:00 PM', venue: 'Audio-Visual Room, Main Building',
      submitted: '2026-11-08', by: 'Vince Lacang, President', expected: 120,
      desc: 'Screening of eight student short films with a short forum after each block. Open to all students; entry is free.' },
    { id: 'ac-feo', type: 'activity', org: 'feo', title: 'Literacy Outreach Day', date: 'Nov 28, 2026', time: '8:00 AM – 12:00 PM', venue: 'Barangay reading center',
      submitted: '2026-11-06', by: 'Grace Lumapas, President', expected: 40,
      desc: 'Members run reading circles and storytelling sessions for Grade 2 and Grade 3 pupils.' },
    { id: 'mb-ana', type: 'membership', org: 'dfc', applicant: 'Ana Lopez', studentId: '2023-01847', program: 'BS Hospitality Management', year: '3rd year',
      submitted: '2026-11-12', presidentApproved: '2026-11-12', form: 'Membership Application · version 2',
      answers: [['Why do you want to join?', 'I want to improve my public speaking and join inter-campus debates.'], ['Previous experience', 'Speech choir in senior high school; class representative.'], ['Can you attend Saturday practice?', 'Yes'], ['I agree to follow the club’s constitution and by-laws', 'Agreed']],
      files: [['Certificate of Registration.pdf', '280 KB'], ['2x2 ID photo.jpg', '96 KB']] },
    { id: 'mb-carlo', type: 'membership', org: 'css', applicant: 'Carlo Reyes', studentId: '2024-02215', program: 'BS Computer Science', year: '2nd year',
      submitted: '2026-11-11', presidentApproved: '2026-11-11', form: 'Membership Application · version 3',
      answers: [['Why do you want to join?', 'To join the hackathon team and help tutor first-year students in programming.'], ['Areas of interest', 'Web development, Tutoring'], ['Can you attend Wednesday meetings?', 'Yes'], ['I agree to follow the society’s constitution and by-laws', 'Agreed']],
      files: [['Certificate of Registration.pdf', '301 KB']] }
  ];

  const sig = (pos, name, status, at) => ({ pos, name, status, at });
  const packets = {
    'rn-sdg': [
      { n: 1, req: 'Student Organization Accreditation Form', file: 'SDG-Accreditation-Form.pdf', size: '1.2 MB', pages: 4,
        sig: [sig('President', 'Arvin Sarmiento', 'signed', 'Nov 9, 3:14 PM'), sig('Adviser', 'Prof. Dennis Ayuban', 'signed', 'Nov 9, 5:02 PM'), sig('Coordinator', 'Elena Morales', 'mine')] },
      { n: 2, req: 'Accomplishment Report', file: 'Accomplishment-Report-AY2025-2026.pdf', size: '2.1 MB', pages: 12 },
      { n: 3, req: 'Copy of Constitutional and By Laws', file: 'SDG-Constitution-and-By-Laws.pdf', size: '2.4 MB', pages: 9 },
      { n: 4, req: 'Updated List of Members', file: 'SDG-Members-List.pdf', size: '512 KB', pages: 3 },
      { n: 5, req: 'Annual Work Plan of Activities', file: 'SDG-Work-Plan-2026-2027.pdf', size: '860 KB', pages: 5,
        sig: [sig('President', 'Arvin Sarmiento', 'signed', 'Nov 9, 3:20 PM'), sig('Secretary', 'Joshua Ocampo', 'signed', 'Nov 9, 4:41 PM'), sig('Treasurer', 'Shaira Flores', 'pending')] },
      { n: 6, req: 'Financial Statement', file: 'SDG-Financial-Statement.pdf', size: '1.8 MB', pages: 4,
        sig: [sig('Treasurer', 'Shaira Flores', 'signed', 'Nov 8, 7:05 PM'), sig('Auditor', 'Ivan Torralba', 'signed', 'Nov 9, 9:12 AM')] }
    ],
    'rn-gds': [
      { n: 1, req: 'Student Organization Accreditation Form', file: 'GDS-Accreditation-Form.pdf', size: '1.1 MB', pages: 4,
        sig: [sig('President', 'Angel Tumulak', 'signed', 'Nov 8, 2:30 PM'), sig('Adviser', 'Prof. Edgar Sumalinog', 'pending'), sig('Coordinator', 'Elena Morales', 'mine')] },
      { n: 2, req: 'Accomplishment Report', file: 'GDS-Accomplishments.pdf', size: '3.0 MB', pages: 14 },
      { n: 3, req: 'Copy of Constitutional and By Laws', file: 'GDS-Constitution.pdf', size: '1.9 MB', pages: 8 },
      { n: 4, req: 'Updated List of Members', file: 'GDS-Members.pdf', size: '430 KB', pages: 2 },
      { n: 5, req: 'Annual Work Plan of Activities', file: 'GDS-Plan-2026-2027.pdf', size: '700 KB', pages: 4 },
      { n: 6, req: 'Financial Statement', file: '', size: '', pages: 0 }
    ],
    'rn-hms': [
      { n: 1, req: 'Student Organization Accreditation Form', file: 'HMS-Accreditation.pdf', size: '1.3 MB', pages: 4 },
      { n: 2, req: 'Accomplishment Report', file: 'HMS-Accomplishment-Report.pdf', size: '2.6 MB', pages: 11 },
      { n: 3, req: 'Copy of Constitutional and By Laws', file: 'HMS-Constitution.pdf', size: '2.0 MB', pages: 8 },
      { n: 4, req: 'Updated List of Members', file: 'HMS-Members.pdf', size: '390 KB', pages: 2 },
      { n: 5, req: 'Annual Work Plan of Activities', file: 'HMS-Work-Plan.pdf', size: '640 KB', pages: 4 },
      { n: 6, req: 'Financial Statement', file: 'HMS-Financials.pdf', size: '1.1 MB', pages: 3 }
    ]
  };
  Object.entries(packets).forEach(([rid, files]) => {
    const r = requests.find(x => x.id === rid);
    files.forEach(f => { f.id = `${rid}-${f.n}`; f.org = r.org; f.ay = r.ay; f.title = f.req; f.sig = f.sig || []; });
  });

  const officerFiles = [
    { id: 'of-sdg', org: 'sdg', file: 'SDG Officer List AY 2026-2027.pdf', date: '2026-11-10', status: 'review', classified: true, size: '420 KB', pages: 2 },
    { id: 'of-mcc', org: 'mcc', file: 'MCC_officers_2026.pdf', date: '2026-11-07', status: 'review', classified: false, size: '310 KB', pages: 1 },
    { id: 'of-css', org: 'css', file: 'CSS Officer List 2026-2027.pdf', date: '2026-09-02', status: 'approved', classified: true, size: '388 KB', pages: 2 },
    { id: 'of-its', org: 'its', file: 'ITS Officers AY 2026-2027.pdf', date: '2026-09-04', status: 'approved', classified: true, size: '350 KB', pages: 2 },
    { id: 'of-feo', org: 'feo', file: 'FEO Officer List.pdf', date: '2026-08-28', status: 'approved', classified: true, size: '402 KB', pages: 2 },
    { id: 'of-jbm', org: 'jbm', file: 'JBM-officer-list-2026.pdf', date: '2026-09-12', status: 'approved', classified: true, size: '298 KB', pages: 1 },
    { id: 'of-esc', org: 'esc', file: 'ESC Officers 2026-2027.pdf', date: '2026-09-15', status: 'approved', classified: true, size: '276 KB', pages: 1 },
    { id: 'of-gds', org: 'gds', file: 'GDS officer list (draft).pdf', date: '2026-10-02', status: 'rejected', classified: true, size: '255 KB', pages: 1, remarks: 'Missing the adviser’s signature. Please upload the signed copy.' }
  ];
  officerFiles.forEach(f => { f.title = 'Officer list'; f.ay = '2026–2027'; f.sig = []; f.review = true; });

  const extraDocs = [
    { id: 'od-css-1', org: 'css', title: 'Constitution and By-Laws', file: 'CSS-Constitution-and-By-Laws-2026.pdf', size: '2.2 MB', pages: 10, ay: '2026–2027',
      sig: [sig('President', 'Paolo Cruz', 'signed', 'Mar 2, 10:15 AM'), sig('Adviser', 'Prof. Nina Cabahug', 'signed', 'Mar 3, 8:40 AM'), sig('Coordinator', 'Elena Morales', 'signed', 'Mar 4, 2:05 PM')] },
    { id: 'od-css-2', org: 'css', title: 'Activity proposal', file: 'CSS-Code-Camp-Proposal.pdf', size: '720 KB', pages: 3, ay: '2026–2027', sig: [] }
  ];

  const threads = {
    managers: { preview: 'You: Renewal packets are due Nov 30, 11:59 PM.', time: '9:12 AM', unread: 0, msgs: [
      { who: 'Paolo Cruz · CSS', text: 'Good morning! Is the renewal deadline still November 30?', t: '8:58 AM' },
      { me: true, text: 'Yes. Renewal packets are due Nov 30, 11:59 PM. Upload all six requirements in Univia.', t: '9:12 AM' }] },
    css: { preview: 'Paolo: Thank you, we’ll update the officer list.', time: '4:32 PM', unread: 2, msgs: [
      { who: 'Paolo Cruz', text: 'Hello Ma’am, we submitted our membership form updates.', t: '4:20 PM' },
      { me: true, text: 'Thanks, Paolo. Please also re-upload the officer list with the adviser’s signature.', t: '4:26 PM' },
      { who: 'Paolo Cruz', text: 'Thank you, we’ll update the officer list.', t: '4:32 PM' }] },
    mcc: { preview: 'Vince: Is the Audio-Visual Room free on Dec 5?', time: '2:18 PM', unread: 1, msgs: [
      { who: 'Vince Lacang', text: 'Good afternoon! We proposed the Campus Film Fest for December 5.', t: '2:15 PM' },
      { who: 'Vince Lacang', text: 'Is the Audio-Visual Room free on Dec 5?', t: '2:18 PM' }] },
    sdg: { preview: 'Arvin: Updated officer list is ready for review.', time: '1:07 PM', unread: 0, msgs: [
      { who: 'Arvin Sarmiento', text: 'Updated officer list is ready for review.', t: '1:07 PM' }] },
    gds: { preview: 'Angel: Can we get guidance on the financial statement?', time: 'Yesterday', unread: 0, msgs: [
      { who: 'Angel Tumulak', text: 'Can we get guidance on the financial statement?', t: 'Yesterday' }] }
  };

  const notifications = [
    { id: 'n1', ic: 'refresh', tone: 'violet', text: '<b>Student Developers Guild</b> submitted a renewal packet for AY 2026–2027.', time: '2 hours ago', when: 'Today', read: false, go: ['renewal-review', { id: 'rn-sdg' }] },
    { id: 'n2', ic: 'user-check', tone: 'green', text: '<b>Ana Lopez</b> was approved by the Debate and Forensics Club President and needs your decision.', time: '5 hours ago', when: 'Today', read: false, go: ['membership-review', { id: 'mb-ana' }] },
    { id: 'n3', ic: 'id-card', tone: 'blue', text: '<b>Student Developers Guild</b> uploaded an officer list.', time: 'Yesterday', when: 'Earlier', read: false, go: ['officer-documents', {}] },
    { id: 'n4', ic: 'shield', tone: 'slate', text: 'You assigned <b>Ralph Dizon</b> as President of Agri-Tech Youth Club.', time: 'Nov 9', when: 'Earlier', read: true, go: ['president-access', { id: 'aty' }] },
    { id: 'n5', ic: 'clipboard', tone: 'slate', text: 'Organization Renewal form version 1 is now active.', time: 'Nov 8', when: 'Earlier', read: true, go: ['form-detail', { id: 'f-renewal' }] },
    { id: 'n6', ic: 'refresh', tone: 'violet', text: '<b>Hospitality Management Society</b> submitted a renewal packet.', time: 'Nov 4', when: 'Earlier', read: true, go: ['renewal-review', { id: 'rn-hms' }] }
  ];

  const accounts = [
    { name: 'Kim Dalisay', sid: '2023-01122', program: 'BS Agriculture, 3rd year' },
    { name: 'Kim Abella', sid: '2024-00871', program: 'BS Information Technology, 2nd year' },
    { name: 'Renz Aparece', sid: '2022-03310', program: 'BS Computer Science, 4th year' },
    { name: 'Mae Olaivar', sid: '2023-02045', program: 'BS Agriculture, 3rd year' },
    { name: 'Clarisse Gamboa', sid: '2023-00618', program: 'BS Computer Engineering Technology, 3rd year' }
  ];

  const history = {
    css: [{ d: '2026-06-03', t: 'Assigned Paolo Cruz, replacing Bea Castillo' }, { d: '2025-06-10', t: 'Assigned Bea Castillo' }],
    aty: [{ d: '2026-11-09', t: 'Assigned Ralph Dizon, replacing Mark Uy' }, { d: '2025-06-18', t: 'Assigned Mark Uy' }]
  };

  const forms = {
    campus: [
      { id: 'f-renewal', title: 'Organization Renewal', type: 'Organization renewal', status: 'active', version: 1, docs: 6, questions: 2, due: 'Due Nov 30, 2026' },
      { id: 'f-official', title: 'Official Document Submission', type: 'Official document submission', status: 'active', version: 2, docs: 3, questions: 1, due: 'Open all year' },
      { id: 'f-registration', title: 'Organization Registration', type: 'Organization registration', status: 'draft', version: 0, docs: 5, questions: 4, due: 'Not published' },
      { id: 'f-accred', title: 'Accreditation checklist (2025)', type: 'Other', status: 'archived', version: 1, docs: 4, questions: 0, due: 'Archived Jun 2026' }
    ],
    org: [
      { org: 'dfc', title: 'Membership Application', status: 'active', version: 2, coord: true },
      { org: 'css', title: 'Membership Application', status: 'active', version: 3, coord: true },
      { org: 'sdg', title: 'Officer Application', status: 'active', version: 1, coord: false },
      { org: 'mcc', title: 'Membership Application', status: 'draft', version: 0, coord: false }
    ],
    renewalDocs: [
      ['Student Organization Accreditation Form', 'PDF', 'President, Adviser, Coordinator'],
      ['Accomplishment Report', 'PDF, DOCX', ''],
      ['Copy of Constitutional and By Laws', 'PDF', ''],
      ['Updated List of Members', 'PDF, XLSX', ''],
      ['Annual Work Plan of Activities', 'PDF', 'President, Secretary, Treasurer'],
      ['Financial Statement', 'PDF, XLSX', 'Treasurer, Auditor']
    ],
    renewalQuestions: [['Number of active members', 'Number'], ['Adviser’s full name', 'Short answer']]
  };

  const announcements = [
    { t: 'Renewal packets are due November 30', b: 'Organizations renewing for AY 2026–2027 must upload all six requirements in Univia before November 30, 11:59 PM.', d: '2026-11-01', aud: 'All organizations' },
    { t: 'Organization fair schedule', b: 'Booth setup starts at 7:00 AM at the covered court. Each organization gets one table and two chairs.', d: '2026-10-20', aud: 'All students' }
  ];

  // Trend series for Jun–Nov. "All" = applications + renewals, matching the current report's overview series.
  const trend = { months: ['Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov'], applications: [1, 0, 2, 1, 1, 1], renewals: [1, 3, 4, 3, 4, 6], activities: [4, 6, 9, 5, 8, 6] };

  window.UNIVIA = {
    TODAY: new Date(2026, 10, 13, 15, 20),
    me: { name: 'Elena Morales', first: 'Elena', email: 'e.morales@bisu.example' },
    orgs, requests, packets, officerFiles, extraDocs, threads, notifications, accounts, history, forms, announcements, trend
  };
})();
