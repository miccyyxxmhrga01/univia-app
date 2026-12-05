import { useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import { useSession } from "../lib/session";
import { commit, getDoc, query } from "../lib/db";
import { useLive, go } from "../lib/hooks";
import { text } from "../lib/format";
import { AndroidIcon as I } from "../ui/androidIcons";
import { SmartSkeleton } from "../ui/Skeleton";
import { toast } from "./StudentHome";
import { KChips, KPill, KState } from "./StudentTabs";
import "../events.css";

/*
 * Copies of Android EventsActivity (activity_events.xml + item_event.xml + UniviaGlass.events) and
 * CreateEventActivity (activity_create_event.xml). Kit colors (not repainted by StudentPremiumUi).
 */

type OrgEvent = {
  id: string; organizationId: string; organizationName: string; title: string;
  description: string; date: string; time: string; venue: string; createdBy: string; status: string; createdAt: number;
};

function formatDate(iso: string) {
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso);
  if (!parts) return "";
  const d = new Date(Number(parts[1]), Number(parts[2]) - 1, Number(parts[3]));
  const month = d.toLocaleDateString("en-US", { month: "long" });
  return `${month} ${String(d.getDate()).padStart(2, "0")}, ${d.getFullYear()}`;
}

function formatTime(hm: string) {
  const parts = /^(\d{2}):(\d{2})$/.exec(hm);
  if (!parts) return "";
  const hour = Number(parts[1]), minute = parts[2];
  const period = hour >= 12 ? "PM" : "AM";
  const h12 = hour % 12 === 0 ? 12 : hour % 12;
  return `${h12}:${minute} ${period}`;
}

function todayIso() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

function parseEventDate(raw: string): { month: string; day: string; timeMs: number; past: boolean } {
  const clean = raw.trim();
  if (!clean) return { month: "—", day: "--", timeMs: 0, past: false };
  const iso = /^(\d{4})-(\d{2})-(\d{2})$/.exec(clean);
  const parsed = iso
    ? new Date(Number(iso[1]), Number(iso[2]) - 1, Number(iso[3]), 23, 59, 59)
    : new Date(Date.parse(clean));
  if (Number.isNaN(parsed.getTime())) return { month: "EVT", day: "--", timeMs: 0, past: false };
  const endOfDay = new Date(parsed.getFullYear(), parsed.getMonth(), parsed.getDate(), 23, 59, 59).getTime();
  return {
    month: parsed.toLocaleDateString("en-US", { month: "short" }).toUpperCase(),
    day: String(parsed.getDate()).padStart(2, "0"),
    timeMs: endOfDay,
    past: endOfDay < Date.now(),
  };
}

export function OrgEvents({ orgId }: { orgId: string }) {
  const { orgs, access } = useSession();
  const [orgName, setOrgName] = useState(orgs.get(orgId)?.name || "");
  const [filter, setFilter] = useState(0);
  const [confirmDelete, setConfirmDelete] = useState<OrgEvent | null>(null);
  const [deleting, setDeleting] = useState(false);
  const press = useRef(0);

  const president = !!orgId && (access?.organizations.some((o) => o.id === orgId) ?? false);
  const canManage = president || !!access?.coordinator;

  useEffect(() => {
    const known = orgs.get(orgId)?.name;
    if (known) { setOrgName(known); return; }
    if (!orgId) return;
    let live = true;
    void getDoc(`organizations/${orgId}`).then((d) => {
      if (live && d) setOrgName(text(d.data.orgName).trim() || "Organization");
    }).catch(() => undefined);
    return () => { live = false; };
  }, [orgId, orgs]);

  const feed = useLive(async () => {
    if (!orgId) return [];
    const docs = await query("events", { where: { organizationId: orgId } });
    return docs.map((d): OrgEvent => ({
      id: d.id,
      organizationId: text(d.data.organizationId),
      organizationName: text(d.data.organizationName),
      title: text(d.data.title),
      description: text(d.data.description),
      date: text(d.data.date),
      time: text(d.data.time),
      venue: text(d.data.venue),
      createdBy: text(d.data.createdBy),
      status: text(d.data.status) || "upcoming",
      createdAt: Number(d.data.createdAt ?? 0) || 0,
    }));
  }, [orgId], 15000, orgId ? `org-events:${orgId}` : undefined);

  useEffect(() => {
    if (feed.error) toast("Unable to load events.");
  }, [feed.error]);

  async function removeEvent(event: OrgEvent) {
    if (!canManage) { toast("You do not have permission to delete this event."); return; }
    if (!event.id) { toast("Event ID not found."); return; }
    setDeleting(true);
    try {
      await commit([{ op: "delete", path: `events/${event.id}` }]);
      setConfirmDelete(null);
      toast("Event deleted.");
      void feed.reload();
    } catch (e) {
      toast(`Unable to delete event: ${e instanceof Error ? e.message : ""}`);
    } finally {
      setDeleting(false);
    }
  }

  const enriched = useMemo(() => (feed.data ?? []).map((ev) => ({
    ev,
    meta: parseEventDate(ev.date),
  })), [feed.data]);

  const upcomingCount = useMemo(() => enriched.filter((x) => !x.meta.past).length, [enriched]);
  const pastCount = enriched.length - upcomingCount;

  const visible = useMemo(() => {
    const filtered = enriched.filter((x) => (filter === 1 ? !x.meta.past : filter === 2 ? x.meta.past : true));
    return filtered.slice().sort((a, b) => {
      if (a.meta.past !== b.meta.past) return a.meta.past ? 1 : -1;
      if (!a.meta.past && a.meta.timeMs && b.meta.timeMs) return a.meta.timeMs - b.meta.timeMs;
      return b.ev.createdAt - a.ev.createdAt;
    });
  }, [enriched, filter]);

  const back = () => (history.length > 1 ? history.back() : go(`orgs/${encodeURIComponent(orgId)}`));
  const newHref = `orgs/${encodeURIComponent(orgId)}/events/new`;

  return (
    <div className="ev-page">
      <header className="ev-header">
        <button type="button" className="ev-back" onClick={back} aria-label="Back"><I.coBack /></button>
        <div className="ev-title">
          <strong>Activities</strong>
          {orgName && <span>{orgName}</span>}
        </div>
        {president ? (
          <button type="button" className="k-button primary ev-new-btn" onClick={() => go(newHref)}>
            <I.plus /><span>New</span>
          </button>
        ) : <span className="ev-spacer" aria-hidden="true" />}
      </header>

      <div className="ev-body">
        {!orgId ? (
          <KState icon={I.calendar} title="Organization not found" body="Go back and select an organization." />
        ) : feed.data === null && !feed.error ? (
          <SmartSkeleton loading variant="events" />
        ) : feed.error && !feed.data ? (
          <KState icon={I.wifiOff} title="Unable to load events" body={feed.error}
            action={["Try again", () => void feed.reload()]} />
        ) : enriched.length === 0 ? (
          <KState icon={I.calendar} title="No activities yet"
            body={president ? "Plan campus events, assemblies, and organization activities." : "No activities scheduled yet."}
            action={president ? ["Plan activity", () => go(newHref)] : undefined} />
        ) : (<>
          <KChips
            items={[
              ["All", enriched.length],
              ["Upcoming", upcomingCount],
              ["Past", pastCount],
            ]}
            selected={filter}
            onChoose={setFilter}
          />
          {visible.length === 0 ? (
            <KState icon={I.calendar} title="No events in this view" body="Try switching back to All activities."
              action={["Show all", () => setFilter(0)]} />
          ) : (
            <div className="ev-list k-reveal">
              {visible.map(({ ev, meta }) => (
                <article key={ev.id} className="ev-card"
                  onContextMenu={(e) => { if (canManage) { e.preventDefault(); setConfirmDelete(ev); } }}
                  onTouchStart={() => { if (canManage) press.current = window.setTimeout(() => setConfirmDelete(ev), 500); }}
                  onTouchEnd={() => window.clearTimeout(press.current)}
                  onTouchMove={() => window.clearTimeout(press.current)}>
                  <div className="ev-card-top">
                    <div className={meta.past ? "ev-date-badge past" : "ev-date-badge"} aria-hidden="true">
                      <span>{meta.month}</span>
                      <strong>{meta.day}</strong>
                    </div>
                    <div className="ev-card-head">
                      <div className="ev-card-title-row">
                        <h2>{ev.title}</h2>
                        <KPill label={meta.past ? "Past" : "Upcoming"} tone={meta.past ? "muted" : "ok"} dot={false} />
                      </div>
                      <p className="ev-meta-line"><I.clock /><span>{[ev.date, ev.time].filter(Boolean).join(" · ")}</span></p>
                      <p className="ev-meta-line"><I.pin /><span>{ev.venue.trim() || "No venue specified"}</span></p>
                    </div>
                    {canManage && (
                      <button type="button" className="ev-del-btn" aria-label={`Delete ${ev.title}`}
                        onClick={() => setConfirmDelete(ev)}>
                        <I.trash />
                      </button>
                    )}
                  </div>
                  {ev.description.trim() && <p className="ev-desc">{ev.description.trim()}</p>}
                </article>
              ))}
            </div>
          )}
        </>)}
      </div>

      {confirmDelete && (
        <div className="sh-scrim" role="presentation" onClick={() => !deleting && setConfirmDelete(null)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Delete Event" onClick={(e) => e.stopPropagation()}>
            <h2>Delete Event</h2>
            <p>Are you sure you want to delete &ldquo;{confirmDelete.title}&rdquo;?</p>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" disabled={deleting} onClick={() => setConfirmDelete(null)}>Cancel</button>
              <button type="button" disabled={deleting} onClick={() => void removeEvent(confirmDelete)}>Delete</button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

export function CreateEvent({ orgId }: { orgId: string }) {
  const { uid, orgs, access } = useSession();
  const orgName = orgs.get(orgId)?.name || "";
  const president = !!orgId && (access?.organizations.some((o) => o.id === orgId) ?? false);

  const [title, setTitle] = useState("");
  const [dateIso, setDateIso] = useState("");
  const [timeHm, setTimeHm] = useState("");
  const [venue, setVenue] = useState("");
  const [description, setDescription] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [saving, setSaving] = useState(false);
  const [confirmLeave, setConfirmLeave] = useState(false);

  const dateLabel = formatDate(dateIso);
  const timeLabel = formatTime(timeHm);
  const dirty = !!(title.trim() || dateIso || timeHm || venue.trim() || description.trim());

  useEffect(() => {
    if (access && !president) go(`orgs/${encodeURIComponent(orgId)}/events`);
  }, [access, president, orgId]);

  function leave() {
    if (history.length > 1) history.back();
    else go(`orgs/${encodeURIComponent(orgId)}/events`);
  }
  function requestBack() {
    if (dirty && !saving) setConfirmLeave(true);
    else leave();
  }
  function clearErr(key: string) {
    setErrors((e) => (e[key] ? { ...e, [key]: "" } : e));
  }

  async function save(e?: FormEvent) {
    e?.preventDefault();
    const t = title.trim(), d = dateLabel.trim(), tm = timeLabel.trim(), v = venue.trim(), desc = description.trim();
    const next: Record<string, string> = {};
    if (!t) next.title = "Enter an event title.";
    if (!d) next.date = "Select a date.";
    else if (dateIso && dateIso < todayIso()) next.date = "Choose today or a future date.";
    if (!tm) next.time = "Select a time.";
    if (!v) next.venue = "Enter the venue.";
    setErrors(next);
    if (Object.keys(next).length > 0) return;
    if (!orgId) { toast("Organization information is missing."); return; }
    if (!uid) { toast("User not signed in."); return; }
    setSaving(true);
    try {
      const eventId = crypto.randomUUID();
      await commit([{
        op: "set",
        path: `events/${eventId}`,
        data: {
          eventId,
          organizationId: orgId,
          organizationName: orgName,
          title: t,
          date: d,
          time: tm,
          venue: v,
          description: desc,
          createdBy: uid,
          status: "upcoming",
          createdAt: Date.now(),
        },
      }]);
      toast("Event created successfully.");
      leave();
    } catch {
      setSaving(false);
      toast("The event wasn't created. Check your connection and try again.", ["Try again", () => void save()]);
    }
  }

  return (
    <div className="ev-page">
      <div className="ev-create-hero">
        <span className="ev-glow-tr" aria-hidden="true" />
        <span className="ev-glow-bl" aria-hidden="true" />
        <header className="ev-create-bar">
          <button type="button" className="ev-create-back" onClick={requestBack} aria-label="Back"><I.arrowBack /></button>
          <h1>Create Event</h1>
          <span className="ev-create-bar-spacer" aria-hidden="true" />
        </header>
        <div className="ev-create-copy">
          <h2>Plan a new event</h2>
          <p>Add the event information below.</p>
        </div>
      </div>

      <form className="ev-form-card" onSubmit={(e) => void save(e)} noValidate>
        <h3>Event Information</h3>
        <p className="ev-form-sub">Please complete the required details.</p>

        <label className="ev-label first" htmlFor="ev-title">EVENT TITLE</label>
        <input id="ev-title" className={errors.title ? "ev-input err" : "ev-input"} value={title}
          onChange={(e) => { setTitle(e.target.value); clearErr("title"); }} placeholder="Enter event title" />
        {errors.title && <p className="ev-err" role="alert">{errors.title}</p>}

        <span className="ev-label">DATE &amp; TIME</span>
        <div className="ev-row">
          <div>
            <div className="ev-picker-wrap">
              <div className={`ev-picker-face${dateLabel ? "" : " ev-placeholder"}${errors.date ? " err" : ""}`} aria-hidden="true">
                <I.calendar />
                <span>{dateLabel || "Select date"}</span>
              </div>
              <input type="date" aria-label="Select date" min={todayIso()} value={dateIso}
                onChange={(e) => { setDateIso(e.target.value); clearErr("date"); }} />
            </div>
            {errors.date && <p className="ev-err" role="alert">{errors.date}</p>}
          </div>
          <div>
            <div className="ev-picker-wrap">
              <div className={`ev-picker-face${timeLabel ? "" : " ev-placeholder"}${errors.time ? " err" : ""}`} aria-hidden="true">
                <I.clock />
                <span>{timeLabel || "Select time"}</span>
              </div>
              <input type="time" aria-label="Select time" value={timeHm}
                onChange={(e) => { setTimeHm(e.target.value); clearErr("time"); }} />
            </div>
            {errors.time && <p className="ev-err" role="alert">{errors.time}</p>}
          </div>
        </div>

        <label className="ev-label" htmlFor="ev-venue">VENUE</label>
        <input id="ev-venue" className={errors.venue ? "ev-input err" : "ev-input"} value={venue}
          onChange={(e) => { setVenue(e.target.value); clearErr("venue"); }} placeholder="Enter venue" />
        {errors.venue && <p className="ev-err" role="alert">{errors.venue}</p>}

        <label className="ev-label" htmlFor="ev-desc">DESCRIPTION</label>
        <textarea id="ev-desc" className="ev-textarea" value={description}
          onChange={(e) => setDescription(e.target.value)} placeholder="Describe the event..." />

        <button type="submit" className="ev-submit" disabled={saving}>
          {saving ? "Creating Event..." : "Create Event"}
        </button>
      </form>

      {confirmLeave && (
        <div className="sh-scrim" role="presentation" onClick={() => setConfirmLeave(false)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Discard your changes?" onClick={(e) => e.stopPropagation()}>
            <h2>Discard your changes?</h2>
            <p>You have edits that haven&apos;t been saved. If you leave now, they will be lost.</p>
            <div className="sh-dialog-actions">
              <button type="button" className="muted" onClick={() => setConfirmLeave(false)}>Keep editing</button>
              <button type="button" onClick={() => { setConfirmLeave(false); leave(); }}>Discard</button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
