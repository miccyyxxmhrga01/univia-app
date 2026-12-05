import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import { supabase } from "../lib/supabase";
import { commit, completeRegistration, DbError, getDoc } from "../lib/db";
import { useSession } from "../lib/session";
import { go } from "../lib/hooks";
import { text } from "../lib/format";
import { ABOUT, GENDERS, STUDIES, emailError, passwordRules, profileErrors, studentIdFromEmail, type Policy } from "../lib/registration";
import { AndroidIcon as I } from "../ui/androidIcons";
import { CampusScene, CardWaves } from "./SignIn";
import { GoogleButton, rememberVerification } from "./Register";
import "../registration.css";

/*
 * Copy of the Android student sign-up (StudentSignUpActivity, VerifyEmailActivity, RegistrationViews,
 * RegistrationProgressView, PasswordRequirementsView, view_registration_photo, RegistrationSuccessView):
 * Create account → Verify email → About you → Your studies → Profile photo → Interests → Review → Welcome.
 */

type Step = "ACCOUNT" | "VERIFY" | "ABOUT" | "STUDIES" | "PHOTO" | "INTERESTS" | "REVIEW" | "DONE";
const ORDER: Step[] = ["ACCOUNT", "VERIFY", "ABOUT", "STUDIES", "PHOTO", "INTERESTS", "REVIEW", "DONE"];
const LABEL: Record<Step, string> = {
  ACCOUNT: "Create account", VERIFY: "Verify email", ABOUT: "About you", STUDIES: "Your studies",
  PHOTO: "Profile photo", INTERESTS: "Interests", REVIEW: "Review", DONE: "All set",
};
const PROFILE_STEPS: Step[] = ["ABOUT", "STUDIES"];
const PERSONAL_STEPS: Step[] = ["PHOTO", "INTERESTS", "REVIEW"];
const PREVIOUS: Partial<Record<Step, Step>> = { STUDIES: "ABOUT", PHOTO: "STUDIES", INTERESTS: "PHOTO", REVIEW: "INTERESTS" };
const COPY: Record<Step, [string, string, string]> = {
  ACCOUNT: ["Create your Univia Account", "Your campus community starts here.", "Create your account"],
  VERIFY: ["Verify Your Email", "", ""],
  ABOUT: ["Tell us about you", "This is how members and officers will know you on campus.", "Set up your profile"],
  STUDIES: ["Your studies", "We use this to match you with the right organizations.", "Set up your profile"],
  PHOTO: ["Add a profile photo", "A clear photo helps members and officers recognize you.", "Make it yours"],
  INTERESTS: ["What are you into?", "Pick a few so we can highlight organizations and events you’ll like. This doesn’t join anything.", "Make it yours"],
  REVIEW: ["Review your profile", "Check everything before you finish. Tap Edit to change a section.", "Make it yours"],
  DONE: ["Welcome to Univia!", "Your profile is ready. Discover organizations, follow events and chat with your campus community.", ""],
};
const NOTIFY: [string, string, string][] = [
  ["announcements", "Organization announcements", "Posts from organizations you follow"],
  ["events", "Upcoming events", "Reminders before events start"],
  ["updates", "Application updates", "When a request is approved or needs changes"],
  ["activities", "Campus activities", "Campus-wide news and activities"],
];
const PROFILE_KEYS = [...ABOUT, ...STUDIES];
const DONE_KEY = "univia-registration-done";
const AVATARS = "univia-avatars";

// ---- Shared pieces (RegistrationViews) ---------------------------------------------------------------------

/** RegistrationProgressView: "Step 3 of 7 · About you" above seven 6dp segments; the current one fills in. */
function Progress({ step, forward, custom }: { step: Step; forward: boolean; custom?: [number, number, string] }) {
  const done = !custom && step === "DONE";
  const [n, count, label] = custom ?? [Math.min(ORDER.indexOf(step) + 1, 7), 7, LABEL[step]];
  const caption = done ? LABEL.DONE : `Step ${n} of ${count} · ${label}`;
  return (
    <div className="reg-progress" role="img" aria-label={done ? LABEL.DONE : `Step ${n} of ${count}, ${label}`}>
      <p>{caption}</p>
      <div className="reg-segments">
        {Array.from({ length: count }, (_, i) => <span key={i}><i className={done || i < n ? (i === n - 1 && forward && !done ? "on grow" : "on") : ""} /></span>)}
      </div>
    </div>
  );
}

function Label({ children, htmlFor, top = 16 }: { children: ReactNode; htmlFor?: string; top?: number }) {
  return <label className="reg-label" htmlFor={htmlFor} style={{ marginTop: top }}>{children}</label>;
}
function Body({ children, top = 12, size = 12 }: { children: ReactNode; top?: number; size?: number }) {
  return <p className="reg-body" style={{ marginTop: top, fontSize: size }}>{children}</p>;
}
function InlineError({ message }: { message?: string }) {
  return message ? <p className="reg-inline-error" role="alert">{message}</p> : null;
}

/** StudentSignUpActivity.input: label, a 54dp recessed field (neo_inset), the password eye, and Material's error row. */
function Field({ id, label, value, onChange, placeholder, error, password, type = "text", autoComplete, inputMode, maxLength = 160, capitalize = "words", onEnter }: {
  id: string; label?: string; value: string; onChange: (v: string) => void; placeholder?: string; error?: string; password?: boolean; type?: string;
  autoComplete?: string; inputMode?: "text" | "email" | "tel" | "numeric"; maxLength?: number; capitalize?: string; onEnter?: () => void;
}) {
  const [show, setShow] = useState(false);
  return (<>
    {label && <Label htmlFor={id} top={14}>{label}</Label>}
    <div className={error ? "reg-field bad" : "reg-field"}>
      <input id={id} value={value} placeholder={placeholder} type={password ? (show ? "text" : "password") : type} autoComplete={autoComplete}
        inputMode={inputMode} maxLength={password ? 1024 : maxLength} autoCapitalize={password || type === "email" ? "none" : capitalize}
        autoCorrect="off" spellCheck={false} aria-invalid={!!error} aria-label={label ? undefined : placeholder}
        onChange={(e) => onChange(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter" && onEnter) { e.preventDefault(); onEnter(); } }} />
      {password && <button type="button" className="reg-eye" onClick={() => setShow(!show)} aria-label={show ? "Hide password" : "Show password"}>
        {show ? <I.eyeOff /> : <I.eye />}</button>}
    </div>
    {error && <p className="reg-field-error" role="alert">{error}</p>}
  </>);
}

/** RegistrationViews.chips: Material 3 filter chips, 40dp, blue with a check when chosen. */
function Chips({ name, options, selected, single, onToggle }: { name: string; options: string[]; selected: string[]; single: boolean; onToggle: (o: string, on: boolean) => void }) {
  return (
    <div className="reg-chips" role={single ? "radiogroup" : "group"} aria-label={name}>
      {options.map((o) => {
        const on = selected.includes(o);
        return (
          <button type="button" key={o} className={on ? "reg-chip on" : "reg-chip"} role={single ? "radio" : "checkbox"} aria-checked={on}
            onClick={() => { if (single && on) return; onToggle(o, !on); }}>
            {on && <I.check className="chip-check" />}{o}
          </button>
        );
      })}
    </div>
  );
}

/** RegistrationViews.cards: radio cards for long labels (departments, programs). */
function ChoiceCards({ name, options, selected, onSelect }: { name: string; options: string[]; selected: string; onSelect: (o: string) => void }) {
  return (
    <div className="reg-cards" role="radiogroup" aria-label={name}>
      {options.map((o) => (
        <button type="button" key={o} role="radio" aria-checked={o === selected} className={o === selected ? "reg-choice on" : "reg-choice"} onClick={() => { if (o !== selected) onSelect(o); }}>
          <span className="reg-radio" aria-hidden="true" /><span>{o}</span>
        </button>
      ))}
    </div>
  );
}

/** Circular avatar: the chosen photo, or the student's initials on a lavender disc (RegistrationViews.avatar). */
function Avatar({ size, photo, initials, ring = 3 }: { size: number; photo: string; initials: string; ring?: number }) {
  return (
    <span className="reg-avatar" style={{ width: size, height: size, borderWidth: ring }} aria-hidden="true">
      <span style={{ fontSize: size / 3.4 }}>{initials}</span>
      {photo && <img src={photo} alt="" />}
    </span>
  );
}
function initialsOf(first: string, last: string, email: string) {
  const letters = [first, last].map((n) => [...n.trim()].find((c) => /[\p{L}\p{N}]/u.test(c))?.toUpperCase()).filter(Boolean).join("");
  return letters || ([...email.trim()].find((c) => /[\p{L}\p{N}]/u.test(c))?.toUpperCase() ?? "");
}
const fullName = (p: Record<string, string>) => [p.firstName, p.middleName, p.lastName].map((v) => (v ?? "").trim()).filter(Boolean).join(" ");

function SwitchRow({ title, hint, checked, onChange }: { title: string; hint: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (<>
    <button type="button" role="switch" aria-checked={checked} className="reg-switch-row" onClick={() => onChange(!checked)} aria-label={`${title}. ${hint}`}>
      <span>{title}</span><span className={checked ? "reg-switch on" : "reg-switch"} aria-hidden="true"><i /></span>
    </button>
    <p className="reg-switch-hint">{hint}</p>
  </>);
}

function EditLink({ label, onEdit }: { label: string; onEdit: () => void }) {
  return <button type="button" className="reg-edit" aria-label={label} onClick={onEdit}>Edit</button>;
}

/** The app's themed pop-up (dialog_styles.xml): white 28dp card, semibold title, muted body, violet confirm. */
function Dialog({ title, message, confirm, cancel = "Cancel", onConfirm, onCancel, children, extra }: {
  title: string; message?: string; confirm: string; cancel?: string; onConfirm: () => void; onCancel: () => void; children?: ReactNode; extra?: [string, () => void];
}) {
  return (
    <div className="reg-dialog-scrim" role="presentation" onClick={onCancel}>
      <div className="reg-dialog" role="dialog" aria-modal="true" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <h2>{title}</h2>
        {message && <p>{message}</p>}
        {children}
        <div className="reg-dialog-actions">
          {extra && <button type="button" className="neutral" onClick={extra[1]}>{extra[0]}</button>}
          <span />
          <button type="button" onClick={onCancel}>{cancel}</button>
          <button type="button" className="confirm" onClick={onConfirm}>{confirm}</button>
        </div>
      </div>
    </div>
  );
}

function Primary({ label, busy, onClick, type = "button", arrow = true, disabled }: { label: string; busy?: boolean; onClick?: () => void; type?: "button" | "submit"; arrow?: boolean; disabled?: boolean }) {
  return (
    <button type={type} className="reg-primary" disabled={busy || disabled} onClick={onClick}>
      {busy && <span className="reg-spinner" aria-hidden="true" />}
      <span>{label}</span>{arrow && <I.arrow className="reg-primary-arrow" />}
    </button>
  );
}

/** activity_student_sign_up.xml: campus photo, a full-screen glass card, back + progress, eyebrow, title, scrolling fields, footer. */
function Scene({ step, forward, eyebrow, title, subtitle, back, backLabel, error, footer, children, onSubmit, progress }: {
  step: Step; forward: boolean; eyebrow?: string; title: string; subtitle?: ReactNode; back?: () => void; backLabel?: string; error?: string;
  footer: ReactNode; children: ReactNode; onSubmit?: () => void; progress?: [number, number, string];
}) {
  const scroll = useRef<HTMLDivElement>(null);
  useEffect(() => { scroll.current?.scrollTo(0, 0); }, [step]);
  const body = (<>
    <div className="reg-header">
      {back && <button type="button" className="reg-back" onClick={back} aria-label={backLabel ?? "Previous step"}><I.back /></button>}
      <Progress step={step} forward={forward} custom={progress} />
    </div>
    {eyebrow && <p className="reg-eyebrow">{eyebrow}</p>}
    <h1 className="reg-title">{title}</h1>
    {subtitle && <p className="reg-subtitle">{subtitle}</p>}
    <div className="reg-scroll" ref={scroll}><div key={step} className={forward ? "reg-fields in-forward" : "reg-fields in-back"}>{children}</div></div>
    {error && <p className="reg-error" role="alert">{error}</p>}
    <div className="reg-footer">{footer}</div>
  </>);
  return (
    <main className="reg-scene">
      <CampusScene />
      {onSubmit
        ? <form className="reg-card" noValidate onSubmit={(e: FormEvent) => { e.preventDefault(); onSubmit(); }}><CardWaves />{body}</form>
        : <section className="reg-card"><CardWaves />{body}</section>}
    </main>
  );
}

/** Android RegistrationPolicy.passwordError messages, in rule order. */
function passwordError(p: Policy, password: string, confirmation: string) {
  const missing = passwordRules(p).findIndex((r) => !r.met(password));
  if (missing === 0) return `Use at least ${p.minLength} characters.`;
  if (missing === 1) return "Include at least one uppercase letter (A–Z).";
  if (missing === 2) return "Include at least one lowercase letter (a–z).";
  if (missing === 3) return "Include at least one number (0–9).";
  if (missing > 3) return "Include a character from each required group.";
  return password !== confirmation ? "Passwords do not match." : null;
}

/** PasswordRequirementsView: lavender box, shield heading, a circle per rule that fills blue with a check when met. */
function Requirements({ policy, password }: { policy: Policy; password: string }) {
  return (
    <div className="reg-requirements" aria-label="Password Requirements">
      <p className="reg-req-head"><I.shield />Password Requirements</p>
      {passwordRules(policy).map((r) => {
        const met = r.met(password);
        return <p key={r.label} className={met ? "reg-req met" : "reg-req"} aria-label={`${r.label}: ${met ? "Met" : "Not met"}`}>
          <span className="reg-req-dot">{met && <I.check />}</span>{r.label}</p>;
      })}
    </div>
  );
}

// ---- Create account ---------------------------------------------------------------------------------------

function Account({ policy, policyError }: { policy: Policy | null; policyError: string }) {
  const [email, setEmail] = useState(() => sessionStorage.getItem("univia-signup-email") ?? "");
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  useEffect(() => { sessionStorage.setItem("univia-signup-email", email); }, [email]);
  async function submit() {
    if (!policy || busy) return;
    const address = email.trim().toLowerCase();
    const emailProblem = emailError(policy, address);
    const passwordProblem = passwordError(policy, password, confirmation);
    const next: Record<string, string> = {};
    if (emailProblem) next.email = emailProblem;
    if (passwordProblem) next[passwordProblem === "Passwords do not match." ? "confirmation" : "password"] = passwordProblem;
    setErrors(next);
    if (emailProblem || passwordProblem) return;
    setBusy(true); setError("");
    const { data, error: failure } = await supabase.auth.signUp({ email: address, password, options: { data: { univia_registration: {} } } });
    setBusy(false);
    if (failure) {
      const m = failure.message.toLowerCase();
      setError(m.includes("registered") || m.includes("exists") ? "This email already has an account. Sign in instead, or reset your password."
        : m.includes("rate") || m.includes("too many") ? "Too many attempts. Wait a minute and try again." : failure.message);
      return;
    }
    if (data.user && (data.user.identities?.length ?? 0) === 0) { setError("This email already has an account. Sign in instead, or reset your password."); return; }
    rememberVerification(address);
    sessionStorage.removeItem("univia-signup-email");
    go("verify");
  }
  const [title, subtitle, eyebrow] = COPY.ACCOUNT;
  const clear = (key: string) => setErrors((e) => { const { [key]: _gone, ...rest } = e; return rest; });
  const https = (url: string) => /^https:\/\//i.test(url);
  return (
    <Scene step="ACCOUNT" forward eyebrow={eyebrow} title={title} subtitle={subtitle} back={() => go("home")} backLabel="Back to sign in"
      error={error || policyError} onSubmit={() => void submit()}
      footer={<>
        <Primary type="submit" label={!policy ? (policyError ? "Retry" : "Loading registration…") : busy ? "Creating your account…" : "Create account"} busy={busy || (!policy && !policyError)}
          onClick={!policy && policyError ? () => window.location.reload() : undefined} />
        {policy && <GoogleButton divider={false} />}
        <p className="reg-login">Already have an account? <a href="#/home">Sign in</a>.</p>
      </>}>
      {policy && (<>
        <Field id="email" label="University email" value={email} onChange={(v) => { setEmail(v); clear("email"); }} placeholder="Enter your BISU email"
          type="email" inputMode="email" autoComplete="email" error={errors.email} />
        <Field id="password" label="Password" value={password} onChange={(v) => { setPassword(v); clear("password"); }} placeholder="Create a password"
          password autoComplete="new-password" error={errors.password} />
        <Field id="confirmation" label="Confirm password" value={confirmation} onChange={(v) => { setConfirmation(v); clear("confirmation"); }}
          placeholder="Re-enter your password" password autoComplete="new-password" error={errors.confirmation} onEnter={() => void submit()} />
        <Requirements policy={policy} password={password} />
        <Body top={14}>By creating an account, you agree to the campus Terms of Service and Privacy Policy.</Body>
        <a className="reg-text-button" href={https(policy.termsUrl) ? policy.termsUrl : "https://univia-app-sigma.vercel.app/terms"} target="_blank" rel="noreferrer">Terms of Service</a>
        <a className="reg-text-button" href={https(policy.privacyUrl) ? policy.privacyUrl : "https://univia-app-sigma.vercel.app/privacy"} target="_blank" rel="noreferrer">Privacy Policy</a>
        <Body top={10}>Already registered or waiting for a code? Sign in to resume, or use Forgot password on the sign-in screen.</Body>
      </>)}
    </Scene>
  );
}

// ---- Verify email (activity_verify_email.xml) ---------------------------------------------------------------

function Verify({ email, signedIn }: { email: string; signedIn: boolean }) {
  const { signOut, refresh } = useSession();
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState<{ text: string; error: boolean }>({ text: "Code sent. Check your inbox and spam folder, then enter the code here.", error: false });
  const [wait, setWait] = useState(60);
  const [focused, setFocused] = useState(false);
  useEffect(() => { const t = window.setInterval(() => setWait((s) => Math.max(0, s - 1)), 1000); return () => window.clearInterval(t); }, []);
  const masked = email ? email.slice(0, 2) + "•••@" + (email.split("@")[1] ?? "") : "";
  async function leave() {
    sessionStorage.removeItem("univia-verify-email");
    if (signedIn) await signOut();
    go("signup");
  }
  async function verify() {
    if (busy) return;
    if (!/^\d{6}$/.test(code)) { setStatus({ text: "Enter the complete 6-digit code from your email.", error: true }); return; }
    setBusy(true); setStatus({ text: "Checking verification...", error: false });
    const { error } = await supabase.auth.verifyOtp({ email, token: code, type: "email" });
    setBusy(false);
    if (error) {
      const m = error.message.toLowerCase();
      setStatus({ text: m.includes("expired") || m.includes("invalid") ? "This code is invalid or has expired. Check your latest email or send another code."
        : m.includes("rate") || m.includes("too many") ? "Too many requests. Wait a few minutes before trying again." : "Unable to check verification. Check your connection and try again.", error: true });
      return;
    }
    sessionStorage.removeItem("univia-verify-email");
    if (signedIn) await refresh();
    go("home");
  }
  async function resend() {
    if (busy || wait > 0) return;
    setBusy(true); setStatus({ text: "Sending your code...", error: false });
    const { error } = await supabase.auth.resend({ type: "signup", email });
    setBusy(false);
    if (error) setStatus({ text: /rate|too many/i.test(error.message) ? "Too many requests. Wait a few minutes before trying again." : "The code could not be emailed. Check your connection and try again.", error: true });
    else { setStatus({ text: "Code sent. Check your inbox and spam folder, then enter the code here.", error: false }); setWait(60); }
  }
  useEffect(() => { if (!email) go("signup"); }, [email]);
  if (!email) return null;
  const cells = Array.from({ length: 6 }, (_, i) => code[i] ?? "");
  return (
    <main className="reg-scene">
      <CampusScene />
      <form className="reg-card verify" noValidate onSubmit={(e) => { e.preventDefault(); void verify(); }}>
        <CardWaves />
        <div className="reg-header">
          <button type="button" className="reg-back" onClick={() => void leave()} aria-label="Back"><I.back /></button>
          <Progress step="VERIFY" forward />
        </div>
        <I.mail className="verify-mail" />
        <h1 className="reg-title verify-title">Verify Your Email</h1>
        <p className="reg-subtitle verify-email">{masked}</p>
        <p className="reg-subtitle verify-text">We’ve sent a 6-digit verification code to your university email.</p>
        <div className="reg-scroll">
          <label className="reg-label verify-label" htmlFor="verificationCode">Verification code</label>
          <div className="code-input">
            {cells.map((c, i) => <span key={i} className={focused && i === Math.min(code.length, 5) ? "cell on" : "cell"}>{c}</span>)}
            <input id="verificationCode" inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={code} disabled={busy}
              aria-label="Six-digit email verification code" onFocus={() => setFocused(true)} onBlur={() => setFocused(false)}
              onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 6))} />
          </div>
          <p className={status.error ? "verify-status error" : "verify-status"} role="status">{status.text}</p>
        </div>
        <div className="reg-footer">
          <button type="submit" className="reg-primary plain" disabled={busy}><span>Verify Email</span></button>
          <a className="reg-raised" href="message://">Open email app</a>
          <button type="button" className="reg-raised" disabled={busy || wait > 0} onClick={() => void resend()}>{wait > 0 ? `Resend in ${wait} seconds` : "Send another code"}</button>
          <button type="button" className="verify-back" onClick={() => void leave()}>Change Email / Back</button>
        </div>
      </form>
    </main>
  );
}

// ---- Profile setup and personalization (signed in, verified) ----------------------------------------------

type Draft = { step?: Step; profile: Record<string, string>; saved: Record<string, string> | null; interests: string[]; notifications: Record<string, boolean>; avatarUrl: string };
const draftKey = (uid: string) => `univia-registration:${uid}`;
function loadDraft(uid: string): Draft {
  const empty: Draft = { profile: {}, saved: null, interests: [], notifications: { announcements: true, events: true, updates: true, activities: true }, avatarUrl: "" };
  try { return { ...empty, ...(JSON.parse(localStorage.getItem(draftKey(uid)) ?? "{}") as Partial<Draft>) }; } catch { return empty; }
}

/** RegistrationAvatar: the centred square, at most 1024px, JPEG 85%, uploaded to univia-avatars/{auth id}/{uuid}.jpg. */
async function uploadAvatar(blob: Blob): Promise<string> {
  const { data } = await supabase.auth.getUser();
  const authId = data.user?.id;
  if (!authId) throw new Error("Your session expired. Sign in again to continue.");
  const bitmap = await createImageBitmap(blob, { imageOrientation: "from-image" }).catch(() => null);
  if (!bitmap) throw new Error("This photo couldn’t be opened. Choose another image.");
  const side = Math.min(bitmap.width, bitmap.height), out = Math.min(side, 1024);
  const canvas = document.createElement("canvas");
  canvas.width = out; canvas.height = out;
  canvas.getContext("2d")!.drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, 0, 0, out, out);
  bitmap.close();
  const jpeg = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.85));
  if (!jpeg || jpeg.size > 2 * 1024 * 1024) throw new Error("Choose a smaller photo.");
  const path = `${authId}/${crypto.randomUUID()}.jpg`;
  const { error } = await supabase.storage.from(AVATARS).upload(path, jpeg, { contentType: "image/jpeg", upsert: false });
  if (error) throw new Error("Photo upload failed.");
  return supabase.storage.from(AVATARS).getPublicUrl(path).data.publicUrl;
}
/** Best effort: removes a photo the student replaced or removed (storage rules limit it to their own folder). */
function deleteAvatar(url: string) {
  const marker = `/storage/v1/object/public/${AVATARS}/`;
  const at = url.indexOf(marker);
  if (at >= 0) void supabase.storage.from(AVATARS).remove([url.slice(at + marker.length)]).catch(() => undefined);
}

function Setup({ policy }: { policy: Policy }) {
  const { uid, user, access, refresh, signOut } = useSession();
  const email = user?.email ?? "";
  const [draft, setDraft] = useState<Draft>(() => loadDraft(uid));
  const profileComplete = !!access?.profileComplete || !!draft.saved;
  const resolve = (s: Step | undefined): Step => profileComplete
    ? (s && [...PROFILE_STEPS, ...PERSONAL_STEPS].includes(s) ? s : "PHOTO") : (s && PROFILE_STEPS.includes(s) ? s : "ABOUT");
  // Reopened on the welcome screen (Finish setup succeeded, dashboard not opened yet): stay there.
  const [step, setStep] = useState<Step>(() => (registrationDone() ? "DONE" : resolve(draft.step)));
  const [serverPhoto, setServerPhoto] = useState("");
  const [forward, setForward] = useState(true);
  const [reviewing, setReviewing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [leaving, setLeaving] = useState(false);
  const [photo, setPhoto] = useState<{ blob: Blob; url: string } | null>(null);
  const [previewing, setPreviewing] = useState<{ blob: Blob; url: string } | null>(null);
  const [sheet, setSheet] = useState(false);
  const [photoFailed, setPhotoFailed] = useState(false);
  const uploadedFrom = useRef<Blob | null>(null);
  const gallery = useRef<HTMLInputElement>(null);
  const camera = useRef<HTMLInputElement>(null);
  const derivedId = studentIdFromEmail(policy, email);

  useEffect(() => { localStorage.setItem(draftKey(uid), JSON.stringify({ ...draft, step })); }, [draft, step, uid]);
  // Resume a profile started earlier (here or in the Android app); a completed profile is what Review shows.
  useEffect(() => {
    getDoc(`users/${uid}`).then((d) => {
      if (!d) return;
      setServerPhoto(text(d.data.profileImageUrl) || text(d.data.avatarUrl));
      const fromServer = Object.fromEntries(PROFILE_KEYS.map((k) => [k, text(d.data[k])]));
      setDraft((prev) => ({
        ...prev,
        profile: Object.fromEntries(PROFILE_KEYS.map((k) => [k, prev.profile[k] || fromServer[k] || ""])),
        saved: prev.saved ?? (access?.profileComplete ? fromServer : null),
      }));
    }).catch(() => undefined);
  }, [uid, access?.profileComplete]);

  const profile = draft.profile;
  const shownProfile = draft.saved ?? profile;
  const photoUrl = photo?.url ?? (draft.avatarUrl || (step === "DONE" ? serverPhoto : ""));
  const initials = initialsOf(shownProfile.firstName ?? "", shownProfile.lastName ?? "", email);
  const setField = (k: string, v: string) => {
    setDraft((d) => ({ ...d, profile: { ...d.profile, [k]: v, ...(k === "college" && !(policy.programsByCollege[v] ?? []).includes(d.profile.course ?? "") ? { course: "" } : {}) } }));
    setErrors((e) => { const { [k]: _gone, ...rest } = e; return rest; });
  };
  function goTo(target: Step, review = false) {
    if (busy) return;
    setForward(ORDER.indexOf(target) >= ORDER.indexOf(step));
    setStep(resolve(target)); setReviewing(review && target !== "REVIEW"); setError(""); setErrors({}); setPhotoFailed(false);
  }
  function back() {
    if (busy) return;
    if (reviewing) { const saved = draft.saved; if (saved) setDraft((d) => ({ ...d, profile: { ...saved } })); goTo("REVIEW"); return; }
    const previous = PREVIOUS[step];
    if (previous) goTo(previous); else setLeaving(true);
  }

  async function saveProfile(fields: Record<string, string>, next: Step) {
    const values = Object.fromEntries(PROFILE_KEYS.map((k) => [k, (fields[k] ?? "").trim()]));
    if (derivedId) values.studentId = derivedId;
    setDraft((d) => ({ ...d, profile: { ...d.profile, ...values } }));
    const problems = profileErrors(policy, values, email);
    if (Object.keys(problems).length) {
      const aboutMissing = Object.keys(problems).some((k) => ABOUT.includes(k));
      if (aboutMissing && step !== "ABOUT") goTo("ABOUT", reviewing);
      setErrors(aboutMissing ? Object.fromEntries(Object.entries(problems).filter(([k]) => ABOUT.includes(k))) : problems);
      setError(aboutMissing ? "Complete the highlighted details." : "Complete the highlighted student information.");
      return;
    }
    setBusy(true); setError("");
    try {
      const path = `users/${uid}`;
      const payload = { ...values, uid, email, fullName: fullName(values) };
      const existing = await getDoc(path);
      if (existing) await commit([{ op: "update", path, data: payload }]);
      else await commit([{ op: "set", path, data: { ...payload, role: "student", username: email, createdAt: Date.now() } }], [{ path, version: 0 }]);
      const latest = await refresh();
      if (latest?.onboardingComplete) { go("home"); return; }
      if (!latest?.profileComplete) { setError("Your student details couldn't be confirmed. Check them and try again."); return; }
      setDraft((d) => ({ ...d, saved: values }));
      setForward(true); setStep(next); setReviewing(false);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Couldn't save your details. Try again.");
    } finally { setBusy(false); }
  }
  function continueAbout() {
    const problems = Object.fromEntries(Object.entries(profileErrors(policy, profile, email)).filter(([k]) => ABOUT.includes(k)));
    setErrors(problems);
    if (Object.keys(problems).length) { setError("Complete the highlighted details."); return; }
    if (reviewing && draft.saved) void saveProfile({ ...draft.saved, ...Object.fromEntries(ABOUT.map((k) => [k, profile[k] ?? ""])) }, "REVIEW");
    else goTo("STUDIES");
  }
  function continueStudies() {
    const problems = Object.fromEntries(Object.entries(profileErrors(policy, { ...profile, ...(derivedId ? { studentId: derivedId } : {}) }, email)).filter(([k]) => STUDIES.includes(k)));
    setErrors(problems);
    if (Object.keys(problems).length) { setError("Complete the highlighted student information."); return; }
    void saveProfile(profile, reviewing ? "REVIEW" : "PHOTO");
  }

  // Photo: chosen in a preview, uploaded once when the student continues; a replaced upload is deleted.
  const photoPending = () => !!photo && (photo.blob !== uploadedFrom.current || !draft.avatarUrl);
  async function uploadPhoto(then: (avatarUrl: string) => void) {
    if (!photo || !photoPending()) { then(draft.avatarUrl); return; }
    setBusy(true); setError(""); setPhotoFailed(false);
    try {
      const url = await uploadAvatar(photo.blob);
      const old = draft.avatarUrl;
      uploadedFrom.current = photo.blob;
      setDraft((d) => ({ ...d, avatarUrl: url }));
      if (old && old !== url) deleteAvatar(old);
      setBusy(false);
      then(url);
    } catch {
      setBusy(false);
      setError("Your photo couldn’t upload. Retry, or continue with the default avatar. Your student details are safe.");
      setPhotoFailed(true);
    }
  }
  const afterPhoto = () => goTo(reviewing ? "REVIEW" : "INTERESTS");
  function removePhoto() {
    if (busy) return;
    if (draft.avatarUrl) deleteAvatar(draft.avatarUrl);
    if (photo) URL.revokeObjectURL(photo.url);
    setPhoto(null); uploadedFrom.current = null; setDraft((d) => ({ ...d, avatarUrl: "" }));
  }
  function picked(file: File | undefined) {
    if (!file) return;
    if (!file.type.startsWith("image/")) { setError("This photo couldn’t be opened. Choose another image."); return; }
    setPreviewing({ blob: file, url: URL.createObjectURL(file) });
  }
  function usePreview() {
    if (!previewing) return;
    if (photo) URL.revokeObjectURL(photo.url);
    setPhoto(previewing); setPreviewing(null);
  }

  async function submitCompletion(avatarUrl: string) {
    setBusy(true); setError(""); setPhotoFailed(false);
    try {
      const result = await completeRegistration({ interests: draft.interests.filter((i) => policy.interests.includes(i)), notifications: draft.notifications, ...(avatarUrl ? { avatarUrl } : {}) });
      if (!result.onboardingComplete) { setError("Finish your required student information first."); return; }
      localStorage.removeItem(draftKey(uid));
      sessionStorage.setItem(DONE_KEY, "1");
      setForward(true); setStep("DONE");
    } catch (e) {
      if (avatarUrl && e instanceof DbError && (e.status === 403 || /permission/i.test(e.code))) {
        setError("Your photo couldn’t be attached to your profile. Retry, or finish with the default avatar."); setPhotoFailed(true);
      } else setError(e instanceof Error ? e.message : "Couldn't finish setup. Try again.");
    } finally { setBusy(false); }
  }
  // Finish setup: a pending photo uploads first; the server then checks the profile, choices and photo ownership.
  const complete = () => void uploadPhoto((url) => void submitCompletion(url));
  function continueWithoutPhoto() {
    removePhoto();
    if (step === "REVIEW") void submitCompletion("");
    else afterPhoto();
  }

  if (step === "DONE") return <Done name={fullName(shownProfile)} meta={[shownProfile.course, shownProfile.yearLevel].filter(Boolean).join(" · ")}
    first={(shownProfile.firstName ?? "").trim()} photo={photoUrl} initials={initials} />;

  const [title, subtitle, eyebrow] = COPY[step];
  const primaryLabel = busy ? (step === "PHOTO" ? "Uploading photo…" : step === "REVIEW" ? "Finishing setup…" : "Saving…")
    : photoFailed ? "Retry upload"
    : step === "ABOUT" ? (reviewing ? "Save and continue" : "Continue")
    : step === "STUDIES" ? "Save and continue"
    : step === "PHOTO" ? (photoUrl ? "Continue" : "Choose a photo")
    : step === "INTERESTS" ? (draft.interests.length === 0 && !reviewing ? "Skip for now" : "Continue")
    : "Finish setup";
  function primary() {
    if (busy) return;
    if (photoFailed) { if (step === "REVIEW") complete(); else void uploadPhoto(afterPhoto); return; }
    if (step === "ABOUT") continueAbout();
    else if (step === "STUDIES") continueStudies();
    else if (step === "PHOTO") { if (!photoUrl) setSheet(true); else void uploadPhoto(afterPhoto); }
    else if (step === "INTERESTS") goTo("REVIEW");
    else if (step === "REVIEW") complete();
  }
  const secondary = photoFailed ? "Continue without photo" : step === "PHOTO" && !photoUrl ? "Skip for now" : "";
  const edit = (s: Step) => `Edit ${LABEL[s]}`;
  const shown = (v?: string) => (v ?? "").trim() || "Not added";
  const onNotices = NOTIFY.filter(([k]) => draft.notifications[k] !== false);
  const notifications = onNotices.length === NOTIFY.length ? "All notifications on" : onNotices.length === 0 ? "Only account security messages" : onNotices.map(([, t]) => t).join(", ");
  const programs = policy.programsByCollege[profile.college ?? ""] ?? [];
  const isForm = step === "ABOUT" || step === "STUDIES";

  return (<>
    <Scene step={step} forward={forward} eyebrow={eyebrow} title={title} subtitle={subtitle} back={back} backLabel="Previous step" error={error}
      onSubmit={isForm ? primary : undefined}
      footer={<>
        <Primary type={isForm ? "submit" : "button"} label={primaryLabel} busy={busy} onClick={isForm ? undefined : primary} />
        {secondary && <button type="button" className="reg-secondary" disabled={busy} onClick={() => (photoFailed ? continueWithoutPhoto() : afterPhoto())}>{secondary}</button>}
      </>}>
      {step === "ABOUT" && (<>
        <Field id="firstName" label="First name" value={profile.firstName ?? ""} onChange={(v) => setField("firstName", v)} placeholder="e.g. Maria" autoComplete="given-name" error={errors.firstName} />
        <Field id="middleName" label="Middle name (optional)" value={profile.middleName ?? ""} onChange={(v) => setField("middleName", v)} autoComplete="additional-name" error={errors.middleName} />
        <Field id="lastName" label="Last name" value={profile.lastName ?? ""} onChange={(v) => setField("lastName", v)} placeholder="e.g. Santos" autoComplete="family-name" error={errors.lastName} />
        <Label>Gender</Label>
        <Chips name="Gender" options={GENDERS} selected={profile.gender ? [profile.gender] : []} single onToggle={(o, on) => setField("gender", on ? o : "")} />
        <InlineError message={errors.gender} />
        <Field id="contactNumber" label="Mobile number (optional)" value={profile.contactNumber ?? ""} onChange={(v) => setField("contactNumber", v)} placeholder="0917 123 4567"
          type="tel" inputMode="tel" autoComplete="tel" maxLength={20} error={errors.contactNumber} onEnter={primary} />
        <Body top={6} size={11}>Saved to your profile. You can change or remove it later.</Body>
      </>)}

      {step === "STUDIES" && (<>
        <Label top={10} htmlFor={derivedId ? undefined : "studentId"}>Student ID number</Label>
        {derivedId ? (
          <div className="reg-box reg-locked" tabIndex={0} aria-label={`Student ID ${derivedId}, taken from your university email. It can’t be changed.`}>
            <span><strong>{derivedId}</strong><small>From {email}</small></span><I.lock />
          </div>
        ) : <Field id="studentId" value={profile.studentId ?? ""} onChange={(v) => setField("studentId", v)} placeholder="Numbers only" inputMode="numeric" error={errors.studentId} />}
        <Label top={18}>Department</Label>
        <ChoiceCards name="Department" options={policy.colleges} selected={profile.college ?? ""} onSelect={(o) => setField("college", o)} />
        <InlineError message={errors.college} />
        <Label top={18}>Program</Label>
        {programs.length ? <ChoiceCards name="Program" options={programs} selected={profile.course ?? ""} onSelect={(o) => setField("course", o)} />
          : <Body top={0}>{profile.college ? "Choose your department first" : "Choose your department to see its programs."}</Body>}
        <InlineError message={errors.course} />
        <Label top={18}>Year level</Label>
        <Chips name="Year level" options={policy.years} selected={profile.yearLevel ? [profile.yearLevel] : []} single onToggle={(o, on) => setField("yearLevel", on ? o : "")} />
        <InlineError message={errors.yearLevel} />
      </>)}

      {step === "PHOTO" && (
        <div className="reg-photo">
          <button type="button" className="reg-photo-choose" onClick={() => setSheet(true)} aria-label={photoUrl ? "Change photo" : "Add photo"}>
            <span className="reg-photo-ring"><span>{initials}</span>{photoUrl && <img src={photoUrl} alt="" />}</span>
            <span className="reg-photo-badge"><I.camera /></span>
          </button>
          <p className="reg-photo-name">{fullName(shownProfile) || email}</p>
          {[shownProfile.course, shownProfile.yearLevel].some(Boolean) && <p className="reg-photo-meta">{[shownProfile.course, shownProfile.yearLevel].filter(Boolean).join(" · ")}</p>}
          <p className="reg-photo-status" role="status">{photoUrl ? "Looking good! This is how your photo will appear." : "No photo yet. Your initials will be shown instead."}</p>
          <div className="reg-photo-actions">
            <button type="button" className="reg-tile" onClick={() => gallery.current?.click()}><I.photo />Choose from gallery</button>
            <button type="button" className="reg-tile" onClick={() => camera.current?.click()}><I.camera />Take a photo</button>
          </div>
          {photoUrl && <button type="button" className="reg-remove" onClick={removePhoto}>Remove photo</button>}
          <p className="reg-box reg-tips"><I.info />Use a recent photo of your face. It’s shown in a circle, so keep yourself centered.</p>
        </div>
      )}

      {step === "INTERESTS" && (<>
        {policy.interests.length > 0 && (<>
          <div className="reg-interests-head"><span>Interests</span><span role="status">{draft.interests.length ? `${draft.interests.length} selected` : "Nothing selected yet"}</span></div>
          <Chips name="Interests" options={policy.interests} selected={draft.interests} single={false}
            onToggle={(o, on) => setDraft((d) => ({ ...d, interests: on ? [...d.interests, o] : d.interests.filter((x) => x !== o) }))} />
        </>)}
        <h2 className="reg-heading">Notifications</h2>
        {NOTIFY.map(([key, label, hint]) => (
          <SwitchRow key={key} title={label} hint={hint} checked={draft.notifications[key] !== false}
            onChange={(v) => setDraft((d) => ({ ...d, notifications: { ...d.notifications, [key]: v } }))} />
        ))}
        <Body top={8} size={11}>Account security messages are always sent. Device notification permission is managed in Settings.</Body>
      </>)}

      {step === "REVIEW" && (<>
        <div className="reg-box reg-identity">
          <Avatar size={64} photo={photoUrl} initials={initials} />
          <span><strong>{fullName(shownProfile)}</strong><small>{email}</small><em>{photoUrl ? "Profile photo added" : "No photo yet. Your initials will be shown instead."}</em></span>
          <EditLink label={edit("PHOTO")} onEdit={() => goTo("PHOTO", true)} />
        </div>
        <ReviewSection title="About you" edit={edit("ABOUT")} onEdit={() => goTo("ABOUT", true)} rows={[
          ["First name", shown(shownProfile.firstName)], ["Middle name", shown(shownProfile.middleName)], ["Last name", shown(shownProfile.lastName)],
          ["Gender", shown(shownProfile.gender)], ["Mobile number", shown(shownProfile.contactNumber)]]} />
        <ReviewSection title="Your studies" edit={edit("STUDIES")} onEdit={() => goTo("STUDIES", true)} rows={[
          ["Student ID number", shown(shownProfile.studentId)], ["Department", shown(shownProfile.college)], ["Program", shown(shownProfile.course)], ["Year level", shown(shownProfile.yearLevel)]]} />
        <ReviewSection title="Interests" edit={edit("INTERESTS")} onEdit={() => goTo("INTERESTS", true)} rows={[
          ["Interests", draft.interests.join(", ") || "Nothing selected yet"], ["Notifications", notifications]]} />
        <Body top={14} size={11}>You can change your photo, name, course, year, gender and mobile number later in Profile. Your Student ID stays linked to your university email.</Body>
      </>)}
    </Scene>

    <input ref={gallery} type="file" accept="image/*" hidden onChange={(e) => { picked(e.target.files?.[0]); e.target.value = ""; }} />
    <input ref={camera} type="file" accept="image/*" capture="user" hidden onChange={(e) => { picked(e.target.files?.[0]); e.target.value = ""; }} />
    {sheet && (
      <div className="reg-sheet-scrim" role="presentation" onClick={() => setSheet(false)}>
        <div className="reg-sheet" role="dialog" aria-modal="true" aria-label="Profile photo" onClick={(e) => e.stopPropagation()}>
          <span className="reg-sheet-handle" aria-hidden="true" />
          <h2 className="reg-heading">Profile photo</h2>
          <button type="button" onClick={() => { setSheet(false); gallery.current?.click(); }}><I.photo />Choose from gallery</button>
          <button type="button" onClick={() => { setSheet(false); camera.current?.click(); }}><I.camera />Take a photo</button>
          {photoUrl && <button type="button" className="danger" onClick={() => { setSheet(false); removePhoto(); }}><I.trash />Remove photo</button>}
        </div>
      </div>
    )}
    {previewing && (
      <Dialog title="Your profile photo" confirm="Use this photo" onConfirm={usePreview} extra={["Choose another", () => { URL.revokeObjectURL(previewing.url); setPreviewing(null); setSheet(true); }]}
        onCancel={() => { URL.revokeObjectURL(previewing.url); setPreviewing(null); }}>
        <p>This is how your photo will appear to your campus community.</p>
        <span className="reg-preview-ring"><img src={previewing.url} alt="Your profile photo" /></span>
      </Dialog>
    )}
    {leaving && (
      <Dialog title="Finish setting up later?" message="Your progress is saved. Sign in with your university email anytime to pick up where you left off."
        confirm="Sign out" cancel="Keep setting up" onCancel={() => setLeaving(false)} onConfirm={() => { setLeaving(false); void signOut(); }} />
    )}
  </>);
}

function ReviewSection({ title, rows, edit, onEdit }: { title: string; rows: [string, string][]; edit: string; onEdit: () => void }) {
  return (
    <div className="reg-box reg-section">
      <div className="reg-section-head"><h3>{title}</h3><EditLink label={edit} onEdit={onEdit} /></div>
      {rows.map(([label, value]) => <p key={label} className="reg-row" tabIndex={0} aria-label={`${label}: ${value}`}><small>{label}</small><strong>{value}</strong></p>)}
    </div>
  );
}

/** Welcome: RegistrationSuccessView's drawn check, "Welcome, Name!", and the profile summary card. */
function Done({ name, meta, first, photo, initials }: { name: string; meta: string; first: string; photo: string; initials: string }) {
  const { refresh } = useSession();
  const [busy, setBusy] = useState(false);
  async function open() {
    setBusy(true);
    sessionStorage.removeItem(DONE_KEY);
    await refresh();
    go("home");
  }
  return (
    <Scene step="DONE" forward title={first ? `Welcome, ${first}!` : "Welcome to Univia!"} subtitle={COPY.DONE[1]}
      footer={<Primary label="Go to my dashboard" busy={busy} onClick={() => void open()} />}>
      <svg className="reg-success" viewBox="0 0 120 120" role="img" aria-label="Account setup complete">
        <defs><linearGradient id="regSuccess" x1="19" y1="0" x2="101" y2="120" gradientUnits="userSpaceOnUse"><stop offset="0" stopColor="#1558BB" /><stop offset="1" stopColor="#7C3AED" /></linearGradient></defs>
        <circle cx="60" cy="60" r="40.8" fill="url(#regSuccess)" />
        <path d="M42.46 60 l12.24 12.24 l24.48 -26.52" fill="none" stroke="#fff" strokeWidth="4.9" strokeLinecap="round" strokeLinejoin="round" pathLength={1} />
      </svg>
      {name && (
        <div className="reg-box reg-identity done">
          <Avatar size={56} photo={photo} initials={initials} />
          <span><strong>{name}</strong>{meta && <small>{meta}</small>}</span>
        </div>
      )}
    </Scene>
  );
}

/** Entry point used by App: which part of the Android sign-up to show. */
export function Registration({ phase, policy, policyError = "", verifyEmail = "", signedIn = false }: {
  phase: "account" | "verify" | "setup" | "done"; policy?: Policy | null; policyError?: string; verifyEmail?: string; signedIn?: boolean;
}) {
  const { profile, user } = useSession();
  if (phase === "account") return <Account policy={policy ?? null} policyError={policyError} />;
  if (phase === "verify") return <Verify email={verifyEmail} signedIn={signedIn} />;
  if (phase === "done") {
    const p = Object.fromEntries(["firstName", "middleName", "lastName", "course", "yearLevel"].map((k) => [k, text(profile?.[k])]));
    return <Done name={fullName(p) || text(profile?.fullName)} meta={[p.course, p.yearLevel].filter(Boolean).join(" · ")} first={p.firstName ?? ""}
      photo={text(profile?.profileImageUrl) || text(profile?.avatarUrl)} initials={initialsOf(p.firstName ?? "", p.lastName ?? "", user?.email ?? "")} />;
  }
  if (!policy) return <Account policy={null} policyError={policyError} />;
  return <Setup policy={policy} />;
}
export const registrationDone = () => sessionStorage.getItem(DONE_KEY) === "1";

// ---- Password recovery (activity_password_recovery.xml) and reset (activity_reset_password.xml) -------------

const CHANGED_KEY = "univia-password-changed";
/** Sign-in shows "Password updated…" with the email filled in after a reset, like StudentLoginActivity. */
export function takePasswordChanged() {
  const email = sessionStorage.getItem(CHANGED_KEY);
  if (email !== null) sessionStorage.removeItem(CHANGED_KEY);
  return email;
}

/** Status box: neutral card while working, pink on errors, green with a check once the link is sent. */
function StatusBox({ message, tone }: { message: string; tone: "info" | "error" | "sent" }) {
  return <p className={`reg-status ${tone}`} role="status">{tone === "sent" && <I.checkCircle />}{message}</p>;
}

export function PasswordRecovery({ initialEmail = "", fromSettings = false, onBack }: { initialEmail?: string; fromSettings?: boolean; onBack?: () => void } = {}) {
  const [email, setEmail] = useState(initialEmail);
  const [state, setState] = useState<{ busy: boolean; sent: boolean; error: boolean; message: string }>({ busy: false, sent: false, error: false, message: "" });
  const [until, setUntil] = useState(0);
  const [now, setNow] = useState(Date.now());
  useEffect(() => { const t = window.setInterval(() => setNow(Date.now()), 1000); return () => window.clearInterval(t); }, []);
  const remaining = Math.max(0, Math.ceil((until - now) / 1000));
  async function send() {
    if (state.busy || remaining > 0) return;
    const address = email.trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)) { setState({ ...state, error: true, message: "Enter a valid account email address." }); return; }
    setState({ ...state, busy: true, error: false, message: "Sending reset link..." });
    const { error } = await supabase.auth.resetPasswordForEmail(address, { redirectTo: `${window.location.origin}/app/` });
    if (error && /rate|too many/i.test(error.message)) {
      setUntil(Date.now() + 60_000);
      setState({ busy: false, sent: state.sent, error: true, message: "Too many requests. Wait a few minutes before trying again." });
      return;
    }
    if (error && !/not found|invalid/i.test(error.message)) { setState({ busy: false, sent: state.sent, error: true, message: "The reset request could not be completed. Please try again." }); return; }
    // The reply never says whether the email has an account.
    setUntil(Date.now() + 60_000);
    setState({ busy: false, sent: true, error: false, message: "If an account exists for this email, you will receive a reset link. Check your inbox and spam folder." });
  }
  const sendLabel = state.busy ? "Sending reset link..." : remaining > 0 ? `Send again in ${remaining} s` : state.sent ? "Send another reset link" : "Send reset link";
  const showStatus = state.busy || state.sent || state.error;
  return (
    <Scene step="ACCOUNT" forward progress={[state.sent ? 2 : 1, 3, state.sent ? "Check your email" : "Request a link"]} eyebrow={fromSettings ? "Account security" : "Account recovery"}
      title={fromSettings ? "Change password" : "Forgot your password?"} subtitle="We’ll email you a secure link to choose a new password." back={onBack ?? (() => go("home"))} backLabel="Back"
      onSubmit={() => void send()}
      footer={<>
        {state.sent && <a className="reg-primary reg-open-email" href="message://"><span>Open email app</span><I.arrow className="reg-primary-arrow" /></a>}
        {state.sent
          ? <button type="submit" className="reg-raised reg-send-again" disabled={state.busy || remaining > 0}>{state.busy && <span className="reg-spinner dark" aria-hidden="true" />}{sendLabel}</button>
          : <Primary type="submit" label={sendLabel} busy={state.busy} disabled={remaining > 0} arrow={!state.busy} />}
      </>}>
      <label className="reg-label verify-label" htmlFor="recoveryEmail">Account email</label>
      <div className="reg-field">
        <input id="recoveryEmail" type="email" inputMode="email" autoComplete="email" autoCapitalize="none" autoCorrect="off" spellCheck={false}
          placeholder="Enter the email used for your account" value={email} onChange={(e) => setEmail(e.target.value)} />
      </div>
      {showStatus && <StatusBox message={state.message} tone={state.error ? "error" : state.sent ? "sent" : "info"} />}
      <div className="reg-box reg-steps">
        <h2>How it works</h2>
        {["We email a secure reset link to your account.", "Open the link on this phone. It works once.", "Choose a new password, then sign in with it."].map((t, i) => (
          <p key={t}><span aria-hidden="true">{i + 1}</span>{t}</p>
        ))}
      </div>
    </Scene>
  );
}

/** Opened from the reset email: the account being reset, the new password with its checklist, then Save. */
export function ResetPassword({ policy, policyError = "" }: { policy: Policy | null; policyError?: string }) {
  const { user, endRecovery, signOut } = useSession();
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState("");
  const email = user?.email ?? "";
  async function cancel() { await signOut(); endRecovery(); go("home"); }
  async function save() {
    if (!policy || busy) return;
    const missing = passwordError(policy, password, confirmation);
    if (missing) { setProblem(missing); return; }
    setBusy(true); setProblem("");
    const { error } = await supabase.auth.updateUser({ password });
    if (error) {
      setBusy(false);
      setProblem(/same|different/i.test(error.message) ? "Choose a password you haven’t used here before."
        : /fetch|network/i.test(error.message) ? "Cannot connect to sign-in. Check your internet connection and try again."
        : "The password could not be updated. Check the password or request a new reset link.");
      return;
    }
    sessionStorage.setItem(CHANGED_KEY, email);
    await signOut();
    endRecovery();
    go("home");
  }
  const status = busy ? "Saving password..." : problem || (!policy ? (policyError ? "Password requirements could not load. Check your connection and try again." : "Loading password requirements…") : "");
  const statusError = !busy && (!!problem || (!policy && !!policyError));
  return (
    <Scene step="ACCOUNT" forward progress={[3, 3, "New password"]} eyebrow="Account security" title="Choose a new password"
      subtitle="Choose a new password for your account. Your profile and organization access will stay linked to your account."
      back={() => void cancel()} backLabel="Cancel and return to sign in" onSubmit={() => void save()}
      footer={<>
        {!policy && policyError && <button type="button" className="reg-raised reg-retry" onClick={() => window.location.reload()}>Try again</button>}
        <Primary type="submit" label={busy ? "Saving password..." : "Save new password"} busy={busy} disabled={!policy} arrow={false} />
      </>}>
      {email && <p className="reg-box reg-account"><I.lock />For {email}</p>}
      <Field id="resetPassword" label="New password" value={password} onChange={(v) => { setPassword(v); setProblem(""); }} placeholder="Enter a new password" password autoComplete="new-password" />
      {policy && <Requirements policy={policy} password={password} />}
      <Field id="resetConfirmation" label="Confirm password" value={confirmation} onChange={(v) => { setConfirmation(v); setProblem(""); }}
        placeholder="Re-enter your password" password autoComplete="new-password" onEnter={() => void save()} />
      {status && <StatusBox message={status} tone={statusError ? "error" : "info"} />}
    </Scene>
  );
}
