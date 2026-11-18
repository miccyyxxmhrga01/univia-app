/* Fictional sample data for the Student, President and Officer mockups.
   Counts and statuses are derived from these records, and the three roles share them:
   an Officer's review in this demo unlocks the President's signature on the same document. */
window.ROLES = {
  me: {
    student: { name: 'Ana Lopez', first: 'Ana', sid: '2023-01847', program: 'BS Hospitality Management · 3rd year', email: 'bal_2023-01847@bisu.example' },
    president: { name: 'Paolo Cruz', first: 'Paolo', sid: '2022-00418', position: 'President', org: 'css', email: 'bal_2022-00418@bisu.example' },
    officer: { name: 'Mika Villanueva', first: 'Mika', sid: '2023-00933', position: 'Secretary', org: 'css', term: 'AY 2026–2027', email: 'bal_2023-00933@bisu.example' }
  },
  orgs: [
    { id: 'css', name: 'Computer Science Society', code: 'CSS', members: 128, color: '#4338CA', open: true, category: 'Academic', desc: 'Peer tutoring, coding workshops and the annual campus hackathon for computing students.', next: ['Code Camp 2026', 'Nov 22 · 8:00 AM', 'Computer Laboratory 2'] },
    { id: 'dfc', name: 'Debate and Forensics Club', code: 'DFC', members: 29, color: '#4F46E5', open: true, category: 'Arts & speech', desc: 'Parliamentary debate training and inter-campus forensics competitions.', next: ['Open debate night', 'Nov 20 · 5:00 PM', 'Room 204'] },
    { id: 'mcc', name: 'Multimedia Creators Club', code: 'MCC', members: 64, color: '#BE185D', open: true, category: 'Arts & media', desc: 'Photography, video and design for campus events, plus the yearly student film showcase.', next: ['Campus Film Fest', 'Dec 5 · 1:00 PM', 'Audio-Visual Room'] },
    { id: 'esc', name: 'Environmental Science Circle', code: 'ESC', members: 41, color: '#0F766E', open: true, category: 'Service', desc: 'Tree planting, river clean-ups and campus waste segregation monitoring.', next: null },
    { id: 'feo', name: 'Future Educators Organization', code: 'FEO', members: 143, color: '#15803D', open: false, category: 'Academic', desc: 'Demo-teaching clinics and community reading programs.', next: ['Literacy Outreach Day', 'Nov 28 · 8:00 AM', 'Balilihan Central School'] },
    { id: 'jbm', name: 'Junior Business Managers', code: 'JBM', members: 77, color: '#1D4ED8', open: true, category: 'Academic', desc: 'Business plan competitions, the campus bazaar and entrepreneurship talks.', next: null }
  ],

  /* ----- Student (Ana) ----- */
  studentRequests: [
    { id: 'm1', kind: 'membership', org: 'mcc', status: 'approved', date: '2026-08-20', decided: '2026-08-24' },
    { id: 'm2', kind: 'membership', org: 'dfc', status: 'pending', date: '2026-11-12' },
    { id: 'm3', kind: 'membership', org: 'feo', status: 'denied', date: '2026-09-02', decided: '2026-09-05', reason: 'Recruitment closed for this term. Please apply again in June.' },
    { id: 'r1', kind: 'organization', name: 'Hospitality Innovators Circle', status: 'pending', date: '2026-11-10',
      desc: 'Hands-on events and industry talks for hospitality management students.' }
  ],
  orgDocs: ['Police Clearance of Lead Organizer', 'Proposed Constitution and By-Laws', 'List of Members (Minimum of 30 Members)', 'Names of Two (2) Nominees for Organization Adviser', 'Annual Work Plan of Activities'],
  joinForm: {
    questions: ['Why do you want to join?'],
    interests: ['Photography', 'Video', 'Design', 'Writing', 'Events'],
    attend: ['Yes', 'Most weeks', 'Not yet sure']
  },
  feed: [
    { src: 'campus', who: 'BISU Balilihan', t: 'Renewal packets are due November 30', b: 'Organizations renewing for AY 2026–2027 upload all six requirements in Univia before November 30.', time: '2 days ago' },
    { src: 'mcc', who: 'Multimedia Creators Club', t: 'Campus Film Fest call for entries', b: 'Submit short films under 10 minutes by November 25. Crew sign-ups are open in the club chat.', time: 'Yesterday' },
    { src: 'campus', who: 'BISU Balilihan', t: 'Library hours during finals week', b: 'The library stays open until 9:00 PM from December 8 to 13.', time: 'Nov 10' }
  ],

  /* ----- President (Paolo, Computer Science Society) ----- */
  applications: [
    { id: 'a1', name: 'Carlo Reyes', sid: '2024-02215', program: 'BS Computer Science · 2nd year', status: 'pending', date: '2026-11-11',
      answers: [['Why do you want to join?', 'To join the hackathon team and tutor first-year students.'], ['Areas of interest', 'Web development, Tutoring'], ['Can you attend Wednesday meetings?', 'Yes']], files: [['Certificate of Registration.pdf', '301 KB']] },
    { id: 'a2', name: 'Bea Santos', sid: '2025-00412', program: 'BS Information Technology · 1st year', status: 'pending', date: '2026-11-04',
      answers: [['Why do you want to join?', 'I want to learn Android development with peers.'], ['Areas of interest', 'Mobile apps'], ['Can you attend Wednesday meetings?', 'Most weeks']], files: [['Certificate of Registration.pdf', '288 KB'], ['2x2 ID photo.jpg', '90 KB']] },
    { id: 'a3', name: 'Jude Alcala', sid: '2024-01177', program: 'BS Computer Science · 2nd year', status: 'revision', date: '2026-11-02', reason: 'Upload your Certificate of Registration.',
      answers: [['Why do you want to join?', 'Hackathons.'], ['Areas of interest', 'Game development'], ['Can you attend Wednesday meetings?', 'Yes']], files: [] },
    { id: 'a4', name: 'Lia Gomez', sid: '2023-02950', program: 'BS Computer Science · 3rd year', status: 'approved', date: '2026-10-21',
      answers: [['Why do you want to join?', 'To help run Code Camp.'], ['Areas of interest', 'Events, Tutoring'], ['Can you attend Wednesday meetings?', 'Yes']], files: [['Certificate of Registration.pdf', '276 KB']] }
  ],
  documents: [
    { id: 'd1', title: 'Student Organization Accreditation Form', file: 'CSS-Accreditation-Form.pdf', kind: 'Renewal', updated: 'Nov 12', pages: 2, size: '412 KB',
      reviewers: [], signers: [{ name: 'Paolo Cruz', pos: 'President', state: 'pending' }, { name: 'Mika Villanueva', pos: 'Secretary', state: 'signed', at: 'Nov 12, 9:05 AM' }] },
    { id: 'd3', title: 'Code Camp proposal', file: 'CSS-Code-Camp-Proposal.pdf', kind: 'Activity', updated: 'Nov 11', pages: 3, size: '640 KB',
      reviewers: [{ name: 'Mika Villanueva', pos: 'Secretary', state: 'pending' }, { name: 'Kevin Abella', pos: 'Treasurer', state: 'approved', at: 'Nov 12, 4:10 PM', remarks: 'Budget lines check out.' }],
      signers: [{ name: 'Paolo Cruz', pos: 'President', state: 'pending' }] },
    { id: 'd5', title: 'General assembly minutes', file: 'CSS-GA-Minutes-Nov.pdf', kind: 'Report', updated: 'Nov 13', pages: 2, size: '188 KB',
      reviewers: [], signers: [{ name: 'Paolo Cruz', pos: 'President', state: 'signed', at: 'Nov 13, 8:40 AM' }, { name: 'Mika Villanueva', pos: 'Secretary', state: 'pending' }] },
    { id: 'd2', title: 'Annual Work Plan of Activities', file: 'CSS-Work-Plan-2026-2027.pdf', kind: 'Renewal', updated: 'Nov 9', pages: 4, size: '1.1 MB',
      reviewers: [], signers: [{ name: 'Paolo Cruz', pos: 'President', state: 'signed', at: 'Nov 8, 3:12 PM' }, { name: 'Mika Villanueva', pos: 'Secretary', state: 'signed', at: 'Nov 9, 10:42 AM' }, { name: 'Kevin Abella', pos: 'Treasurer', state: 'signed', at: 'Nov 9, 1:30 PM' }] },
    { id: 'd4', title: 'October financial report', file: 'CSS-Financial-Report-Oct.pdf', kind: 'Report', updated: 'Nov 4', pages: 2, size: '230 KB',
      reviewers: [], signers: [{ name: 'Kevin Abella', pos: 'Treasurer', state: 'signed', at: 'Nov 3, 11:00 AM' }, { name: 'Rose Ann Lim', pos: 'Auditor', state: 'signed', at: 'Nov 4, 9:20 AM' }] },
    { id: 'd6', title: 'Membership drive report', file: 'CSS-Membership-Drive.pdf', kind: 'Report', updated: 'Oct 29', pages: 1, size: '96 KB',
      reviewers: [{ name: 'Mika Villanueva', pos: 'Secretary', state: 'approved', at: 'Oct 29, 2:15 PM', remarks: 'Totals match the sign-in sheets.' }], signers: [] }
  ],
  renewal: { due: 'Nov 30, 2026', submitted: false, items: [
    ['Student Organization Accreditation Form', true], ['Accomplishment Report', true], ['Copy of Constitutional and By Laws', true],
    ['Updated List of Members', true], ['Annual Work Plan of Activities', false], ['Financial Statement', false]] },
  officers: [
    { name: 'Paolo Cruz', pos: 'President', since: 'Jun 10, 2026' }, { name: 'Janelle Ramos', pos: 'Vice President', since: 'Jun 10, 2026' },
    { name: 'Mika Villanueva', pos: 'Secretary', since: 'Jun 10, 2026' }, { name: 'Kevin Abella', pos: 'Treasurer', since: 'Jun 10, 2026' },
    { name: 'Rose Ann Lim', pos: 'Auditor', since: 'Jun 10, 2026' }, { name: 'Jerome Tan', pos: 'Public Information Officer', since: 'Nov 3, 2026' }],
  members: ['Lia Gomez', 'Ivan Uy', 'Grace Lumapas', 'Nico Gonzaga', 'Lea Bautista'],
  positions: ['Vice President', 'Secretary', 'Treasurer', 'Auditor', 'Public Information Officer', 'Business Manager', 'Year-level Representative'],
  officerHistory: [['Nov 3, 2026', 'Jerome Tan assigned as Public Information Officer'], ['Jun 10, 2026', 'AY 2026–2027 council assigned']],

  /* ----- Officer (Mika, Secretary of CSS): each task points at a shared document ----- */
  tasks: [
    { id: 't1', doc: 'd3', type: 'review', due: 'Nov 15', from: 'Paolo Cruz, President', desc: 'Check the program and budget. The President signs after your review.' },
    { id: 't2', doc: 'd5', type: 'sign', due: 'Nov 18', from: 'Paolo Cruz, President', desc: 'Sign the minutes of the November general assembly.' },
    { id: 't3', doc: 'd2', type: 'sign', due: 'Nov 9', from: 'Paolo Cruz, President', desc: 'Secretary signature for the renewal packet.' },
    { id: 't4', doc: 'd6', type: 'review', due: 'Oct 30', from: 'Janelle Ramos, Vice President', desc: 'Check the attendance totals.' },
    { id: 't5', doc: 'd1', type: 'sign', due: 'Nov 14', from: 'Paolo Cruz, President', desc: 'Secretary signature on the accreditation form.' }
  ],

  /* ----- Conversations (group rooms only, as in the app) ----- */
  threads: {
    student: [{ id: 'mcc', title: 'Multimedia Creators Club', sub: 'Organization members', org: 'mcc', time: '2:18 PM', unread: 2 }],
    president: [
      { id: 'members', title: 'CSS Members', sub: 'All members', org: 'css', time: '4:05 PM', unread: 3, f: 'members' },
      { id: 'officers', title: 'CSS Officers & Management', sub: 'Current officers only', org: 'css', time: '1:40 PM', unread: 0, f: 'officers' },
      { id: 'managers', title: 'Coordinator & Organization Managers', sub: 'Coordinator and Presidents', icon: 'users', time: '9:12 AM', unread: 1, f: 'managers' }],
    officer: [
      { id: 'officers', title: 'CSS Officers & Management', sub: 'Current officers only', org: 'css', time: '1:40 PM', unread: 1, f: 'officers' },
      { id: 'members', title: 'CSS Members', sub: 'All members', org: 'css', time: '4:05 PM', unread: 3, f: 'members' }]
  },
  msgs: {
    mcc: [{ who: 'Vince Ocampo', text: 'Film Fest crew: we’re short two camera operators.', t: '2:10 PM' }, { who: 'Vince Ocampo', text: 'Crew call is at 12:30 PM on Dec 5.', t: '2:18 PM' }],
    members: [{ who: 'Janelle Ramos', text: 'Code Camp slots are now open. Sign up through the form in Posts.', t: '4:05 PM' }],
    officers: [{ who: 'Paolo Cruz', text: 'Mika, can you review the Code Camp proposal by Friday?', t: '1:22 PM' }, { who: 'Kevin Abella', text: 'Budget sheet updated.', t: '1:40 PM' }],
    managers: [{ who: 'Coordinator', text: 'Renewal packets are due Nov 30. Message me if a requirement is unclear.', t: '9:12 AM' }]
  },
  notifications: {
    student: [
      { id: 'sn1', ic: 'clock', tone: 'violet', text: 'Your application to <b>Debate and Forensics Club</b> was received.', time: 'Yesterday', go: ['s-request', { id: 'm2' }] },
      { id: 'sn2', ic: 'megaphone', tone: 'orange', text: '<b>Multimedia Creators Club</b> posted: Campus Film Fest call for entries.', time: 'Yesterday', go: ['s-org', { id: 'mcc' }], read: true }],
    president: [
      { id: 'pn1', ic: 'user-check', tone: 'green', text: '<b>Carlo Reyes</b> applied to join Computer Science Society.', time: '2 days ago', go: ['p-application', { id: 'a1' }] },
      { id: 'pn2', ic: 'pen', tone: 'violet', text: 'Your signature is requested on <b>Student Organization Accreditation Form</b>.', time: 'Yesterday', go: ['p-document', { id: 'd1' }] }],
    officer: [
      { id: 'on1', ic: 'clipboard', tone: 'violet', text: '<b>Paolo Cruz</b> asked you to review <b>Code Camp proposal</b>.', time: '2 days ago', go: ['o-task', { id: 't1' }] },
      { id: 'on2', ic: 'pen', tone: 'blue', text: 'Your signature is requested on <b>General assembly minutes</b>.', time: 'Today', go: ['o-task', { id: 't2' }] }]
  }
};
