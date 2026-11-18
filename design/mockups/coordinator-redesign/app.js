/* Univia Coordinator redesign mockup: router, screens and interactions.
   Sample data only (data.js). Nothing here talks to a server. */
(function () {
  'use strict';
  const D = window.UNIVIA;
  const SNAP = structuredClone(D);

  /* ---------- helpers ---------- */
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const I = (n, c = '') => `<svg class="i ${c}" aria-hidden="true" focusable="false"><use href="#i-${n}"></use></svg>`;
  const MS = 864e5;
  const dt = s => new Date(s + 'T12:00:00');
  const daysAgo = s => Math.max(0, Math.round((D.TODAY - dt(s)) / MS));
  const fmt = s => s ? dt(s).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' }) : '';
  const fmtMD = s => s ? dt(s).toLocaleDateString('en-US', { month: 'short', day: 'numeric' }) : '';
  const fmtMY = s => s ? dt(s).toLocaleDateString('en-US', { month: 'short', year: 'numeric' }) : '';
  const ago = s => { const n = daysAgo(s); return n === 0 ? 'Today' : n === 1 ? 'Yesterday' : `${n} days ago`; };
  const plural = (n, a, b = a + 's') => `${n} ${n === 1 ? a : b}`;
  const pct = (a, b) => b ? Math.round(a / b * 100) : 0;
  const matches = (q, hay) => q.trim().toLowerCase().split(/\s+/).filter(Boolean).every(w => hay.toLowerCase().includes(w));

  /* ---------- state ---------- */
  const S = {
    layout: 'phone', large: false, data: 'loaded',
    stack: [{ r: 'home', p: {} }],
    ui: { orgs: { f: 'all', q: '' }, requests: { f: 'all', q: '', sort: 'new' }, officers: { f: 'review', q: '' }, messages: { f: 'all', q: '' }, docs: { q: '' }, notif: { f: 'all' }, trend: 0 },
    orgTab: {}, doc: {}, scroll: {}, access: { q: '', searched: false, org: '' }, drawn: false, showAllOff: false, lastFocus: null
  };
  const UIK = { organizations: 'orgs', requests: 'requests' };
  const cur = () => S.stack[S.stack.length - 1];
  const skey = e => e.r + ':' + (e.p.id || '');

  /* ---------- data access (derived, so counts stay consistent) ---------- */
  const E = () => S.data === 'empty';
  const loaded = () => S.data === 'loaded' || E();
  const org = id => D.orgs.find(o => o.id === id);
  const reqById = id => D.requests.find(r => r.id === id);
  const orgs = () => E() ? [] : D.orgs;
  const pending = () => E() ? [] : D.requests.filter(r => !r.done);
  const pendingOf = t => pending().filter(r => r.type === t);
  function orgStatus(o) {
    if (o.base === 'inactive') return 'inactive';
    if (D.requests.some(r => !r.done && r.type === 'renewal' && r.org === o.id)) return 'renewal';
    return o.base;
  }
  const offFiles = () => E() ? [] : D.officerFiles;
  const offReview = () => offFiles().filter(f => f.status === 'review');
  const officerTotal = () => orgs().reduce((a, o) => a + o.officerList.length, 0);
  const packet = r => D.packets[r.id] || [];
  const packetUp = r => packet(r).filter(f => f.file).length;
  const sigCount = files => { const s = files.flatMap(f => f.sig || []); return { req: s.length, done: s.filter(x => x.status === 'signed').length }; };
  const everyDoc = () => [...Object.values(D.packets).flat(), ...D.officerFiles, ...D.extraDocs];
  const allDocs = () => E() ? [] : everyDoc().filter(d => d.file);
  const docById = id => everyDoc().find(d => d.id === id);
  const unread = () => D.notifications.filter(n => !n.read).length;
  const reqName = r => r.type === 'application' ? r.name : r.type === 'membership' ? r.applicant : org(r.org).name;

  const STATUS = { active: ['Active', 'ok'], renewal: ['For renewal', 'warn'], inactive: ['Inactive', 'muted'], unknown: ['Status unavailable', 'outline'] };
  const OFF = { review: ['For review', 'violet'], approved: ['Approved', 'ok'], rejected: ['Rejected', 'bad'] };
  const FSTAT = { active: ['Active', 'ok'], draft: ['Draft', 'muted'], inactive: ['Inactive', 'muted'], archived: ['Archived', 'outline'] };
  const TYPES = {
    renewal: { label: 'Renewal', icon: 'refresh', tone: 'violet', route: 'renewal-review' },
    application: { label: 'Organization application', icon: 'flag', tone: 'orange', route: 'application-review' },
    activity: { label: 'Activity proposal', icon: 'calendar', tone: 'rose', route: 'activity-proposal' },
    membership: { label: 'Membership', icon: 'user-check', tone: 'green', route: 'membership-review' }
  };
  const TABS = [['home', 'Home', 'Home', 'home'], ['organizations', 'Orgs', 'Orgs', 'building'], ['requests', 'Requests', 'Reqs', 'inbox'], ['reports', 'Reports', 'Stats', 'chart'], ['profile', 'Profile', 'Profile', 'user']];

  /* ---------- building blocks ---------- */
  const tile = (ic, tone) => `<span class="tile tone-${tone} lead" aria-hidden="true">${I(ic)}</span>`;
  const initials = n => n.replace(/^(Prof\.|Engr\.)\s*/, '').split(/\s+/).filter(w => !/^(of|and|the|&)$/i.test(w)).map(w => w[0]).slice(0, 2).join('').toUpperCase();
  const AVC = ['#5B21B6', '#0E7490', '#BE185D', '#1D4ED8', '#15803D', '#B45309', '#4338CA'];
  const personColor = n => AVC[[...n].reduce((a, c) => a + c.charCodeAt(0), 0) % AVC.length];
  const orgAv = (o, size = '') => `<span class="avatar ${size} lead" style="background:${o.color}" aria-hidden="true">${esc(o.code.slice(0, 3))}</span>`;
  const personAv = (n, size = '') => `<span class="avatar ${size} lead" style="background:${personColor(n)}" aria-hidden="true">${initials(n)}</span>`;
  const pill = (t, tone, dot = true) => `<span class="pill ${tone}${dot ? '' : ' nodot'}">${esc(t)}</span>`;
  const statusPill = s => pill(...STATUS[s]);
  function row({ lead = '', title, meta = '', trail = '', attrs = '', chev = true, cls = '' }) {
    const tag = attrs ? 'button' : 'div';
    return `<li><${tag} class="row ${cls}"${attrs ? ` type="button" ${attrs}` : ''}>${lead}<span class="row-body"><span class="row-title">${title}</span>${meta ? `<span class="row-meta">${meta}</span>` : ''}</span>${trail ? `<span class="row-trail">${trail}</span>` : ''}${chev && attrs ? I('chev', 'chev') : ''}</${tag}></li>`;
  }
  const group = (rows, cls = '') => `<ul class="group glass ${cls}">${rows}</ul>`;
  const secHd = (t, id, right = '') => `<div class="sec-hd"><h2 id="${id}">${t}</h2>${right}</div>`;
  const sec = (t, id, body, right = '') => `<section class="sec" aria-labelledby="${id}">${secHd(t, id, right)}${body}</section>`;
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
  const errorState = () => stateBox('wifi-off', 'Workspace data couldn’t load', 'Check your connection and try again. Totals stay hidden until the data loads, so nothing shows a false zero.', `<button type="button" class="btn primary" data-act="retry">${I('refresh', 'sm')}Try again</button>`);
  const skRows = (n = 5) => `<ul class="group glass" aria-busy="true" aria-label="Loading">${Array.from({ length: n }, () => `<li><div class="row"><span class="sk lead" style="width:40px;height:40px;border-radius:12px"></span><span class="row-body"><span class="sk" style="height:12px;width:62%"></span><span class="sk" style="height:10px;width:38%;margin-top:6px"></span></span></div></li>`).join('')}</ul>`;
  const guard = (fn, skel = () => skRows()) => S.data === 'loading' ? skel() : S.data === 'error' ? errorState() : fn();
  function sigLabel(f) {
    if (f.review) return pill(...OFF[f.status]);
    const s = f.sig || []; if (!s.length) return '';
    const done = s.filter(x => x.status === 'signed').length;
    if (done === s.length) return pill('Signed', 'ok');
    if (s.some(x => x.status === 'mine')) return pill('Your signature', 'violet');
    return pill(`${done} of ${s.length} signed`, 'warn');
  }

  /* ---------- Home ---------- */
  const waitText = d => d === 0 ? 'Arrived today' : `Oldest waiting ${plural(d, 'day')}`;
  const waitMeta = (d, m) => d >= 7 ? `<span class="meta-item aged">${I('clock', 'xs')}${waitText(d)}</span>` : (m || waitText(d));
  function queues() {
    const old = a => a.length ? Math.max(...a.map(x => daysAgo(x.submitted))) : 0;
    const ren = pendingOf('renewal'), mem = pendingOf('membership'), off = offReview().map(f => ({ submitted: f.date })), app = pendingOf('application'), act = pendingOf('activity');
    return [
      { t: 'Renewal packets', n: ren.length, ic: 'refresh', tone: 'violet', d: old(ren), a: 'data-tab="requests" data-f="renewal"' },
      { t: 'Membership decisions', n: mem.length, ic: 'user-check', tone: 'green', d: old(mem), m: 'Approved by Presidents, waiting for you', a: 'data-tab="requests" data-f="membership"' },
      { t: 'Officer lists', n: off.length, ic: 'id-card', tone: 'blue', d: old(off), a: 'data-go="officer-documents"' },
      { t: 'Organization applications', n: app.length, ic: 'flag', tone: 'orange', d: old(app), a: 'data-tab="requests" data-f="application"' },
      { t: 'Activity proposals', n: act.length, ic: 'calendar', tone: 'rose', d: old(act), a: 'data-tab="requests" data-f="activity"' }
    ].filter(q => q.n);
  }
  const TOOLS = [['forms', 'Forms & requirements', 'clipboard', 'violet'], ['president-access', 'President access', 'shield', 'blue'], ['officer-documents', 'Officer documents', 'id-card', 'green'],
    ['announcements', 'Announcements', 'megaphone', 'orange'], ['messages', 'Messages', 'message', 'violet'], ['new-organization', 'New organization', 'plus', 'blue']];
  function home() {
    const qs = loaded() ? queues() : [];
    const total = qs.reduce((a, q) => a + q.n, 0), oldest = qs.reduce((a, q) => Math.max(a, q.d), 0);
    const sum = S.data === 'loading' ? 'Loading your queues…' : S.data === 'error' ? 'Your queues couldn’t load. Try again below.'
      : total ? `<strong>${plural(total, 'item')}</strong> ${total === 1 ? 'needs' : 'need'} your decision. The oldest has waited ${plural(oldest, 'day')}.` : 'Nothing is waiting for you right now.';
    const actBody = guard(() => qs.length
      ? group(qs.map(q => row({ lead: tile(q.ic, q.tone), title: q.t, meta: waitMeta(q.d, q.m), trail: `<span class="count">${q.n}</span>`, attrs: q.a })).join(''))
      : stateBox('check-circle', 'You’re all caught up', 'New renewals, applications and officer lists will appear here.'), () => skRows(4));
    const os = orgs(), c = s => os.filter(o => orgStatus(o) === s).length, p = pending(), ren = pendingOf('renewal');
    const complete = ren.filter(r => packetUp(r) === packet(r).length).length, aged = p.filter(r => daysAgo(r.submitted) >= 7).length;
    const metric = m => `<button type="button" class="metric" ${m.a}><span class="m-top"><span class="m-label">${m.l}</span>${tile(m.ic, m.tone)}</span><span class="m-val">${m.v}</span><span class="m-sub">${m.s}</span></button>`;
    const metrics = S.data === 'loading' ? `<div class="metrics">${'<span class="sk sk-metric"></span>'.repeat(4)}</div>` : `<div class="metrics">${[
      { l: 'Organizations', v: os.length, s: `${c('active')} active · ${c('renewal')} for renewal`, ic: 'building', tone: 'violet', a: 'data-tab="organizations"' },
      { l: 'Pending requests', v: p.length, s: aged ? `${aged} waiting 7+ days` : 'None older than a week', ic: 'inbox', tone: 'orange', a: 'data-tab="requests"' },
      { l: 'Renewals in review', v: ren.length, s: ren.length ? `${complete} complete · ${ren.length - complete} incomplete` : 'No packets waiting', ic: 'refresh', tone: 'blue', a: 'data-tab="requests" data-f="renewal"' },
      { l: 'Active officers', v: officerTotal(), s: `Across ${plural(os.filter(o => o.officerList.length).length, 'organization')}`, ic: 'users', tone: 'green', a: 'data-go="officer-documents"' }
    ].map(metric).join('')}</div>`;
    const tools = `<div class="tools">${TOOLS.map(([r, l, ic, t]) => `<button type="button" class="tool" data-go="${r}">${tile(ic, t)}<span>${l}</span></button>`).join('')}</div>`;
    const day = D.TODAY.toLocaleDateString('en-US', { weekday: 'long', month: 'long', day: 'numeric' });
    return `<header class="topbar">
      <img class="brand-logo" src="assets/univia-logo.png" alt="" width="38" height="38">
      <div class="tb-title"><h1 id="page-title" class="brand" tabindex="-1">Univia</h1><p class="brand-sub">Coordinator workspace</p></div>
      ${bellBtn()}
      <button type="button" class="ibtn avatar-btn" data-tab="profile" aria-label="My profile">${personAv(D.me.name, 'sm')}</button>
    </header>
    <div class="home-grid">
      <div class="col">
        <section class="hero glass" aria-labelledby="greet">
          <div class="hero-photo" aria-hidden="true"></div>
          <div class="hero-copy"><p class="eyebrow">${day} · AY 2026–2027</p><h2 id="greet">Good afternoon, ${esc(D.me.first)}</h2><p class="hero-sum">${sum}</p></div>
        </section>
        ${sec('Needs your action', 'h-act', actBody, total ? `<span class="count">${total}</span>` : '')}
      </div>
      <div class="col">
        ${S.data === 'error' ? '' : sec('Overview', 'h-ov', metrics, `<button type="button" class="link" data-tab="reports">Reports ${I('chev', 'xs')}</button>`)}
        ${sec('Tools', 'h-tools', tools)}
      </div>
    </div>`;
  }

  /* ---------- Organizations ---------- */
  function orgsPage() {
    const os = orgs(), c = s => os.filter(o => orgStatus(o) === s).length, u = S.ui.orgs;
    return `${tabBar('Organizations', `<button type="button" class="btn sm primary" data-go="new-organization">${I('plus', 'sm')}New</button>${bellBtn()}`)}
    <p class="subtitle">Manage, review and monitor campus organizations.</p>
    ${searchBox('orgs', 'Search name or code', 'Search organizations')}
    ${chips('orgs', [['all', 'All', os.length], ['active', 'Active', c('active')], ['renewal', 'For renewal', c('renewal')], ['inactive', 'Inactive', c('inactive')]], u.f)}
    <div id="list" class="stack">${orgsList()}</div>`;
  }
  function orgsList() {
    return guard(() => {
      const u = S.ui.orgs;
      const rows = orgs().filter(o => (u.f === 'all' || orgStatus(o) === u.f) && matches(u.q, o.name + ' ' + o.code)).sort((a, b) => a.name.localeCompare(b.name));
      const list = rows.length
        ? `<p class="list-meta">${plural(rows.length, 'organization')} · A to Z</p>` + group(rows.map(o => row({ lead: orgAv(o), title: esc(o.name), meta: `${o.code} · ${plural(o.members, 'member')}`, trail: statusPill(orgStatus(o)), attrs: `data-go="organization" data-id="${o.id}"` })).join(''))
        : stateBox('search', 'No organizations match', u.q ? `Nothing matches “${esc(u.q)}” in this view.` : 'There are no organizations in this view yet.',
          (u.q || u.f !== 'all') ? `<button type="button" class="btn secondary" data-act="reset-filters" data-k="orgs">Clear search and filter</button>` : `<button type="button" class="btn primary" data-go="new-organization">${I('plus', 'sm')}New organization</button>`);
      return list + group(row({ lead: tile('clipboard', 'slate'), title: 'Forms & requirements', meta: 'Configure registration, renewal and submission requirements.', attrs: 'data-go="forms"' }));
    });
  }
  function officerRows(list) {
    return list.length ? group(list.map(m => row({ lead: personAv(m.name), title: esc(m.name), meta: esc(m.pos), attrs: 'data-act="legacy" data-v="student profile"' })).join(''))
      : stateBox('users', 'No assigned officers', 'Officers appear here after the President assigns them.');
  }
  const below = t => t ? 'trail-below' : '';
  const docRowGeneric = d => { const s = sigLabel(d); return row({ lead: tile('file', 'violet'), title: esc(d.file), meta: esc(d.title), trail: s, cls: below(s), attrs: `data-go="document" data-id="${d.id}"` }); };
  function orgPage(p) {
    const o = org(p.id);
    if (!o) return detailBar('Organization') + stateBox('info', 'This organization is unavailable', 'It may have been removed. Go back to the list.');
    const t = S.orgTab[o.id] ?? 0, pr = o.president, tabs = ['Overview', 'Documents', 'Officers', 'Activity'];
    return `${detailBar('Organization', `<button type="button" class="ibtn plain" data-act="org-menu" data-id="${o.id}" aria-label="More actions">${I('more')}</button>`)}
    <section class="idcard glass" aria-labelledby="org-name">
      <div class="id-top">${orgAv(o, 'xl')}<div class="id-text"><h2 id="org-name">${esc(o.name)}</h2><p>${o.code} · AY ${o.ay}</p></div></div>
      <div class="id-status">${statusPill(orgStatus(o))}${pr ? `<span>${I('shield', 'xs')}President: ${esc(pr.name)}</span>` : `<span class="warn">${I('alert', 'xs')}No President assigned</span>`}</div>
      <dl class="facts">
        <div class="fact"><dt>Members</dt><dd>${o.members}</dd></div>
        <div class="fact"><dt>Officers</dt><dd>${o.officerList.length}</dd></div>
        <div class="fact"><dt>Registered</dt><dd>${o.registered ? fmtMY(o.registered) : 'Unknown'}</dd></div>
        <div class="fact"><dt>Last renewal</dt><dd>${o.lastRenewal ? fmtMY(o.lastRenewal) : 'None'}</dd></div>
      </dl>
    </section>
    ${seg('org-tab', tabs, t, `data-id="${o.id}"`)}
    <div class="stack" role="tabpanel" aria-label="${tabs[t]}">${orgTab(o, t)}</div>`;
  }
  function orgTab(o, t) {
    if (t === 0) {
      const n = o.officerList.length;
      return `${sec('About', 'h-about', `<p class="prose glass">${esc(o.desc)}</p>`)}
      ${sec(`Officer council <span class="muted">· AY ${o.ay}</span>`, 'h-council', officerRows(o.officerList.slice(0, 3)), n > 3 ? `<button type="button" class="link" data-act="org-tab" data-v="2" data-id="${o.id}">See all ${n}</button>` : '')}
      ${sec('Management', 'h-mgmt', group(
        row({ lead: tile('shield', 'blue'), title: 'Manage President access', meta: 'Assign, replace or remove this organization’s President.', attrs: `data-go="president-access" data-id="${o.id}"` }) +
        row({ lead: tile('sliders', 'violet'), title: 'Organization profile', meta: 'Edit name, logo and cover photo; view posts and members.', attrs: 'data-act="legacy" data-v="organization profile"' }) +
        row({ lead: tile('message', 'green'), title: 'Officers & management chat', meta: 'Open the current officers’ group conversation.', attrs: `data-go="chat" data-id="${o.id}"` })))}`;
    }
    if (t === 1) {
      const ds = allDocs().filter(d => d.org === o.id);
      return (ds.length ? group(ds.map(docRowGeneric).join('')) : stateBox('file', 'No submitted documents', 'Files this organization uploads will appear here.'))
        + `<button type="button" class="btn secondary block" data-act="legacy" data-v="organization folders">${I('folder', 'sm')}Open organization folders</button>`;
    }
    if (t === 2) return officerRows(o.officerList);
    return o.events.length ? group(o.events.map(ev => row({ lead: tile('calendar', 'rose'), title: esc(ev.t), meta: `${ev.d} · ${ev.time} · ${esc(ev.v)}`, attrs: 'data-act="legacy" data-v="Events screen"' })).join(''))
      : stateBox('calendar', 'No published activities yet', 'Activities this organization publishes will appear here.');
  }

  /* ---------- Requests ---------- */
  function requestsPage() {
    const p = pending(), c = t => p.filter(r => r.type === t).length, u = S.ui.requests, off = offReview().length;
    return `${tabBar('Requests', bellBtn())}
    <p class="subtitle">Review and act on organization, membership and activity requests.</p>
    ${searchBox('requests', 'Search organization or applicant', 'Search requests')}
    ${chips('requests', [['all', 'All', p.length], ['application', 'Applications', c('application')], ['renewal', 'Renewals', c('renewal')], ['activity', 'Activities', c('activity')], ['membership', 'Memberships', c('membership')]], u.f)}
    <div id="list" class="stack">${reqList()}</div>
    ${loaded() ? sec('Related queue', 'h-rel', group(row({ lead: tile('id-card', 'blue'), title: 'Officer documents', meta: off ? `${plural(off, 'officer list')} waiting for review` : 'No officer lists waiting', trail: off ? `<span class="count">${off}</span>` : '', attrs: 'data-go="officer-documents"' }))) : ''}`;
  }
  function reqList() {
    return guard(() => {
      const u = S.ui.requests;
      const rows = pending().filter(r => (u.f === 'all' || r.type === u.f) && matches(u.q, [reqName(r), r.org ? org(r.org).name + ' ' + org(r.org).code : '', r.title || '', TYPES[r.type].label].join(' ')))
        .sort((a, b) => u.sort === 'new' ? b.submitted.localeCompare(a.submitted) : a.submitted.localeCompare(b.submitted));
      const plain = u.f === 'all' && !u.q;
      if (!rows.length) return stateBox('inbox', plain ? 'No requests waiting' : 'No requests match', plain ? 'New applications, renewals and proposals will appear here.' : 'Try another filter or search.',
        plain ? '' : `<button type="button" class="btn secondary" data-act="reset-filters" data-k="requests">Show all requests</button>`);
      return `<div class="list-tools"><span>${plural(rows.length, 'request')}</span><button type="button" class="link" data-act="sort">${I('sort', 'xs')}${u.sort === 'new' ? 'Newest first' : 'Oldest first'}</button></div>` + group(rows.map(reqRow).join(''));
    });
  }
  function reqRow(r) {
    const T = TYPES[r.type], n = daysAgo(r.submitted);
    let sub, extra = '';
    if (r.type === 'renewal') { const f = packet(r), s = sigCount(f); sub = `Renewal · AY ${r.ay}`; extra = `<span class="meta-item">${packetUp(r)}/${f.length} files</span>${s.req ? `<span class="meta-item">${s.done}/${s.req} signed</span>` : ''}`; }
    else if (r.type === 'application') { sub = 'New organization application'; extra = `<span class="meta-item">By ${esc(r.by)}</span>`; }
    else if (r.type === 'activity') { sub = `Activity · ${esc(r.title)}`; extra = `<span class="meta-item">${esc(r.date)}</span>`; }
    else { sub = `Membership · ${esc(org(r.org).name)}`; extra = '<span class="meta-item">President approved</span>'; }
    const age = n >= 7 ? `<span class="meta-item aged">${I('clock', 'xs')}Waiting ${n} days</span>` : `<span class="meta-item">${ago(r.submitted)}</span>`;
    return row({ lead: tile(T.icon, T.tone), title: esc(reqName(r)), meta: `<span>${sub}</span><span class="meta-line">${age}${extra}</span>`, attrs: `data-go="${T.route}" data-id="${r.id}"` });
  }

  /* ---------- Review screens ---------- */
  const missingReq = t => detailBar(t) + stateBox('info', 'Request unavailable', 'It may have been withdrawn.');
  function decided(r, title) {
    const how = { approved: 'approved', rejected: 'rejected', revise: 'sent back for revision' }[r.done];
    return detailBar(title) + stateBox('check-circle', 'This request was decided', `It was ${how} in this demo. Use “Reset sample data” in the panel to try again.`, '<button type="button" class="btn secondary" data-tab="requests">Back to Requests</button>');
  }
  const decisionBar = kinds => `<div class="actionbar"><div class="actionbar-in" role="group" aria-label="Decision">${kinds.map(k => ({
    reject: '<button type="button" class="btn danger" data-act="decide" data-kind="reject">Reject</button>',
    revise: '<button type="button" class="btn secondary" data-act="decide" data-kind="revise">Request revision</button>',
    approve: `<button type="button" class="btn primary" data-act="decide" data-kind="approve">${I('check', 'sm')}Approve</button>`
  }[k])).join('')}</div></div>`;
  const barFor = kinds => p => { const r = reqById(p.id); return r && !r.done ? decisionBar(kinds) : ''; };
  const sigChip = x => `<li class="sig ${x.status}">${x.status === 'signed' ? I('check-circle', 'sm') : x.status === 'mine' ? I('pen', 'sm') : I('clock', 'sm')}<span><b>${esc(x.pos)}${x.status === 'mine' ? ' (You)' : ''}</b><small>${x.status === 'signed' ? 'Signed ' + esc(x.at) : x.status === 'mine' ? 'Waiting for you' : 'Not signed yet'}</small></span></li>`;
  function packetRow(f) {
    if (!f.file) return row({ lead: `<span class="tile tone-slate lead" aria-hidden="true">${I('circle-dashed')}</span>`, title: esc(f.req), meta: 'Not uploaded yet', trail: pill('Missing', 'warn') });
    const s = sigLabel(f);
    return row({ lead: tile('check', 'green'), title: esc(f.req), meta: `${esc(f.file)} · ${f.size}`, trail: s, cls: below(s), attrs: `data-go="document" data-id="${f.id}"` });
  }
  function sigSection(files) {
    const w = files.filter(f => f.sig && f.sig.length);
    if (!w.length) return '<p class="prose glass">No signature requests are attached to this packet. Open a submitted PDF to record signatures.</p>';
    return w.map(f => `<div class="sigcard glass"><button type="button" class="sig-hd" data-go="document" data-id="${f.id}"${f.sig.some(x => x.status === 'mine') ? ' data-t="2"' : ''}><span class="row-title">${esc(f.req)}</span>${I('chev', 'chev')}</button><ul class="sigs">${f.sig.map(sigChip).join('')}</ul></div>`).join('');
  }
  function renewalPage(p) {
    const r = reqById(p.id); if (!r) return missingReq('Renewal review');
    if (r.done) return decided(r, 'Renewal review');
    const o = org(r.org), files = packet(r), up = packetUp(r), s = sigCount(files), missing = files.filter(f => !f.file);
    return `${detailBar('Renewal review')}
    <section class="card glass" aria-labelledby="sum-h">
      <div class="id-top">${orgAv(o, 'lg')}<div class="id-text"><h2 id="sum-h">${esc(o.name)}</h2><p>${o.code} · Renewing for AY ${r.ay}</p></div></div>
      <div class="sum-meta">${pill('For review', 'violet')}<span>${I('clock', 'xs')}Submitted ${fmt(r.submitted)}</span><span>${I('user', 'xs')}${esc(r.by)}</span></div>
      <div class="progress"><div class="progress-hd"><span>Requirements uploaded</span><b>${up} of ${files.length}</b></div>
        <div class="segbar" role="img" aria-label="${up} of ${files.length} requirements uploaded">${files.map(f => `<span class="${f.file ? 'on' : ''}"></span>`).join('')}</div></div>
      ${missing.length ? `<p class="note warn">${I('alert', 'sm')}<span>Missing: ${missing.map(f => esc(f.req)).join(', ')}. You can request a revision.</span></p>` : ''}
    </section>
    ${sec('Submitted documents', 'h-docs', group(files.map(packetRow).join('')))}
    ${sec('Organization signatures', 'h-sig', sigSection(files), s.req ? `<span class="sec-meta">${s.done} of ${s.req} signed</span>` : '')}
    <p class="fine">Signatures are drawn and can be added in any order. Your decision is saved separately from signatures.</p>`;
  }
  function membershipPage(p) {
    const r = reqById(p.id); if (!r) return missingReq('Membership decision');
    if (r.done) return decided(r, 'Membership decision');
    const o = org(r.org);
    return `${detailBar('Membership decision')}
    <section class="card glass" aria-labelledby="ap-h">
      <div class="id-top">${personAv(r.applicant, 'lg')}<div class="id-text"><h2 id="ap-h">${esc(r.applicant)}</h2><p>${r.studentId} · ${esc(r.program)}, ${r.year}</p></div></div>
      <div class="sum-meta">${pill('Your decision', 'violet')}<span>${I('building', 'xs')}${esc(o.name)}</span></div>
    </section>
    ${sec('Progress', 'h-prog', `<div class="card glass"><ol class="steps">
      <li><span class="dotc">${I('check', 'xs')}</span><span><b>Submitted</b>${fmt(r.submitted)} · ${esc(r.form)}</span></li>
      <li><span class="dotc">${I('check', 'xs')}</span><span><b>Approved by the President</b>${esc(o.president ? o.president.name : 'President')} · ${fmt(r.presidentApproved)}</span></li>
      <li class="now"><span class="dotc">${I('clock', 'xs')}</span><span><b>Your decision</b>${esc(o.code)}’s membership form requires Coordinator approval after the President.</span></li>
    </ol></div>`)}
    ${sec('Answers', 'h-ans', `<dl class="qa glass">${r.answers.map(([q, a]) => `<div><dt>${esc(q)}</dt><dd>${esc(a)}</dd></div>`).join('')}</dl>`, `<span class="sec-meta">${esc((r.form.split('·')[1] || '').trim())}</span>`)}
    ${sec('Attachments', 'h-att', group(r.files.map(([n, s]) => row({ lead: tile('paperclip', 'slate'), title: esc(n), meta: s, attrs: 'data-act="legacy" data-v="attachment in the browser"' })).join('')))}`;
  }
  function applicationPage(p) {
    const r = reqById(p.id); if (!r) return missingReq('Organization application');
    if (r.done) return decided(r, 'Organization application');
    return `${detailBar('Organization application')}
    <section class="card glass" aria-labelledby="app-h">
      <div class="id-top">${tile('flag', 'orange')}<div class="id-text"><h2 id="app-h">${esc(r.name)}</h2><p>Proposed code ${r.code} · ${plural(r.proposedMembers, 'founding member')}</p></div></div>
      <div class="sum-meta">${pill('For review', 'violet')}<span>${I('clock', 'xs')}Submitted ${fmt(r.submitted)}</span></div>
    </section>
    <p class="note info">${I('info', 'sm')}<span>New student registrations are closed; this request arrived earlier. Approving creates the organization, then you assign its President.</span></p>
    ${sec('Details', 'h-det', `<dl class="kv glass"><div><dt>Submitted by</dt><dd>${esc(r.by)}</dd></div><div><dt>Adviser</dt><dd>${esc(r.adviser)}</dd></div><div><dt>Founding members</dt><dd>${r.proposedMembers}</dd></div></dl>`)}
    ${sec('Purpose', 'h-pur', `<p class="prose glass">${esc(r.purpose)}</p>`)}
    ${sec('Documents', 'h-adoc', group(r.files.map(([n, s]) => row({ lead: tile('file', 'violet'), title: esc(n), meta: s, attrs: 'data-act="legacy" data-v="document viewer"' })).join('')))}`;
  }
  function activityPage(p) {
    const r = reqById(p.id); if (!r) return missingReq('Activity proposal');
    const o = org(r.org);
    return `${detailBar('Activity proposal')}
    <section class="card glass" aria-labelledby="act-h">
      <div class="id-top">${tile('calendar', 'rose')}<div class="id-text"><h2 id="act-h">${esc(r.title)}</h2><p>${esc(o.name)}</p></div></div>
      <div class="sum-meta">${pill('Pending', 'violet')}<span>${I('clock', 'xs')}Submitted ${fmt(r.submitted)}</span></div>
    </section>
    ${sec('Details', 'h-det', `<dl class="kv glass"><div><dt>Date</dt><dd>${esc(r.date)}</dd></div><div><dt>Time</dt><dd>${esc(r.time)}</dd></div><div><dt>Venue</dt><dd>${esc(r.venue)}</dd></div><div><dt>Expected attendance</dt><dd>${r.expected}</dd></div><div><dt>Proposed by</dt><dd>${esc(r.by)}</dd></div></dl>`)}
    ${sec('Description', 'h-desc', `<p class="prose glass">${esc(r.desc)}</p>`)}
    <p class="note info">${I('info', 'sm')}<span>Activity proposals have no approval step in the current workflow. Open the organization’s activities to follow up, or message its officers.</span></p>
    <div class="btn-row"><button type="button" class="btn secondary" data-go="chat" data-id="${o.id}">${I('message', 'sm')}Message</button><button type="button" class="btn primary" data-act="legacy" data-v="Events screen">${I('calendar', 'sm')}Open activities</button></div>`;
  }

  /* ---------- Officer documents ---------- */
  function officersPage() {
    const u = S.ui.officers, f = offFiles(), c = s => f.filter(x => x.status === s).length;
    return `${detailBar('Officer documents')}
    <p class="subtitle">Review uploaded officer lists. An assigned position alone is not a submission.</p>
    ${chips('officers', [['review', 'For review', c('review')], ['approved', 'Approved', c('approved')], ['rejected', 'History', c('rejected')]], u.f)}
    ${searchBox('officers', 'Search organization or file', 'Search officer documents')}
    <div id="list" class="stack">${officerList()}</div>`;
  }
  function officerList() {
    return guard(() => {
      const u = S.ui.officers;
      const rows = offFiles().filter(f => f.status === u.f && matches(u.q, org(f.org).name + ' ' + f.file));
      const list = rows.length ? group(rows.map(f => {
        const o = org(f.org);
        return row({ lead: orgAv(o), title: esc(o.name), meta: `<span>${esc(f.file)} · ${fmtMD(f.date)}</span>${f.classified ? '<span>Classified as an officer list</span>' : `<span class="meta-item aged">${I('alert', 'xs')}Matched by filename only</span>`}`, trail: sigLabel(f), cls: 'trail-below', attrs: `data-go="document" data-id="${f.id}" data-t="1"` });
      }).join('')) : stateBox('id-card', 'Nothing in this view', u.f === 'review' ? 'No officer lists are waiting. New uploads appear here.' : 'No officer lists match this view.');
      const offs = orgs().flatMap(o => o.officerList.map(m => ({ ...m, o }))).filter(m => matches(u.q, m.name + ' ' + m.o.name + ' ' + m.o.code));
      const shown = S.showAllOff ? offs : offs.slice(0, 6);
      return list + sec('Assigned officers', 'h-assigned', offs.length
        ? group(shown.map(m => row({ lead: personAv(m.name), title: esc(m.name), meta: `${esc(m.pos)} · ${esc(m.o.code)}`, attrs: 'data-act="legacy" data-v="student profile"' })).join(''))
          + (offs.length > 6 ? `<button type="button" class="btn secondary block" data-act="toggle-off">${S.showAllOff ? 'Show fewer' : `Show all ${offs.length}`}</button>` : '')
        : stateBox('users', 'No assigned officers', 'Officers appear after Presidents assign them.'), `<span class="sec-meta">${offs.length}</span>`);
    });
  }

  /* ---------- Document viewer and signing ---------- */
  const SCRIB = ['M4 30c6-12 12-22 16-14s-5 17 1 15 9-17 15-15-2 13 4 11 8-9 12-7 3 7 9 5 9-7 15-5',
    'M6 26c10-2 14-18 20-14s-8 16-2 15 12-12 18-12-4 10 2 10 10-8 16-6 6 4 12 2',
    'M5 28c4-10 10-18 14-12s-4 14 2 13 8-15 13-13 0 11 6 9 6-8 11-6 5 6 10 4 7-6 12-4'];
  const scribble = i => `<svg viewBox="0 0 110 40"><path d="${SCRIB[i % 3]}" fill="none" stroke="#1d2a6b" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>`;
  function paper(d, st) {
    const w = Math.round((S.layout === 'tablet' ? 300 : 220) * st.zoom / 100), o = org(d.org), first = st.page === 1;
    const body = first ? (d.review
      ? `<table class="pp-table"><tr><th>Position</th><th>Name</th></tr>${o.officerList.slice(0, 7).map(m => `<tr><th>${esc(m.pos)}</th><td>${esc(m.name)}</td></tr>`).join('')}</table>`
      : `<div class="pp-field"><span>Name of organization:</span><span>${esc(o.name)}</span></div><div class="pp-field"><span>Acronym:</span><span>${o.code}</span></div>
         <div class="pp-field"><span>Number of members:</span><span>${o.members}</span></div><div class="pp-field"><span>President:</span><span>${esc(o.president ? o.president.name : '')}</span></div>
         <div class="pp-lines">${'<span></span>'.repeat(4)}</div>`)
      : `<div class="pp-lines">${Array.from({ length: 14 }, (_, i) => `<span style="width:${70 + (i * 37) % 30}%"></span>`).join('')}</div>`;
    const sigs = first && d.sig.length ? `<div class="pp-sigs">${d.sig.map((x, i) => `<div class="pp-sig"><div class="pp-mark">${x.status === 'signed' ? (x.img ? `<img src="${x.img}" alt="">` : scribble(i)) : ''}</div><div class="ln">${esc(x.pos)}</div></div>`).join('')}</div>` : '';
    return `<div class="paper" style="--pw:${w}px;width:${w}px" aria-hidden="true">
      <div class="pp-head"><img src="assets/univia-logo.png" alt=""><div><b>OFFICE OF STUDENT AFFAIRS</b><span>Balilihan Campus</span></div></div>
      <div class="pp-title">${esc(d.title.toUpperCase())}</div><div class="pp-sub">Academic Year ${d.ay}</div>${body}${sigs}<div class="pp-foot">Page ${st.page} of ${d.pages}</div></div>`;
  }
  function documentPage(p) {
    const d = docById(p.id); if (!d) return detailBar('Document') + stateBox('file', 'This document is unavailable', 'It may have been replaced or removed.');
    const st = S.doc[d.id] || (S.doc[d.id] = { tab: 0, page: 1, zoom: 100 });
    if (p.t != null) { st.tab = +p.t; delete p.t; }
    const o = org(d.org), tabs = ['Preview', d.review ? 'Review' : 'Signatures', 'Sign'];
    return `${detailBar('Document', `<button type="button" class="ibtn plain" data-act="doc-info" data-id="${d.id}" aria-label="Document details">${I('info')}</button>`)}
    <section class="filecard glass">${tile('file', 'violet')}<div class="id-text"><h2>${esc(d.file)}</h2><p>${esc(o.name)} · ${plural(d.pages, 'page')} · ${d.size}</p></div></section>
    ${seg('doc-tab', tabs, st.tab, `data-id="${d.id}"`)}
    <div class="stack" role="tabpanel" aria-label="${tabs[st.tab]}">${[docPreview, docSigs, docSign][st.tab](d, st)}</div>`;
  }
  function docPreview(d, st) {
    return `<div class="viewer glass">
      <div class="paper-wrap" tabindex="0" role="img" aria-label="${esc(d.title)}, page ${st.page} of ${d.pages}">${paper(d, st)}</div>
      <div class="viewer-ctl">
        <button type="button" class="ibtn" data-act="page" data-v="-1" aria-label="Previous page"${st.page <= 1 ? ' disabled' : ''}>${I('chev-left')}</button>
        <span class="pg" aria-live="polite">Page ${st.page} of ${d.pages}</span>
        <button type="button" class="ibtn" data-act="page" data-v="1" aria-label="Next page"${st.page >= d.pages ? ' disabled' : ''}>${I('chev')}</button>
        <span class="vsep" aria-hidden="true"></span>
        <button type="button" class="ibtn" data-act="zoom" data-v="-1" aria-label="Zoom out"${st.zoom <= 60 ? ' disabled' : ''}>${I('zoom-out')}</button>
        <span class="zoomv" aria-live="polite">${st.zoom}%</span>
        <button type="button" class="ibtn" data-act="zoom" data-v="1" aria-label="Zoom in"${st.zoom >= 200 ? ' disabled' : ''}>${I('zoom-in')}</button>
      </div>
    </div>
    <div class="btn-row"><button type="button" class="btn secondary" data-act="legacy" data-v="original file in the browser">${I('external', 'sm')}Open original</button><button type="button" class="btn primary" data-act="doc-tab" data-v="2" data-id="${d.id}">${I('pen', 'sm')}Sign this page</button></div>`;
  }
  function docSigs(d) {
    let html = '';
    if (d.review) {
      html += sec('Document review', 'h-rev', `<dl class="kv glass"><div><dt>Requested reviewer</dt><dd>Coordinator (You)</dd></div><div><dt>Status</dt><dd>${sigLabel(d)}</dd></div>${d.remarks ? `<div><dt>Remarks</dt><dd>${esc(d.remarks)}</dd></div>` : ''}</dl>
        ${d.status === 'review' ? `<div class="card glass">
          ${d.classified ? '' : `<p class="note warn">${I('alert', 'sm')}<span>This file was matched by its name only. Confirm it is the officer list before marking it reviewed.</span></p>`}
          <div class="field"><label for="rv-remarks">Review remarks <span class="opt">Required to reject</span></label><textarea id="rv-remarks" class="input" rows="3" placeholder="Notes for the organization" aria-describedby="rv-err"></textarea><p id="rv-err" class="err" hidden>${I('alert', 'sm')}Add a reason for rejecting this review.</p></div>
          <div class="btn-row"><button type="button" class="btn danger" data-act="doc-review" data-v="rejected" data-id="${d.id}">Reject review</button><button type="button" class="btn primary" data-act="doc-review" data-v="approved" data-id="${d.id}">${I('check', 'sm')}Mark reviewed</button></div>
        </div>` : ''}`);
    }
    html += sec('Required signatures', 'h-req', d.sig.length ? group(d.sig.map(x => row({
      lead: x.status === 'signed' ? tile('check', 'green') : x.status === 'mine' ? tile('pen', 'violet') : tile('clock', 'orange'),
      title: esc(x.pos) + (x.status === 'mine' ? ' (You)' : ''),
      meta: x.status === 'signed' ? `${esc(x.name)} · Signed ${esc(x.at)}` : x.status === 'mine' ? 'Draw your signature in the Sign view' : `${esc(x.name)} · Not signed yet`,
      trail: x.status === 'signed' ? pill('Signed', 'ok') : x.status === 'mine' ? pill('Your signature', 'violet') : pill('Pending', 'warn')
    })).join('')) : '<p class="prose glass">No signature request has been created for this document.</p>');
    return html;
  }
  function docSign(d, st) {
    const mine = d.sig.some(x => x.status === 'mine'), recorded = d.sig.some(x => x.status === 'signed');
    return `<section class="sec" aria-labelledby="h-draw">${secHd('Draw your signature', 'h-draw', '<button type="button" class="link" data-act="sig-clear">Clear</button>')}
      <p class="hint-line">Use your finger or a stylus. It goes at the bottom of page ${st.page} of ${d.pages}. <button type="button" class="link inline" data-act="doc-tab" data-v="0" data-id="${d.id}">Change page</button></p>
      <div class="sigpad"><canvas id="sigcanvas" role="img" aria-label="Signature drawing area"></canvas><span class="baseline" aria-hidden="true"></span><span class="ph" id="sigph">Sign above the line</span></div>
    </section>
    ${mine ? `<button type="button" class="btn primary block" id="btn-record" data-act="sign-record" data-id="${d.id}" disabled>${I('pen', 'sm')}Sign document</button>` : ''}
    <button type="button" class="btn secondary block" id="btn-export" data-act="sign-export" data-id="${d.id}"${recorded ? '' : ' disabled'}>${I('download', 'sm')}Save signed copy</button>
    <p class="fine">${mine ? 'Sign document records your requested signature against your verified account. ' : 'No signature is requested from you on this file. '}Save signed copy exports a separate PDF with recorded signatures and your drawing. It doesn’t upload a replacement or change the review status.</p>`;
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
    const mark = () => {
      if (S.drawn) return; S.drawn = true; $('#sigph').hidden = true;
      const r = $('#btn-record'); if (r) r.disabled = false; $('#btn-export').disabled = false;
    };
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

  /* ---------- Reports ---------- */
  function donut(parts, total) {
    const R = 46, C = 2 * Math.PI * R, live = parts.filter(p => p.v), gap = live.length > 1 ? 2.5 : 0;
    let off = 0;
    const segs = total ? live.map(p => {
      const len = p.v / total * C;
      const s = `<circle r="${R}" cx="60" cy="60" fill="none" stroke="${p.col}" stroke-width="15" stroke-dasharray="${Math.max(0.1, len - gap).toFixed(2)} ${C.toFixed(2)}" stroke-dashoffset="${(-off).toFixed(2)}" transform="rotate(-90 60 60)"/>`;
      off += len; return s;
    }).join('') : '';
    return `<svg class="donut" viewBox="0 0 120 120" role="img" aria-label="${parts.map(p => `${p.l} ${p.v}`).join(', ')}. ${total} organizations in total."><circle r="${R}" cx="60" cy="60" fill="none" stroke="#ECE5F5" stroke-width="15"/>${segs}<text x="60" y="61" text-anchor="middle" class="d-num">${total}</text><text x="60" y="76" text-anchor="middle" class="d-lbl">organizations</text></svg>`;
  }
  function trendChart(vals, labels) {
    const W = 320, H = 156, pl = 26, pr = 12, pt = 20, pb = 26;
    const max = Math.max(4, Math.ceil(Math.max(...vals) / 4) * 4);
    const x = i => pl + i * (W - pl - pr) / (vals.length - 1), y = v => pt + (H - pt - pb) * (1 - v / max);
    const pts = vals.map((v, i) => [x(i), y(v)]);
    const line = pts.map((p, i) => (i ? 'L' : 'M') + p[0].toFixed(1) + ' ' + p[1].toFixed(1)).join(' ');
    const area = `${line} L${x(vals.length - 1).toFixed(1)} ${y(0)} L${x(0)} ${y(0)} Z`;
    const L = pts[pts.length - 1];
    return `<svg class="trend" viewBox="0 0 ${W} ${H}" role="img" aria-label="Submissions per month: ${labels.map((l, i) => `${l} ${vals[i]}`).join(', ')}">
      <defs><linearGradient id="tg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#7C3AED" stop-opacity=".26"/><stop offset="1" stop-color="#7C3AED" stop-opacity="0"/></linearGradient></defs>
      ${[0, max / 2, max].map(g => `<line class="g" x1="${pl}" x2="${W - pr}" y1="${y(g)}" y2="${y(g)}"/><text class="ax" x="${pl - 7}" y="${y(g) + 3.5}" text-anchor="end">${g}</text>`).join('')}
      <path d="${area}" fill="url(#tg)"/><path d="${line}" fill="none" stroke="#6D28D9" stroke-width="2.2" stroke-linejoin="round" stroke-linecap="round"/>
      ${pts.map((p, i) => `<circle class="${i === pts.length - 1 ? 'pt-last' : 'pt'}" cx="${p[0].toFixed(1)}" cy="${p[1].toFixed(1)}" r="${i === pts.length - 1 ? 4.6 : 2.8}"/>`).join('')}
      <text class="lastv" x="${L[0].toFixed(1)}" y="${(L[1] - 10).toFixed(1)}" text-anchor="middle">${vals[vals.length - 1]}</text>
      ${labels.map((l, i) => `<text class="ax" x="${x(i).toFixed(1)}" y="${H - 7}" text-anchor="middle">${l}</text>`).join('')}
    </svg>`;
  }
  function reportsPage() {
    return `${tabBar('Reports')}<p class="subtitle">Monitor organizations, submissions and renewal status.</p>
    ${guard(reportsBody, () => `<div class="kpis">${'<span class="sk sk-metric"></span>'.repeat(4)}</div><span class="sk" style="height:200px;border-radius:20px"></span><span class="sk" style="height:240px;border-radius:20px"></span>`)}`;
  }
  function reportsBody() {
    const os = orgs(), n = os.length, c = s => os.filter(o => orgStatus(o) === s).length;
    const parts = [{ l: 'Active', v: c('active'), col: '#2F8F6B' }, { l: 'For renewal', v: c('renewal'), col: '#D97706' }, { l: 'Inactive', v: c('inactive'), col: '#8B7FA0' }, { l: 'Status unavailable', v: c('unknown'), col: '#BCB0CE', dashed: true }];
    const kp = (l, v, s) => `<div class="kpi"><b>${v}</b><span>${l}</span><small>${s}</small></div>`;
    const t = D.trend, k = S.ui.trend;
    const series = E() ? [0, 0, 0, 0, 0, 0] : [t.applications.map((a, i) => a + t.renewals[i]), t.applications, t.renewals, t.activities][k];
    const total = series.reduce((a, b) => a + b, 0), peak = Math.max(...series);
    const what = ['applications and renewals', 'organization applications', 'renewal packets', 'activity proposals'][k];
    return `<div class="kpis">${kp('Total organizations', n, 'All statuses')}${kp('Active', c('active'), `${pct(c('active'), n)}% of total`)}${kp('For renewal', c('renewal'), `${pct(c('renewal'), n)}% of total`)}${kp('Inactive', c('inactive'), `${pct(c('inactive'), n)}% of total`)}</div>
    <section class="chart-card glass" aria-labelledby="h-donut"><div class="chart-hd"><h2 id="h-donut">Renewal status</h2><span class="sec-meta">${plural(n, 'organization')}</span></div>
      <div class="donut-wrap">${donut(parts, n)}<ul class="legend">${parts.map(p => `<li><span class="sw${p.dashed ? ' dashed' : ''}" style="background:${p.col}"></span><span>${p.l}</span><span class="v">${p.v}</span><span class="p">${pct(p.v, n)}%</span></li>`).join('')}</ul></div>
    </section>
    <section class="chart-card glass" aria-labelledby="h-trend"><div class="chart-hd"><h2 id="h-trend">Submissions, last 6 months</h2></div>
      ${seg('trend', ['Overview', 'Applications', 'Renewals', 'Activities'], k, '', 'small')}
      ${trendChart(series, t.months)}
      <p class="chart-sum">${total ? `<b>${total}</b> ${what} since June. Peak: ${t.months[series.indexOf(peak)]} (${peak}).` : 'No submissions in the last 6 months.'}${k === 0 ? ' Overview counts applications and renewals.' : ''}</p>
    </section>
    <section class="card glass" aria-labelledby="h-exp"><div class="id-top">${tile('download', 'blue')}<div class="id-text"><h2 id="h-exp">Organization report</h2><p>CSV · ${plural(n, 'organization')} · name, code, status, members, academic year</p></div></div>
      <button type="button" class="btn primary block" data-act="export"${n ? '' : ' disabled'}>Generate report</button></section>`;
  }

  /* ---------- Messages ---------- */
  function messagesPage() {
    return `${detailBar('Messages')}<p class="subtitle">Communicate with organization managers and officers.</p>
    ${searchBox('messages', 'Search conversations')}
    ${chips('messages', [['all', 'All'], ['orgs', 'Organizations'], ['managers', 'Managers']], S.ui.messages.f, false)}
    <div id="list" class="stack">${msgList()}</div>`;
  }
  const msgTrail = t => `<span class="msg-trail"><span>${esc(t.time)}</span>${t.unread ? `<span class="count sm">${t.unread}</span>` : ''}</span>`;
  function msgList() {
    return guard(() => {
      const u = S.ui.messages, out = [];
      if (u.f !== 'orgs' && matches(u.q, 'Organization Managers')) {
        const t = D.threads.managers;
        out.push(sec('Pinned', 'h-pin', group(row({ lead: tile('users', 'violet'), title: 'Organization Managers', meta: `<span class="clamp">${esc(t.preview)}</span>`, trail: msgTrail(t), attrs: 'data-go="chat" data-id="managers"' }))));
      }
      if (u.f !== 'managers') {
        const order = Object.keys(D.threads), rank = id => { const i = order.indexOf(id); return i < 0 ? 99 : i; };
        const list = orgs().filter(o => matches(u.q, o.name + ' ' + o.code)).sort((a, b) => rank(a.id) - rank(b.id) || a.name.localeCompare(b.name));
        out.push(list.length ? sec('Organizations', 'h-convs', group(list.map(o => {
          const t = D.threads[o.id];
          return row({ lead: orgAv(o), title: esc(o.name), meta: `<span class="clamp">${t ? esc(t.preview) : 'Organization conversation'}</span>`, trail: t ? msgTrail(t) : '', attrs: `data-go="chat" data-id="${o.id}"` });
        }).join(''))) : stateBox('message', 'No conversations match', 'Try another name or code.'));
      }
      return out.join('');
    });
  }
  const bubble = m => `<div class="bubble ${m.me ? 'me' : 'them'}">${m.me ? '' : `<span class="who">${esc(m.who)}</span>`}${esc(m.text)}<time>${esc(m.t)}</time></div>`;
  function chatPage(p) {
    const mgr = p.id === 'managers', o = mgr ? null : org(p.id);
    const t = D.threads[p.id] || (D.threads[p.id] = { msgs: [], preview: '', time: '', unread: 0 });
    t.unread = 0;
    return `<header class="topbar detail"><button type="button" class="ibtn plain" data-act="back" aria-label="Back">${I('arrow-left')}</button>${mgr ? tile('users', 'violet') : orgAv(o, 'sm')}
      <div class="tb-title"><h1 id="page-title" tabindex="-1">${esc(mgr ? 'Organization Managers' : o.name)}</h1><p class="tb-sub">${mgr ? 'Coordinator and organization managers' : 'Officers & management'}</p></div></header>
    <div class="chat" id="chat">${t.msgs.length ? '<span class="day">Today</span>' + t.msgs.map(bubble).join('') : stateBox('message', 'No messages yet', 'Start the conversation below.')}</div>`;
  }

  /* ---------- Profile and settings ---------- */
  function profilePage() {
    const me = D.me;
    return `${tabBar('Profile')}
    <section class="idcard glass profile-card" aria-labelledby="me-name"><div class="id-top">${personAv(me.name, 'xl')}<div class="id-text"><h2 id="me-name">${esc(me.name)}</h2><p>${esc(me.email)}</p><div class="role">${pill('Coordinator', 'violet', false)}</div></div></div>
      <button type="button" class="btn secondary sm" data-act="legacy" data-v="profile editor">${I('pen', 'sm')}Edit profile</button></section>
    ${sec('Coordinator workspace', 'h-ws', group(
      row({ lead: tile('building', 'violet'), title: 'Coordinator tools', meta: 'Organizations, requests and renewals', attrs: 'data-tab="organizations"' }) +
      row({ lead: tile('file', 'blue'), title: 'Documents', meta: 'Search submitted files and their signatures', attrs: 'data-go="all-documents"' }) +
      row({ lead: tile('pen', 'green'), title: 'Signature & security', meta: 'How signing and signed copies work', attrs: 'data-act="security"' }) +
      row({ lead: tile('download', 'orange'), title: 'Reports & exports', meta: 'Generate and download organization reports', attrs: 'data-tab="reports"' }) +
      row({ lead: tile('message', 'violet'), title: 'Messages', meta: 'Organization managers and officer conversations', attrs: 'data-go="messages"' })))}
    ${sec('Account & app', 'h-acc', group(
      row({ lead: tile('bell', 'slate'), title: 'Notification preferences', attrs: 'data-go="app-settings"' }) +
      row({ lead: tile('sliders', 'slate'), title: 'App settings', attrs: 'data-go="app-settings"' }) +
      row({ lead: tile('help', 'slate'), title: 'Help & support', attrs: 'data-act="help"' })))}
    ${group(row({ lead: tile('logout', 'rose'), title: '<span class="danger-text">Sign out</span>', attrs: 'data-act="signout"', chev: false }))}`;
  }
  const SUPPORT = 'Organization applications and renewals are reviewed in Requests. Use Documents to preview submissions and export signed PDF copies. Organization access is assigned by authorized administrators.';
  function settingsPage() {
    return `${detailBar('App settings')}
    ${sec('Preferences', 'h-pref', group(row({ lead: tile('bell', 'slate'), title: 'Notification preferences', meta: 'Manage this app’s notifications in Android settings.', trail: I('external', 'sm'), attrs: 'data-act="legacy" data-v="Android notification settings"' })))}
    <p class="fine">Essential account security emails are managed separately from Android notifications.</p>
    ${sec('Account', 'h-acct', group(row({ lead: tile('user', 'slate'), title: 'Edit profile', attrs: 'data-act="legacy" data-v="profile editor"' }) + row({ lead: tile('pen', 'slate'), title: 'Signature & security', attrs: 'data-act="security"' })))}
    ${sec('Support', 'h-sup', `<p class="prose glass">${SUPPORT}</p>`)}
    <button type="button" class="btn danger block" data-act="signout">${I('logout', 'sm')}Sign out</button>`;
  }
  function notifPage() {
    const u = S.ui.notif, n = unread();
    const body = guard(() => {
      const list = E() ? [] : D.notifications.filter(x => u.f === 'all' || !x.read);
      if (!list.length) return stateBox('bell', u.f === 'unread' ? 'No unread notifications' : 'No notifications yet', 'Submissions, decisions and access changes appear here.');
      return ['Today', 'Earlier'].map(w => {
        const g = list.filter(x => x.when === w);
        return g.length ? sec(w, 'h-' + w, group(g.map(x => row({ cls: 'notif-row', lead: tile(x.ic, x.tone), title: x.text, meta: x.time, trail: x.read ? '' : '<span class="unread-dot"></span><span class="sr">Unread</span>', attrs: `data-act="notif" data-id="${x.id}"` })).join(''))) : '';
      }).join('');
    });
    return `${detailBar('Notifications', n ? '<button type="button" class="link" data-act="read-all">Mark all read</button>' : '')}
    ${chips('notif', [['all', 'All', D.notifications.length], ['unread', 'Unread', n]], u.f)}
    <div class="stack">${body}</div>`;
  }

  /* ---------- Forms, access, creation, announcements, documents ---------- */
  function formsPage() {
    return `${detailBar('Forms & requirements', `<button type="button" class="btn sm primary" data-act="legacy" data-v="form builder">${I('plus', 'sm')}New</button>`)}
    <p class="subtitle">Configure campus processes. Applicants always see the active published version.</p>
    ${sec('Campus processes', 'h-camp', group(D.forms.campus.map(f => row({
      lead: tile('clipboard', f.status === 'active' ? 'violet' : 'slate'), title: esc(f.title),
      meta: `<span>${f.status === 'draft' ? 'Not published' : `Version ${f.version}`} · ${plural(f.docs, 'document')} · ${plural(f.questions, 'question')}</span><span>${esc(f.due)}</span>`,
      trail: pill(...FSTAT[f.status]), attrs: f.id === 'f-renewal' ? `data-go="form-detail" data-id="${f.id}"` : 'data-act="legacy" data-v="form builder"'
    })).join('')))}
    ${sec('Organization forms', 'h-orgf', group(D.forms.org.map(f => {
      const o = org(f.org);
      return row({ lead: orgAv(o), title: `${esc(o.code)} · ${esc(f.title)}`, meta: `${f.status === 'draft' ? 'Draft' : `Version ${f.version}`}${f.coord ? ' · Needs your approval after the President' : ''}`, trail: pill(...FSTAT[f.status]), attrs: 'data-act="legacy" data-v="read-only form preview"' });
    }).join('')), '<span class="sec-meta">Read-only</span>')}`;
  }
  function formDetailPage(p) {
    const f = D.forms.campus.find(x => x.id === p.id) || D.forms.campus[0];
    return `${detailBar(esc(f.title))}
    <section class="card glass" aria-labelledby="fd-h"><div class="id-top">${tile('clipboard', 'violet')}<div class="id-text"><h2 id="fd-h">${esc(f.title)}</h2><p>Campus process · ${esc(f.type)}</p></div>${pill(...FSTAT[f.status])}</div>
      <div class="sum-meta"><span>${I('check-circle', 'xs')}Version ${f.version} published Nov 8, 2026</span><span>${I('pen', 'xs')}No unpublished changes</span></div></section>
    ${sec('Settings', 'h-set', '<dl class="kv glass"><div><dt>Opens</dt><dd>Nov 1, 2026</dd></div><div><dt>Deadline</dt><dd>Nov 30, 2026, 11:59 PM (Asia/Manila)</dd></div><div><dt>Revision requests</dt><dd>Allowed</dd></div></dl>')}
    ${sec('Required documents', 'h-rdocs', group(D.forms.renewalDocs.map(([t, fm, sg], i) => row({ lead: `<span class="tile tone-violet lead" aria-hidden="true"><b>${i + 1}</b></span>`, title: esc(t), meta: `${fm} · Required${sg ? ` · Signed by ${sg}` : ''}` })).join('')), `<span class="sec-meta">${D.forms.renewalDocs.length}</span>`)}
    ${sec('Questions', 'h-q', group(D.forms.renewalQuestions.map(([q, k]) => row({ lead: tile('help', 'slate'), title: esc(q), meta: `${k} · Required` })).join('')))}
    <div class="btn-row"><button type="button" class="btn secondary" data-act="versions">Version history</button><button type="button" class="btn primary" data-act="legacy" data-v="form builder">${I('pen', 'sm')}Edit draft</button></div>
    ${f.status === 'active' ? `<button type="button" class="btn ghost" data-act="deactivate" data-id="${f.id}">Deactivate this form</button>` : `<button type="button" class="btn ghost" data-act="form-status" data-v="active" data-id="${f.id}">Activate this form</button>`}`;
  }
  function presCard(o) {
    const pr = o.president;
    if (!pr) return `<div class="card glass"><div class="id-top">${tile('alert', 'orange')}<div class="id-text"><h2>No President assigned</h2><p>Find a verified account below to assign one.</p></div></div></div>`;
    return `<div class="card glass"><div class="id-top">${personAv(pr.name, 'lg')}<div class="id-text"><h2>${esc(pr.name)}</h2><p>School ID ${pr.sid} · President since ${fmt(pr.since)}</p></div></div>
      <div class="btn-row"><button type="button" class="btn danger" data-act="pres-remove" data-id="${o.id}">Remove</button><button type="button" class="btn secondary" data-act="focus-find">Replace</button></div></div>`;
  }
  function accResults(o) {
    const a = S.access; if (!o || !a.searched || !a.q.trim()) return '';
    const q = a.q.trim().toLowerCase();
    const m = D.accounts.filter(x => x.sid === q || x.name.toLowerCase().includes(q) || `bal_${x.sid}`.includes(q));
    if (!m.length) return stateBox('search', 'No verified account matches', 'Check the School ID, or ask the student to finish verification first.');
    if (m.length > 1) return `<p class="note warn">${I('alert', 'sm')}<span>${m.length} accounts match “${esc(a.q)}”. Enter the full School ID to choose one.</span></p>` + group(m.map(x => row({ lead: personAv(x.name), title: esc(x.name), meta: `${x.sid} · ${esc(x.program)}` })).join(''));
    const x = m[0], same = o.president && o.president.sid === x.sid;
    return `<div class="card glass"><div class="id-top">${personAv(x.name, 'lg')}<div class="id-text"><h2>${esc(x.name)}</h2><p>${x.sid} · ${esc(x.program)}</p></div>${pill('Verified', 'ok')}</div>
      ${same ? `<p class="note info">${I('info', 'sm')}<span>This account is already the President.</span></p>` : `<button type="button" class="btn primary block" data-act="pres-assign" data-id="${o.id}" data-sid="${x.sid}">${o.president ? `Replace ${esc(o.president.name.split(' ')[0])} with ${esc(x.name.split(' ')[0])}` : `Assign ${esc(x.name)} as President`}</button>`}</div>`;
  }
  function accessPage(p) {
    const id = p.id || S.access.org, o = id ? org(id) : null, h = o ? (D.history[o.id] || []) : [];
    return `${detailBar('President access')}
    <p class="subtitle">Assign, replace or remove an organization’s President. Each change is saved on its own and recorded.</p>
    <div class="field"><label for="acc-org">Organization</label><div class="select-wrap"><select id="acc-org" class="input" data-change="acc-org"><option value="">Choose an organization</option>${D.orgs.slice().sort((a, b) => a.name.localeCompare(b.name)).map(x => `<option value="${x.id}"${x.id === id ? ' selected' : ''}>${esc(x.name)}</option>`).join('')}</select>${I('chev-down', 'sm')}</div></div>
    ${o ? `${sec('Current President', 'h-cur', presCard(o))}
      ${sec(o.president ? 'Replace with another account' : 'Find an account', 'h-find', `<form class="find" data-form="find"><div class="search">${I('search')}<label class="sr" for="acc-q">School ID or email</label><input id="acc-q" type="search" placeholder="School ID or email" value="${esc(S.access.q)}" autocomplete="off"></div><button type="submit" class="btn primary">Find</button></form>
        <p class="hint-line">Only registered accounts that finished verification can be assigned.</p><div id="acc-results" class="stack">${accResults(o)}</div>`)}
      ${sec('Change history', 'h-hist', h.length ? group(h.map(x => row({ lead: tile('clock', 'slate'), title: esc(x.t), meta: `${fmt(x.d)} · by you` })).join('')) : '<p class="prose glass">No changes recorded yet.</p>')}`
      : stateBox('shield', 'Choose an organization', 'Its current President and change history will appear here.')}`;
  }
  function newOrgPage() {
    return `${detailBar('New organization')}
    <p class="subtitle">Only the Coordinator creates organizations. Next, you’ll assign its President from an existing verified account.</p>
    <form class="card glass" data-form="neworg" novalidate>
      <div class="field"><label for="no-name">Organization name <span class="req">Required</span></label><input id="no-name" class="input" maxlength="80" placeholder="e.g. Robotics and Automation Club" aria-describedby="no-err" autocomplete="off"><p id="no-err" class="err" hidden>${I('alert', 'sm')}<span>Enter the organization’s name.</span></p></div>
      <div class="field"><label for="no-desc">Description <span class="opt">Optional</span></label><textarea id="no-desc" class="input" rows="4" maxlength="500" placeholder="What the organization does and who it serves" aria-describedby="no-count"></textarea><div class="field-foot"><span class="hint">Shown on the organization’s profile.</span><span class="hint" id="no-count">0/500</span></div></div>
      <button type="submit" class="btn primary block">Create and assign President</button>
    </form>`;
  }
  function annPage() {
    return `${detailBar('Campus announcements', `<button type="button" class="btn sm primary" data-act="ann-new">${I('plus', 'sm')}New</button>`)}
    <p class="subtitle">Publish and manage campus posts. Posting and feed tools stay in the existing screen.</p>
    <div class="stack">${D.announcements.map(a => `<article class="card glass"><div class="id-top">${tile('megaphone', 'orange')}<div class="id-text"><h2>${esc(a.t)}</h2><p>${fmt(a.d)} · ${esc(a.aud)}</p></div></div><p class="prose" style="padding:0">${esc(a.b)}</p></article>`).join('')}</div>`;
  }
  function allDocsPage() {
    return `${detailBar('Documents')}<p class="subtitle">Preview submissions, check signatures and export signed copies.</p>
    ${searchBox('docs', 'Search file, organization or requirement', 'Search documents')}<div id="list" class="stack">${docsList()}</div>`;
  }
  function docsList() {
    return guard(() => {
      const q = S.ui.docs.q;
      const rows = allDocs().filter(d => matches(q, [d.file, d.title, org(d.org).name, org(d.org).code].join(' ')));
      return rows.length ? `<p class="list-meta">${plural(rows.length, 'document')}</p>` + group(rows.map(d => { const s = sigLabel(d); return row({ lead: tile('file', 'violet'), title: esc(d.file), meta: `${esc(org(d.org).code)} · ${esc(d.title)}`, trail: s, cls: below(s), attrs: `data-go="document" data-id="${d.id}"` }); }).join(''))
        : stateBox('file', 'No documents match', 'Try a file name, organization or requirement.');
    });
  }
  function createOrg(name, desc, code) {
    const id = name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 24) + '-' + (D.orgs.length + 1);
    const cd = (code || name.split(/\s+/).filter(w => !/^(of|and|the|&)$/i.test(w)).map(w => w[0]).join('')).toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 4) || 'ORG';
    const o = { id, name, code: cd, members: 0, base: 'active', color: '#0F766E', registered: '2026-11-13', lastRenewal: '', desc: desc || 'No description yet.', officerList: [], president: null, events: [], ay: '2026–2027' };
    D.orgs.push(o); return o;
  }

  /* ---------- routes ---------- */
  const R = {
    home: { tab: 0, render: home },
    organizations: { tab: 1, render: orgsPage, list: orgsList },
    organization: { tab: 1, render: orgPage },
    requests: { tab: 2, render: requestsPage, list: reqList },
    'renewal-review': { tab: 2, render: renewalPage, bar: barFor(['reject', 'revise', 'approve']) },
    'membership-review': { tab: 2, render: membershipPage, bar: barFor(['reject', 'revise', 'approve']) },
    'application-review': { tab: 2, render: applicationPage, bar: barFor(['reject', 'approve']) },
    'activity-proposal': { tab: 2, render: activityPage },
    'officer-documents': { tab: 2, render: officersPage, list: officerList },
    document: { tab: -1, render: documentPage, nodock: true, after: p => { const st = S.doc[p.id]; if (st && st.tab === 2) initPad(); } },
    reports: { tab: 3, render: reportsPage },
    messages: { tab: -1, render: messagesPage, list: msgList },
    chat: { tab: -1, render: chatPage, composer: p => `<div class="composer"><form data-form="send" data-id="${p.id}"><label class="sr" for="msg">Message</label><input id="msg" class="input" placeholder="Write a message" autocomplete="off"><button type="submit" class="ibtn send" aria-label="Send">${I('send')}</button></form></div>`, after: () => { const v = $('#viewport'); v.scrollTop = v.scrollHeight; } },
    profile: { tab: 4, render: profilePage },
    'app-settings': { tab: 4, render: settingsPage },
    notifications: { tab: -1, render: notifPage },
    forms: { tab: -1, render: formsPage },
    'form-detail': { tab: -1, render: formDetailPage },
    'president-access': { tab: 1, render: accessPage },
    'new-organization': { tab: 1, render: newOrgPage },
    announcements: { tab: -1, render: annPage },
    'all-documents': { tab: 1, render: allDocsPage, list: docsList }
  };

  /* ---------- review panel ---------- */
  const SCREENS = [
    ['Tabs', [['home', 'Home'], ['organizations', 'Organizations'], ['requests', 'Requests'], ['reports', 'Reports'], ['profile', 'Profile']]],
    ['Review and decide', [['renewal-review', 'Renewal review'], ['membership-review', 'Membership decision'], ['application-review', 'Organization application'], ['activity-proposal', 'Activity proposal'], ['officer-documents', 'Officer documents'], ['document', 'Document & signing']]],
    ['Organizations', [['organization', 'Organization details'], ['president-access', 'President access'], ['new-organization', 'New organization'], ['forms', 'Forms & requirements'], ['form-detail', 'Renewal form'], ['all-documents', 'All documents']]],
    ['Messages and account', [['messages', 'Messages'], ['chat', 'Conversation'], ['notifications', 'Notifications'], ['announcements', 'Announcements'], ['app-settings', 'App settings']]]
  ];
  const NAMES = Object.fromEntries(SCREENS.flatMap(g => g[1]));
  const firstOpen = (t, dflt) => (D.requests.find(r => r.type === t && !r.done) || { id: dflt }).id;
  const PATHS = {
    home: () => [['home']], organizations: () => [['organizations']], requests: () => [['requests']], reports: () => [['reports']], profile: () => [['profile']],
    'renewal-review': () => [['requests'], ['renewal-review', { id: firstOpen('renewal', 'rn-sdg') }]],
    'membership-review': () => [['requests'], ['membership-review', { id: firstOpen('membership', 'mb-ana') }]],
    'application-review': () => [['requests'], ['application-review', { id: 'ap-rac' }]],
    'activity-proposal': () => [['requests'], ['activity-proposal', { id: 'ac-mcc' }]],
    'officer-documents': () => [['requests'], ['officer-documents']],
    document: () => [['requests'], ['renewal-review', { id: 'rn-sdg' }], ['document', { id: 'rn-sdg-1' }]],
    organization: () => [['organizations'], ['organization', { id: 'css' }]],
    'president-access': () => [['organizations'], ['organization', { id: 'css' }], ['president-access', { id: 'css' }]],
    'new-organization': () => [['organizations'], ['new-organization']],
    forms: () => [['home'], ['forms']],
    'form-detail': () => [['home'], ['forms'], ['form-detail', { id: 'f-renewal' }]],
    'all-documents': () => [['profile'], ['all-documents']],
    messages: () => [['home'], ['messages']],
    chat: () => [['home'], ['messages'], ['chat', { id: 'css' }]],
    notifications: () => [['home'], ['notifications']],
    announcements: () => [['home'], ['announcements']],
    'app-settings': () => [['profile'], ['app-settings']]
  };
  const NOTES = {
    home: { c: [
      'The greeting card is about half its old height and now says how many items wait for you and how long the oldest has waited.',
      'Needs your action lists every queue with a count and its oldest wait, and flags anything waiting 7+ days. Empty queues are hidden; when all are clear, one “all caught up” message replaces them.',
      'Overview tiles add a context line (for example “8 active · 3 for renewal”) and still open Orgs, Requests and Officer documents.',
      'Quick Actions repeated the dock (Review Requests, Manage Organizations, View Reports). Tools now holds only places without a tab, and labels wrap instead of clipping.',
      'Fixes “1 renewal packets”-style plurals and content hidden under the dock.'] },
    organizations: { c: [
      'Filter counts sit in their own badges, and the filter row fades at the edge so a cut-off filter is visibly scrollable.',
      'One grouped panel replaces 13 separate cards. Status pills carry text as well as color.',
      'Missing status reads “Status unavailable” and appears under All, as it does today.',
      'New organization moves to the header; Forms & requirements stays at the end of the list.'] },
    organization: { c: [
      'Members, officers, registered and last renewal share one fact strip instead of four full-width rows.',
      'The four views use a segmented control, which reads as switching views. Chips stay reserved for filtering lists.',
      'Removed “View Documents”, which repeated the Documents tab. President access, organization profile and the officer chat are grouped under Management and in the ⋯ menu.',
      'Officer council shows three people with “See all”.'] },
    requests: { c: [
      'Each request type has its own icon and color. A second line shows age, files and signatures.',
      'Requests waiting 7 days or more are flagged with a clock in amber.',
      'The Membership filter used to sit off-screen with no hint. The scrolling filter row now shows there is more.',
      'Newest first stays the default; a sort toggle offers oldest first.',
      'Officer documents moves out of the request list into a Related queue link with its own count.'] },
    'renewal-review': { c: [
      'The summary shows status, submitter and a six-segment bar, one segment per requirement. Missing files are named.',
      'Reject, Request revision and Approve stay in a fixed bar, so you never scroll past the documents to decide. The dock hides here.',
      'A reason is asked for only when you reject or request a revision, and it is required there. Approve asks for confirmation.',
      'Signatures are grouped per document with each position’s state. Tapping a document that waits for you opens Sign directly.'],
      f: 'Request revision still records the existing rejection reason. No new backend status is introduced.' },
    'membership-review': { c: [
      'A three-step timeline explains why this is in your queue: the President approved it and the form requires your decision too.',
      'Answers show with the form version they were submitted against.',
      'Same fixed decision bar, required remarks for reject and revise, and a confirmation before saving.'] },
    'application-review': { c: [
      'Approve and Reject only, as in the current screen. Reject still requires a reason.',
      'Explains that new student registrations are closed. Approving creates the organization and goes straight to President access.'] },
    'activity-proposal': { c: ['Date, time, venue, attendance and description in one place, with Message and Open activities.'],
      f: 'The current workflow has no approve or decline step for activity proposals; tapping one opens the organization’s Events screen. Decisions would need backend work, so none are shown.' },
    'officer-documents': { c: [
      'Filters are For review, Approved and History, each with a count.',
      'Each row says whether the file was classified as an officer list or only matched by its filename.',
      'Opening a file lands on its Review view with the existing Mark reviewed and Reject review actions.'] },
    document: { c: [
      'Preview, Signatures and Sign are separate views. Today they share one long scrolling page.',
      'Zoom uses icon buttons with a visible percentage, and page controls sit under the page.',
      'Draw on the pad to enable Sign document and Save signed copy. Signing asks for confirmation, then your drawing appears on the preview.',
      'States plainly that a signed copy doesn’t upload a replacement or change review status.'] },
    reports: { c: [
      'KPI tiles show each count’s share of the total.',
      'The donut legend lists values and percentages, so color is never the only carrier, and both charts describe their values to screen readers.',
      'The Overview / Organizations / Renewals / Activities filter only ever changed the trend chart, so it now sits inside that chart.',
      'The trend labels its gridlines and latest month instead of every zero. Generate report previews the CSV before Android’s file picker opens.'] },
    messages: { c: ['Organization Managers is pinned above organization conversations.', 'Conversations with recent activity sort first.'],
      f: 'Previews, times and unread counts are a proposal. The current screen doesn’t load the last message; without that query each row falls back to “Organization conversation”.' },
    chat: { c: ['A minimal thread to show the hand-off and composer. The existing chat screen and its behavior stay as they are.'] },
    profile: { c: [
      'Edit profile becomes a secondary button inside the identity card instead of a full-width primary action.',
      'Documents is now one tap away. Before, it was reachable only through the Signature & Security dialog.',
      'Sign out sits apart as a destructive row and still asks for confirmation.'] },
    'app-settings': { c: ['Same contents as today (Android notification settings, account, support text and sign out), grouped into labeled sections.'] },
    notifications: { c: ['All and Unread filters, Today and Earlier groups, unread dots and Mark all read. Each item opens the record it describes.'],
      f: 'Today this opens the shared notifications screen. Grouping and Mark all read are proposals.' },
    forms: { c: ['Campus processes show version, document and question counts, deadline and status. Organization forms are listed read-only and note which need your approval after the President.'] },
    'form-detail': { c: ['Settings, the six required documents with their signatory positions (signed in any order) and the questions in one view. Editing still opens the existing builder.'] },
    'president-access': { c: [
      'Organization, current President, find, history: one screen, top to bottom.',
      'Search shows a verified-account card before you assign. Several matches show a warning and no assign button.',
      'Assign, replace and remove each ask for confirmation and add a history entry.',
      'Try it: search 2023-01122 for one match, or “Kim” for two.'] },
    'new-organization': { c: ['Name (required) and description (optional), as today. The button says what happens next, and creating one opens President access for it.'] },
    announcements: { c: ['A lighter list of campus posts with a New action. Try posting one.'] },
    'all-documents': { c: ['Search across every submitted file, with each file’s signature or review state visible in the list.'] }
  };
  function buildPanel() {
    $('#rv-screens').innerHTML = SCREENS.map(([g, items]) => `<p class="rv-group">${g}</p><div class="rv-grid">${items.map(([r, l]) => `<button type="button" data-screen="${r}" aria-current="false">${l}</button>`).join('')}</div>`).join('');
  }
  function renderPanel(r) {
    $$('#rv-screens button').forEach(b => b.setAttribute('aria-current', b.dataset.screen === r ? 'true' : 'false'));
    const n = NOTES[r] || { c: [] };
    $('#rv-notes').innerHTML = `<h3>${esc(NAMES[r] || r)}</h3><ul>${n.c.map(x => `<li>${esc(x)}</li>`).join('')}</ul>${n.f ? `<p class="rv-flag">${I('info', 'sm')}<span>${esc(n.f)}</span></p>` : ''}`;
  }

  /* ---------- rendering and navigation ---------- */
  function buildNav() {
    const html = TABS.map(([r, l, s, ic], i) => `<button type="button" class="navbtn" data-tab="${r}" data-i="${i}" aria-label="${l === 'Orgs' ? 'Organizations' : l}">${I(ic)}<span class="lbl" data-full="${l}" data-short="${s}">${l}</span>${r === 'requests' ? '<span class="badge" data-badge hidden></span>' : ''}</button>`).join('');
    $('#dock').innerHTML = html;
    $('#rail').innerHTML = '<img class="rail-logo" src="assets/univia-logo.png" alt="Univia">' + html;
  }
  function updateBadges() {
    const n = loaded() ? pending().length : 0;
    $$('[data-badge]').forEach(b => { b.textContent = n; b.hidden = !n; });
    $$('.navbtn[data-i="2"]').forEach(b => b.setAttribute('aria-label', n ? `Requests, ${n} pending` : 'Requests'));
  }
  function stuck() { const tb = $('#page .topbar'); if (tb) tb.classList.toggle('stuck', $('#viewport').scrollTop > 4); }
  function render(o = {}) {
    const e = cur(), def = R[e.r] || R.home;
    const hasBar = !!(def.bar || def.composer), nodock = hasBar || !!def.nodock;
    const page = $('#page');
    page.className = 'page' + (hasBar ? ' has-bar' : nodock ? ' no-dock' : '');
    page.innerHTML = def.render(e.p);
    $$('.navbtn').forEach(b => { if (+b.dataset.i === def.tab) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
    $('#dock').classList.toggle('hidden', nodock);
    const barHtml = def.bar ? def.bar(e.p) : def.composer ? def.composer(e.p) : '';
    const bar = $('#bar'); bar.innerHTML = barHtml; bar.classList.toggle('on', !!barHtml);
    updateBadges(); renderPanel(e.r);
    try { history.replaceState(null, '', '#' + e.r); } catch (_) { /* sandboxed frames may refuse */ }
    const vp = $('#viewport'); vp.scrollTop = o.restore ? (S.scroll[skey(e)] || 0) : 0; stuck();
    if (def.after) def.after(e.p);
    if (o.nav) { const h = $('#page-title'); if (h) h.focus({ preventScroll: true }); }
  }
  function saveScroll() { S.scroll[skey(cur())] = $('#viewport').scrollTop; }
  function rerender(focusSel) { saveScroll(); render({ restore: true }); if (focusSel) { const el = $(focusSel); if (el && !el.disabled) el.focus({ preventScroll: true }); } }
  const selOf = t => `[data-act="${t.dataset.act}"]` + ['k', 'v', 'id'].filter(k => t.dataset[k] != null).map(k => `[data-${k}="${t.dataset[k]}"]`).join('');
  function go(r, p = {}) { saveScroll(); S.stack.push({ r, p }); render({ nav: true }); }
  function back() { saveScroll(); if (S.stack.length > 1) S.stack.pop(); else if (cur().r !== 'home') S.stack = [{ r: 'home', p: {} }]; render({ restore: true, nav: true }); }
  function tabTo(r, f) {
    saveScroll();
    const same = S.stack.length === 1 && cur().r === r, k = UIK[r];
    if (f && k) { S.ui[k].f = f; S.ui[k].q = ''; }
    S.stack = [{ r, p: {} }];
    render({ restore: !f && !same, nav: true });
  }
  function openPath(name) { const p = PATHS[name]; if (!p) return; closeSheetIfOpen(); saveScroll(); S.stack = p().map(([r, q]) => ({ r, p: { ...(q || {}) } })); render(); }
  function refreshList() { const def = R[cur().r], l = $('#list'); if (def.list && l) l.innerHTML = def.list(cur().p); }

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
    clearTimeout(toastT); toastT = setTimeout(() => t.classList.remove('show'), 3400);
  }

  /* ---------- decisions ---------- */
  function openDecision(kind) {
    const r = reqById(cur().p.id), o = r.org ? org(r.org) : null, on = o ? o.name : '';
    const T = {
      approve: { renewal: ['Approve this renewal?', `${on} becomes Active for AY ${r.ay}. The President is notified.`, 'Approve renewal'],
        membership: [`Approve ${r.applicant}?`, `${r.applicant} becomes a member of ${on}. The applicant and the President are notified.`, 'Approve member'],
        application: ['Approve this organization?', `Creates ${r.name}. Next, you’ll assign its President.`, 'Approve and continue'] },
      reject: { renewal: ['Reject this renewal?', `${on} is notified with your reason and stays For renewal.`, 'Reject renewal'],
        membership: [`Reject ${r.applicant}?`, 'The applicant is notified with your reason.', 'Reject application'],
        application: ['Reject this application?', `${r.by} is notified with your reason.`, 'Reject application'] },
      revise: { renewal: ['Request a revision?', `The packet goes back to ${on} with your requested changes, recorded as the rejection reason.`, 'Send revision request'],
        membership: ['Request changes?', `${r.applicant} can resubmit the form with your requested changes and their earlier answers.`, 'Send request'] }
    }[kind][r.type];
    const needs = kind !== 'approve';
    openSheet(`<h2 id="sh-t">${esc(T[0])}</h2><p class="sheet-p">${esc(T[1])}</p>
      ${needs ? `<div class="field"><label for="reason">${kind === 'reject' ? 'Reason for rejection' : 'Requested changes'} <span class="req">Required</span></label>
        <textarea id="reason" class="input" rows="4" maxlength="500" placeholder="${kind === 'reject' ? 'Explain why this is being rejected' : 'List what needs to change'}" aria-describedby="reason-hint reason-err"></textarea>
        <div class="field-foot"><span class="hint" id="reason-hint">Shared with the ${r.type === 'membership' ? 'applicant' : 'organization'}.</span><span class="hint" id="reason-count">0/500</span></div>
        <p class="err" id="reason-err" hidden>${I('alert', 'sm')}Add a reason before continuing.</p></div>` : ''}
      <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="button" class="btn ${kind === 'reject' ? 'danger-solid' : 'primary'}" data-act="confirm" data-kind="${kind}">${esc(T[2])}</button></div>`);
  }
  function confirmDecision(t) {
    const kind = t.dataset.kind, r = reqById(cur().p.id);
    let reason = '';
    if (kind !== 'approve') {
      const ta = $('#reason'); reason = ta.value.trim();
      if (!reason) { ta.setAttribute('aria-invalid', 'true'); $('#reason-err').hidden = false; ta.focus(); return; }
    }
    t.disabled = true; t.innerHTML = '<span class="spin" aria-hidden="true"></span>Saving…';
    setTimeout(() => {
      r.done = kind === 'approve' ? 'approved' : kind === 'reject' ? 'rejected' : 'revise'; r.reason = reason;
      let msg = '', next = null;
      if (r.type === 'renewal') {
        const o = org(r.org);
        if (kind === 'approve') { o.base = 'active'; o.lastRenewal = '2026-11-13'; msg = `Renewal approved. ${o.name} is now Active.`; }
        else msg = kind === 'reject' ? `Renewal rejected. ${o.name} has been notified.` : `Revision requested from ${o.name}.`;
      } else if (r.type === 'membership') {
        const o = org(r.org);
        if (kind === 'approve') { o.members++; msg = `${r.applicant} is now a member of ${o.code}.`; }
        else msg = kind === 'reject' ? `Application rejected. ${r.applicant} has been notified.` : `Changes requested from ${r.applicant}.`;
      } else if (r.type === 'application') {
        if (kind === 'approve') { const o = createOrg(r.name, r.purpose, r.code); next = o.id; msg = `${r.name} created. Assign its President next.`; }
        else msg = `Application rejected. ${r.by} has been notified.`;
      }
      closeSheet();
      if (next) { S.stack = [{ r: 'requests', p: {} }, { r: 'president-access', p: { id: next } }]; S.access = { q: '', searched: false, org: next }; render({ nav: true }); }
      else { S.stack = S.stack.slice(0, -1); if (!S.stack.length) S.stack = [{ r: 'requests', p: {} }]; render({ restore: true, nav: true }); }
      toast(msg);
    }, 700);
  }

  /* ---------- actions ---------- */
  const confirmDialog = (title, body, act, label, attrs = '', danger = true) => openSheet(`<h2 id="sh-t">${esc(title)}</h2><p class="sheet-p">${esc(body)}</p><div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="button" class="btn ${danger ? 'danger-solid' : 'primary'}" data-act="${act}" ${attrs}>${esc(label)}</button></div>`, 'dialog');
  const ACT = {
    back: () => back(),
    close: () => closeSheet(),
    'close-go': t => { closeSheet(); go(t.dataset.r); },
    clear: t => { const k = t.dataset.k, i = $(`#q-${k}`); S.ui[k].q = ''; i.value = ''; t.hidden = true; i.focus(); refreshList(); },
    filter: t => { S.ui[t.dataset.k].f = t.dataset.v; rerender(selOf(t)); },
    'reset-filters': t => { const k = t.dataset.k, u = S.ui[k]; u.q = ''; u.f = k === 'officers' ? 'review' : 'all'; rerender(); },
    sort: () => { const u = S.ui.requests; u.sort = u.sort === 'new' ? 'old' : 'new'; refreshList(); const b = $('[data-act="sort"]'); if (b) b.focus(); },
    retry: () => { setData('loaded'); toast('Workspace data loaded.'); },
    trend: t => { S.ui.trend = +t.dataset.v; rerender(`[data-act="trend"][data-v="${t.dataset.v}"]`); },
    'org-tab': t => { S.orgTab[t.dataset.id] = +t.dataset.v; rerender(`[data-act="org-tab"][data-v="${t.dataset.v}"][role="tab"]`); },
    'org-menu': t => {
      const id = t.dataset.id, o = org(id);
      openSheet(`<h2 id="sh-t">${esc(o.name)}</h2><ul class="menu-list">
        <li><button type="button" data-go="president-access" data-id="${id}">${tile('shield', 'blue')}Manage President access</button></li>
        <li><button type="button" data-act="legacy" data-v="organization profile">${tile('sliders', 'violet')}Organization profile</button></li>
        <li><button type="button" data-go="chat" data-id="${id}">${tile('message', 'green')}Officers & management chat</button></li>
        <li><button type="button" data-act="legacy" data-v="organization folders">${tile('folder', 'slate')}Organization folders</button></li></ul>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`);
    },
    legacy: t => { closeSheetIfOpen(); toast(`In the app this opens the existing ${t.dataset.v}. That screen is unchanged.`, 'external'); },
    decide: t => openDecision(t.dataset.kind),
    confirm: t => confirmDecision(t),
    'doc-tab': t => { S.doc[t.dataset.id].tab = +t.dataset.v; saveScroll(); render(); const b = $(`[data-act="doc-tab"][role="tab"][data-v="${t.dataset.v}"]`); if (b) b.focus({ preventScroll: true }); },
    page: t => { const id = cur().p.id, st = S.doc[id]; st.page = Math.min(docById(id).pages, Math.max(1, st.page + +t.dataset.v)); rerender(selOf(t)); },
    zoom: t => { const st = S.doc[cur().p.id]; st.zoom = Math.min(200, Math.max(60, st.zoom + 20 * +t.dataset.v)); rerender(selOf(t)); },
    'doc-info': t => {
      const d = docById(t.dataset.id), o = org(d.org);
      openSheet(`<h2 id="sh-t">${esc(d.file)}</h2><dl class="kv glass"><div><dt>Organization</dt><dd>${esc(o.name)}</dd></div><div><dt>Document</dt><dd>${esc(d.title)}</dd></div><div><dt>Pages</dt><dd>${d.pages}</dd></div><div><dt>Size</dt><dd>${d.size}</dd></div></dl>
        <p class="sheet-p">Save signed copy exports a PDF with all recorded signatures and any new drawing. The original text is kept and the review status doesn’t change.</p><div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`);
    },
    'doc-review': t => {
      const d = docById(t.dataset.id), ta = $('#rv-remarks'), v = t.dataset.v;
      if (v === 'rejected' && !ta.value.trim()) { ta.setAttribute('aria-invalid', 'true'); $('#rv-err').hidden = false; ta.focus(); return; }
      d.status = v; d.remarks = ta.value.trim();
      back(); toast(v === 'approved' ? `Officer list marked reviewed for ${org(d.org).name}.` : 'Review rejected. The organization will see your remarks.');
    },
    'sig-clear': () => {
      const c = $('#sigcanvas'); if (!c) return;
      c.getContext('2d').clearRect(0, 0, c.width, c.height); S.drawn = false; $('#sigph').hidden = false;
      const r = $('#btn-record'); if (r) r.disabled = true;
      $('#btn-export').disabled = !docById(cur().p.id).sig.some(x => x.status === 'signed');
    },
    'sign-record': t => confirmDialog('Sign this document?', 'Your signature will be recorded against this document and your verified account.', 'sign-confirm', 'Sign document', `data-id="${t.dataset.id}"`, false),
    'sign-confirm': t => {
      const d = docById(t.dataset.id), x = d.sig.find(s => s.status === 'mine'), c = $('#sigcanvas');
      if (x) { x.img = c ? trimCanvas(c) : ''; x.status = 'signed'; x.at = 'Nov 13, 3:20 PM'; }
      closeSheet(); Object.assign(S.doc[d.id], { tab: 0, page: 1 }); render();
      toast('Signature recorded on page 1. The review status is unchanged.');
    },
    'sign-export': t => { const d = docById(t.dataset.id); toast(`Android’s file picker opens here. Saved ${d.file.replace(/\.pdf$/i, '')}-signed.pdf.`, 'download'); },
    export: () => {
      const rows = D.orgs.slice().sort((a, b) => a.name.localeCompare(b.name));
      openSheet(`<h2 id="sh-t">Generate organization report</h2><p class="sheet-p">A CSV file with ${plural(rows.length, 'organization')}. Spreadsheet formulas are neutralized, so every cell opens as plain text.</p>
        <div class="tbl-wrap"><table><thead><tr><th>Organization</th><th>Code</th><th>Status</th><th>Members</th><th>Academic year</th></tr></thead><tbody>${rows.slice(0, 4).map(o => `<tr><td>${esc(o.name)}</td><td>${o.code}</td><td>${STATUS[orgStatus(o)][0]}</td><td>${o.members}</td><td>${o.ay}</td></tr>`).join('')}</tbody></table></div>
        <p class="hint">Showing 4 of ${rows.length} rows. Next, Android asks where to save the file.</p>
        <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="button" class="btn primary" data-act="export-save">${I('download', 'sm')}Choose where to save</button></div>`);
    },
    'export-save': () => { closeSheet(); toast('Saved UNIVIA-organizations.csv.', 'download'); },
    security: () => openSheet(`<h2 id="sh-t">Signature & security</h2><p class="sheet-p">Open a submitted PDF in Documents to review required signers, record your requested signature or export a signed copy. Account signatures are authenticated application attestations. Review decisions are saved separately.</p><div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button><button type="button" class="btn primary" data-act="close-go" data-r="all-documents">Open documents</button></div>`),
    help: () => openSheet(`<h2 id="sh-t">Help & support</h2><p class="sheet-p">${SUPPORT}</p><div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`),
    signout: () => confirmDialog('Sign out of Univia?', 'You can sign back in with your existing account.', 'signout-confirm', 'Sign out'),
    'signout-confirm': () => { closeSheet(); toast('Signed out. In the app this returns to the sign-in screen.', 'logout'); },
    notif: t => { const n = D.notifications.find(x => x.id === t.dataset.id); n.read = true; go(n.go[0], { ...n.go[1] }); },
    'read-all': () => { D.notifications.forEach(n => { n.read = true; }); rerender(); toast('All notifications marked as read.'); },
    'toggle-off': () => { S.showAllOff = !S.showAllOff; refreshList(); const b = $('[data-act="toggle-off"]'); if (b) b.focus(); },
    versions: () => openSheet(`<h2 id="sh-t">Version history</h2>${group(row({ lead: tile('check-circle', 'green'), title: 'Version 1 · Active', meta: 'Published Nov 8, 2026 · Seeded from the six existing renewal requirements' }))}<div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Close</button></div>`),
    deactivate: t => confirmDialog('Deactivate this form?', 'Organizations can’t start new submissions until you activate it again. Existing submissions keep their version.', 'form-status', 'Deactivate', `data-id="${t.dataset.id}" data-v="inactive"`),
    'form-status': t => { const f = D.forms.campus.find(x => x.id === t.dataset.id); f.status = t.dataset.v; closeSheetIfOpen(); rerender(); toast(f.status === 'active' ? 'Form activated.' : 'Form deactivated. Existing submissions are unchanged.'); },
    'focus-find': () => { const i = $('#acc-q'); if (i) { i.scrollIntoView({ block: 'center' }); i.focus({ preventScroll: true }); } },
    'pres-assign': t => {
      const o = org(t.dataset.id), x = D.accounts.find(a => a.sid === t.dataset.sid), prev = o.president;
      confirmDialog(prev ? `Replace ${prev.name}?` : `Assign ${x.name}?`, `${x.name} gets management access to ${o.name}.${prev ? ` ${prev.name} loses it.` : ''} ${prev ? 'Both are' : 'They are'} notified in the app.`,
        'pres-confirm', prev ? 'Replace President' : 'Assign President', `data-id="${o.id}" data-sid="${x.sid}"`, false);
    },
    'pres-confirm': t => {
      const o = org(t.dataset.id), x = D.accounts.find(a => a.sid === t.dataset.sid), prev = o.president;
      o.president = { name: x.name, sid: x.sid, since: '2026-11-13' };
      (D.history[o.id] || (D.history[o.id] = [])).unshift({ d: '2026-11-13', t: `Assigned ${x.name}${prev ? `, replacing ${prev.name}` : ''}` });
      S.access = { q: '', searched: false, org: o.id }; closeSheet(); rerender(); toast(`${x.name} is now President of ${o.code}.`);
    },
    'pres-remove': t => { const o = org(t.dataset.id); confirmDialog(`Remove ${o.president.name} as President?`, `They lose management access to ${o.name}. Their student access is not affected.`, 'pres-remove-confirm', 'Remove President', `data-id="${o.id}"`); },
    'pres-remove-confirm': t => {
      const o = org(t.dataset.id), prev = o.president; o.president = null;
      (D.history[o.id] || (D.history[o.id] = [])).unshift({ d: '2026-11-13', t: `Removed ${prev.name}` });
      closeSheet(); rerender(); toast(`${prev.name} was removed as President.`);
    },
    'ann-new': () => openSheet(`<h2 id="sh-t">New announcement</h2><form class="stack" data-form="ann" novalidate style="gap:14px">
      <div class="field"><label for="an-t">Title <span class="req">Required</span></label><input id="an-t" class="input" maxlength="80" autocomplete="off"></div>
      <div class="field"><label for="an-b">Message <span class="req">Required</span></label><textarea id="an-b" class="input" rows="4" maxlength="600"></textarea></div>
      <p class="err" id="an-err" hidden>${I('alert', 'sm')}Add a title and a message.</p>
      <div class="sh-actions"><button type="button" class="btn secondary" data-act="close">Cancel</button><button type="submit" class="btn primary">Post to all students</button></div></form>`)
  };

  /* ---------- panel controls ---------- */
  function setData(v) { S.data = v; $$('[data-view="data"]').forEach(b => b.setAttribute('aria-pressed', b.dataset.v === v ? 'true' : 'false')); rerender(); }
  function view(t) {
    const k = t.dataset.view, v = t.dataset.v;
    if (k === 'reset') {
      Object.keys(SNAP).forEach(key => { D[key] = structuredClone(SNAP[key]); });
      S.doc = {}; S.orgTab = {}; S.access = { q: '', searched: false, org: '' };
      closeSheetIfOpen(); if (!R[cur().r] || (cur().p.id && !org(cur().p.id) && !reqById(cur().p.id) && !docById(cur().p.id) && cur().p.id !== 'managers' && !D.forms.campus.some(f => f.id === cur().p.id))) S.stack = [{ r: 'home', p: {} }];
      rerender(); toast('Sample data reset.'); return;
    }
    $$(`[data-view="${k}"]`).forEach(b => b.setAttribute('aria-pressed', b === t ? 'true' : 'false'));
    if (k === 'layout') {
      S.layout = v; const dev = $('#device');
      dev.classList.toggle('phone', v === 'phone'); dev.classList.toggle('tablet', v === 'tablet'); $('#app').classList.toggle('wide', v === 'tablet');
      fit(); rerender();
    }
    if (k === 'text') {
      S.large = v === '130'; $('#app').classList.toggle('large', S.large);
      $$('.navbtn .lbl').forEach(l => { l.textContent = S.large ? l.dataset.short : l.dataset.full; });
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
    if (t.dataset.go) { closeSheetIfOpen(); const p = {}; if (t.dataset.id) p.id = t.dataset.id; if (t.dataset.t) p.t = t.dataset.t; return go(t.dataset.go, p); }
    const fn = ACT[t.dataset.act]; if (fn) fn(t, e);
  });
  document.addEventListener('input', e => {
    const t = e.target;
    if (t.dataset.search) { S.ui[t.dataset.search].q = t.value; const c = t.parentElement.querySelector('.clear'); if (c) c.hidden = !t.value; refreshList(); return; }
    const clearErr = errId => { if (t.value.trim()) { t.removeAttribute('aria-invalid'); const er = $(errId); if (er) er.hidden = true; } };
    if (t.id === 'reason') { $('#reason-count').textContent = `${t.value.length}/500`; clearErr('#reason-err'); }
    if (t.id === 'no-desc') $('#no-count').textContent = `${t.value.length}/500`;
    if (t.id === 'no-name') clearErr('#no-err');
    if (t.id === 'rv-remarks') clearErr('#rv-err');
    if (t.id === 'an-t' || t.id === 'an-b') { const er = $('#an-err'); if (er) er.hidden = true; }
  });
  document.addEventListener('change', e => {
    const t = e.target;
    if (t.dataset.change === 'acc-org') { cur().p.id = t.value; S.access = { q: '', searched: false, org: t.value }; rerender('#acc-org'); }
  });
  document.addEventListener('submit', e => {
    e.preventDefault();
    const f = e.target, k = f.dataset.form;
    if (k === 'find') { S.access.q = $('#acc-q').value; S.access.searched = true; $('#acc-results').innerHTML = accResults(org(cur().p.id || S.access.org)); }
    if (k === 'send') {
      const i = $('#msg'), v = i.value.trim(); if (!v) return;
      const th = D.threads[f.dataset.id]; th.msgs.push({ me: true, text: v, t: '3:20 PM' }); th.preview = 'You: ' + v; th.time = '3:20 PM';
      i.value = ''; $('#chat').innerHTML = '<span class="day">Today</span>' + th.msgs.map(bubble).join('');
      const vp = $('#viewport'); vp.scrollTop = vp.scrollHeight;
    }
    if (k === 'neworg') {
      const n = $('#no-name'), name = n.value.trim(), err = $('#no-err');
      const dup = D.orgs.some(o => o.name.toLowerCase() === name.toLowerCase());
      if (!name || dup) { n.setAttribute('aria-invalid', 'true'); err.querySelector('span').textContent = name ? 'An organization with this name already exists.' : 'Enter the organization’s name.'; err.hidden = false; n.focus(); return; }
      const o = createOrg(name, $('#no-desc').value.trim());
      S.stack[S.stack.length - 1] = { r: 'president-access', p: { id: o.id } }; S.access = { q: '', searched: false, org: o.id };
      render({ nav: true }); toast(`${name} created. Assign its President next.`);
    }
    if (k === 'ann') {
      const ti = $('#an-t').value.trim(), b = $('#an-b').value.trim();
      if (!ti || !b) { $('#an-err').hidden = false; (ti ? $('#an-b') : $('#an-t')).focus(); return; }
      D.announcements.unshift({ t: ti, b, d: '2026-11-13', aud: 'All students' }); closeSheet(); rerender(); toast('Announcement posted.');
    }
  });
  document.addEventListener('keydown', e => { if (e.key === 'Escape' && $('#layer').classList.contains('open')) closeSheet(); });
  $('#viewport').addEventListener('scroll', stuck, { passive: true });
  window.addEventListener('resize', fit);
  window.addEventListener('hashchange', () => { const h = location.hash.slice(1); if (h && h !== cur().r && PATHS[h]) openPath(h); });

  /* ---------- start ---------- */
  buildNav(); buildPanel(); fit();
  const start = location.hash.slice(1);
  if (PATHS[start]) openPath(start); else render();
  if (document.fonts && document.fonts.ready) document.fonts.ready.then(fit);
})();
