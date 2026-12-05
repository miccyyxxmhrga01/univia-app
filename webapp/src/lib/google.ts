import { supabase } from "./supabase";

/** The public web OAuth client the Android app also uses for Google sign-in. */
const CLIENT_ID = "210191826357-tpedqc2mpqbivgm7s003dlu6kpmmndef.apps.googleusercontent.com";
let script: Promise<void> | null = null;
function load() {
  if (!script) script = new Promise<void>((resolve, reject) => {
    const tag = document.createElement("script");
    tag.src = "https://accounts.google.com/gsi/client";
    tag.async = true;
    tag.onload = () => resolve();
    tag.onerror = () => { script = null; reject(new Error("Google sign-in couldn't load.")); };
    document.head.appendChild(tag);
  });
  return script;
}
async function sha256(value: string) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/**
 * Renders Google's own button. Its ID token and nonce go to Supabase exactly like the Android
 * Credential Manager flow; new accounts then finish the same student profile.
 */
export async function renderGoogle(element: HTMLElement, onError: (message: string) => void) {
  await load();
  const raw = crypto.randomUUID() + crypto.randomUUID();
  const google = (window as any).google;
  google.accounts.id.initialize({
    client_id: CLIENT_ID, nonce: await sha256(raw), ux_mode: "popup", itp_support: true,
    callback: async (response: { credential?: string }) => {
      if (!response.credential) { onError("Google sign-in was cancelled."); return; }
      const { error } = await supabase.auth.signInWithIdToken({ provider: "google", token: response.credential, nonce: raw });
      if (error) onError("Google sign-in couldn't verify this account. Try again or use your email and password.");
    },
  });
  google.accounts.id.renderButton(element, { theme: "outline", size: "large", shape: "pill", text: "continue_with", logo_alignment: "center", width: Math.min(400, element.clientWidth || 320) });
}
