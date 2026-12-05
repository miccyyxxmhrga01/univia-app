import { useRef, useState, type ReactNode } from "react";
import { query } from "../lib/db";
import { go } from "../lib/hooks";
import { text } from "../lib/format";
import { AndroidIcon as I } from "../ui/androidIcons";
import { Face, Gem } from "./StudentHome";
import { KPill, KState } from "./StudentTabs";
import { KNote } from "./StudentDetails";
import "../smartMatch.css";

/*
 * Copy of Android SmartMatchActivity + SmartMatchUi + activity_smart_match.xml.
 * Reads real campus organizations from bbco-data and matches using Android's exact keyword dictionary.
 */

type Glyph = (p: { className?: string }) => ReactNode;

const INTEREST_OPTIONS: { label: string; icon: Glyph }[] = [
  { label: "Programming & Technology", icon: I.code },
  { label: "Leadership", icon: I.flag },
  { label: "Community Service", icon: I.heartLine },
  { label: "Arts & Creativity", icon: I.palette },
  { label: "Sports", icon: I.trophy },
  { label: "Academic Activities", icon: I.book },
];

const KEYWORD_DICTIONARY: Record<string, string[]> = {
  "Programming & Technology": ["computer", "program", "technology", "coding", "software", "ict"],
  Leadership: ["leader", "council", "govern", "officer"],
  "Community Service": ["volunteer", "community", "service", "first aid", "first aider", "outreach"],
  "Arts & Creativity": ["art", "dance", "music", "creative"],
  Sports: ["sport", "athletic", "fitness"],
  "Academic Activities": ["academic", "science", "research", "study"],
};

type MatchOrg = {
  id: string;
  name: string;
  description: string;
  recruitmentOpen: boolean | null;
  avatarUrl: string;
  shortCode: string;
};

type Recommendation = { org: MatchOrg; reason: string };

function keywordMatches(orgs: MatchOrg[], interests: string[]): Recommendation[] {
  const keywords = interests.flatMap((i) => KEYWORD_DICTIONARY[i] ?? [i.toLowerCase()]);
  return orgs
    .map((org) => {
      const combined = `${org.name} ${org.description}`.toLowerCase();
      const score = keywords.filter((k) => combined.includes(k.toLowerCase())).length;
      return { org, score };
    })
    .filter((x) => x.score > 0)
    .sort((a, b) => b.score - a.score)
    .slice(0, 3)
    .map((x) => ({ org: x.org, reason: "Its description mentions things related to your interests." }));
}

function basedOnLabel(interests: string[]) {
  const shown = interests.slice(0, 3).join(", ");
  const list = interests.length > 3 ? `${shown} and ${interests.length - 3} more` : shown;
  return `Based on ${list}`;
}

export function SmartMatchSheet({ onClose }: { onClose: () => void }) {
  const [selected, setSelected] = useState<string[]>(["Programming & Technology"]);
  const [other, setOther] = useState("");
  const [pickError, setPickError] = useState(false);
  const [loading, setLoading] = useState(false);
  const [status, setStatus] = useState("");
  const [usedInterests, setUsedInterests] = useState<string[]>([]);
  const [results, setResults] = useState<Recommendation[] | null>(null);
  const [stateKind, setStateKind] = useState<"none" | "empty" | "error" | null>(null);
  const scrollRef = useRef<HTMLDivElement>(null);
  const resultsRef = useRef<HTMLDivElement>(null);

  function toggleInterest(label: string) {
    setSelected((prev) => (prev.includes(label) ? prev.filter((x) => x !== label) : [...prev, label]));
    setPickError(false);
  }

  async function findMatches() {
    if (loading) return;
    const extra = other.trim().slice(0, 100);
    const interests = [...selected, ...(extra ? [extra] : [])];
    if (interests.length === 0) {
      setPickError(true);
      scrollRef.current?.scrollTo({ top: 0, behavior: "smooth" });
      return;
    }
    setPickError(false);
    setLoading(true);
    setResults(null);
    setStateKind(null);
    setUsedInterests(interests);
    setStatus("Reading campus organizations…");
    window.setTimeout(() => resultsRef.current?.scrollIntoView({ behavior: "smooth", block: "start" }), 60);

    try {
      const docs = await query("organizations");
      const orgs: MatchOrg[] = docs
        .map((d) => {
          const name = (text(d.data.orgName) || text(d.data.organizationName)).trim();
          if (!name) return null;
          return {
            id: d.id,
            name,
            description: (text(d.data.recruitmentInfo) || text(d.data.description)).slice(0, 400),
            recruitmentOpen: typeof d.data.recruitmentOpen === "boolean" ? d.data.recruitmentOpen : null,
            avatarUrl: text(d.data.avatarUrl).trim(),
            shortCode: text(d.data.shortCode).trim(),
          };
        })
        .filter((x): x is MatchOrg => !!x);

      setLoading(false);
      setStatus("");
      if (orgs.length === 0) {
        setStateKind("none");
        return;
      }
      const matched = keywordMatches(orgs, interests);
      if (matched.length === 0) {
        setStateKind("empty");
      } else {
        setResults(matched);
      }
    } catch {
      setLoading(false);
      setStatus("");
      setStateKind("error");
    }
  }

  return (
    <div className="sm-scrim" role="presentation" onClick={onClose}>
      <div className="sm-sheet" role="dialog" aria-modal="true" aria-label="Find my organization" onClick={(e) => e.stopPropagation()}>
        <div className="sm-handle-wrap"><span className="sm-handle" aria-hidden="true" /></div>

        <header className="sm-header">
          <span className={loading ? "sm-gem pulse" : "sm-gem"} aria-hidden="true">
            <Gem tone="violet" size={52}><I.aiSparkle /></Gem>
          </span>
          <div className="sm-head-copy">
            <h2>Find my organization</h2>
            <span className="sm-powered"><I.aiSparkle />Powered by Univia AI</span>
          </div>
          <button type="button" className="sm-close" onClick={onClose} aria-label="Close"><I.close /></button>
        </header>

        <div className="sm-scroll" ref={scrollRef}>
          <p className="sm-intro">Tell us what you enjoy. Univia AI reads every campus organization and suggests up to three that fit you, with the reason why.</p>

          <div className="sm-step-head">
            <span className="sm-step-num" aria-hidden="true">1</span>
            <h3>What are you into?</h3>
            {selected.length > 0 && <span className="sm-sel-count" aria-live="polite">{selected.length} selected</span>}
          </div>

          <div className="sm-chips" role="group" aria-label="What are you into?">
            {INTEREST_OPTIONS.map(({ label, icon: Icon }) => {
              const on = selected.includes(label);
              return (
                <button key={label} type="button" role="checkbox" aria-checked={on} className={on ? "sm-chip on" : "sm-chip"}
                  onClick={() => toggleInterest(label)}>
                  {on ? <I.coCheck /> : <Icon />}<span>{label}</span>
                </button>
              );
            })}
          </div>
          {pickError && <p className="sm-err" role="alert">Pick at least one interest or describe what you enjoy.</p>}

          <div className="sm-step-head">
            <span className="sm-step-num" aria-hidden="true">2</span>
            <h3>Anything else?</h3>
            <span className="sm-optional">Optional</span>
          </div>
          <textarea className="sm-note-input" value={other} maxLength={100}
            placeholder="For example: photography, debate, helping in outreach programs…"
            aria-label="Anything else?"
            onChange={(e) => { setOther(e.target.value); if (e.target.value.trim()) setPickError(false); }} />
          <p className="sm-char-count" aria-hidden="true">{other.length}/100</p>

          <button type="button" className="sm-find" disabled={loading} onClick={() => void findMatches()}>
            <I.aiSparkle /><span>{loading ? "Matching…" : "Find my matches"}</span>
          </button>
          <p className="sm-disclaimer">AI can make mistakes. Check each organization&apos;s page before you apply.</p>

          {status && (
            <div className="sm-status" role="status">
              <span className="sm-spinner" aria-hidden="true" />
              <span>{status}</span>
            </div>
          )}

          <div className="sm-results" ref={resultsRef}>
            {loading && [0, 1, 2].map((k) => (
              <div key={k} className="sm-card" aria-hidden="true">
                <div className="sm-skel-row">
                  <span className="sm-skel-circle" />
                  <div style={{ flex: 1 }}>
                    <div className="sm-skel-bar" style={{ width: 150, height: 12 }} />
                    <div className="sm-skel-bar" style={{ width: 96, height: 22, marginTop: 8, borderRadius: 11 }} />
                  </div>
                </div>
                <div className="sm-skel-bar" style={{ height: 68, marginTop: 14, borderRadius: 14 }} />
                <div className="sm-skel-bar" style={{ height: 46, marginTop: 12, borderRadius: 22 }} />
              </div>
            ))}

            {stateKind === "none" && (
              <KState icon={I.building} title="No organizations yet" body="Campus organizations will show up here once they're registered." />
            )}
            {stateKind === "empty" && (
              <KState icon={I.search} title="No clear matches yet" body="Try other interests, or describe what you enjoy in your own words."
                action={["Try different interests", () => scrollRef.current?.scrollTo({ top: 0, behavior: "smooth" })]} />
            )}
            {stateKind === "error" && (
              <KState icon={I.wifiOff} title="Couldn't load organizations" body="Check your connection and try again."
                action={["Try again", () => void findMatches()]} />
            )}

            {results && results.length > 0 && (<>
              <div className="sm-res-head">
                <h3>Top matches for you</h3>
                <KPill label="Keyword matches" tone="muted" />
              </div>
              <p className="sm-based">{basedOnLabel(usedInterests)}</p>
              <KNote warn>Univia AI isn&apos;t available right now, so these matches come from keywords in each organization&apos;s description.</KNote>

              {results.map(({ org, reason }) => (
                <article key={org.id} className="sm-card">
                  <div className="sm-card-top">
                    <Face name={org.name} id={org.id} url={org.avatarUrl} size={46} code={org.shortCode} />
                    <div className="sm-card-copy">
                      <h4>{org.name}</h4>
                      <div className="sm-card-pills">
                        {org.recruitmentOpen === true ? <KPill label="Open to join" tone="ok" />
                          : org.recruitmentOpen === false ? <KPill label="Recruitment closed" tone="muted" />
                          : <KPill label="Ask about recruitment" tone="outline" />}
                      </div>
                    </div>
                  </div>
                  <div className="sm-why">
                    <span className="sm-why-head"><I.search />Why it showed up</span>
                    <p>{reason}</p>
                  </div>
                  <button type="button" className="k-button sm-view-btn" aria-label={`View organization, ${org.name}`}
                    onClick={() => { onClose(); go(`orgs/${encodeURIComponent(org.id)}`); }}>
                    View organization
                  </button>
                </article>
              ))}

              <button type="button" className="sm-ghost-btn" onClick={() => scrollRef.current?.scrollTo({ top: 0, behavior: "smooth" })}>
                Try different interests
              </button>
            </>)}
          </div>
        </div>
      </div>
    </div>
  );
}
