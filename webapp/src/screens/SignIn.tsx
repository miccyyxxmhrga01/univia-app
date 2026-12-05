import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type FormEvent } from "react";
import { supabase } from "../lib/supabase";
import { query } from "../lib/db";
import { go } from "../lib/hooks";
import { text } from "../lib/format";
import { GoogleButton, rememberVerification } from "./Register";
import { takePasswordChanged } from "./Registration";

/** Copy of the Android sign-in (activity_student_login.xml + CampusGlass.kt): same scene, card, text and order. */
export function SignIn({ notice }: { notice?: string }) {
  const [changed] = useState(() => takePasswordChanged());
  const [identity, setIdentity] = useState(changed ?? "");
  const [password, setPassword] = useState("");
  const [show, setShow] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function submit(e: FormEvent) {
    e.preventDefault();
    const value = identity.trim();
    if (!value || !password) { setError("Enter your email or username and your password."); return; }
    setBusy(true); setError("");
    try {
      let email = value;
      if (!value.includes("@")) {
        // Usernames resolve through the public identity projection, like the Android sign-in.
        email = "";
        for (const candidate of [...new Set([value, value.toLowerCase()])]) {
          const found = await query("users", { where: { username: candidate }, limit: 1 });
          email = text(found[0]?.data.email);
          if (email) break;
        }
        if (!email) throw new Error("Invalid email, username, or password.");
      }
      email = email.toLowerCase();
      const { error: failure } = await supabase.auth.signInWithPassword({ email, password });
      if (failure) {
        if (/confirm/i.test(failure.message)) {
          // The account was created but never verified: send a fresh code and continue there.
          rememberVerification(email);
          await supabase.auth.resend({ type: "signup", email }).catch(() => undefined);
          go("verify");
          return;
        }
        throw new Error("Invalid email, username, or password.");
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Unable to sign in. Try again.");
    } finally { setBusy(false); }
  }

  const problem = error || notice || (changed !== null ? "Password updated. Sign in with your new password." : "");
  const neutral = !error && !notice && changed !== null;
  const scene = useFitModes(problem);
  return (
    <main className="login-scene" ref={scene}>
      <CampusScene />
      <CampusBrand />
      <form className="login-card" onSubmit={submit} noValidate>
        <CardWaves />
        <h1 className="login-heading">Welcome back.</h1>
        <p className="login-subtitle">Your campus community is waiting.</p>
        <span className="login-accent" aria-hidden="true" />
        <label className="login-label" htmlFor="etUsername"><svg className="lbl-icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M4,4 L20,4 Q21,4 21,5 L21,19 Q21,20 20,20 L4,20 Q3,20 3,19 L3,5 Q3,4 4,4 Z M3,5 L12,13 L21,5" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" /></svg>Email or username</label>
        <div className="login-field"><input id="etUsername" autoComplete="username" inputMode="email" autoCapitalize="none" autoCorrect="off" spellCheck={false}
          value={identity} onChange={(e) => setIdentity(e.target.value)} placeholder="Enter your email or username" /></div>
        <label className="login-label gap" htmlFor="etPassword"><svg className="lbl-icon" viewBox="0 0 24 24" aria-hidden="true"><path d="M6,10 L18,10 Q19,10 19,11 L19,21 L5,21 L5,11 Q5,10 6,10 Z M8,10 L8,6 C8,1 16,1 16,6 L16,10" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" /></svg>Password</label>
        <div className="login-field">
          <input id="etPassword" type={show ? "text" : "password"} autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} placeholder="Enter your password" />
          <button type="button" className="login-eye" onClick={() => setShow(!show)} aria-pressed={show} aria-label="Show or hide password">{show ? <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12,7c2.76,0 5,2.24 5,5c0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75 -1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7zM2,4.27l2.28,2.28l0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5c1.55,0 3.03,-0.3 4.38,-0.84l0.42,0.42L19.73,22L21,20.73L3.27,3L2,4.27zM7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65c0,1.66 1.34,3 3,3c0.22,0 0.44,-0.03 0.65,-0.08l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53c-2.76,0 -5,-2.24 -5,-5C6.99,11.21 7.19,10.48 7.53,9.8zM11.84,9.02l3.15,3.15l0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z" fill="currentColor" /></svg> : <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z" fill="currentColor" /></svg>}</button>
        </div>
        <a className="login-forgot" href="#/forgot">Forgot password?</a>
        {problem && <p className={neutral ? "login-error neutral" : "login-error"} role="alert">{problem}</p>}
        <button className="login-primary" type="submit" disabled={busy}><span>{busy ? "Signing in…" : "Sign in"}</span><svg className="arrow" viewBox="0 0 24 24" aria-hidden="true"><path d="M3,12 L21,12 M15,6 L21,12 L15,18" fill="currentColor" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" /></svg></button>
        <GoogleButton />
        <p className="login-signup">Don&apos;t have an account? <a href="#/signup">Create account</a>.</p>
      </form>
    </main>
  );
}

/**
 * LoginPageLayout: try modes 0..4 until the header and card fit the screen, then give spare room to the header.
 * 1 hides the university line and shrinks the logos to 64; 2 is compact (48 logos, no heading); 3 hides the wordmark;
 * 4 hides the header and the OR divider.
 */
function useFitModes(problem: string | undefined) {
  const ref = useRef<HTMLElement>(null);
  useLayoutEffect(() => {
    const fit = () => {
      const page = ref.current, brand = page?.querySelector<HTMLElement>(".login-brand"), card = page?.querySelector<HTMLElement>(".login-card");
      if (!page || !brand || !card) return;
      brand.style.flexGrow = "0";
      const bottom = parseFloat(getComputedStyle(page).paddingBottom) || 0;
      for (let mode = 0; mode <= 4; mode++) {
        page.dataset.mode = String(mode);
        const header = mode === 4 ? 0 : brand.offsetHeight;
        if (header + card.offsetHeight + 10 + bottom <= window.innerHeight || mode === 4) break;
      }
      brand.style.flexGrow = "";
    };
    fit();
    window.addEventListener("resize", fit);
    return () => window.removeEventListener("resize", fit);
  }, [problem]);
  return ref;
}

/** login_bg.jpg is 596×335; the scene uses its top 88%, like CampusBackdropDrawable. */
const PHOTO_WIDTH = 596, PHOTO_HEIGHT = 335 * 0.88;

/** CampusBackdropDrawable.renderScene for the login screen (zoom .76): a height-filling base photo, then a wider
 *  crop of the same photo around the campus seal, blended in above the card. Sizes follow the viewport like on Android. */
function upperCrop(width: number, height: number): CSSProperties {
  const original = Math.max(width * 0.5, Math.min(width * 0.88, height * 0.4));
  const originalWidth = PHOTO_WIDTH * original / PHOTO_HEIGHT;
  const originalLeft = -(originalWidth - width) * 0.34;
  const zoom = Math.max(0.76, width / originalWidth);
  const imageHeight = original * zoom, top = original * 0.68 * (1 - zoom);
  const blend = Math.min(width * 0.04, imageHeight * 0.1) / imageHeight;
  const mask = `linear-gradient(180deg, transparent 0, #000 ${blend * 100}%, #000 78%, transparent 100%)`;
  return { left: originalLeft + (width * 0.3 - originalLeft) * (1 - zoom), top, width: originalWidth * zoom, height: imageHeight,
    backgroundSize: `100% ${100 / 0.88}%`, maskImage: mask, WebkitMaskImage: mask };
}

export function CampusScene() {
  const [size, setSize] = useState(() => [window.innerWidth, window.innerHeight] as const);
  useEffect(() => {
    const resize = () => setSize([window.innerWidth, window.innerHeight]);
    window.addEventListener("resize", resize);
    return () => window.removeEventListener("resize", resize);
  }, []);
  return (
    <div className="campus-scene" aria-hidden="true">
      <div className="scene-base" />
      <div className="scene-upper" style={upperCrop(size[0], size[1])} />
      <div className="scene-fade" />
    </div>
  );
}

/** The campus header above the card: BISU seal disc, the 3D Univia medallion, wordmark, swoosh and university line. */
export function CampusBrand() {
  return (
    <header className="login-brand">
      <div className="login-logos">
        <span className="neo-circle"><img src="/assets/bisu-logo.png" alt="Bohol Island State University seal" width={74} height={74} /></span>
        <span className="medallion" role="img" aria-label="Univia app logo"><span className="medallion-edge" /><span className="medallion-face"><img src="/assets/univia-logo-200.png" alt="" /></span></span>
      </div>
      <p className="login-campus">Univia</p>
      <svg className="login-swoosh" viewBox="0 0 220 20" aria-hidden="true">
        <path fill="#FF8A3D" d="M2,14 C60,-2 119,13 160,10 C181,9 199,6 216,3 C179,20 126,17 83,14 C49,12 24,15 2,18 Z" />
        <path fill="#8B5CF6" d="M66,17 C115,12 158,22 214,11 C172,22 113,18 66,19 Z" />
      </svg>
      <p className="login-university"><i />BOHOL ISLAND STATE UNIVERSITY<i /></p>
    </header>
  );
}

/** CampusGlassDrawable's violet top-left and violet/orange bottom-right waves, same paths in dp. */
export function CardWaves() {
  return (<>
    <svg className="wave-tl" viewBox="0 0 100 68" aria-hidden="true">
      <path fill="#9763E5" fillOpacity=".4" d="M0,0 L100,0 C60,32 20,12 0,68 Z" />
      <path fill="#6D28D9" fillOpacity=".267" d="M0,0 L62,0 C24,22 18,55 0,66 Z" />
    </svg>
    <svg className="wave-br" viewBox="0 0 145 68" aria-hidden="true">
      <path fill="#966BE6" fillOpacity=".463" d="M0,68 C49,40 105,54 145,0 L145,68 Z" />
      <path fill="#FF943D" d="M45,68 Q123,44 145,24 L145,68 Z" />
      <path fill="#6D28D9" fillOpacity=".94" d="M23,68 C63,44 119,50 145,40 L145,68 Z" />
    </svg>
  </>);
}
