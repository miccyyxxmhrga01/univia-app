/* Univia Student, President and Officer redesign mockup: router, screens and interactions.
   Fictional sample data only (roles-data.js). Nothing here talks to a server.
   Built on the approved Coordinator mockup's styles and patterns (../coordinator-redesign). */
(function () {
  'use strict';
  const D = window.ROLES;
  const SNAP = structuredClone(D);
  /* Shared Coordinator assets, resolved from the stylesheet link so the page works from any folder. */
  const A = new URL('assets/', document.querySelector('link[href$="coordinator-redesign/styles.css"]').href).href;
  const TODAY = new Date(2026, 10, 13, 15, 20);
  const NOW = 'Nov 13, 3:20 PM';
  const DAY = TODAY.toLocaleDateString('en-US', { weekday: 'long', month: 'long', day: 'numeric' });

  /* ---------- helpers ---------- */
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const I = (n, c = '') => `<svg class="i ${c}" aria-hidden="true" focusable="false"><use href="#i-${n}"></use></svg>`;
  const MS = 864e5;
  const dt = s => new Date(s + 'T12:00:00');
  const daysAgo = s => Math.max(0, Math.round((TODAY - dt(s)) / MS));
  const daysTo = md => Math.round((new Date(`${md}, 2026 12:00`) - new Date(2026, 10, 13, 12)) / MS);
  const fmt = s => s ? dt(s).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' }) : '';
  const fmtMD = s => s ? dt(s).toLocaleDateString('en-US', { month: 'short', day: 'numeric' }) : '';
  const ago = s => { const n = daysAgo(s); return n === 0 ? 'today' : n === 1 ? 'yesterday' : `${n} days ago`; };
  const plural = (n, a, b = a + 's') => `${n} ${n === 1 ? a : b}`;
  const listJoin = a => a.length < 2 ? a.join('') : a.slice(0, -1).join(', ') + ' and ' + a[a.length - 1];
  const matches = (q, hay) => q.trim().toLowerCase().split(/\s+/).filter(Boolean).every(w => hay.toLowerCase().includes(w));
  let seq = 100;
  const nid = p => p + (++seq);

  /* ---------- state ---------- */
  const HOME = { student: 's-home', president: 'p-home', officer: 'o-home' };
  const ROLE_NAME = { student: 'Student', president: 'President', officer: 'Officer' };
  const S = {
    role: 'student', layout: 'phone', large: false, data: 'loaded',
    stacks: { student: [{ r: 's-home', p: {} }], president: [{ r: 'p-home', p: {} }], officer: [{ r: 'o-home', p: {} }] },
    ui: { sorgs: { f: 'all', q: '' }, sapps: { f: 'all' }, feed: { f: 'all' }, papps: { f: 'pending', q: '' }, pdocs: { f: 'all', q: '' },
      otasks: { f: 'all', q: '' }, odocs: { f: 'all', q: '' }, msgs: { f: 'all', q: '' }, notif: { f: 'all' } },
    doc: {}, scroll: {}, drawn: false, lastFocus: null, ask: null, prefill: null
  };
  const DEF_F = { papps: 'pending' };
  const UIK = { 's-orgs': 'sorgs', 's-apps': 'sapps', 'p-apps': 'papps', 'p-docs': 'pdocs', 'o-tasks': 'otasks', 'o-docs': 'odocs' };
  const stk = () => S.stacks[S.role];
  const cur = () => { const s = stk(); return s[s.length - 1]; };
  const setStack = a => { S.stacks[S.role] = a; };
  const skey = e => `${S.role}:${e.r}:${e.p.id || ''}`;

  /* ---------- data access (derived, so counts stay consistent) ---------- */
  const E = () => S.data === 'empty';
  const loaded = () => S.data === 'loaded' || E();
  const org = id => D.orgs.find(o => o.id === id);
  const me = () => D.me[S.role];
  const myOrg = () => org('css');
  const docById = id => D.documents.find(d => d.id === id);
  // Student
  const sReqs = () => E() ? [] : D.studentRequests;
  const reqById = id => D.studentRequests.find(r => r.id === id);
  const latestReq = id => sReqs().filter(x => x.kind === 'membership' && x.org === id).sort((a, b) => b.date.localeCompare(a.date))[0];
  const memberState = id => { const r = latestReq(id); return r ? r.status : ''; };
  const joined = () => E() ? [] : D.orgs.filter(o => memberState(o.id) === 'approved');
  const canApply = o => o.open && !['approved', 'pending'].includes(memberState(o.id));
  // President
  const apps = () => E() ? [] : D.applications;
  const appById = id => D.applications.find(a => a.id === id);
  const docs = () => E() ? [] : D.documents;
  const officers = () => E() ? [] : D.officers;
  // Officer
  const tasks = () => E() ? [] : D.tasks;
  const taskById = id => D.tasks.find(t => t.id === id);
  const officerSelf = () => D.officers.find(x => x.name === D.me.officer.name);
  const entryFor = t => { const d = docById(t.doc); return (t.type === 'review' ? d.reviewers : d.signers).find(x => x.name === D.me.officer.name) || { state: 'pending' }; };
  const taskDone = t => entryFor(t).state !== 'pending';
  const taskBlocked = t => t.type === 'sign' && docById(t.doc).reviewers.some(x => x.state !== 'approved');

  /* Document state from the viewer's point of view. Reviews come first; signatures in any order. */
  function docState(d, who = me().name) {
    const revOpen = d.reviewers.filter(x => x.state === 'pending'), changes = d.reviewers.some(x => x.state === 'changes');
    if (d.reviewers.some(x => x.name === who && x.state === 'pending')) return 'review';
    if (d.signers.some(x => x.name === who && x.state === 'pending')) return changes ? 'changes' : revOpen.length ? 'blocked' : 'sign';
    if (changes) return 'changes';
    if (!d.signers.length) return d.reviewers.length && !revOpen.length ? 'reviewed' : 'file';
    if (!revOpen.length && d.signers.every(x => x.state === 'signed')) return 'signed';
    return revOpen.length ? 'inreview' : 'progress';
  }
  function docPill(d) {
    const s = docState(d), n = d.signers.length, k = d.signers.filter(x => x.state === 'signed').length;
    return { review: pill('Your review', 'violet'), sign: pill('Your signature', 'violet'), blocked: pill('After reviews', 'warn'), changes: pill('Changes requested', 'bad'),
      reviewed: pill('Reviewed', 'ok'), signed: pill('Signed', 'ok'), file: '', inreview: pill('In review', 'warn'), progress: pill(`${k} of ${n} signed`, 'warn') }[s];
  }
  const needsMe = d => ['review', 'sign', 'blocked'].includes(docState(d));

  /* ---------- building blocks (same as the Coordinator mockup) ---------- */
  const tile = (ic, tone) => `<span class="tile tone-${tone} lead" aria-hidden="true">${I(ic)}</span>`;
  const initials = n => n.split(/\s+/).filter(w => !/^(of|and|the|&)$/i.test(w)).map(w => w[0]).slice(0, 2).join('').toUpperCase();
  const AVC = ['#5B21B6', '#0E7490', '#BE185D', '#1D4ED8', '#15803D', '#B45309', '#4338CA'];
  const personColor = n => AVC[[...n].reduce((a, c) => a + c.charCodeAt(0), 0) % AVC.length];
  const orgAv = (o, size = '') => `<span class="avatar ${size} lead" style="background:${o.color}" aria-hidden="true">${esc(o.code.slice(0, 3))}</span>`;
  const personAv = (n, size = '') => `<span class="avatar ${size} lead" style="background:${personColor(n)}" aria-hidden="true">${initials(n)}</span>`;
  const pill = (t, tone, dot = true) => `<span class="pill ${tone}${dot ? '' : ' nodot'}">${esc(t)}</span>`;
  function row({ lead = '', title, meta = '', trail = '', attrs = '', chev = true, cls = '' }) {
    const tag = attrs ? 'button' : 'div';
    return `<li><${tag} class="row ${cls}"${attrs ? ` type="button" ${attrs}` : ''}>${lead}<span class="row-body"><span class="row-title">${title}</span>${meta ? `<span class="row-meta">${meta}</span>` : ''}</span>${trail ? `<span class="row-trail">${trail}</span>` : ''}${chev && attrs ? I('chev', 'chev') : ''}</${tag}></li>`;
  }
  const below = t => t ? 'trail-below' : '';
  const group = (rows, cls = '') => `<ul class="group glass ${cls}">${rows}</ul>`;
  const secHd = (t, id, right = '') => `<div class="sec-hd"><h2 id="${id}">${t}</h2>${right}</div>`;
  const sec = (t, id, body, right = '') => `<section class="sec" aria-labelledby="${id}">${secHd(t, id, right)}${body}</section>`;
  const notes = () => D.notifications[S.role];
  const unread = () => loaded() && !E() ? notes().filter(n => !n.read).length : 0;
  const bellBtn = () => { const n = unread(); return `<button type="button" class="ibtn" data-go="notifications" aria-label="Notifications${n ? `, ${n} unread` : ''}">${I('bell')}${n ? '<span class="dot"></span>' : ''}</button>`; };
  const tabBar = (t, actions = '') => `<header class="topbar"><div class="tb-title"><h1 id="page-title" tabindex="-1">${t}</h1></div>${actions}</header>`;
  const detailBar = (t, actions = '', sub = '') => `<header class="topbar detail"><button type="button" class="ibtn plain" data-act="back" aria-label="Back">${I('arrow-left')}</button><div class="tb-title"><h1 id="page-title" tabindex="-1">${t}</h1>${sub ? `<p class="tb-sub">${sub}</p>` : ''}</div>${actions}</header>`;
  function searchBox(k, ph, label) {
    const q = S.ui[k].q;
    return `<div class="search" role="search">${I('search')}<label class="sr" for="q-${k}">${label || ph}</label><input id="q-${k}" type="search" data-search="${k}" placeholder="${ph}" value="${esc(q)}" autocomplete="off"><button type="button" class="clear" data-act="clear" data-k="${k}" aria-label="Clear search"${q ? '' : ' hidden'}>${I('x', 'sm')}</button></div>`;
  }
  function chips(k, items, sel, counts = loaded()) {
    return `<div class="chips" role="group" aria-label="Filter">${items.map(([v, l, n]) => {
      const show = counts && n != null;
      return `<button type="button" class="chip${show ? '' : ' no-n'}" data-act="filter" data-k="${k}" data-v="${v}" aria-pressed="${v === sel}">${l}${show ? `<span class="n">${n}</span>` : ''}</button>`;
    }).join('')}</div>`;
  }
  const seg = (act, labels, sel, extra = '', cls = '') => `<div class="seg ${cls}" role="tablist">${labels.map((l, i) => `<button type="button" role="tab" aria-selected="${i === sel}" data-act="${act}" data-v="${i}" ${extra}>${l}</button>`).join('')}</div>`;
  const stateBox = (ic, t, p, btn = '') => `<div class="state glass"><span class="orb" aria-hidden="true">${I(ic, 'lg')}</span><h3>${t}</h3><p>${p}</p>${btn}</div>`;
  const errorState = () => stateBox('wifi-off', 'This couldn’t load', 'Check your connection and try again. Counts stay hidden until the data loads, so nothing shows a false zero.', `<button type="button" class="btn primary" data-act="retry">${I('refresh', 'sm')}Try again</button>`);
  const skRows = (n = 4) => `<ul class="group glass" aria-busy="true" aria-label="Loading">${Array.from({ length: n }, () => `<li><div class="row"><span class="sk lead" style="width:40px;height:40px;border-radius:12px"></span><span class="row-body"><span class="sk" style="height:12px;width:62%"></span><span class="sk" style="height:10px;width:38%;margin-top:6px"></span></span></div></li>`).join('')}</ul>`;
  const guard = (fn, skel = () => skRows()) => S.data === 'loading' ? skel() : S.data === 'error' ? errorState() : fn();
  const step = (cls, ic, b, t) => `<li class="${cls}"><span class="dotc">${I(ic, 'xs')}</span><span><b>${b}</b>${t}</span></li>`;
  const steps = list => `<div class="card glass"><ol class="steps">${list.join('')}</ol></div>`;
  const greet = () => { const h = TODAY.getHours(); return h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening'; };
  const sumOr = s => S.data === 'loading' ? 'Loading your workspace…' : S.data === 'error' ? 'Your workspace couldn’t load. Try again below.' : s;
  const hero = sum => `<section class="hero glass" aria-labelledby="greet"><div class="hero-photo" aria-hidden="true"></div><div class="hero-copy"><p class="eyebrow">${DAY} · <span class="nw">AY 2026–2027</span></p><h2 id="greet">${greet()}, ${esc(me().first)}</h2><p class="hero-sum">${sum}</p></div></section>`;
  function homeTop(sub) {
    const prof = S.role === 'president' ? 'data-go="p-profile"' : `data-tab="${S.role === 'student' ? 's-profile' : 'o-profile'}"`;
    return `<header class="topbar"><img class="brand-logo" src="${A}univia-logo.png" alt="" width="38" height="38"><div class="tb-title"><h1 id="page-title" class="brand" tabindex="-1">Univia</h1><p class="brand-sub">${sub}</p></div>${bellBtn()}<button type="button" class="ibtn avatar-btn" ${prof} aria-label="My profile">${personAv(me().name, 'sm')}</button></header>`;
  }
  const toolGrid = list => `<div class="tools">${list.map(([a, l, ic, t]) => {
    const [k, v, id] = a.split(':');
    const at = k === 'go' ? `data-go="${v}"${id ? ` data-id="${id}"` : ''}` : k === 'tab' ? `data-tab="${v}"` : k === 'role' ? `data-act="switch-role" data-v="${v}"` : `data-act="legacy" data-v="${v}"`;
    return `<button type="button" class="tool" ${at}>${tile(ic, t)}<span>${l}</span></button>`;
  }).join('')}</div>`;
  const metric = m => `<button type="button" class="metric" ${m.a}><span class="m-top"><span class="m-label">${m.l}</span>${tile(m.ic, m.tone)}</span><span class="m-val">${m.v}</span><span class="m-sub">${m.s}</span></button>`;
  const waitMeta = d => d >= 7 ? `<span class="meta-item aged">${I('clock', 'xs')}Oldest waiting ${plural(d, 'day')}</span>` : d === 0 ? 'Arrived today' : `Oldest waiting ${plural(d, 'day')}`;
  const unavailable = (t, what) => detailBar(t) + stateBox('info', `This ${what} is unavailable`, 'It may have been removed in this demo. Go back to the list.');
  function uplRow(id, title, meta, attached = false) {
    return `<li><div class="row" id="${id}"${attached ? ' data-file="earlier"' : ''}>${attached ? tile('check', 'green') : `<span class="tile tone-slate lead" aria-hidden="true">${I('paperclip')}</span>`}<span class="row-body"><span class="row-title">${esc(title)}</span><span class="row-meta">${attached ? 'Uploaded with your earlier request' : meta}</span></span><span class="row-trail"><button type="button" class="btn sm secondary" data-act="attach" data-id="${id}" aria-label="${attached ? 'Replace' : 'Attach'} ${esc(title)}">${attached ? 'Replace' : 'Attach'}</button></span></div></li>`;
  }

  /* ================= STUDENT ================= */
  const RSTAT = { pending: ['Pending', 'warn'], approved: ['Approved', 'ok'], denied: ['Denied', 'bad'] };
  const feedPost = p => { const o = p.src === 'campus' ? null : org(p.src); return `<article class="post glass"><div class="post-hd">${o ? orgAv(o, 'sm') : `<img class="avatar sm" src="${A}univia-logo.png" alt="">`}<span><b>${esc(p.who)}</b>${esc(p.time)}</span></div><h3>${esc(p.t)}</h3><p>${esc(p.b)}</p></article>`; };
  function eventCard(o, attrs) {
    const [t, when, where] = o.next, [mon, day] = when.split(' · ')[0].split(' ');
    const meta = attrs ? `<span>${esc(when)}</span><span>${esc(where)}</span>` : `<span>${esc(when)} · ${esc(where)}</span><span>${esc(o.name)}</span>`;
    return `<button type="button" class="event glass" ${attrs || `data-go="s-org" data-id="${o.id}"`}><span class="cal" aria-hidden="true"><b>${mon.toUpperCase()}</b><span>${day}</span></span><span class="row-body"><span class="row-title">${esc(t)}</span><span class="row-meta">${meta}</span></span>${I('chev', 'chev')}</button>`;
  }
  function sHome() {
    const j = joined(), wait = sReqs().filter(r => r.status === 'pending');
    const sum = sumOr(j.length
      ? `You’re a member of <strong>${plural(j.length, 'organization')}</strong>.${wait.length ? ` ${plural(wait.length, 'request')} ${wait.length === 1 ? 'is' : 'are'} waiting for a decision.` : ''}`
      : 'Find an organization to join, or request a new one.');
    const top = homeTop('Student');
    const tools = sec('Tools', 'h-tools', toolGrid([['legacy:Forms & requirements screen', 'Forms', 'clipboard', 'violet'], ['go:s-feed', 'Campus feed', 'megaphone', 'orange'], ['go:s-new-org', 'Start an organization', 'plus', 'blue']]));
    if (S.data === 'error') return `${top}<div class="home-grid"><div class="col">${hero(sum)}${errorState()}</div><div class="col">${tools}</div></div>`;
    const mine = guard(() => `<div class="myorgs">${j.map(o => `<button type="button" class="myorg" data-go="s-org" data-id="${o.id}">${orgAv(o)}<b>${esc(o.name)}</b><small>${plural(o.members, 'member')}</small></button>`).join('')}<button type="button" class="myorg add" data-tab="s-orgs">${tile('search', 'violet')}<b>Explore organizations</b></button></div>`,
      () => `<div class="myorgs">${'<span class="sk" style="flex:0 0 148px;height:128px;border-radius:20px"></span>'.repeat(2)}</div>`);
    const ev = j.filter(o => o.next);
    const feed = E() ? [] : D.feed;
    return `${top}<div class="home-grid"><div class="col">${hero(sum)}
      ${sec('My organizations', 'h-my', mine, loaded() && j.length ? `<span class="sec-meta">${j.length}</span>` : '')}
      ${loaded() && ev.length ? sec('Coming up', 'h-up', `<div class="stack" style="gap:10px">${ev.map(o => eventCard(o)).join('')}</div>`) : ''}
      </div><div class="col">${tools}
      ${sec('Campus updates', 'h-feed', guard(() => feed.length ? `<div class="stack" style="gap:10px">${feed.slice(0, 2).map(feedPost).join('')}</div>` : stateBox('megaphone', 'No updates yet', 'Campus and organization posts appear here.'), () => '<span class="sk" style="height:150px;border-radius:20px"></span>'),
        feed.length ? `<button type="button" class="link" data-go="s-feed">See all ${I('chev', 'xs')}</button>` : '')}
      </div></div>`;
  }
  const orgTrail = o => { const s = memberState(o.id); return s === 'approved' ? pill('Member', 'ok') : s === 'pending' ? pill('Applied', 'warn') : !o.open ? pill('Not recruiting', 'muted') : ''; };
  function sOrgs() {
    const os = E() ? [] : D.orgs;
    return `${tabBar('Organizations', bellBtn())}<p class="subtitle">Find an organization and apply to join.</p>
    ${searchBox('sorgs', 'Search name, code or interest', 'Search organizations')}
    ${chips('sorgs', [['all', 'All', os.length], ['open', 'Open to join', os.filter(canApply).length], ['mine', 'My organizations', joined().length]], S.ui.sorgs.f)}
    <div id="list" class="stack">${sOrgsList()}</div>`;
  }
  function sOrgsList() {
    return guard(() => {
      const u = S.ui.sorgs;
      const rows = (E() ? [] : D.orgs).filter(o => (u.f === 'all' || (u.f === 'open' ? canApply(o) : memberState(o.id) === 'approved')) && matches(u.q, [o.name, o.code, o.category, o.desc].join(' ')))
        .sort((a, b) => a.name.localeCompare(b.name));
      const list = rows.length
        ? `<p class="list-meta">${plural(rows.length, 'organization')} · A to Z</p>` + group(rows.map(o => row({ lead: orgAv(o), title: esc(o.name), meta: `${esc(o.category)} · ${plural(o.members, 'member')}`, trail: orgTrail(o), attrs: `data-go="s-org" data-id="${o.id}"` })).join(''))
        : stateBox('search', E() ? 'No organizations yet' : 'No organizations match', u.q ? `Nothing matches “${esc(u.q)}” in this view.` : E() ? 'Published organizations appear here.' : 'Nothing is in this view yet.',
          (u.q || u.f !== 'all') ? '<button type="button" class="btn secondary" data-act="reset-filters" data-k="sorgs">Clear search and filter</button>' : '');
      return list + group(row({ lead: tile('plus', 'blue'), title: 'Start a new organization', meta: 'Send a request to the Coordinator. If approved, you become its President.', attrs: 'data-go="s-new-org"' }));
    });
  }
  function sOrg(p) {
    const o = org(p.id); if (!o) return unavailable('Organization', 'organization');
    const s = memberState(o.id), you = { approved: 'Member', pending: 'Applied' }[s] || 'Not joined';
    return `${detailBar('Organization')}
    <section class="org-head glass" aria-labelledby="org-name"><div class="org-banner" style="--c:linear-gradient(135deg, ${o.color}, #8B5CF6)" aria-hidden="true"></div>
      <div class="id-top">${orgAv(o, 'xl')}<div class="id-text"><h2 id="org-name">${esc(o.name)}</h2><p>${o.code} · ${esc(o.category)}</p></div></div>
      <div class="org-body"><dl class="facts three"><div class="fact"><dt>Members</dt><dd>${o.members}</dd></div><div class="fact"><dt>Recruiting</dt><dd>${o.open ? 'Open' : 'Closed'}</dd></div><div class="fact"><dt>You</dt><dd>${you}</dd></div></dl></div>
    </section>
    ${sec('About', 'h-about', `<p class="prose glass">${esc(o.desc)}</p>`)}
    ${sec('Next activity', 'h-next', o.next ? eventCard(o, 'data-act="legacy" data-v="Events screen"') : '<p class="prose glass">No upcoming activities are published.</p>')}
    ${s === 'approved' ? sec('Membership', 'h-mem', group(
      row({ lead: tile('message', 'violet'), title: 'Organization chat', meta: 'Group conversation with all members', attrs: `data-go="chat" data-id="${o.id}"` }) +
      row({ lead: tile('megaphone', 'orange'), title: 'Posts and announcements', attrs: 'data-act="legacy" data-v="organization posts"' }))) : ''}`;
  }
  function sOrgBar(p) {
    const o = org(p.id); if (!o || !loaded()) return '';
    const s = memberState(o.id), r = latestReq(o.id);
    const bar = (note, btns) => `<div class="actionbar">${note ? `<p class="bar-note">${note}</p>` : ''}<div class="actionbar-in">${btns}</div></div>`;
    if (s === 'approved') return bar('', `<button type="button" class="btn primary" data-go="chat" data-id="${o.id}">${I('message', 'sm')}Open organization chat</button>`);
    if (s === 'pending') return bar(`Applied ${fmtMD(r.date)} · waiting for the President`, `<button type="button" class="btn secondary" data-go="s-request" data-id="${r.id}">View application</button>`);
    if (!o.open) return bar('Recruitment is closed for this term.', '<button type="button" class="btn primary" disabled>Not accepting members</button>');
    return bar(s === 'denied' ? 'Your last application wasn’t approved. You can apply again.' : '', `<button type="button" class="btn primary" data-go="s-join" data-id="${o.id}">${I('user-check', 'sm')}${s === 'denied' ? 'Apply again' : 'Apply to join'}</button>`);
  }
  function sJoin(p) {
    const o = org(p.id); if (!o) return unavailable('Apply to join', 'organization');
    if (!canApply(o)) {
      const s = memberState(o.id);
      return detailBar('Apply to join') + stateBox('info', 'You can’t apply right now', s === 'approved' ? 'You’re already a member.' : s === 'pending' ? 'Your application is waiting for a decision.' : 'This organization isn’t accepting members.', '<button type="button" class="btn secondary" data-act="back">Back</button>');
    }
    const F = D.joinForm;
    return `${detailBar('Apply to join', '', esc(o.name))}
    <section class="card glass"><div class="id-top">${orgAv(o, 'lg')}<div class="id-text"><h2>${esc(o.name)}</h2><p>Membership Application · version 3</p></div></div>
      <p class="note info">${I('info', 'sm')}<span>Your answers and file go to the President of ${o.code}. You’re notified when they decide.</span></p></section>
    <form class="stack" data-form="join" data-id="${o.id}" novalidate>
      <div class="card glass">
        <div class="field"><label for="j-why">${esc(F.questions[0])} <span class="req">Required</span></label><textarea id="j-why" class="input" rows="4" maxlength="300" placeholder="A sentence or two is enough" aria-describedby="j-why-count j-why-err"></textarea>
          <div class="field-foot"><span class="hint"></span><span class="hint" id="j-why-count">0/300</span></div><p class="err" id="j-why-err" hidden>${I('alert', 'sm')}<span>Tell the President why you want to join.</span></p></div>
        <div class="field"><span class="lbl" id="j-int-l">Areas of interest <span class="opt-t">Optional · choose any</span></span><div class="chips wrap" role="group" aria-labelledby="j-int-l">${F.interests.map(x => `<button type="button" class="chip no-n" data-act="toggle" aria-pressed="false">${esc(x)}</button>`).join('')}</div></div>
        <fieldset class="radios" aria-describedby="j-att-err"><legend>Can you attend Wednesday meetings? <span class="req">Required</span></legend>${F.attend.map(x => `<label class="radio"><input type="radio" name="attend" value="${esc(x)}"><span>${esc(x)}</span></label>`).join('')}</fieldset>
        <p class="err" id="j-att-err" hidden>${I('alert', 'sm')}<span>Choose an answer.</span></p>
      </div>
      ${sec('Attachment', 'h-att', group(uplRow('j-cor', 'Certificate of Registration', 'PDF or photo · Required'), 'upl') + `<p class="err block" id="j-cor-err" hidden>${I('alert', 'sm')}<span>Attach your Certificate of Registration.</span></p>`)}
      <button type="submit" class="btn primary block">${I('send', 'sm')}Submit application</button>
      <p class="fine center">You can’t edit answers after sending. The President can send it back for changes.</p>
    </form>`;
  }
  function sApps() {
    const r = sReqs(), c = s => r.filter(x => x.status === s).length;
    return `${tabBar('Requests', bellBtn())}<p class="subtitle">Your membership applications and new-organization requests.</p>
    ${group(row({ lead: tile('plus', 'blue'), title: 'Start a new organization', meta: 'Send a request to the Coordinator. If approved, you become its President.', attrs: 'data-go="s-new-org"' }))}
    ${chips('sapps', [['all', 'All', r.length], ['pending', 'Pending', c('pending')], ['approved', 'Approved', c('approved')], ['denied', 'Denied', c('denied')]], S.ui.sapps.f)}
    <div id="list" class="stack">${sAppsList()}</div>`;
  }
  function sAppsList() {
    return guard(() => {
      const f = S.ui.sapps.f, rows = sReqs().filter(x => f === 'all' || x.status === f).sort((a, b) => b.date.localeCompare(a.date));
      if (!rows.length) return stateBox('inbox', f === 'all' ? 'No applications yet' : 'Nothing in this view', f === 'all' ? 'Apply to an organization from Orgs, or request a new one.' : 'Try another filter.',
        f === 'all' ? '<button type="button" class="btn primary" data-tab="s-orgs">Explore organizations</button>' : '<button type="button" class="btn secondary" data-act="reset-filters" data-k="sapps">Show all</button>');
      return group(rows.map(r => {
        const o = r.kind === 'membership' ? org(r.org) : null;
        const when = r.status === 'pending' ? `Sent ${fmtMD(r.date)}` : `Decided ${fmtMD(r.decided || r.date)}`;
        return row({ lead: o ? orgAv(o) : tile('flag', 'orange'), title: esc(o ? o.name : r.name), meta: `${o ? 'Membership' : 'New organization'} · ${when}`, trail: pill(...RSTAT[r.status]), attrs: `data-go="s-request" data-id="${r.id}"` });
      }).join(''));
    });
  }
  function sRequest(p) {
    const r = reqById(p.id); if (!r) return unavailable('Application', 'request');
    const isOrg = r.kind === 'organization', o = isOrg ? null : org(r.org), st = r.status;
    const list = isOrg ? [
      step('', 'check', 'Request sent', `${fmt(r.date)} · name, description and 5 documents`),
      st === 'pending' ? step('now', 'clock', 'Coordinator review', 'Waiting for the Coordinator’s decision.') : st === 'approved' ? step('', 'check', 'Approved by the Coordinator', fmt(r.decided)) : step('bad', 'x', 'Not approved', fmt(r.decided || r.date)),
      st === 'approved' ? step('', 'check', 'You’re the President', 'Open the President workspace from Profile.') : step('todo', 'shield', 'You become its President', 'The organization is created and the President workspace opens from your Profile.')
    ] : [
      step('', 'check', 'Application sent', `${fmt(r.date)} · Membership Application`),
      st === 'pending' ? step('now', 'clock', `${esc(o.code)} President review`, 'Waiting for the President’s decision.') : st === 'approved' ? step('', 'check', 'Approved by the President', fmt(r.decided)) : step('bad', 'x', 'Not approved', fmt(r.decided)),
      st === 'approved' ? step('', 'check', 'You’re a member', 'The organization chat and activities are open to you.') : step('todo', 'users', 'You become a member', 'The organization chat and activities open to you.')
    ];
    const action = isOrg
      ? (st === 'denied' ? `<button type="button" class="btn primary block" data-act="resubmit" data-id="${r.id}">${I('pen', 'sm')}Edit and resubmit</button>` : st === 'approved' ? '<button type="button" class="btn primary block" data-act="switch-role" data-v="president">Open President workspace</button>' : '')
      : `<button type="button" class="btn secondary block" data-go="s-org" data-id="${o.id}">${I('building', 'sm')}View organization</button>`;
    return `${detailBar(isOrg ? 'Organization request' : 'Membership application')}
    <section class="card glass" aria-labelledby="rq-h"><div class="id-top">${o ? orgAv(o, 'lg') : tile('flag', 'orange')}<div class="id-text"><h2 id="rq-h">${esc(o ? o.name : r.name)}</h2><p>${isOrg ? 'New organization request' : 'Membership application'}</p></div></div>
      <div class="sum-meta">${pill(...RSTAT[st])}<span>${I('clock', 'xs')}Sent ${fmt(r.date)}</span></div></section>
    ${st === 'denied' && r.reason ? `<p class="note warn">${I('alert', 'sm')}<span><b>Reason:</b> ${esc(r.reason)}</span></p>` : ''}
    ${sec('Progress', 'h-prog', steps(list))}
    ${isOrg ? sec('Details', 'h-det', `<dl class="kv glass"><div><dt>Name</dt><dd>${esc(r.name)}</dd></div></dl><p class="prose glass">${esc(r.desc)}</p>`)
      + sec('Documents', 'h-docs', group(D.orgDocs.map(t => row({ lead: tile('file', 'violet'), title: esc(t), meta: 'Uploaded', attrs: 'data-act="legacy" data-v="document viewer"' })).join('')), `<span class="sec-meta">${D.orgDocs.length}</span>`) : ''}
    ${action}`;
  }
  function sNewOrg() {
    const pf = S.prefill || {};
    const n = pf.id ? D.orgDocs.length : 0;
    return `${detailBar(pf.id ? 'Resubmit request' : 'New organization')}
    <p class="subtitle">Request a new campus organization. The Coordinator reviews it. If approved, you become its President.</p>
    <section class="card glass" aria-label="How it works"><ol class="steps">
      ${step('now', 'pen', 'You send the details', 'Name, description and five required documents')}
      ${step('todo', 'inbox', 'The Coordinator reviews', 'You’re notified of the decision in Requests')}
      ${step('todo', 'shield', 'You become its President', 'The President workspace opens from your Profile')}</ol></section>
    <form class="stack" data-form="neworg" novalidate>
      <div class="card glass">
        <div class="field"><label for="no-name">Organization name <span class="req">Required</span></label><input id="no-name" class="input" maxlength="80" value="${esc(pf.name || '')}" placeholder="e.g. Robotics and Automation Club" autocomplete="off" aria-describedby="no-name-err"><p id="no-name-err" class="err" hidden>${I('alert', 'sm')}<span>Enter the organization’s name.</span></p></div>
        <div class="field"><label for="no-desc">Description <span class="req">Required</span></label><textarea id="no-desc" class="input" rows="4" maxlength="500" placeholder="What it does and who it’s for" aria-describedby="no-count no-desc-err">${esc(pf.desc || '')}</textarea>
          <div class="field-foot"><span class="hint">Shown on the organization’s profile.</span><span class="hint" id="no-count">${(pf.desc || '').length}/500</span></div><p id="no-desc-err" class="err" hidden>${I('alert', 'sm')}<span>Describe the organization.</span></p></div>
      </div>
      ${sec('Required documents', 'h-rd', group(D.orgDocs.map((t, i) => uplRow('nd-' + i, t, 'PDF · Required', !!pf.id)).join(''), 'upl') + `<p class="err block" id="nd-err" hidden>${I('alert', 'sm')}<span></span></p>`, `<span class="sec-meta" id="nd-count">${n} of ${D.orgDocs.length} attached</span>`)}
      <button type="submit" class="btn primary block" id="no-submit">${I('send', 'sm')}Send to Coordinator</button>
      <p class="fine center">Files upload when you send. If one fails, you can retry without losing the others.</p>
    </form>`;
  }
  function sFeed() {
    const u = S.ui.feed, list = (E() ? [] : D.feed).filter(p => u.f === 'all' || (u.f === 'campus' ? p.src === 'campus' : p.src !== 'campus'));
    return `${detailBar('Campus feed')}${chips('feed', [['all', 'All'], ['campus', 'Campus'], ['orgs', 'Organizations']], u.f, false)}
    <div class="stack" style="gap:10px">${guard(() => list.length ? list.map(feedPost).join('') : stateBox('megaphone', 'No posts here yet', 'Campus and organization posts appear here.'))}</div>`;
  }
  function sProfile() {
    const m = D.me.student, j = joined();
    return `${tabBar('Profile')}
    <section class="idcard glass profile-card" aria-labelledby="me-name"><div class="id-top">${personAv(m.name, 'xl')}<div class="id-text"><h2 id="me-name">${esc(m.name)}</h2><p>${m.sid} · ${esc(m.program)}</p><div class="role">${pill('Student', 'violet', false)}</div></div></div>
      <button type="button" class="btn secondary sm" data-act="legacy" data-v="profile editor">${I('pen', 'sm')}Edit profile</button></section>
    ${sec('My organizations', 'h-my', guard(() => j.length ? group(j.map(o => row({ lead: orgAv(o), title: esc(o.name), meta: 'Member', attrs: `data-go="s-org" data-id="${o.id}"` })).join(''))
      : stateBox('users', 'No memberships yet', 'Organizations you join appear here.', '<button type="button" class="btn secondary" data-tab="s-orgs">Explore organizations</button>')), loaded() && j.length ? `<span class="sec-meta">${j.length}</span>` : '')}
    ${sec('Activity', 'h-act', group(
      row({ lead: tile('inbox', 'violet'), title: 'Requests', meta: 'Membership applications and organization requests', attrs: 'data-tab="s-apps"' }) +
      row({ lead: tile('megaphone', 'orange'), title: 'Campus feed', meta: 'Campus and organization posts', attrs: 'data-go="s-feed"' })))}
    ${sec('Account & app', 'h-acc', group(
      row({ lead: tile('id-card', 'slate'), title: 'Account security', meta: 'Student ID, QR code and saved posts', attrs: 'data-act="legacy" data-v="Account Security settings"' }) +
      row({ lead: tile('sliders', 'slate'), title: 'Settings', attrs: 'data-act="legacy" data-v="Settings screen"' }) +
      row({ lead: tile('help', 'slate'), title: 'Help & support', meta: 'Includes Ask Univia', attrs: 'data-act="legacy" data-v="Help & Support screen"' }) +
      row({ lead: tile('info', 'slate'), title: 'About Univia', attrs: 'data-act="legacy" data-v="About screen"' })))}
    ${group(row({ lead: tile('logout', 'rose'), title: '<span class="danger-text">Sign out</span>', attrs: 'data-act="signout"', chev: false }))}`;
  }

  /* ================= PRESIDENT ================= */
  const ASTAT = { pending: ['Pending', 'warn'], revision: ['Needs changes', 'violet'], approved: ['Approved', 'ok'], rejected: ['Rejected', 'bad'] };
  function pHome() {
    const o = myOrg(), rn = D.renewal, up = rn.items.filter(x => x[1]).length;
    const pend = apps().filter(a => a.status === 'pending'), toSign = docs().filter(d => docState(d) === 'sign');
    const oldest = pend.length ? Math.max(...pend.map(a => daysAgo(a.date))) : 0;
    const live = loaded() && !E();
    const qs = live ? [
      pend.length && { t: 'Membership applications', tr: `<span class="count">${pend.length}</span>`, ic: 'user-check', tone: 'green', m: waitMeta(oldest), a: 'data-tab="p-apps" data-f="pending"' },
      toSign.length && { t: 'Documents to sign', tr: `<span class="count">${toSign.length}</span>`, ic: 'pen', tone: 'violet', m: `<span class="clamp">${toSign.map(d => esc(d.title)).join(', ')}</span>`, a: toSign.length === 1 ? `data-go="document" data-id="${toSign[0].id}"` : 'data-tab="p-docs" data-f="me"' },
      !rn.submitted && { t: 'Renewal packet', tr: pill(`${up} of 6`, 'warn'), ic: 'refresh', tone: 'orange', m: `Due ${rn.due}`, a: 'data-go="p-renewal"' }
    ].filter(Boolean) : [];
    const parts = live ? [pend.length && `<strong>${plural(pend.length, 'application')}</strong>`, toSign.length && `<strong>${plural(toSign.length, 'signature')}</strong>`, !rn.submitted && 'your renewal packet'].filter(Boolean) : [];
    const sum = sumOr(parts.length ? `Waiting for you: ${listJoin(parts)}.` : 'Nothing needs you right now.');
    const top = homeTop(`President · ${o.code}`);
    const tools = sec('Tools', 'h-tools', toolGrid([['legacy:posts and announcements', 'Posts', 'megaphone', 'orange'], ['legacy:Events screen', 'Activities', 'calendar', 'rose'], ['legacy:membership form builder', 'Membership form', 'clipboard', 'violet'],
      ['legacy:organization profile', 'Organization profile', 'sliders', 'blue'], ['legacy:organization folders', 'Folders', 'folder', 'green'], ['role:student', 'Student Home', 'home', 'violet']]));
    if (S.data === 'error') return `${top}<div class="home-grid"><div class="col">${hero(sum)}${errorState()}</div><div class="col">${tools}</div></div>`;
    const act = guard(() => qs.length ? group(qs.map(q => row({ lead: tile(q.ic, q.tone), title: q.t, meta: q.m, trail: q.tr, attrs: q.a })).join(''))
      : stateBox('check-circle', 'You’re all caught up', 'New applications, signature requests and renewal reminders appear here.'), () => skRows(3));
    const metrics = S.data === 'loading' ? `<div class="metrics">${'<span class="sk sk-metric"></span>'.repeat(4)}</div>` : `<div class="metrics">${[
      { l: 'Members', v: E() ? 0 : o.members, s: 'Approved members', ic: 'users', tone: 'violet', a: 'data-act="legacy" data-v="member list"' },
      { l: 'Officers', v: officers().length, s: 'AY 2026–2027', ic: 'id-card', tone: 'blue', a: 'data-tab="p-officers"' },
      { l: 'Pending applications', v: pend.length, s: pend.length ? (oldest >= 7 ? `Oldest waiting ${oldest} days` : 'None older than a week') : 'None waiting', ic: 'inbox', tone: 'orange', a: 'data-tab="p-apps" data-f="pending"' },
      { l: 'Renewal', v: `${E() ? 0 : up}/6`, s: rn.submitted ? 'Submitted' : `Due ${rn.due.replace(', 2026', '')}`, ic: 'refresh', tone: 'green', a: 'data-go="p-renewal"' }
    ].map(metric).join('')}</div>`;
    return `${top}<div class="home-grid"><div class="col">${hero(sum)}
      ${sec('Needs your action', 'h-act', act)}</div>
      <div class="col">${sec('Overview', 'h-ov', metrics)}${tools}</div></div>`;
  }
  function pApps() {
    const a = apps(), c = s => a.filter(x => x.status === s).length;
    return `${tabBar('Requests', bellBtn())}<p class="subtitle">Membership applications from students who want to join ${esc(myOrg().name)}.</p>
    ${searchBox('papps', 'Search name, school ID or email', 'Search applications')}
    ${chips('papps', [['pending', 'Pending', c('pending')], ['revision', 'Needs changes', c('revision')], ['approved', 'Approved', c('approved')], ['rejected', 'Rejected', c('rejected')], ['all', 'All', a.length]], S.ui.papps.f)}
    <div id="list" class="stack">${pAppsList()}</div>
    ${loaded() ? group(row({ lead: tile('clipboard', 'slate'), title: 'Membership form', meta: 'Questions and files applicants see', attrs: 'data-act="legacy" data-v="membership form builder"' })) : ''}`;
  }
  function pAppsList() {
    return guard(() => {
      const u = S.ui.papps;
      const rows = apps().filter(a => (u.f === 'all' || a.status === u.f) && matches(u.q, `${a.name} ${a.sid} ${a.program} bal_${a.sid}`))
        .sort((x, y) => u.f === 'pending' ? x.date.localeCompare(y.date) : y.date.localeCompare(x.date));
      if (!rows.length) return stateBox('user-check', u.q || u.f !== 'pending' ? 'Nothing in this view' : 'No applications waiting', u.q ? `Nothing matches “${esc(u.q)}”.` : 'New membership applications appear here.',
        (u.q || u.f !== 'pending') ? '<button type="button" class="btn secondary" data-act="reset-filters" data-k="papps">Show pending</button>' : '');
      return `<p class="list-meta">${plural(rows.length, 'application')}${u.f === 'pending' ? ' · oldest first' : ''}</p>` + group(rows.map(a => {
        const n = daysAgo(a.date), t = u.f === 'all' ? pill(...ASTAT[a.status]) : '';
        const when = a.status === 'pending' && n >= 7 ? `<span class="meta-item aged">${I('clock', 'xs')}Waiting ${n} days</span>` : `<span class="meta-item">Applied ${ago(a.date)}</span>`;
        return row({ lead: personAv(a.name), title: esc(a.name), meta: `<span>${a.sid} · ${esc(a.program)}</span><span class="meta-line">${when}</span>`, trail: t, cls: below(t), attrs: `data-go="p-application" data-id="${a.id}"` });
      }).join(''));
    });
  }
  function pApplication(p) {
    const a = appById(p.id); if (!a) return unavailable('Application', 'application');
    const st = a.status, first = esc(a.name.split(' ')[0]);
    const list = [step('', 'check', 'Application sent', `${fmt(a.date)} · Membership Application · version 3`),
      st === 'pending' ? step('now', 'clock', 'Your review', 'Approve, reject or ask for changes below.')
        : st === 'revision' ? step('warn', 'pen', 'Sent back for changes', `Waiting for ${first} to resubmit.`)
        : st === 'approved' ? step('', 'check', 'Approved', 'By you') : step('bad', 'x', 'Rejected', 'By you'),
      st === 'approved' ? step('', 'check', 'Member', `${first} can use the members chat and activities.`) : step('todo', 'users', 'Becomes a member', 'After your approval. This form doesn’t need the Coordinator.')];
    return `${detailBar('Application')}
    <section class="card glass" aria-labelledby="ap-h"><div class="id-top">${personAv(a.name, 'lg')}<div class="id-text"><h2 id="ap-h">${esc(a.name)}</h2><p>${a.sid} · ${esc(a.program)}</p></div></div>
      <div class="sum-meta">${pill(...ASTAT[st])}<span>${I('clock', 'xs')}Applied ${fmt(a.date)}</span></div></section>
    ${a.reason ? `<p class="note ${st === 'rejected' ? 'warn' : 'info'}">${I(st === 'rejected' ? 'alert' : 'info', 'sm')}<span><b>${st === 'rejected' ? 'Reason' : 'Requested changes'}:</b> ${esc(a.reason)}</span></p>` : ''}
    ${sec('Progress', 'h-prog', steps(list))}
    ${sec('Answers', 'h-ans', `<dl class="qa glass">${a.answers.map(([q, v]) => `<div><dt>${esc(q)}</dt><dd>${esc(v)}</dd></div>`).join('')}</dl>`)}
    ${sec('Attachments', 'h-att', a.files.length ? group(a.files.map(([n, s]) => row({ lead: tile('paperclip', 'slate'), title: esc(n), meta: s, attrs: 'data-act="legacy" data-v="attachment viewer"' })).join(''))
      : `<p class="note warn">${I('alert', 'sm')}<span>No files attached. The form requires a Certificate of Registration.</span></p>`)}
    <button type="button" class="btn secondary block" data-act="msg-applicant" data-id="${a.id}">${I('message', 'sm')}Message applicant</button>
    <p class="fine center">Messages go to the student’s private notifications.</p>`;
  }
  const pAppBar = p => { const a = appById(p.id); return a && a.status === 'pending' && loaded() ? `<div class="actionbar"><div class="actionbar-in" role="group" aria-label="Decision"><button type="button" class="btn danger" data-act="app-decide" data-kind="reject">Reject</button><button type="button" class="btn secondary" data-act="app-decide" data-kind="revise">Request changes</button><button type="button" class="btn primary" data-act="app-decide" data-kind="approve">${I('check', 'sm')}Approve</button></div></div>` : ''; };
  const DFILT = { all: () => true, me: d => needsMe(d), progress: d => ['inreview', 'progress', 'changes'].includes(docState(d)), done: d => ['signed', 'reviewed', 'file'].includes(docState(d)) };
  const docRow = d => { const s = docPill(d); return row({ lead: tile('file', 'violet'), title: esc(d.title), meta: `${esc(d.kind)} · Updated ${esc(d.updated)}`, trail: s, cls: below(s), attrs: `data-go="document" data-id="${d.id}"` }); };
  function renewalCard() {
    const rn = D.renewal, up = rn.items.filter(x => x[1]).length;
    return `<section class="card glass" aria-labelledby="rn-h"><div class="id-top">${tile('refresh', 'orange')}<div class="id-text"><h2 id="rn-h">AY 2026–2027 renewal</h2><p>${rn.submitted ? 'Submitted · waiting for the Coordinator' : `${up} of 6 uploaded · due ${rn.due}`}</p></div></div>
      <div class="segbar" role="img" aria-label="${up} of 6 requirements uploaded">${rn.items.map(x => `<span class="${x[1] ? 'on' : ''}"></span>`).join('')}</div>
      <button type="button" class="btn secondary block" data-go="p-renewal">Open renewal packet</button></section>`;
  }
  function pDocs() {
    const ds = docs(), c = f => ds.filter(DFILT[f]).length;
    return `${tabBar('Documents', `<button type="button" class="btn sm primary" data-act="legacy" data-v="upload and signature request screen">${I('plus', 'sm')}Upload</button>${bellBtn()}`)}
    <p class="subtitle">Files, signature requests and the renewal packet.</p>
    ${loaded() && !E() ? renewalCard() : ''}
    ${searchBox('pdocs', 'Search documents', 'Search documents')}
    ${chips('pdocs', [['all', 'All', ds.length], ['me', 'Needs you', c('me')], ['progress', 'In progress', c('progress')], ['done', 'Completed', c('done')]], S.ui.pdocs.f)}
    <div id="list" class="stack">${pDocsList()}</div>`;
  }
  function pDocsList() {
    return guard(() => {
      const u = S.ui.pdocs, rows = docs().filter(d => DFILT[u.f](d) && matches(u.q, `${d.title} ${d.file} ${d.kind}`));
      return (rows.length ? group(rows.map(docRow).join('')) : stateBox('file', E() ? 'No documents yet' : 'No documents match', E() ? 'Uploaded files and signature requests appear here.' : 'Try another filter or search.',
        (u.q || u.f !== 'all') ? '<button type="button" class="btn secondary" data-act="reset-filters" data-k="pdocs">Show all documents</button>' : ''))
        + group(row({ lead: tile('folder', 'slate'), title: 'Organization folders', meta: 'Browse every uploaded file', attrs: 'data-act="legacy" data-v="organization folders"' }));
    });
  }
  function pRenewal() {
    const rn = D.renewal, up = rn.items.filter(x => x[1]).length, sd = docs().filter(d => d.kind === 'Renewal');
    const unsigned = sd.filter(d => d.signers.some(x => x.state !== 'signed'));
    const ready = up === 6 && !unsigned.length;
    const why = [up < 6 && `upload ${plural(6 - up, 'requirement')}`, unsigned.length && `collect signatures on ${plural(unsigned.length, 'document')}`].filter(Boolean);
    return `${detailBar('Renewal packet', '', `AY 2026–2027 · due ${rn.due}`)}
    ${guard(() => E() ? stateBox('refresh', 'No renewal is open', 'The Coordinator opens renewals for each academic year.') : `<section class="card glass" aria-labelledby="rn-h"><div class="id-top">${orgAv(myOrg(), 'lg')}<div class="id-text"><h2 id="rn-h">${esc(myOrg().name)}</h2><p>Renewing for AY 2026–2027</p></div></div>
      <div class="sum-meta">${rn.submitted ? pill('Submitted', 'ok') : pill('Not submitted', 'warn')}<span>${I('calendar', 'xs')}Due ${rn.due}</span></div>
      <div class="progress"><div class="progress-hd"><span>Requirements uploaded</span><b>${up} of 6</b></div><div class="segbar" role="img" aria-label="${up} of 6 requirements uploaded">${rn.items.map(x => `<span class="${x[1] ? 'on' : ''}"></span>`).join('')}</div></div></section>
    ${sec('Requirements', 'h-req', group(rn.items.map(([t, ok], i) => ok
      ? row({ lead: tile('check', 'green'), title: esc(t), meta: 'Uploaded', attrs: 'data-act="legacy" data-v="file preview"' })
      : row({ lead: `<span class="tile tone-slate lead" aria-hidden="true">${I('circle-dashed')}</span>`, title: esc(t), meta: 'Not uploaded yet', trail: rn.submitted ? '' : `<button type="button" class="btn sm secondary" data-act="rn-upload" data-v="${i}" aria-label="Upload ${esc(t)}">${I('plus', 'sm')}Upload</button>` })).join(''), 'upl'))}
    ${sec('Organization signatures', 'h-sig', group(sd.map(docRow).join('')), `<span class="sec-meta">${sd.length - unsigned.length} of ${sd.length} complete</span>`)}
    ${rn.submitted ? `<p class="note info">${I('info', 'sm')}<span>Submitted. The Coordinator reviews the packet and can ask for a revision.</span></p>`
      : `${ready ? '' : `<p class="note warn">${I('alert', 'sm')}<span>Before submitting, ${listJoin(why)}.</span></p>`}<button type="button" class="btn primary block" data-act="rn-submit"${ready ? '' : ' disabled'}>${I('send', 'sm')}Submit renewal</button>`}
    <p class="fine">Submitting needs all six files and every requested organization signature. Signatures can be added in any order.</p>`)}`;
  }
  function pOfficers() {
    const os = officers(), self = me().name;
    return `${tabBar('Officers', `<button type="button" class="btn sm primary" data-act="assign"${loaded() && !E() ? '' : ' disabled'}>${I('plus', 'sm')}Assign</button>${bellBtn()}`)}
    <p class="subtitle">AY 2026–2027 council of ${esc(myOrg().name)}.</p>
    ${guard(() => `${sec('Current officers', 'h-cur', os.length ? group(os.map(x => row({ lead: personAv(x.name), title: esc(x.name) + (x.name === self ? ' <span class="muted">(You)</span>' : ''), meta: `${esc(x.pos)} · since ${esc(x.since)}`,
        attrs: x.pos === 'President' ? '' : `data-act="officer-menu" data-v="${esc(x.name)}"` })).join('')) : stateBox('users', 'No officers yet', 'Assign approved members to positions.'), os.length ? `<span class="sec-meta">${os.length}</span>` : '')}
    <p class="fine">The Coordinator assigns the President. Officers must be approved members. Ending a term removes access to officer documents and the officers chat.</p>
    ${E() ? '' : sec('Change history', 'h-hist', group(D.officerHistory.map(([d, t]) => row({ lead: tile('clock', 'slate'), title: esc(t), meta: esc(d) })).join('')))}`)}`;
  }
  function pProfile() {
    const m = D.me.president;
    return `${detailBar('My profile')}
    <section class="idcard glass profile-card" aria-labelledby="me-name"><div class="id-top">${personAv(m.name, 'xl')}<div class="id-text"><h2 id="me-name">${esc(m.name)}</h2><p>${m.sid} · ${esc(m.email)}</p><div class="role">${pill('President', 'violet', false)} ${pill(myOrg().code, 'outline', false)}</div></div></div>
      <button type="button" class="btn secondary sm" data-act="legacy" data-v="profile editor">${I('pen', 'sm')}Edit profile</button></section>
    ${sec('Workspace', 'h-ws', group(
      row({ lead: tile('building', 'violet'), title: 'Switch workspace', meta: `${myOrg().name} · President`, attrs: 'data-act="switch"' }) +
      row({ lead: tile('home', 'blue'), title: 'Student Home', meta: 'Your own memberships and applications', attrs: 'data-act="switch-role" data-v="student"' }) +
      row({ lead: tile('sliders', 'green'), title: 'Organization profile', meta: 'Name, logo, cover photo and posts', attrs: 'data-act="legacy" data-v="organization profile"' })))}
    ${accountSec()}`;
  }
  const accountSec = () => `${sec('Account & app', 'h-acc', group(
      row({ lead: tile('bell', 'slate'), title: 'Notification preferences', attrs: 'data-act="legacy" data-v="Android notification settings"' }) +
      row({ lead: tile('sliders', 'slate'), title: 'App settings', attrs: 'data-act="legacy" data-v="Settings screen"' }) +
      row({ lead: tile('help', 'slate'), title: 'Help & support', attrs: 'data-act="legacy" data-v="Help & Support screen"' })))}
    ${group(row({ lead: tile('logout', 'rose'), title: '<span class="danger-text">Sign out</span>', attrs: 'data-act="signout"', chev: false }))}`;

  /* ================= OFFICER ================= */
  const dueText = t => { const n = daysTo(t.due); return n < 0 ? `${t.due} (overdue)` : n === 0 ? 'today' : n === 1 ? 'tomorrow' : t.due.replace(' ', ' '); };
  const resultText = t => { const e = entryFor(t); return t.type === 'sign' ? `You signed on ${esc(e.at)}.` : `You ${e.state === 'approved' ? 'approved' : 'requested changes'} on ${esc(e.at)}${e.remarks ? `: “${esc(e.remarks)}”` : '.'}`; };
  function taskRow(t) {
    const d = docById(t.doc), done = taskDone(t), e = entryFor(t), n = daysTo(t.due), blocked = !done && taskBlocked(t);
    const trail = done ? pill(e.state === 'changes' ? 'Changes sent' : t.type === 'review' ? 'Reviewed' : 'Signed', e.state === 'changes' ? 'bad' : 'ok')
      : blocked ? pill('After reviews', 'warn') : n <= 1 ? pill(n < 0 ? 'Overdue' : n === 0 ? 'Due today' : 'Due tomorrow', n < 0 ? 'bad' : 'warn') : pill(`Due ${t.due}`, 'outline');
    return row({ lead: done ? tile('check', 'green') : t.type === 'sign' ? tile('pen', 'violet') : tile('clipboard', 'blue'), title: esc(d.title), meta: `${t.type === 'sign' ? 'Sign' : 'Review'} · From ${esc(t.from.split(',')[0])}`, trail, cls: below(trail), attrs: `data-go="o-task" data-id="${t.id}"` });
  }
  function oHome() {
    const td = tasks().filter(t => !taskDone(t)).sort((a, b) => daysTo(a.due) - daysTo(b.due)), dn = tasks().filter(taskDone), pos = officerSelf();
    const sum = sumOr(td.length ? `<strong>${plural(td.length, 'task')}</strong> ${td.length === 1 ? 'needs' : 'need'} you. The nearest is due ${dueText(td[0])}.` : 'You’re all caught up on reviews and signatures.');
    const top = homeTop(`${esc(pos.pos)} · ${myOrg().code}`);
    const tools = sec('Tools', 'h-tools', toolGrid([['tab:o-docs', 'Documents', 'file', 'violet'], ['go:chat:officers', 'Officers chat', 'message', 'blue'], ['role:student', 'Student Home', 'home', 'green']]));
    if (S.data === 'error') return `${top}<div class="home-grid"><div class="col">${hero(sum)}${errorState()}</div><div class="col">${tools}</div></div>`;
    return `${top}<div class="home-grid"><div class="col">${hero(sum)}
      ${sec('Your assignment', 'h-asg', group(row({ lead: orgAv(myOrg()), title: esc(myOrg().name), meta: `${esc(pos.pos)} · AY 2026–2027`, trail: pill('Current', 'ok'), attrs: 'data-tab="o-profile"' })))}
      ${sec('Needs your action', 'h-act', guard(() => td.length ? group(td.map(taskRow).join('')) : stateBox('check-circle', 'You’re all caught up', 'Reviews and signatures assigned to you appear here.'), () => skRows(2)), loaded() && td.length ? `<span class="count">${td.length}</span>` : '')}
      </div><div class="col">${tools}
      ${loaded() && dn.length ? sec('Recent activity', 'h-rec', group(dn.slice(0, 3).map(t => row({ lead: tile('check', 'green'), title: esc(docById(t.doc).title), meta: resultText(t), attrs: `data-go="o-task" data-id="${t.id}"` })).join('')), '<button type="button" class="link" data-tab="o-tasks" data-f="done">All</button>') : ''}
      </div></div>`;
  }
  function oTasks() {
    const ts = tasks(), td = ts.filter(t => !taskDone(t));
    return `${tabBar('My tasks', bellBtn())}<p class="subtitle">Reviews and signatures assigned to you in ${esc(myOrg().code)}.</p>
    ${searchBox('otasks', 'Search tasks', 'Search tasks')}
    ${chips('otasks', [['all', 'All', ts.length], ['sign', 'To sign', td.filter(t => t.type === 'sign').length], ['review', 'For review', td.filter(t => t.type === 'review').length], ['done', 'Done', ts.length - td.length]], S.ui.otasks.f)}
    <div id="list" class="stack">${oTasksList()}</div>`;
  }
  function oTasksList() {
    return guard(() => {
      const u = S.ui.otasks, ts = tasks().filter(t => matches(u.q, `${docById(t.doc).title} ${t.from} ${t.type}`));
      const td = ts.filter(t => !taskDone(t)).sort((a, b) => daysTo(a.due) - daysTo(b.due)), dn = ts.filter(taskDone);
      let html;
      if (u.f === 'all') html = (td.length ? sec('To do', 'h-todo', group(td.map(taskRow).join('')), `<span class="count">${td.length}</span>`) : '') + (dn.length ? sec('Done', 'h-done', group(dn.map(taskRow).join(''))) : '');
      else { const l = u.f === 'done' ? dn : td.filter(t => t.type === u.f); html = l.length ? group(l.map(taskRow).join('')) : ''; }
      return html || stateBox('clipboard', u.q ? 'No tasks match' : 'Nothing here', u.q ? 'Try another search.' : 'Reviews and signatures assigned to you appear here.',
        (u.q || u.f !== 'all') ? '<button type="button" class="btn secondary" data-act="reset-filters" data-k="otasks">Show all tasks</button>' : '');
    });
  }
  function oTask(p) {
    const t = taskById(p.id); if (!t) return unavailable('Task', 'task');
    const d = docById(t.doc), st = dstate(d.id), e = entryFor(t), done = e.state !== 'pending', blocked = !done && taskBlocked(t), tabs = ['Document', 'Signature flow'];
    const sp = done ? pill(t.type === 'review' ? (e.state === 'approved' ? 'Approved' : 'Changes requested') : 'Signed', e.state === 'changes' ? 'bad' : 'ok') : pill(t.type === 'review' ? 'For review' : 'To sign', 'violet');
    const pend = d.reviewers.filter(x => x.state !== 'approved');
    return `${detailBar(t.type === 'review' ? 'Review task' : 'Signing task')}
    <section class="card glass" aria-labelledby="tk-h"><div class="id-top">${tile(t.type === 'review' ? 'clipboard' : 'pen', t.type === 'review' ? 'blue' : 'violet')}<div class="id-text"><h2 id="tk-h">${esc(d.title)}</h2><p>${esc(myOrg().code)} · AY 2026–2027 · ${esc(officerSelf().pos)}</p></div></div>
      <div class="sum-meta">${sp}<span>${I('calendar', 'xs')}Due ${esc(t.due)}</span><span>${I('user', 'xs')}${esc(t.from)}</span></div>
      <p class="prose" style="padding:0">${esc(t.desc)}</p></section>
    ${done ? `<p class="note info">${I('check-circle', 'sm')}<span>${resultText(t)}</span></p>`
      : blocked ? `<p class="note warn">${I('clock', 'sm')}<span>You can sign after ${listJoin(pend.map(x => `${esc(x.name)} (${esc(x.pos)})`))} ${pend.length === 1 ? 'finishes their review' : 'finish their reviews'}.</span></p>` : ''}
    ${seg('doc-tab', tabs, st.tab, `data-id="${d.id}"`)}
    <div class="stack" role="tabpanel" aria-label="${tabs[st.tab]}">${st.tab === 0 ? viewer(d, st) : flow(d)}</div>`;
  }
  function oTaskBar(p) {
    const t = taskById(p.id); if (!t || !loaded() || taskDone(t)) return '';
    if (t.type === 'review') return `<div class="actionbar"><div class="actionbar-in" role="group" aria-label="Review decision"><button type="button" class="btn danger" data-act="review" data-kind="changes" data-id="${t.id}">Request changes</button><button type="button" class="btn primary" data-act="review" data-kind="approved" data-id="${t.id}">${I('check', 'sm')}Approve</button></div></div>`;
    if (taskBlocked(t)) return `<div class="actionbar"><p class="bar-note">Signing opens after the required reviews.</p><div class="actionbar-in"><button type="button" class="btn primary" disabled>${I('pen', 'sm')}Sign document</button></div></div>`;
    return `<div class="actionbar"><div class="actionbar-in"><button type="button" class="btn primary" data-go="sign" data-id="${t.doc}">${I('pen', 'sm')}Sign document</button></div></div>`;
  }
  function oDocs() {
    const ds = docs(), c = k => ds.filter(d => k === 'all' || d.kind === k).length;
    return `${tabBar('Documents', bellBtn())}<p class="subtitle">${esc(myOrg().name)} files shared with officers.</p>
    ${searchBox('odocs', 'Search documents', 'Search documents')}
    ${chips('odocs', [['all', 'All', c('all')], ['Renewal', 'Renewal', c('Renewal')], ['Activity', 'Activity', c('Activity')], ['Report', 'Reports', c('Report')]], S.ui.odocs.f)}
    <div id="list" class="stack">${oDocsList()}</div>`;
  }
  function oDocsList() {
    return guard(() => {
      const u = S.ui.odocs, rows = docs().filter(d => (u.f === 'all' || d.kind === u.f) && matches(u.q, `${d.title} ${d.file} ${d.kind}`));
      const dn = tasks().filter(taskDone);
      return (rows.length ? group(rows.map(docRow).join('')) : stateBox('file', E() ? 'No documents yet' : 'No documents match', E() ? 'Files shared with officers appear here.' : 'Try another filter or search.',
        (u.q || u.f !== 'all') ? '<button type="button" class="btn secondary" data-act="reset-filters" data-k="odocs">Show all documents</button>' : ''))
        + (dn.length ? sec('Your history', 'h-hist', group(dn.map(t => row({ lead: tile('check', 'green'), title: esc(docById(t.doc).title), meta: resultText(t), attrs: `data-go="o-task" data-id="${t.id}"` })).join(''))) : '');
    });
  }
  function oProfile() {
    const m = D.me.officer, pos = officerSelf();
    return `${tabBar('Profile')}
    <section class="idcard glass profile-card" aria-labelledby="me-name"><div class="id-top">${personAv(m.name, 'xl')}<div class="id-text"><h2 id="me-name">${esc(m.name)}</h2><p>${m.sid} · ${esc(m.email)}</p><div class="role">${pill(pos.pos, 'violet', false)} ${pill(myOrg().code, 'outline', false)}</div></div></div>
      <button type="button" class="btn secondary sm" data-act="legacy" data-v="profile editor">${I('pen', 'sm')}Edit profile</button></section>
    ${sec('Assignment', 'h-asg', `<dl class="kv glass"><div><dt>Organization</dt><dd>${esc(myOrg().name)}</dd></div><div><dt>Position</dt><dd>${esc(pos.pos)}</dd></div><div><dt>Term</dt><dd>AY 2026–2027</dd></div><div><dt>Assigned by</dt><dd>Paolo Cruz, President</dd></div></dl>`)}
    ${sec('Workspace', 'h-ws', group(
      row({ lead: tile('building', 'violet'), title: 'Switch workspace', meta: 'One current officer assignment', attrs: 'data-act="switch"' }) +
      row({ lead: tile('home', 'blue'), title: 'Student Home', meta: 'Your own memberships and applications', attrs: 'data-act="switch-role" data-v="student"' }) +
      row({ lead: tile('clock', 'green'), title: 'Document history', meta: 'Your signatures and reviews', attrs: 'data-tab="o-tasks" data-f="done"' })))}
    ${accountSec()}`;
  }

  /* ================= SHARED: documents, signing, messages, notifications ================= */
  const dstate = id => S.doc[id] || (S.doc[id] = { tab: 0, page: 1, zoom: 100, signPage: 1 });
  const SCRIB = ['M4 30c6-12 12-22 16-14s-5 17 1 15 9-17 15-15-2 13 4 11 8-9 12-7 3 7 9 5 9-7 15-5',
    'M6 26c10-2 14-18 20-14s-8 16-2 15 12-12 18-12-4 10 2 10 10-8 16-6 6 4 12 2',
    'M5 28c4-10 10-18 14-12s-4 14 2 13 8-15 13-13 0 11 6 9 6-8 11-6 5 6 10 4 7-6 12-4'];
  const scribble = i => `<svg viewBox="0 0 110 40"><path d="${SCRIB[i % 3]}" fill="none" stroke="#1d2a6b" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>`;
  function paper(d, st) {
    const w = Math.round((S.layout === 'tablet' ? 300 : 220) * st.zoom / 100), o = myOrg(), pg = st.page;
    const body = pg === 1
      ? `<div class="pp-field"><span>Organization:</span><span>${esc(o.name)}</span></div><div class="pp-field"><span>Acronym:</span><span>${o.code}</span></div><div class="pp-field"><span>Category:</span><span>${esc(d.kind)}</span></div><div class="pp-lines">${'<span></span>'.repeat(5)}</div>`
      : `<div class="pp-lines">${Array.from({ length: 14 }, (_, i) => `<span style="width:${70 + (i * 37) % 30}%"></span>`).join('')}</div>`;
    const here = d.signers.filter(x => (x.page || 1) === pg);
    const sigs = here.length ? `<div class="pp-sigs">${here.map((x, i) => `<div class="pp-sig"><div class="pp-mark">${x.state === 'signed' ? (x.img ? `<img src="${x.img}" alt="">` : scribble(i + d.id.charCodeAt(1))) : ''}</div><div class="ln">${esc(x.pos)}</div></div>`).join('')}</div>` : '';
    return `<div class="paper" style="--pw:${w}px;width:${w}px" aria-hidden="true"><div class="pp-head"><img src="${A}univia-logo.png" alt=""><div><b>${esc(o.name.toUpperCase())}</b><span>BISU Balilihan Campus</span></div></div>
      <div class="pp-title">${esc(d.title.toUpperCase())}</div><div class="pp-sub">Academic Year 2026–2027</div>${body}${sigs}<div class="pp-foot">Page ${pg} of ${d.pages}</div></div>`;
  }
  function viewer(d, st) {
    return `<div class="viewer glass">
      <div class="paper-wrap" tabindex="0" role="img" aria-label="${esc(d.title)}, page ${st.page} of ${d.pages}">${paper(d, st)}</div>
      <div class="viewer-ctl">
        <button type="button" class="ibtn" data-act="page" data-v="-1" data-id="${d.id}" aria-label="Previous page"${st.page <= 1 ? ' disabled' : ''}>${I('chev-left')}</button>
        <span class="pg" aria-live="polite">Page ${st.page} of ${d.pages}</span>
        <button type="button" class="ibtn" data-act="page" data-v="1" data-id="${d.id}" aria-label="Next page"${st.page >= d.pages ? ' disabled' : ''}>${I('chev')}</button>
        <span class="vsep" aria-hidden="true"></span>
        <button type="button" class="ibtn" data-act="zoom" data-v="-1" data-id="${d.id}" aria-label="Zoom out"${st.zoom <= 60 ? ' disabled' : ''}>${I('zoom-out')}</button>
        <span class="zoomv" aria-live="polite">${st.zoom}%</span>
        <button type="button" class="ibtn" data-act="zoom" data-v="1" data-id="${d.id}" aria-label="Zoom in"${st.zoom >= 200 ? ' disabled' : ''}>${I('zoom-in')}</button>
      </div></div>`;
  }
  function flow(d) {
    const who = me().name, you = x => x.name === who ? ' <span class="muted">(You)</span>' : '';
    const rv = d.reviewers.length ? sec('Reviews', 'h-rv', group(d.reviewers.map(x => row({
      lead: x.state === 'approved' ? tile('check', 'green') : x.state === 'changes' ? tile('alert', 'rose') : tile('clock', 'orange'),
      title: esc(x.name) + you(x), meta: `<span>${esc(x.pos)} · ${x.state === 'pending' ? 'Not reviewed yet' : `${x.state === 'approved' ? 'Approved' : 'Changes requested'} ${esc(x.at)}`}</span>${x.remarks ? `<span>“${esc(x.remarks)}”</span>` : ''}`,
      trail: x.state === 'approved' ? pill('Approved', 'ok') : x.state === 'changes' ? pill('Changes', 'bad') : pill('Pending', 'warn'), cls: 'trail-below'
    })).join('')), `<span class="sec-meta">${d.reviewers.filter(x => x.state === 'approved').length} of ${d.reviewers.length} approved</span>`) : '';
    const sg = sec('Signatures', 'h-sg', d.signers.length ? group(d.signers.map(x => row({
      lead: x.state === 'signed' ? tile('check', 'green') : x.name === who ? tile('pen', 'violet') : tile('clock', 'orange'),
      title: esc(x.name) + you(x), meta: `${esc(x.pos)} · ${x.state === 'signed' ? 'Signed ' + esc(x.at) : 'Not signed yet'}`,
      trail: x.state === 'signed' ? pill('Signed', 'ok') : x.name === who ? pill('Your signature', 'violet') : pill('Pending', 'warn'), cls: 'trail-below'
    })).join('')) : '<p class="prose glass">No signatures are requested on this file.</p>', d.signers.length ? `<span class="sec-meta">${d.signers.filter(x => x.state === 'signed').length} of ${d.signers.length} signed</span>` : '');
    return rv + sg + '<p class="fine">Reviews come first. After that, signatures can be added in any order.</p>';
  }
  function docAction(d) {
    const s = docState(d), pend = d.reviewers.filter(x => x.state === 'pending');
    if (s === 'sign') return `<button type="button" class="btn primary block" data-go="sign" data-id="${d.id}">${I('pen', 'sm')}Sign this document</button>`;
    if (s === 'blocked') return `<p class="note warn">${I('clock', 'sm')}<span>You can sign after ${listJoin(pend.map(x => `${esc(x.name)} (${esc(x.pos)})`))} ${pend.length === 1 ? 'finishes their review' : 'finish their reviews'}.</span></p>`;
    if (s === 'review') { const t = D.tasks.find(x => x.doc === d.id && x.type === 'review'); return t ? `<button type="button" class="btn primary block" data-go="o-task" data-id="${t.id}">${I('clipboard', 'sm')}Open your review</button>` : ''; }
    if (s === 'changes') { const c = d.reviewers.find(x => x.state === 'changes'); return `<p class="note warn">${I('alert', 'sm')}<span>${esc(c.name)} requested changes${c.remarks ? `: “${esc(c.remarks)}”` : '.'} Upload a new version to restart signing.</span></p>`; }
    return `<button type="button" class="btn secondary block" data-act="sign-export" data-id="${d.id}">${I('download', 'sm')}Save signed copy</button>`;
  }
  function documentPage(p) {
    const d = docById(p.id); if (!d) return unavailable('Document', 'document');
    const st = dstate(d.id), tabs = ['Preview', 'Signature flow'];
    return `${detailBar('Document', `<button type="button" class="ibtn plain" data-act="doc-menu" data-id="${d.id}" aria-label="More actions">${I('more')}</button>`)}
    <section class="filecard glass">${tile('file', 'violet')}<div class="id-text"><h2>${esc(d.title)}</h2><p>${esc(d.file)} · ${plural(d.pages, 'page')} · ${d.size}</p></div></section>
    ${seg('doc-tab', tabs, st.tab, `data-id="${d.id}"`)}
    <div class="stack" role="tabpanel" aria-label="${tabs[st.tab]}">${st.tab === 0 ? viewer(d, st) : flow(d)}</div>
    ${docAction(d)}`;
  }
  function signPage(p) {
    const d = docById(p.id); if (!d) return unavailable('Sign document', 'document');
    const st = dstate(d.id), s = docState(d), mine = d.signers.find(x => x.name === me().name);
    if (s !== 'sign') return detailBar('Sign document') + stateBox(s === 'blocked' ? 'clock' : 'check-circle', s === 'blocked' ? 'Waiting for reviews' : 'Nothing to sign',
      s === 'blocked' ? 'You can sign after the required reviews are finished.' : mine && mine.state === 'signed' ? `You signed this on ${esc(mine.at)}.` : 'No signature is requested from you on this document.',
      '<button type="button" class="btn secondary" data-act="back">Back</button>');
    return `${detailBar('Sign document', '', esc(d.title))}
    ${d.pages > 1 ? sec('Page', 'h-pg', seg('sign-page', Array.from({ length: d.pages }, (_, i) => `Page ${i + 1}`), st.signPage - 1, `data-id="${d.id}"`, 'small')) : ''}
    <section class="sec" aria-labelledby="h-draw">${secHd('Draw your signature', 'h-draw', '<button type="button" class="link" data-act="sig-clear">Clear</button>')}
      <p class="hint-line">Use your finger or a stylus. It’s placed in your signature block on page ${st.signPage}. Choose the page before drawing.</p>
      <div class="sigpad"><canvas id="sigcanvas" role="img" aria-label="Signature drawing area"></canvas><span class="baseline" aria-hidden="true"></span><span class="ph" id="sigph">Sign above the line</span></div></section>
    <dl class="kv glass"><div><dt>Signing as</dt><dd>${esc(me().name)}</dd></div><div><dt>Position</dt><dd>${esc(mine.pos)}</dd></div><div><dt>Term</dt><dd>AY 2026–2027</dd></div></dl>
    <button type="button" class="btn primary block" id="btn-record" data-act="sign-record" data-id="${d.id}" disabled>${I('pen', 'sm')}Sign document</button>
    <p class="fine">Your drawing is recorded against your verified account as an application attestation, not a certified digital signature. Other signers can sign before or after you.</p>`;
  }
  function initPad() {
    const c = $('#sigcanvas'); if (!c) return;
    const dpr = window.devicePixelRatio || 1;
    c.width = c.offsetWidth * dpr; c.height = c.offsetHeight * dpr;
    const ctx = c.getContext('2d'); ctx.scale(dpr, dpr);
    Object.assign(ctx, { lineWidth: 2.4, lineCap: 'round', lineJoin: 'round', strokeStyle: '#1d2a6b', fillStyle: '#1d2a6b' });
    let drawing = false, last = null;
    S.drawn = false;
    const pos = e => { const b = c.getBoundingClientRect(); return [(e.clientX - b.left) * c.offsetWidth / b.width, (e.clientY - b.top) * c.offsetHeight / b.height]; };
    const mark = () => { if (S.drawn) return; S.drawn = true; $('#sigph').hidden = true; const r = $('#btn-record'); if (r) r.disabled = false; };
    c.addEventListener('pointerdown', e => { drawing = true; last = pos(e); c.setPointerCapture(e.pointerId); ctx.beginPath(); ctx.arc(last[0], last[1], 1.2, 0, Math.PI * 2); ctx.fill(); mark(); });
    c.addEventListener('pointermove', e => { if (!drawing) return; const p = pos(e); ctx.beginPath(); ctx.moveTo(last[0], last[1]); ctx.lineTo(p[0], p[1]); ctx.stroke(); last = p; });
    ['pointerup', 'pointercancel', 'pointerleave'].forEach(t => c.addEventListener(t, () => { drawing = false; }));
  }
  function trimCanvas(c) {
    const ctx = c.getContext('2d'), w = c.width, h = c.height, px = ctx.getImageData(0, 0, w, h).data;
    let x0 = w, y0 = h, x1 = 0, y1 = 0;
    for (let y = 0; y < h; y += 2) for (let x = 0; x < w; x += 2) if (px[(y * w + x) * 4 + 3] > 0) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
    if (x1 <= x0) return c.toDataURL('image/png');
    const pad = 8, tw = x1 - x0 + pad * 2, th = y1 - y0 + pad * 2, out = document.createElement('canvas');
    out.width = tw; out.height = th; out.getContext('2d').drawImage(c, x0 - pad, y0 - pad, tw, th, 0, 0, tw, th);
    return out.toDataURL('image/png');
  }
  const threads = () => E() ? [] : D.threads[S.role];
  const lastMsg = id => { const m = D.msgs[id] || []; return m[m.length - 1]; };
  const preview = id => { const m = lastMsg(id); return m ? `${m.who === me().name ? 'You' : esc(m.who.split(' ')[0])}: ${esc(m.text)}` : 'No messages yet'; };
  const msgTrail = t => { const m = lastMsg(t.id); return `<span class="msg-trail"><span>${esc(m ? m.t : '')}</span>${t.unread ? `<span class="count sm">${t.unread}</span>` : ''}</span>`; };
  function msgsPage(sub, withChips) {
    return `${tabBar('Messages', bellBtn())}<p class="subtitle">${sub}</p>${searchBox('msgs', 'Search conversations')}
    ${withChips ? chips('msgs', [['all', 'All'], ['officers', 'Officers'], ['members', 'Members']], S.ui.msgs.f, false) : ''}
    <div id="list" class="stack">${msgList()}</div>`;
  }
  function msgList() {
    return guard(() => {
      const u = S.ui.msgs, rows = threads().filter(t => (u.f === 'all' || t.f === u.f) && matches(u.q, t.title + ' ' + t.sub));
      return rows.length ? group(rows.map(t => row({ lead: t.org ? orgAv(org(t.org)) : tile(t.icon, 'violet'), title: esc(t.title), meta: `<span class="clamp">${preview(t.id)}</span>`, trail: msgTrail(t), attrs: `data-go="chat" data-id="${t.id}"` })).join(''))
        + '<p class="fine">Univia uses group conversations only: members, officers, and the Coordinator with organization managers.</p>'
        : stateBox('message', u.q ? 'No conversations match' : 'No conversations yet', u.q ? 'Try another name.' : S.role === 'student' ? 'Join an organization to chat with its members.' : 'Group chats appear here.');
    });
  }
  const bubble = m => { const mine = m.who === me().name; return `<div class="bubble ${mine ? 'me' : 'them'}">${mine ? '' : `<span class="who">${esc(m.who)}</span>`}${esc(m.text)}<time>${esc(m.t)}</time></div>`; };
  function chatPage(p) {
    let t = D.threads[S.role].find(x => x.id === p.id);
    if (!t && org(p.id)) { t = { id: p.id, title: org(p.id).name, sub: 'Organization members', org: p.id, unread: 0 }; D.threads[S.role].push(t); }
    if (!t) return unavailable('Conversation', 'conversation');
    t.unread = 0;
    const m = D.msgs[t.id] || (D.msgs[t.id] = []);
    return `<header class="topbar detail"><button type="button" class="ibtn plain" data-act="back" aria-label="Back">${I('arrow-left')}</button>${t.org ? orgAv(org(t.org), 'sm') : tile(t.icon, 'violet')}
      <div class="tb-title"><h1 id="page-title" tabindex="-1">${esc(t.title)}</h1><p class="tb-sub">${esc(t.sub)}</p></div></header>
    <div class="chat" id="chat">${m.length ? '<span class="day">Today</span>' + m.map(bubble).join('') : stateBox('message', 'No messages yet', 'Start the conversation below.')}</div>`;
  }
  function notifPage() {
    const u = S.ui.notif, n = unread(), all = E() ? [] : notes(), list = all.filter(x => u.f === 'all' || !x.read);
    return `${detailBar('Notifications', n ? '<button type="button" class="link" data-act="read-all">Mark all read</button>' : '')}
    ${chips('notif', [['all', 'All', all.length], ['unread', 'Unread', n]], u.f)}
    <div class="stack">${guard(() => list.length ? group(list.map(x => row({ cls: 'notif-row', lead: tile(x.ic, x.tone), title: x.text, meta: x.time, trail: x.read ? '' : '<span class="unread-dot"></span><span class="sr">Unread</span>', attrs: `data-act="notif" data-id="${x.id}"` })).join(''))
      : stateBox('bell', u.f === 'unread' ? 'No unread notifications' : 'No notifications yet', 'Decisions, requests and reminders appear here.'))}</div>`;
  }

  /* ---------- routes ---------- */
  const TABS = {
    student: [['s-home', 'Home', 'Home', 'home', 'home'], ['s-orgs', 'Orgs', 'Orgs', 'building', 'orgs'], ['s-apps', 'Requests', 'Reqs', 'inbox', 'apps'], ['s-messages', 'Messages', 'Chat', 'message', 'messages'], ['s-profile', 'Profile', 'Profile', 'user', 'profile']],
    president: [['p-home', 'Home', 'Home', 'home', 'home'], ['p-apps', 'Requests', 'Reqs', 'user-check', 'apps'], ['p-docs', 'Documents', 'Docs', 'file', 'docs'], ['p-officers', 'Officers', 'Officers', 'users', 'officers'], ['p-messages', 'Messages', 'Chat', 'message', 'messages']],
    officer: [['o-home', 'Home', 'Home', 'home', 'home'], ['o-tasks', 'Tasks', 'Tasks', 'clipboard', 'tasks'], ['o-docs', 'Documents', 'Docs', 'file', 'docs'], ['o-messages', 'Messages', 'Chat', 'message', 'messages'], ['o-profile', 'Profile', 'Profile', 'user', 'profile']]
  };
  const BADGE = { student: ['messages', 'unread'], president: ['apps', 'pending'], officer: ['tasks', 'to do'] };
  const R = {
    's-home': { tab: 'home', render: sHome }, 's-orgs': { tab: 'orgs', render: sOrgs, list: sOrgsList }, 's-org': { tab: 'orgs', render: sOrg, bar: sOrgBar },
    's-join': { tab: 'orgs', render: sJoin, nodock: true }, 's-apps': { tab: 'apps', render: sApps, list: sAppsList }, 's-request': { tab: 'apps', render: sRequest },
    's-new-org': { tab: 'apps', render: sNewOrg, nodock: true }, 's-messages': { tab: 'messages', render: () => msgsPage('Group chats of the organizations you joined.', false), list: msgList },
    's-profile': { tab: 'profile', render: sProfile }, 's-feed': { tab: 'home', render: sFeed },
    'p-home': { tab: 'home', render: pHome }, 'p-apps': { tab: 'apps', render: pApps, list: pAppsList }, 'p-application': { tab: 'apps', render: pApplication, bar: pAppBar },
    'p-docs': { tab: 'docs', render: pDocs, list: pDocsList }, 'p-renewal': { tab: 'docs', render: pRenewal }, 'p-officers': { tab: 'officers', render: pOfficers },
    'p-messages': { tab: 'messages', render: () => msgsPage('Members, officers, and the Coordinator with organization managers.', false), list: msgList }, 'p-profile': { tab: '', render: pProfile },
    'o-home': { tab: 'home', render: oHome }, 'o-tasks': { tab: 'tasks', render: oTasks, list: oTasksList }, 'o-task': { tab: 'tasks', render: oTask, bar: oTaskBar },
    'o-docs': { tab: 'docs', render: oDocs, list: oDocsList }, 'o-messages': { tab: 'messages', render: () => msgsPage('Group chats for officers and members.', true), list: msgList }, 'o-profile': { tab: 'profile', render: oProfile },
    document: { tab: 'docs', render: documentPage, nodock: true },
    sign: { tab: 'docs', render: signPage, nodock: true, after: () => initPad() },
    chat: { tab: 'messages', render: chatPage, composer: p => `<div class="composer"><form data-form="send" data-id="${p.id}"><label class="sr" for="msg">Message</label><input id="msg" class="input" placeholder="Write a message" autocomplete="off"><button type="submit" class="ibtn send" aria-label="Send">${I('send')}</button></form></div>`, after: () => { const v = $('#viewport'); v.scrollTop = v.scrollHeight; } },
    notifications: { tab: '', render: notifPage }
  };

  /* ---------- review panel ---------- */
  const SCREENS = {
    student: [['Tabs', [['s-home', 'Home'], ['s-orgs', 'Organizations'], ['s-apps', 'Requests'], ['s-messages', 'Messages'], ['s-profile', 'Profile']]],
      ['Join and request', [['s-org', 'Organization details'], ['s-join', 'Membership form'], ['s-request', 'Application status'], ['s-new-org', 'New organization'], ['s-org-request', 'Organization request']]],
      ['More', [['chat', 'Conversation'], ['s-feed', 'Campus feed'], ['notifications', 'Notifications']]]],
    president: [['Tabs', [['p-home', 'Home'], ['p-apps', 'Requests'], ['p-docs', 'Documents'], ['p-officers', 'Officers'], ['p-messages', 'Messages']]],
      ['Review and sign', [['p-application', 'Application review'], ['p-renewal', 'Renewal packet'], ['document', 'Document'], ['sign', 'Sign document']]],
      ['More', [['p-profile', 'My profile'], ['chat', 'Conversation'], ['notifications', 'Notifications']]]],
    officer: [['Tabs', [['o-home', 'Home'], ['o-tasks', 'Tasks'], ['o-docs', 'Documents'], ['o-messages', 'Messages'], ['o-profile', 'Profile']]],
      ['Review and sign', [['o-task', 'Review task'], ['o-task-sign', 'Signing task'], ['sign', 'Sign document'], ['document', 'Document']]],
      ['More', [['chat', 'Conversation'], ['notifications', 'Notifications']]]]
  };
  const firstPending = () => (D.applications.find(a => a.status === 'pending') || { id: 'a1' }).id;
  const PATHS = {
    student: {
      's-home': () => [['s-home']], 's-orgs': () => [['s-orgs']], 's-apps': () => [['s-apps']], 's-messages': () => [['s-messages']], 's-profile': () => [['s-profile']],
      's-org': () => [['s-orgs'], ['s-org', { id: 'css' }]], 's-join': () => [['s-orgs'], ['s-org', { id: 'css' }], ['s-join', { id: 'css' }]],
      's-request': () => [['s-apps'], ['s-request', { id: 'm2' }]], 's-new-org': () => [['s-apps'], ['s-new-org']], 's-org-request': () => [['s-apps'], ['s-request', { id: 'r1' }]],
      chat: () => [['s-messages'], ['chat', { id: 'mcc' }]], 's-feed': () => [['s-home'], ['s-feed']], notifications: () => [['s-home'], ['notifications']]
    },
    president: {
      'p-home': () => [['p-home']], 'p-apps': () => [['p-apps']], 'p-docs': () => [['p-docs']], 'p-officers': () => [['p-officers']], 'p-messages': () => [['p-messages']],
      'p-application': () => [['p-apps'], ['p-application', { id: firstPending() }]], 'p-renewal': () => [['p-docs'], ['p-renewal']],
      document: () => [['p-docs'], ['document', { id: 'd3' }]], sign: () => [['p-docs'], ['document', { id: 'd1' }], ['sign', { id: 'd1' }]],
      'p-profile': () => [['p-home'], ['p-profile']], chat: () => [['p-messages'], ['chat', { id: 'officers' }]], notifications: () => [['p-home'], ['notifications']]
    },
    officer: {
      'o-home': () => [['o-home']], 'o-tasks': () => [['o-tasks']], 'o-docs': () => [['o-docs']], 'o-messages': () => [['o-messages']], 'o-profile': () => [['o-profile']],
      'o-task': () => [['o-tasks'], ['o-task', { id: 't1' }]], 'o-task-sign': () => [['o-tasks'], ['o-task', { id: 't2' }]], sign: () => [['o-tasks'], ['o-task', { id: 't2' }], ['sign', { id: 'd5' }]],
      document: () => [['o-docs'], ['document', { id: 'd1' }]], chat: () => [['o-messages'], ['chat', { id: 'officers' }]], notifications: () => [['o-home'], ['notifications']]
    }
  };
  const NOTES = {
    student: {
      's-home': { c: ['The greeting card is shorter and summarizes memberships and requests waiting for a decision.', 'My organizations is a swipeable row of real memberships that ends with Explore organizations.', 'Coming up shows the next published activity of each joined organization.', 'Tools keeps Forms and Campus feed and adds Start an organization. Membership was dropped because the Applications tab already covers it.', 'Campus updates shows two real posts with See all.'],
        f: 'Coming up and the Start an organization tool are new on Home. Everything else rearranges what Home already shows.' },
      's-apps': { c: ['Start a new organization sits on top, because students now request organizations here.', 'Filters: All, Pending, Approved and Denied, with counts.', 'Each row says whether it is a membership or a new organization, and when it was sent or decided.'],
        f: 'The tab is renamed from Applications to Requests: it now holds organization requests too, and “Applications” didn’t fit five tabs on a phone.' },
      's-orgs': { c: ['Search covers name, code, category and description.', 'Filters: All, Open to join and My organizations, each with a count.', 'Pills say Member, Applied or Not recruiting. Open organizations need no pill.', 'Start a new organization sits at the end of the list.'] },
      's-org': { c: ['Banner in the organization’s color, then members, recruitment and your status in one row.', 'About and Next activity come before any action.', 'The fixed bottom bar changes with your status: Apply to join, Applied (View application), Open organization chat, or Not accepting members.', 'Try it: apply to Computer Science Society.'] },
      's-join': { c: ['The whole membership form on one screen, with required fields marked.', 'Interests are optional chips. The meeting question is a single choice.', 'Errors appear next to each field. Try sending it empty.', 'The Certificate of Registration upload is part of the form, not a separate step.'] },
      's-request': { c: ['A progress line shows who has the application now.', 'Denials show the President’s reason.', 'If an organization’s form also needs the Coordinator, a Coordinator step appears before “You become a member”.'] },
      's-org-request': { c: ['Shows the new rule: request, then Coordinator review, then you become President.', 'Lists the name, description and the five documents that were sent.', 'Denied requests show the reason and can be edited and resubmitted. The server allows refiling a rejected request.'] },
      's-new-org': { c: ['Same fields as today’s request screen: name, description and the five required documents.', 'A three-step explainer says what happens after sending.', 'Each document has its own attach row and a counter. Sending shows “Uploading document 2 of 5”.', 'Errors are inline. Try sending with a missing file.'],
        f: 'The duplicate-name check is a proposal. Today the Coordinator catches duplicates during review.' },
      's-messages': { c: ['One row per joined organization’s group chat, with the last message and unread count.', 'No direct messages are introduced, as today.'] },
      chat: { c: ['Same group conversation, restyled. The composer is fixed at the bottom and the dock hides while you’re in a chat.'] },
      's-feed': { c: ['Campus and organization posts with source filters.'], f: 'The existing feed also has content-type filters, search and saved posts. They stay; this mockup shows only the source filter.' },
      's-profile': { c: ['Identity card with a secondary Edit profile button.', 'My organizations, then Activity (Applications, Campus feed).', 'Account security holds Student ID, QR and Saved; Help includes Ask Univia.', 'Sign out sits apart and asks for confirmation.'] },
      notifications: { c: ['All and Unread filters, unread dots and Mark all read. Each item opens the record it describes.'] }
    },
    president: {
      'p-home': { c: ['The greeting card lists what waits for you: applications, signatures and the renewal packet.', 'Needs your action shows each queue with a count and its oldest wait, and flags anything waiting 7+ days.', 'Overview tiles open Members, Officers, Applications and Renewal.', 'Tools hold places without a tab, including Student Home.'] },
      'p-apps': { f: 'The tab label is Requests, as for the Student and the Coordinator. “Applications” didn’t fit five tabs on a phone.', c: ['Pending opens first, oldest first, so nobody waits at the bottom of the list.', 'Search by name, school ID or email.', 'Filters with counts: Pending, Needs changes, Approved, Rejected, All.', 'Applications waiting 7+ days are flagged.'] },
      'p-application': { c: ['Summary, progress, answers and attachments in reading order.', 'A missing required file shows a warning instead of an empty list.', 'Message applicant sends remarks to the student’s private notifications.', 'The fixed decision bar asks for a reason before Reject or Request changes. Try it.'] },
      'p-docs': { c: ['The renewal card on top shows packet progress at a glance.', 'Needs you collects your signatures, including ones waiting on officer reviews (After reviews).', 'Pills show Your signature, After reviews, In review, or “1 of 2 signed”.', 'Upload opens the existing upload and signature-request screen.'] },
      'p-renewal': { c: ['The six requirements with upload progress. Missing ones have an Upload button.', 'Organization signatures for renewal files are listed with their state.', 'Submit stays disabled and says exactly what is missing.', 'Try it: sign the accreditation form, upload the two missing files, then submit.'] },
      document: { c: ['Preview and Signature flow are separate tabs, and signing opens a separate screen.', 'Reviews come first. When one is pending, the note names who you’re waiting for.', 'The ⋯ menu keeps Request signatures, Upload new version and Archive in their existing screens.', 'Try it: switch to Officer, approve the Code Camp review, then come back. This proposal becomes signable.'] },
      sign: { c: ['Drawn signature only. Choose the page, then draw.', 'Shows who is signing, in which position and term.', 'Confirmation before recording. Signatures can be added in any order.'] },
      'p-officers': { c: ['The current council with positions and start dates. The President row is fixed because the Coordinator assigns it.', 'Assign offers only approved members who aren’t officers yet.', 'Each officer has Change position, Officers chat and End term. Ending a term asks for confirmation.', 'Change history lists every assignment.'],
        f: 'Blocking a second holder of a single-holder position is a proposal. Confirm it matches the server rule before building.' },
      'p-messages': { c: ['The three existing group rooms: Members, Officers & Management, and Coordinator & Organization Managers.'] },
      'p-profile': { c: ['Opened from the avatar on Home.', 'Switch workspace and Student Home keep Student access one tap away.', 'Organization profile and account settings stay in their existing screens.'] },
      chat: { c: ['Same group conversation, restyled. The officers room is shared with the Officer view.'] },
      notifications: { c: ['All and Unread filters. Each notification opens the application or document it’s about.'] }
    },
    officer: {
      'o-home': { c: ['The greeting card says how many tasks need you and when the nearest is due.', 'Your assignment shows organization, position and term.', 'Needs your action is sorted by due date. Recent activity is your document history.', 'Tools: Documents, Officers chat and Student Home.'] },
      'o-tasks': { c: ['Filters: All, To sign, For review and Done, with counts.', 'All splits into To do and Done.', 'Due pills: Due tomorrow, Overdue, After reviews.'] },
      'o-task': { c: ['The task card shows the document, who asked, the due date and the instructions.', 'Document and Signature flow tabs.', 'The fixed bar holds Approve and Request changes. Request changes needs remarks.', 'Try it: approve, then switch to President. The Code Camp proposal becomes signable and a notification appears.'] },
      'o-task-sign': { c: ['Signing tasks open the separate signing screen from the fixed bar.', 'After signing, the task moves to Done and Home updates.'] },
      sign: { c: ['Drawn signature only, with page choice.', 'Shows the position and term you sign as.'], f: 'design/officer-workspace.md still lists Draw / Type / Upload. This mockup follows the newer drawn-only rule.' },
      document: { c: ['The same document viewer as the President’s, opened from Documents.', 'If you have a pending review on this file, Open your review takes you to the task.'] },
      'o-docs': { c: ['Search plus All, Renewal, Activity and Reports filters.', 'Your history lists the reviews and signatures you completed.'] },
      'o-messages': { c: ['All, Officers and Members filters over the two real group rooms.'] },
      'o-profile': { c: ['Assignment facts: organization, position, term and who assigned you.', 'Switch workspace, Student Home and Document history.'], f: 'Sign out also appears here, as in the other roles. The current Officer design keeps it only in Settings.' },
      chat: { c: ['Same group conversation, restyled. The officers room is shared with the President view.'] },
      notifications: { c: ['Review and signature requests, each opening its task.'] }
    }
  };
  const NAMES = () => Object.fromEntries(SCREENS[S.role].flatMap(g => g[1]));
  function panelKey(e) {
    if (e.r === 's-request') { const r = reqById(e.p.id); if (r && r.kind === 'organization') return 's-org-request'; }
    if (e.r === 'o-task') { const t = taskById(e.p.id); if (t && t.type === 'sign') return 'o-task-sign'; }
    return e.r;
  }
  function buildPanel() {
    $('#rv-screens').innerHTML = SCREENS[S.role].map(([g, items]) => `<p class="rv-group">${g}</p><div class="rv-grid">${items.map(([r, l]) => `<button type="button" data-screen="${r}" aria-current="false">${l}</button>`).join('')}</div>`).join('');
  }
  function renderPanel(k) {
    $$('#rv-screens button').forEach(b => b.setAttribute('aria-current', b.dataset.screen === k ? 'true' : 'false'));
    const n = NOTES[S.role][k] || { c: [] };
    $('#rv-notes').innerHTML = `<h3>${ROLE_NAME[S.role]} · ${esc(NAMES()[k] || k)}</h3><ul>${n.c.map(x => `<li>${esc(x)}</li>`).join('')}</ul>${n.f ? `<p class="rv-flag">${I('info', 'sm')}<span>${esc(n.f)}</span></p>` : ''}`;
  }

  /* ---------- rendering and navigation ---------- */
  function buildNav() {
    const html = TABS[S.role].map(([r, l, s, ic, k]) => `<button type="button" class="navbtn" data-tab="${r}" data-k="${k}" aria-label="${l}">${I(ic)}<span class="lbl" data-full="${l}" data-short="${s}">${l}</span><span class="badge" data-badge="${k}" hidden></span></button>`).join('');
    $('#dock').innerHTML = html;
    $('#rail').innerHTML = `<img class="rail-logo" src="${A}univia-logo.png" alt="Univia">` + html;
    ['#dock', '#rail'].forEach(s => $(s).setAttribute('aria-label', `${ROLE_NAME[S.role]} navigation`));
    fitLabels();
  }
  /* Visible labels shorten (Docs, Chat) only when the full word doesn't fit; the spoken label stays full. */
  function fitLabels() {
    $$('.navbtn .lbl').forEach(l => { l.textContent = l.dataset.full; if (S.large || l.scrollWidth > l.parentElement.clientWidth - 6) l.textContent = l.dataset.short; });
  }
  function updateBadges() {
    const [key, word] = BADGE[S.role];
    const n = !loaded() || E() ? 0 : S.role === 'student' ? threads().reduce((a, t) => a + (t.unread || 0), 0) : S.role === 'president' ? apps().filter(a => a.status === 'pending').length : tasks().filter(t => !taskDone(t)).length;
    $$('[data-badge]').forEach(b => { b.textContent = n; b.hidden = !(b.dataset.badge === key && n); });
    $$('.navbtn').forEach(b => { const l = b.querySelector('.lbl').dataset.full; b.setAttribute('aria-label', b.dataset.k === key && n ? `${l}, ${n} ${word}` : l); });
  }
  function stuck() { const tb = $('#page .topbar'); if (tb) tb.classList.toggle('stuck', $('#viewport').scrollTop > 4); }
  function render(o = {}) {
    const e = cur(), def = R[e.r] || R[HOME[S.role]];
    const ended = S.role === 'officer' && !officerSelf();
    const page = $('#page');
    const html = ended ? tabBar('Officer workspace') + stateBox('info', 'Your officer assignment ended', 'The President ended your term in this demo. Your Student access is unchanged.', '<button type="button" class="btn primary" data-act="switch-role" data-v="student">Open Student Home</button>') : def.render(e.p);
    const barHtml = ended ? '' : def.bar ? def.bar(e.p) : def.composer ? def.composer(e.p) : '';
    const nodock = !ended && !!(barHtml || def.bar || def.nodock);
    page.className = 'page' + (barHtml ? ' has-bar' : nodock ? ' no-dock' : '');
    page.innerHTML = html;
    $$('.navbtn').forEach(b => { if (b.dataset.k === def.tab) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
    $('#dock').classList.toggle('hidden', nodock);
    const bar = $('#bar'); bar.innerHTML = barHtml; bar.classList.toggle('on', !!barHtml);
    updateBadges(); renderPanel(panelKey(e));
    try { history.replaceState(null, '', `#${S.role}-${panelKey(e)}`); } catch (_) { /* sandboxed frames may refuse */ }
    const vp = $('#viewport'); vp.scrollTop = o.restore ? (S.scroll[skey(e)] || 0) : 0; stuck();
    if (!ended && def.after) def.after(e.p);
    if (o.nav) { const h = $('#page-title'); if (h) h.focus({ preventScroll: true }); }
  }
  function saveScroll() { S.scroll[skey(cur())] = $('#viewport').scrollTop; }
  function rerender(focusSel) { saveScroll(); render({ restore: true }); if (focusSel) { const el = $(focusSel); if (el && !el.disabled) el.focus({ preventScroll: true }); } }
  const selOf = t => `[data-act="${t.dataset.act}"]` + ['k', 'v', 'id'].filter(k => t.dataset[k] != null).map(k => `[data-${k}="${t.dataset[k]}"]`).join('');
  function go(r, p = {}) { saveScroll(); stk().push({ r, p }); render({ nav: true }); }
  function back() { saveScroll(); const s = stk(); if (s.length > 1) s.pop(); else if (cur().r !== HOME[S.role]) setStack([{ r: HOME[S.role], p: {} }]); render({ restore: true, nav: true }); }
  function popBack(msg) { const s = stk(); if (s.length > 1) s.pop(); render({ restore: true, nav: true }); if (msg) toast(msg); }
  function tabTo(r, f) {
    saveScroll();
    const same = stk().length === 1 && cur().r === r, k = UIK[r];
    if (f && k) { S.ui[k].f = f; if ('q' in S.ui[k]) S.ui[k].q = ''; }
    setStack([{ r, p: {} }]);
    render({ restore: !f && !same, nav: true });
  }
  function openPath(name) { const p = PATHS[S.role][name]; if (!p) return; closeSheetIfOpen(); saveScroll(); setStack(p().map(([r, q]) => ({ r, p: { ...(q || {}) } }))); render(); }
  function refreshList() { const def = R[cur().r], l = $('#list'); if (def && def.list && l) l.innerHTML = def.list(cur().p); }
  function setRole(v, announce) {
    closeSheetIfOpen();
    if (v === S.role) return;
    saveScroll(); S.role = v; S.ui.msgs = { f: 'all', q: '' };
    $$('[data-view="role"]').forEach(b => b.setAttribute('aria-pressed', b.dataset.v === v ? 'true' : 'false'));
    buildNav(); buildPanel(); render({ restore: true, nav: true });
    if (announce) toast(`Showing the ${ROLE_NAME[v]} workspace${v === 'student' ? ' with the sample student' : ''}.`, 'refresh');
  }

  /* ---------- sheets, dialogs, toast ---------- */
  function openSheet(html, kind = 'sheet') {
    S.lastFocus = document.activeElement;
    const L = $('#layer');
    L.innerHTML = '<div class="scrim" data-act="close"></div>' + (kind === 'dialog'
      ? `<div class="dialog" role="alertdialog" aria-modal="true" aria-labelledby="sh-t">${html}</div>`
      : `<div class="sheet" role="dialog" aria-modal="true" aria-labelledby="sh-t"><div class="grab" aria-hidden="true"></div>${html}</div>`);
    L.classList.add('open');
    const f = L.querySelector('textarea, input, select') || L.querySelector('.sh-actions .btn, .menu-list button');
    setTimeout(() => f && f.focus(), 40);
  }
  function closeSheet() {
    const L = $('#layer'); L.classList.remove('open'); L.innerHTML = '';
    if (S.lastFocus && document.contains(S.lastFocus)) S.lastFocus.focus({ preventScroll: true });
  }
  const closeSheetIfOpen = () => { if ($('#layer').classList.contains('open')) closeSheet(); };
  let toastT;
  function toast(msg, icon = 'check-circle') {
    const t = $('#toast'), bar = $('#bar'), dock = $('#dock');
    const dockH = dock.classList.contains('hidden') ? 0 : dock.offsetHeight;
    t.style.bottom = (bar.classList.contains('on') ? bar.offsetHeight + 12 : dockH ? dockH + 30 : 28) + 'px';
    t.innerHTML = `${I(icon, 'sm')}<span>${esc(msg)}</span>`; t.classList.add('show');
    clearTimeout(toastT); toastT = setTimeout(() => t.classList.remove('show'), 3600);
  }
  /* One confirmation pattern for every decision: optional or required reason, then a short save. */
  function ask(o) {
    S.ask = o;
    const f = o.field;
    openSheet(`<h2 id="sh-t">${esc(o.title)}</h2><p class="sheet-p">${esc(o.body)}</p>
      ${f ? `<div class="field"><label for="reason">${esc(f.label)} <span class="req">${f.required ? 'Required' : 'Optional'}</span></label>
        <textarea id="reason" class="input" rows="4" maxlength="500" placeholder="${esc(f.ph)}" aria-describedby="reason-hint reason-err"></textarea>
        <div class="field-foot"><span class="hint" id="reason-hint">${esc(f.hint || '')}</span><span class="hint" id="reason-count">0/500</span></div>
        <p class="err" id="reason-err" hidden>${I('alert', 'sm')}<span>Add this before continuing.</span></p></div>` : ''}
      <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="button" class="btn ${o.tone || 'primary'}" data-act="ask-ok">${esc(o.label)}</button></div>`, f ? 'sheet' : 'dialog');
  }
  function busy(btn, text, fn) { btn.disabled = true; btn.innerHTML = `<span class="spin" aria-hidden="true"></span>${text}`; setTimeout(fn, 700); }
  function invalid(el, errSel, msg) { el.setAttribute('aria-invalid', 'true'); const e = $(errSel); if (msg) e.querySelector('span').textContent = msg; e.hidden = false; }
  const attachedCount = () => D.orgDocs.filter((_, i) => { const r = $('#nd-' + i); return r && r.dataset.file; }).length;

  /* ---------- actions ---------- */
  const ACT = {
    back: () => back(),
    close: () => closeSheet(),
    clear: t => { const k = t.dataset.k, i = $(`#q-${k}`); S.ui[k].q = ''; i.value = ''; t.hidden = true; i.focus(); refreshList(); },
    filter: t => { S.ui[t.dataset.k].f = t.dataset.v; rerender(selOf(t)); },
    'reset-filters': t => { const k = t.dataset.k, u = S.ui[k]; if ('q' in u) u.q = ''; u.f = DEF_F[k] || 'all'; rerender(); },
    retry: () => { setData('loaded'); toast('Workspace data loaded.'); },
    legacy: t => { closeSheetIfOpen(); toast(`In the app this opens the existing ${t.dataset.v}. That screen is unchanged.`, 'external'); },
    toggle: t => t.setAttribute('aria-pressed', t.getAttribute('aria-pressed') === 'true' ? 'false' : 'true'),
    'switch-role': t => setRole(t.dataset.v, true),
    switch: () => {
      const pos = S.role === 'president' ? 'President' : (officerSelf() || {}).pos;
      openSheet(`<h2 id="sh-t">Switch workspace</h2><p class="sheet-p">Student access stays available from every workspace.</p><ul class="menu-list">
        <li><button type="button" data-act="close">${orgAv(myOrg())}<span>${esc(myOrg().name)}<br><small class="muted">${esc(pos)}</small></span><span class="cur">${pill('Current', 'ok')}</span></button></li>
        <li><button type="button" data-act="switch-role" data-v="student">${tile('home', 'blue')}<span>Student Home</span></button></li></ul>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`);
    },
    'ask-ok': t => {
      const o = S.ask; if (!o) return;
      let r = '';
      const ta = $('#reason');
      if (ta) { r = ta.value.trim(); if (o.field.required && !r) { ta.setAttribute('aria-invalid', 'true'); $('#reason-err').hidden = false; ta.focus(); return; } }
      busy(t, 'Saving…', () => { S.ask = null; closeSheet(); o.run(r); });
    },
    attach: t => {
      const r = $('#' + t.dataset.id), title = r.querySelector('.row-title').textContent;
      const fname = title.replace(/\(.*?\)/g, '').trim().replace(/[^A-Za-z0-9]+/g, '-').replace(/-+$/, '') + '.pdf';
      r.dataset.file = fname;
      r.querySelector('.tile').outerHTML = tile('check', 'green');
      r.querySelector('.row-meta').textContent = `${fname} · ${120 + title.length * 7} KB`;
      t.textContent = 'Replace'; t.setAttribute('aria-label', `Replace ${title}`);
      ['#j-cor-err', '#nd-err'].forEach(s => { const e = $(s); if (e) e.hidden = true; });
      const c = $('#nd-count'); if (c) c.textContent = `${attachedCount()} of ${D.orgDocs.length} attached`;
      toast(`Android’s file picker opens here. Attached ${fname}.`, 'paperclip');
    },
    resubmit: t => { const r = reqById(t.dataset.id); S.prefill = { id: r.id, name: r.name, desc: r.desc }; go('s-new-org'); },
    'app-decide': t => {
      const a = appById(cur().p.id), k = t.dataset.kind, o = myOrg(), first = a.name.split(' ')[0];
      ask({
        approve: { title: `Approve ${a.name}?`, body: `${first} becomes a member of ${o.name} and is notified.`, label: 'Approve member', run: () => { a.status = 'approved'; a.reason = ''; o.members++; popBack(`${a.name} is now a member of ${o.code}.`); } },
        reject: { title: `Reject ${a.name}?`, body: `${first} is notified with your reason.`, label: 'Reject application', tone: 'danger-solid', field: { label: 'Reason for rejection', ph: 'Explain why this is being rejected', required: true, hint: 'Shared with the applicant.' }, run: r => { a.status = 'rejected'; a.reason = r; popBack(`Application rejected. ${first} has been notified.`); } },
        revise: { title: 'Request changes?', body: `${first} can fix the form and resubmit with their earlier answers.`, label: 'Send request', field: { label: 'Requested changes', ph: 'List what needs to change', required: true, hint: 'Shared with the applicant.' }, run: r => { a.status = 'revision'; a.reason = r; popBack(`Changes requested from ${first}.`); } }
      }[k]);
    },
    'msg-applicant': t => { const a = appById(t.dataset.id); ask({ title: `Message ${a.name}`, body: 'Your message goes to the student’s private notifications.', label: 'Send message', field: { label: 'Message', ph: 'Write your remarks', required: true, hint: 'Only this applicant sees it.' }, run: () => toast(`Message sent to ${a.name.split(' ')[0]}.`, 'send') }); },
    'rn-upload': t => { const it = D.renewal.items[+t.dataset.v]; it[1] = true; rerender(); toast(`Android’s file picker opens here. ${it[0]} uploaded.`, 'download'); },
    'rn-submit': () => ask({ title: 'Submit renewal packet?', body: 'The Coordinator is notified and reviews all six files and signatures. Files are locked while the packet is in review.', label: 'Submit renewal', run: () => { D.renewal.submitted = true; rerender(); toast('Renewal submitted to the Coordinator.'); } }),
    'doc-tab': t => { dstate(t.dataset.id).tab = +t.dataset.v; saveScroll(); render({ restore: true }); const b = $(`[data-act="doc-tab"][data-v="${t.dataset.v}"]`); if (b) b.focus({ preventScroll: true }); },
    page: t => { const d = docById(t.dataset.id), st = dstate(d.id); st.page = Math.min(d.pages, Math.max(1, st.page + +t.dataset.v)); rerender(selOf(t)); },
    zoom: t => { const st = dstate(t.dataset.id); st.zoom = Math.min(200, Math.max(60, st.zoom + 20 * +t.dataset.v)); rerender(selOf(t)); },
    'sign-page': t => { dstate(t.dataset.id).signPage = +t.dataset.v + 1; rerender(`[data-act="sign-page"][data-v="${t.dataset.v}"]`); },
    'doc-menu': t => {
      const d = docById(t.dataset.id), pres = S.role === 'president';
      openSheet(`<h2 id="sh-t">${esc(d.file)}</h2><ul class="menu-list">
        ${pres ? `<li><button type="button" data-act="legacy" data-v="signature request screen">${tile('pen', 'violet')}Request signatures</button></li><li><button type="button" data-act="legacy" data-v="upload screen">${tile('refresh', 'blue')}Upload new version</button></li>` : ''}
        <li><button type="button" data-act="legacy" data-v="original file in the browser">${tile('external', 'slate')}Open original</button></li>
        <li><button type="button" data-act="sign-export" data-id="${d.id}">${tile('download', 'green')}Save signed copy</button></li>
        ${pres ? `<li><button type="button" data-act="legacy" data-v="archive confirmation">${tile('folder', 'rose')}Archive</button></li>` : ''}</ul>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`);
    },
    'sign-export': t => { closeSheetIfOpen(); const d = docById(t.dataset.id); toast(`Android’s file picker opens here. Saved ${d.file.replace(/\.pdf$/i, '')}-signed.pdf.`, 'download'); },
    'sig-clear': () => { const c = $('#sigcanvas'); if (!c) return; c.getContext('2d').clearRect(0, 0, c.width, c.height); S.drawn = false; $('#sigph').hidden = false; const r = $('#btn-record'); if (r) r.disabled = true; },
    'sign-record': t => {
      const d = docById(t.dataset.id), st = dstate(d.id);
      ask({ title: 'Sign this document?', body: `Your signature goes on page ${st.signPage} and is recorded against your verified account.`, label: 'Sign document', run: () => {
        const x = d.signers.find(s => s.name === me().name && s.state === 'pending'), c = $('#sigcanvas');
        if (x) Object.assign(x, { state: 'signed', at: NOW, img: c ? trimCanvas(c) : '', page: st.signPage });
        Object.assign(st, { tab: 0, page: st.signPage });
        popBack('Signature recorded. Other signers can sign in any order.');
      } });
    },
    review: t => {
      const task = taskById(t.dataset.id), d = docById(task.doc), ok = t.dataset.kind === 'approved', e = entryFor(task);
      ask({ title: ok ? 'Approve this document?' : 'Request changes?', body: ok ? 'Your review is recorded. Signing opens once every review is approved.' : 'The President sees your remarks. Signing stays closed until a new version is uploaded.',
        label: ok ? 'Approve' : 'Request changes', tone: ok ? 'primary' : 'danger-solid',
        field: { label: ok ? 'Remarks' : 'What needs to change', ph: ok ? 'Optional notes for the President' : 'Explain what to fix', required: !ok, hint: 'Visible to everyone on this document.' },
        run: r => {
          Object.assign(e, { state: ok ? 'approved' : 'changes', at: NOW, remarks: r });
          const open = ok && d.reviewers.every(x => x.state === 'approved'), signers = d.signers.filter(x => x.state === 'pending').map(x => x.name);
          D.notifications.president.unshift({ id: nid('pn'), ic: ok ? 'check-circle' : 'alert', tone: ok ? 'green' : 'rose', text: `<b>${esc(D.me.officer.name)}</b> ${ok ? 'approved' : 'requested changes on'} <b>${esc(d.title)}</b>.${open && signers.length ? ' You can sign it now.' : ''}`, time: 'Just now', go: ['document', { id: d.id }] });
          rerender();
          toast(ok ? (open && signers.length ? `Review approved. ${listJoin(signers)} can now sign.` : 'Review approved.') : 'Changes requested. The President has been notified.');
        } });
    },
    assign: () => {
      const taken = new Set(D.officers.map(x => x.name));
      const cands = [...D.members, ...D.applications.filter(a => a.status === 'approved').map(a => a.name)].filter((n, i, a) => a.indexOf(n) === i && !taken.has(n)).sort();
      openSheet(`<h2 id="sh-t">Assign an officer</h2><p class="sheet-p">Choose an approved member and a position for AY 2026–2027.</p>
        <form class="stack" data-form="assign" novalidate style="gap:14px">
        <div class="field"><label for="as-m">Member <span class="req">Required</span></label><div class="select-wrap"><select id="as-m" class="input"><option value="">Choose a member</option>${cands.map(n => `<option>${esc(n)}</option>`).join('')}</select>${I('chev-down', 'sm')}</div></div>
        <div class="field"><label for="as-p">Position <span class="req">Required</span></label><div class="select-wrap"><select id="as-p" class="input"><option value="">Choose a position</option>${D.positions.map(n => `<option>${esc(n)}</option>`).join('')}</select>${I('chev-down', 'sm')}</div></div>
        <p class="hint-line" style="margin:0">Term: AY 2026–2027 (current)</p>
        <p class="err" id="as-err" hidden>${I('alert', 'sm')}<span></span></p>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="submit" class="btn primary">Assign officer</button></div></form>`);
    },
    'officer-menu': t => {
      const x = D.officers.find(o => o.name === t.dataset.v); if (!x) return;
      openSheet(`<h2 id="sh-t">${esc(x.name)}</h2><p class="sheet-p">${esc(x.pos)} · since ${esc(x.since)}</p><ul class="menu-list">
        <li><button type="button" data-act="officer-change" data-v="${esc(x.name)}">${tile('sliders', 'violet')}Change position</button></li>
        <li><button type="button" data-go="chat" data-id="officers">${tile('message', 'blue')}Officers chat</button></li>
        <li><button type="button" data-act="officer-end" data-v="${esc(x.name)}">${tile('logout', 'rose')}<span class="danger-text">End term</span></button></li></ul>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`);
    },
    'officer-change': t => {
      const x = D.officers.find(o => o.name === t.dataset.v);
      openSheet(`<h2 id="sh-t">Change position</h2><p class="sheet-p">${esc(x.name)} is currently ${esc(x.pos)}.</p>
        <form class="stack" data-form="chpos" data-v="${esc(x.name)}" novalidate style="gap:14px">
        <div class="field"><label for="cp-p">New position</label><div class="select-wrap"><select id="cp-p" class="input">${D.positions.map(n => `<option${n === x.pos ? ' selected' : ''}>${esc(n)}</option>`).join('')}</select>${I('chev-down', 'sm')}</div></div>
        <p class="err" id="as-err" hidden>${I('alert', 'sm')}<span></span></p>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="submit" class="btn primary">Save position</button></div></form>`);
    },
    'officer-end': t => {
      const x = D.officers.find(o => o.name === t.dataset.v);
      ask({ title: `End ${x.name}’s term?`, body: `${x.name.split(' ')[0]} stays a member but loses officer documents, pending signature requests and the officers chat. They’re notified.`, label: 'End term', tone: 'danger-solid', run: () => {
        D.officers = D.officers.filter(o => o !== x); D.officerHistory.unshift(['Nov 13, 2026', `${x.name}’s term as ${x.pos} ended`]);
        rerender(); toast(`${x.name}’s term ended. Member access is unchanged.`);
      } });
    },
    notif: t => { const n = notes().find(x => x.id === t.dataset.id); n.read = true; go(n.go[0], { ...n.go[1] }); },
    'read-all': () => { notes().forEach(n => { n.read = true; }); rerender(); toast('All notifications marked as read.'); },
    signout: () => ask({ title: 'Sign out of Univia?', body: 'You can sign back in with your existing account.', label: 'Sign out', tone: 'danger-solid', run: () => toast('Signed out. In the app this returns to the sign-in screen.', 'logout') })
  };

  /* ---------- panel controls ---------- */
  function setData(v) { S.data = v; $$('[data-view="data"]').forEach(b => b.setAttribute('aria-pressed', b.dataset.v === v ? 'true' : 'false')); rerender(); }
  const exists = id => !id || !!(org(id) || reqById(id) || appById(id) || docById(id) || taskById(id) || D.threads[S.role].some(t => t.id === id));
  function view(t) {
    const k = t.dataset.view, v = t.dataset.v;
    if (k === 'reset') {
      Object.keys(SNAP).forEach(key => { D[key] = structuredClone(SNAP[key]); });
      S.doc = {}; S.prefill = null; S.ask = null; closeSheetIfOpen();
      Object.keys(S.stacks).forEach(r => { if (r !== S.role) S.stacks[r] = [{ r: HOME[r], p: {} }]; });
      if (!stk().every(e => R[e.r] && exists(e.p.id))) setStack([{ r: HOME[S.role], p: {} }]);
      rerender(); toast('Sample data reset.'); return;
    }
    if (k === 'role') return setRole(v, false);
    $$(`[data-view="${k}"]`).forEach(b => b.setAttribute('aria-pressed', b === t ? 'true' : 'false'));
    if (k === 'layout') {
      S.layout = v; const dev = $('#device');
      dev.classList.toggle('phone', v === 'phone'); dev.classList.toggle('tablet', v === 'tablet'); $('#app').classList.toggle('wide', v === 'tablet');
      fit(); fitLabels(); rerender();
    }
    if (k === 'text') {
      S.large = v === '130'; $('#app').classList.toggle('large', S.large);
      fitLabels();
      rerender();
    }
    if (k === 'data') setData(v);
  }
  function fit() {
    const st = $('#stage'), dev = $('#device'), sz = $('#sizer');
    const W = dev.offsetWidth, H = dev.offsetHeight, narrow = window.matchMedia('(max-width: 860px)').matches;
    const s = Math.min(1, (st.clientWidth - 40) / W, narrow ? 1 : (st.clientHeight - 40) / H);
    dev.style.transform = `scale(${s})`; sz.style.width = W * s + 'px'; sz.style.height = H * s + 'px';
  }

  /* ---------- events ---------- */
  document.addEventListener('click', e => {
    const t = e.target.closest('[data-view],[data-screen],[data-tab],[data-go],[data-act]');
    if (!t || t.disabled) return;
    if (t.dataset.view) return view(t);
    if (t.dataset.screen) return openPath(t.dataset.screen);
    if (t.dataset.tab) { closeSheetIfOpen(); return tabTo(t.dataset.tab, t.dataset.f); }
    if (t.dataset.go) {
      closeSheetIfOpen();
      if (t.dataset.go === 's-new-org') S.prefill = null;
      const p = {}; if (t.dataset.id) p.id = t.dataset.id;
      return go(t.dataset.go, p);
    }
    const fn = ACT[t.dataset.act]; if (fn) fn(t, e);
  });
  document.addEventListener('input', e => {
    const t = e.target;
    if (t.dataset.search) { S.ui[t.dataset.search].q = t.value; const c = t.parentElement.querySelector('.clear'); if (c) c.hidden = !t.value; refreshList(); return; }
    const clearErr = sel => { if (t.value.trim()) { t.removeAttribute('aria-invalid'); const er = $(sel); if (er) er.hidden = true; } };
    if (t.id === 'reason') { $('#reason-count').textContent = `${t.value.length}/500`; clearErr('#reason-err'); }
    if (t.id === 'no-desc') { $('#no-count').textContent = `${t.value.length}/500`; clearErr('#no-desc-err'); }
    if (t.id === 'no-name') clearErr('#no-name-err');
    if (t.id === 'j-why') { $('#j-why-count').textContent = `${t.value.length}/300`; clearErr('#j-why-err'); }
  });
  document.addEventListener('change', e => {
    const t = e.target;
    if (t.name === 'attend') $('#j-att-err').hidden = true;
    if (t.id === 'as-m' || t.id === 'as-p' || t.id === 'cp-p') { const er = $('#as-err'); if (er) er.hidden = true; }
  });
  document.addEventListener('submit', e => {
    e.preventDefault();
    const f = e.target, k = f.dataset.form, btn = f.querySelector('[type="submit"]');
    if (k === 'send') {
      const i = $('#msg'), v = i.value.trim(); if (!v) return;
      (D.msgs[f.dataset.id] || (D.msgs[f.dataset.id] = [])).push({ who: me().name, text: v, t: '3:20 PM' });
      i.value = ''; $('#chat').innerHTML = '<span class="day">Today</span>' + D.msgs[f.dataset.id].map(bubble).join('');
      const vp = $('#viewport'); vp.scrollTop = vp.scrollHeight;
    }
    if (k === 'join') {
      const why = $('#j-why'), att = $('input[name="attend"]:checked'), cor = $('#j-cor');
      let first = null;
      if (!why.value.trim()) { invalid(why, '#j-why-err'); first = why; }
      if (!att) { $('#j-att-err').hidden = false; first = first || $('input[name="attend"]'); }
      if (!cor.dataset.file) { $('#j-cor-err').hidden = false; first = first || cor.querySelector('button'); }
      if (first) { first.focus(); return; }
      busy(btn, 'Sending…', () => {
        const o = org(f.dataset.id), id = nid('m');
        D.studentRequests.push({ id, kind: 'membership', org: o.id, status: 'pending', date: '2026-11-13' });
        setStack([{ r: 's-apps', p: {} }, { r: 's-request', p: { id } }]); render({ nav: true });
        toast(`Application sent to ${o.name}.`);
      });
    }
    if (k === 'neworg') {
      const n = $('#no-name'), d = $('#no-desc'), name = n.value.trim(), desc = d.value.trim(), pf = S.prefill || {};
      const dup = D.orgs.some(o => o.name.toLowerCase() === name.toLowerCase()) || D.studentRequests.some(r => r.kind === 'organization' && r.status === 'pending' && r.id !== pf.id && r.name.toLowerCase() === name.toLowerCase());
      let first = null;
      if (!name || dup) { invalid(n, '#no-name-err', name ? 'An organization or pending request already uses this name.' : 'Enter the organization’s name.'); first = n; }
      if (!desc) { invalid(d, '#no-desc-err'); first = first || d; }
      const miss = D.orgDocs.findIndex((_, i) => !$('#nd-' + i).dataset.file);
      if (miss >= 0) { const er = $('#nd-err'); er.querySelector('span').textContent = `Attach ${D.orgDocs[miss]}.`; er.hidden = false; first = first || $(`#nd-${miss} button`); }
      if (first) { first.focus(); return; }
      btn.disabled = true;
      let i = 0;
      const done = () => {
        let id = pf.id;
        if (id) Object.assign(reqById(id), { name, desc, status: 'pending', date: '2026-11-13', reason: '', decided: '' });
        else { id = nid('r'); D.studentRequests.push({ id, kind: 'organization', name, desc, status: 'pending', date: '2026-11-13' }); }
        S.prefill = null;
        setStack([{ r: 's-apps', p: {} }, { r: 's-request', p: { id } }]); render({ nav: true });
        toast('Request sent. The Coordinator will review it.');
      };
      const tick = () => { if (i < D.orgDocs.length) { btn.innerHTML = `<span class="spin" aria-hidden="true"></span>Uploading document ${++i} of ${D.orgDocs.length}…`; setTimeout(tick, 260); } else { btn.innerHTML = '<span class="spin" aria-hidden="true"></span>Saving…'; setTimeout(done, 400); } };
      tick();
    }
    if (k === 'assign' || k === 'chpos') {
      const name = k === 'assign' ? $('#as-m').value : f.dataset.v, pos = $(k === 'assign' ? '#as-p' : '#cp-p').value, er = $('#as-err');
      const fail = m => { er.querySelector('span').textContent = m; er.hidden = false; };
      if (!name || !pos) return fail(!name ? 'Choose a member.' : 'Choose a position.');
      const holder = pos !== 'Year-level Representative' && D.officers.find(o => o.pos === pos && o.name !== name);
      if (holder) return fail(`${holder.name} already holds this position. End their term first.`);
      if (k === 'assign') { D.officers.push({ name, pos, since: 'Nov 13, 2026' }); D.officerHistory.unshift(['Nov 13, 2026', `${name} assigned as ${pos}`]); }
      else { const x = D.officers.find(o => o.name === name); if (x.pos === pos) { closeSheet(); return; } D.officerHistory.unshift(['Nov 13, 2026', `${name} moved from ${x.pos} to ${pos}`]); x.pos = pos; }
      closeSheet(); rerender();
      toast(k === 'assign' ? `${name} is now ${pos}. They’re notified and can open the Officer workspace.` : `${name} is now ${pos}.`);
    }
  });
  document.addEventListener('keydown', e => { if (e.key === 'Escape' && $('#layer').classList.contains('open')) closeSheet(); });
  $('#viewport').addEventListener('scroll', stuck, { passive: true });
  window.addEventListener('resize', () => { fit(); fitLabels(); });
  /* Hash is a plain #name: <role>-<screen>, e.g. #president-p-renewal (roles contain no hyphen). */
  function parseHash() { const h = location.hash.slice(1), i = h.indexOf('-'); return i < 0 ? [h, ''] : [h.slice(0, i), h.slice(i + 1)]; }
  function fromHash() {
    const [role, screen] = parseHash();
    if (!PATHS[role]) return false;
    if (role !== S.role) { S.role = role; $$('[data-view="role"]').forEach(b => b.setAttribute('aria-pressed', b.dataset.v === role ? 'true' : 'false')); buildNav(); buildPanel(); }
    if (PATHS[role][screen]) openPath(screen); else render();
    return true;
  }
  window.addEventListener('hashchange', () => { const [role, screen] = parseHash(); if (role !== S.role || screen !== panelKey(cur())) fromHash(); });

  /* ---------- start ---------- */
  buildNav(); buildPanel(); fit();
  if (!fromHash()) render();
  if (document.fonts) { document.fonts.ready.then(() => { fit(); fitLabels(); }); document.fonts.addEventListener('loadingdone', fitLabels); }
})();
