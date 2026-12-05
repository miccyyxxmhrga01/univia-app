import { useEffect, useRef, useState } from "react";
import { renderGoogle } from "../lib/google";

const VERIFY_KEY = "univia-verify-email";
export const rememberVerification = (email: string) => sessionStorage.setItem(VERIFY_KEY, email.trim().toLowerCase());
export const pendingVerification = () => sessionStorage.getItem(VERIFY_KEY) ?? "";

/**
 * Android's "Continue with Google" button. Google's own button sits invisibly on top of it, so taps still go
 * through Google's sign-in (ID token + nonce to Supabase, like the Android Credential Manager flow).
 */
export function GoogleButton({ divider = true }: { divider?: boolean }) {
  const box = useRef<HTMLDivElement>(null);
  const [problem, setProblem] = useState("");
  const [loadProblem, setLoadProblem] = useState("");
  const [ready, setReady] = useState(false);
  useEffect(() => {
    if (box.current) renderGoogle(box.current, setProblem).then(() => setReady(true)).catch((e) => setLoadProblem(e instanceof Error ? e.message : "Google sign-in couldn't load."));
  }, []);
  return (
    <div className="login-google">
      {divider && <div className="login-or"><i /><span>OR</span><i /></div>}
      <div className="google-stack">
        <button type="button" className="neo-raised google-face" aria-hidden={ready} tabIndex={ready ? -1 : 0}
          onClick={() => setProblem(loadProblem || "Google sign-in is still loading. Try again in a moment.")}>
          <img src="/assets/google-g.png" alt="" width={20} height={20} /><span>Continue with Google</span>
        </button>
        <div ref={box} className={ready ? "google-overlay ready" : "google-overlay"} />
      </div>
      {problem && <p className="login-error" role="alert">{problem}</p>}
    </div>
  );
}
