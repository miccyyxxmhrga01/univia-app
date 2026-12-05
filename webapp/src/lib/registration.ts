import { useEffect, useState } from "react";
import { registrationConfig } from "./db";
import { text } from "./format";

/** Campus registration rules from registration_config (Android RegistrationPolicy). */
export type Policy = {
  domains: string[]; idPattern: string; template: string; minLength: number; colleges: string[];
  programsByCollege: Record<string, string[]>; years: string[]; interests: string[]; termsUrl: string; privacyUrl: string; groups: string[];
};
/** BISU Balilihan's fixed departments, used only when the settings arrive without a catalog. */
const CAMPUS: Record<string, string[]> = {
  "College of Computing and Information Sciences": ["Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"],
  "College of Technology and Allied Sciences": ["Bachelor of Science in Electrical Technology", "Bachelor of Science in Food Technology", "Bachelor of Science in Electronics Technology"],
  "College of Criminal Justice": ["Bachelor of Science in Criminology"],
};
const list = (v: unknown) => (Array.isArray(v) ? v.map((x) => text(x)).filter(Boolean) : []);
/** Supabase Auth password groups are colon separated; "\:" is a literal colon. */
function groups(value: string) {
  const parts = value.split(":");
  for (let i = 0; i < parts.length - 1; i++) {
    if ((parts[i] ?? "").endsWith("\\")) { parts[i] = (parts[i] ?? "").slice(0, -1) + ":" + (parts[i + 1] ?? ""); parts[i + 1] = ""; }
  }
  return parts.filter(Boolean);
}
export function toPolicy(v: any): Policy {
  const grouped: Record<string, string[]> = {};
  if (v?.programsByCollege && typeof v.programsByCollege === "object") for (const k of Object.keys(v.programsByCollege)) grouped[k] = list(v.programsByCollege[k]);
  const programsByCollege = Object.keys(grouped).length ? grouped : CAMPUS;
  const colleges = list(v?.colleges).length ? list(v?.colleges) : Object.keys(programsByCollege);
  return {
    domains: list(v?.emailDomains).map((d) => d.toLowerCase()), idPattern: text(v?.studentIdPattern) || ".+", template: text(v?.emailStudentTemplate),
    minLength: Math.max(8, Number(v?.minimumPasswordLength) || 8), colleges, programsByCollege, years: list(v?.years), interests: list(v?.interests),
    termsUrl: text(v?.termsUrl), privacyUrl: text(v?.privacyUrl), groups: groups(text(v?.passwordRequirements)),
  };
}

let loading: Promise<Policy> | null = null;
export function loadPolicy() {
  if (!loading) loading = registrationConfig().then(toPolicy).catch((e) => { loading = null; throw e; });
  return loading;
}
export function usePolicy() {
  const [policy, setPolicy] = useState<Policy | null>(null);
  const [error, setError] = useState("");
  useEffect(() => { loadPolicy().then(setPolicy).catch(() => setError("Registration settings are unavailable. Check your connection and try again.")); }, []);
  return { policy, error };
}

const whole = (pattern: string) => { try { return new RegExp(`^(?:${pattern})$`); } catch { return /^.+$/; } };

export function emailError(p: Policy, value: string): string | null {
  const email = value.trim().toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 254) return "Enter a valid university email address.";
  if (p.domains.length && !p.domains.includes(email.split("@")[1] ?? "")) return `Use your university email: ${p.domains.map((d) => "@" + d).join(", ")}.`;
  return null;
}

export type Rule = { label: string; met: (password: string) => boolean };
export function passwordRules(p: Policy): Rule[] {
  const base: Rule[] = [
    { label: `At least ${p.minLength} characters`, met: (s) => s.length >= p.minLength },
    { label: "One uppercase letter (A–Z)", met: (s) => /[A-Z]/.test(s) },
    { label: "One lowercase letter (a–z)", met: (s) => /[a-z]/.test(s) },
    { label: "One number (0–9)", met: (s) => /[0-9]/.test(s) },
  ];
  const covered = ["ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz", "0123456789"];
  const extra = [...new Set(p.groups)].filter((g) => !covered.some((c) => [...c].every((ch) => g.includes(ch))))
    .map((g) => ({ label: `One character from: ${g}`, met: (s: string) => [...s].some((ch) => g.includes(ch)) }));
  return [...base, ...extra];
}

/** The Student ID inside a university email (bal_{studentId}@bisu.edu.ph), or null. */
export function studentIdFromEmail(p: Policy, email: string): string | null {
  const marker = "{studentId}";
  const t = p.template;
  if (!t || !t.includes(marker)) return null;
  const prefix = t.slice(0, t.indexOf(marker));
  const suffix = t.slice(t.indexOf(marker) + marker.length);
  const value = email.trim();
  const lower = value.toLowerCase();
  if (value.length <= prefix.length + suffix.length || !lower.startsWith(prefix.toLowerCase()) || !lower.endsWith(suffix.toLowerCase())) return null;
  const id = value.slice(prefix.length, value.length - suffix.length);
  return whole(p.idPattern).test(id) && lower === t.replace(marker, id).toLowerCase() ? id : null;
}

export const GENDERS = ["Female", "Male", "Prefer not to say"];
export const ABOUT = ["firstName", "middleName", "lastName", "gender", "contactNumber"];
export const STUDIES = ["studentId", "college", "course", "yearLevel"];

export function contactError(value: string) {
  const v = value.trim();
  if (!v) return null;
  const digits = v.replace(/\D/g, "").length;
  return !/^\+?[0-9(][0-9 ()-]*$/.test(v) || digits < 7 || digits > 15 || v.length > 20 ? "Enter a valid mobile number, like 0917 123 4567." : null;
}

/** Everything sign-up checks before saving the profile (Android RegistrationPolicy.setupErrors). */
export function profileErrors(p: Policy, f: Record<string, string>, email: string): Record<string, string> {
  const e: Record<string, string> = {};
  for (const k of ["firstName", "lastName", "studentId", "college", "course", "yearLevel"]) {
    const v = (f[k] ?? "").trim();
    if (!v) e[k] = "This information is required.";
    else if (v.length > 160) e[k] = "Use 160 characters or fewer.";
  }
  const id = (f.studentId ?? "").trim();
  if (id && !whole(p.idPattern).test(id)) e.studentId = "Enter a valid university Student ID.";
  if (id && p.template && email.toLowerCase() !== p.template.replace("{studentId}", id).toLowerCase()) e.studentId = "Your Student ID must match your university email.";
  if (f.course && !(p.programsByCollege[f.college ?? ""] ?? []).includes(f.course)) e.course = "Choose a program offered by your college.";
  if (p.colleges.length && f.college && !p.colleges.includes(f.college)) e.college = "Choose your college or department.";
  if (!p.years.includes(f.yearLevel ?? "")) e.yearLevel = "Choose your year level.";
  if (!GENDERS.includes(f.gender ?? "")) e.gender = "Choose an option. \"Prefer not to say\" is available.";
  if ((f.middleName ?? "").length > 160) e.middleName = "Use 160 characters or fewer.";
  const contact = contactError(f.contactNumber ?? "");
  if (contact) e.contactNumber = contact;
  return e;
}
