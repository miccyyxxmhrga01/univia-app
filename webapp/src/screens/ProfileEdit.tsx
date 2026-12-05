import { useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import QRCode from "qrcode";
import { useSession } from "../lib/session";
import { commit, getDoc, query, updateDoc } from "../lib/db";
import { uploadCloudinary } from "../lib/files";
import { go } from "../lib/hooks";
import { initials, text } from "../lib/format";
import { contactError, usePolicy } from "../lib/registration";
import { AndroidIcon as I } from "../ui/androidIcons";
import { toast } from "./StudentHome";
import { KGroup, KPill, KRow, KSection, KTile } from "./StudentTabs";
import "../profileEdit.css";

/*
 * Copies of Android EditStudentProfileActivity -> StudentProfilePageActivity (EDIT & PHOTO)
 * + StudentProfilePageUi + activity_student_profile_page.xml.
 */

const GENDER_OPTIONS = ["Female", "Male", "Prefer not to say"] as const;
const DEFAULT_PROGRAMS_BY_COLLEGE: Record<string, string[]> = {
  "College of Computing and Information Sciences": ["Bachelor of Science in Computer Science", "Bachelor of Science in Information Technology"],
  "College of Technology and Allied Sciences": ["Bachelor of Science in Electrical Technology", "Bachelor of Science in Food Technology", "Bachelor of Science in Electronics Technology"],
  "College of Criminal Justice": ["Bachelor of Science in Criminology"],
};
const DEFAULT_YEARS = ["1st Year", "2nd Year", "3rd Year", "4th Year"];
const DEFAULT_INTERESTS = ["Technology", "Academics", "Sports", "Music", "Arts & Culture", "Leadership", "Volunteering", "Gaming"];
const COURSE_ABBREVS: [RegExp, string[]][] = [
  [/\bcomputer science\b/i, ["bscs", "cs", "comsci"]],
  [/\binformation technology\b/i, ["bsit", "it", "infotech"]],
  [/\belectrical technology\b/i, ["bset", "electrical"]],
  [/\bfood technology\b/i, ["bsft", "fpst", "food"]],
  [/\belectronics technology\b/i, ["bselex", "electronics", "ece"]],
  [/\bcriminology\b/i, ["bscrim", "crim"]],
];

function splitLegacyName(full: string) {
  const parts = full.trim().split(/\s+/).filter(Boolean);
  if (parts.length <= 1) return { first: parts[0] ?? "", middle: "", last: "" };
  return { first: parts.slice(0, -1).join(" "), middle: "", last: parts[parts.length - 1] ?? "" };
}
function joinFullName(first: string, middle: string, last: string) {
  return [first.trim(), middle.trim(), last.trim()].filter(Boolean).join(" ");
}
function collegeForCourse(programsByCollege: Record<string, string[]>, courseName: string) {
  const target = courseName.trim().toLowerCase();
  if (!target) return "";
  for (const [col, progs] of Object.entries(programsByCollege)) {
    if (progs.some((p) => p.toLowerCase() === target)) return col;
  }
  return "";
}
function matchesCourseQuery(college: string, program: string, q: string) {
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  if (words.length === 0) return true;
  const aliases = COURSE_ABBREVS.filter(([re]) => re.test(program)).flatMap(([, a]) => a);
  const haystack = `${college} ${program} ${aliases.join(" ")}`.toLowerCase();
  return words.every((w) => haystack.includes(w));
}
function splitTokens(value: string) {
  return value.split(",").map((s) => s.trim()).filter(Boolean);
}

type LoadedProfile = {
  name: string;
  firstName: string;
  middleName: string;
  lastName: string;
  studentId: string;
  college: string;
  course: string;
  year: string;
  email: string;
  contact: string;
  interests: string;
  photoUrl: string;
  gender: string;
  student: boolean;
  missing: boolean;
};

function useProfileRecord() {
  const { uid, user, access } = useSession();
  const [data, setData] = useState<LoadedProfile | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState(false);
  const [ticket, setTicket] = useState(0);

  useEffect(() => {
    let live = true;
    setLoadError(false);
    const timer = window.setTimeout(() => { if (live) setLoading(true); }, 200);
    (async () => {
      try {
        const doc = await getDoc(`users/${uid}`);
        if (!live) return;
        window.clearTimeout(timer);
        setLoading(false);
        if (!doc) {
          if (!access?.coordinator) { setLoadError(true); return; }
          setData({
            name: "", firstName: "", middleName: "", lastName: "", studentId: "", college: "", course: "", year: "",
            email: user?.email ?? "", contact: "", interests: "", photoUrl: "", gender: "", student: false, missing: true,
          });
          return;
        }
        const v = (k: string) => text(doc.data[k]);
        const studentId = v("studentId"), course = v("course"), year = v("yearLevel");
        const rawFull = v("fullName");
        const firstRaw = v("firstName"), middleRaw = v("middleName"), lastRaw = v("lastName");
        const fallbackSplit = !firstRaw && !lastRaw ? splitLegacyName(rawFull) : { first: firstRaw, middle: middleRaw, last: lastRaw };
        const arrInterests = Array.isArray(doc.data.interests) ? doc.data.interests.map((x: unknown) => text(x)).filter(Boolean) : [];
        const interestStr = v("interest") || arrInterests.join(", ");
        setData({
          name: rawFull || joinFullName(fallbackSplit.first, fallbackSplit.middle, fallbackSplit.last),
          firstName: fallbackSplit.first,
          middleName: fallbackSplit.middle,
          lastName: fallbackSplit.last,
          studentId,
          college: v("college"),
          course,
          year,
          email: v("email") || (user?.email ?? ""),
          contact: v("contactNumber"),
          interests: interestStr,
          photoUrl: v("profileImageUrl"),
          gender: v("gender"),
          student: !!(studentId.trim() || course.trim() || year.trim()),
          missing: false,
        });
      } catch {
        if (!live) return;
        window.clearTimeout(timer);
        setLoading(false);
        setLoadError(true);
      }
    })();
    return () => { live = false; window.clearTimeout(timer); };
  }, [uid, user?.email, access?.coordinator, ticket]);

  return { data, loading, loadError, retry: () => setTicket((t) => t + 1) };
}

async function writeProfile(uid: string, email: string, missing: boolean, values: Record<string, unknown>) {
  if (!missing) {
    await updateDoc(`users/${uid}`, values);
  } else {
    await commit([{ op: "set", path: `users/${uid}`, data: { ...values, uid, email, role: "coordinator" }, merge: true }]);
  }
}

async function renameOwnPosts(uid: string, name: string) {
  try {
    const letters = name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w.charAt(0)).join("").toUpperCase();
    const posts = await query("posts", { where: { createdBy: uid } });
    if (posts.length === 0) return;
    await commit(posts.map((p) => ({ op: "update" as const, path: p.path, data: { posterName: name, avatarInitials: letters } })));
  } catch { /* best effort, same as Android */ }
}

function CoursePickerSheet({ programsByCollege, selectedCourse, onSelect, onClose }: {
  programsByCollege: Record<string, string[]>; selectedCourse: string;
  onSelect: (course: string, college: string) => void; onClose: () => void;
}) {
  const [search, setSearch] = useState("");
  const groups = Object.entries(programsByCollege)
    .map(([college, programs]) => ({
      college,
      programs: programs.filter((p) => matchesCourseQuery(college, p, search)),
    }))
    .filter((g) => g.programs.length > 0);

  return (
    <div className="pe-sheet-scrim" role="presentation" onClick={onClose}>
      <div className="pe-sheet" role="dialog" aria-modal="true" aria-label="Choose course" onClick={(e) => e.stopPropagation()}>
        <span className="k-sheet-handle" aria-hidden="true" />
        <div className="pe-sheet-head">
          <h2>Choose your course</h2>
          <button type="button" className="pe-sheet-close" onClick={onClose}>Done</button>
        </div>
        <div className="pe-sheet-search">
          <I.search />
          <input type="text" placeholder="Search course or BSIT, BSCS…" value={search}
            onChange={(e) => setSearch(e.target.value)} aria-label="Search course" autoFocus />
          {search && (
            <button type="button" className="pe-sheet-clear" aria-label="Clear course search" onClick={() => setSearch("")}>
              <I.close />
            </button>
          )}
        </div>
        <div className="pe-sheet-list">
          {groups.length === 0 ? (
            <p className="pe-sheet-empty">No courses match “{search.trim()}”.</p>
          ) : groups.map((g) => (
            <section className="pe-sheet-group" key={g.college}>
              <h3>{g.college}</h3>
              <div className="pe-sheet-items">
                {g.programs.map((program) => {
                  const on = program.toLowerCase() === selectedCourse.trim().toLowerCase();
                  return (
                    <button key={program} type="button" className={on ? "pe-sheet-option on" : "pe-sheet-option"}
                      onClick={() => { onSelect(program, g.college); onClose(); }}>
                      <span>{program}</span>
                      {on && <I.coCheck />}
                    </button>
                  );
                })}
              </div>
            </section>
          ))}
        </div>
      </div>
    </div>
  );
}

export function EditProfilePage() {
  const { uid, refresh } = useSession();
  const { policy } = usePolicy();
  const { data, loading, loadError, retry } = useProfileRecord();

  const [fullName, setFullName] = useState("");
  const [firstName, setFirstName] = useState("");
  const [middleName, setMiddleName] = useState("");
  const [lastName, setLastName] = useState("");
  const [college, setCollege] = useState("");
  const [course, setCourse] = useState("");
  const [yearLevel, setYearLevel] = useState("");
  const [gender, setGender] = useState("");
  const [contactNumber, setContactNumber] = useState("");
  const [interest, setInterest] = useState("");
  const [initialized, setInitialized] = useState(false);

  const [errors, setErrors] = useState<Record<string, string>>({});
  const [status, setStatus] = useState("");
  const [busy, setBusy] = useState(false);
  const [courseOpen, setCourseOpen] = useState(false);

  const programsByCollege = useMemo(() => (policy?.programsByCollege && Object.keys(policy.programsByCollege).length ? policy.programsByCollege : DEFAULT_PROGRAMS_BY_COLLEGE), [policy]);
  const yearOptions = useMemo(() => {
    const base = policy?.years.length ? policy.years : DEFAULT_YEARS;
    return yearLevel.trim() && !base.some((y) => y.toLowerCase() === yearLevel.trim().toLowerCase())
      ? [...base, yearLevel.trim()]
      : base;
  }, [policy, yearLevel]);
  const interestSuggestions = useMemo(() => (policy?.interests.length ? policy.interests : DEFAULT_INTERESTS), [policy]);

  useEffect(() => {
    if (!data || initialized) return;
    setFullName(data.name);
    setFirstName(data.firstName);
    setMiddleName(data.middleName);
    setLastName(data.lastName);
    setCollege(data.college || collegeForCourse(programsByCollege, data.course));
    setCourse(data.course);
    setYearLevel(data.year);
    setGender(data.gender);
    setContactNumber(data.contact);
    setInterest(data.interests);
    setInitialized(true);
  }, [data, initialized, programsByCollege]);

  const back = () => (history.length > 1 ? history.back() : go("profile"));
  const clearErr = (k: string) => setErrors((e) => (e[k] ? { ...e, [k]: "" } : e));

  const resolvedFullName = data?.student ? joinFullName(firstName, middleName, lastName) : fullName.trim();
  const dirty = !!data && initialized && (data.student
    ? (firstName.trim() !== data.firstName.trim()
      || middleName.trim() !== data.middleName.trim()
      || lastName.trim() !== data.lastName.trim()
      || course.trim() !== data.course.trim()
      || yearLevel.trim() !== data.year.trim()
      || gender.trim() !== data.gender.trim()
      || contactNumber.trim() !== data.contact.trim()
      || interest.trim() !== data.interests.trim())
    : (fullName.trim() !== data.name.trim() || contactNumber.trim() !== data.contact.trim()));

  const selectedTokens = splitTokens(interest);
  const hasToken = (tag: string) => selectedTokens.some((t) => t.toLowerCase() === tag.toLowerCase());
  function toggleInterest(tag: string) {
    const next = hasToken(tag)
      ? selectedTokens.filter((t) => t.toLowerCase() !== tag.toLowerCase())
      : [...selectedTokens, tag];
    setInterest(next.join(", "));
  }

  async function save(e: FormEvent) {
    e.preventDefault();
    if (busy || !data) return;

    const nextErr: Record<string, string> = {};
    if (data.student) {
      if (!firstName.trim()) nextErr.firstName = "First name is required";
      if (!lastName.trim()) nextErr.lastName = "Last name is required";
      if (!course.trim()) nextErr.course = "Choose a course";
      if (!yearLevel.trim()) nextErr.yearLevel = "Choose a year level";
    } else if (!fullName.trim()) {
      nextErr.fullName = "This field is required";
    }
    const contactErr = contactError(contactNumber);
    if (contactErr) nextErr.contactNumber = contactErr;

    setErrors(nextErr);
    if (Object.keys(nextErr).length > 0) return;

    const matchedCollege = college.trim() || collegeForCourse(programsByCollege, course) || data.college;
    const matchedCatalogInterests = splitTokens(interest).filter((tok) => interestSuggestions.some((s) => s.toLowerCase() === tok.toLowerCase()));
    const values: Record<string, unknown> = data.student
      ? {
          firstName: firstName.trim(),
          middleName: middleName.trim(),
          lastName: lastName.trim(),
          fullName: joinFullName(firstName, middleName, lastName),
          ...(matchedCollege ? { college: matchedCollege } : {}),
          course: course.trim(),
          yearLevel: yearLevel.trim(),
          gender: gender.trim(),
          contactNumber: contactNumber.trim(),
          interest: interest.trim(),
          interests: matchedCatalogInterests,
        }
      : {
          fullName: fullName.trim(),
          contactNumber: contactNumber.trim(),
        };

    setBusy(true);
    setStatus("Saving…");
    try {
      await writeProfile(uid, data.email, data.missing, values);
      if (!data.student && typeof values.fullName === "string" && values.fullName) void renameOwnPosts(uid, values.fullName);
      await refresh();
      setBusy(false);
      setStatus("");
      toast("Profile updated");
      back();
    } catch {
      setBusy(false);
      setStatus("Couldn’t save your changes. Try again.");
    }
  }

  const displayName = resolvedFullName || data?.name || (data?.student ? "Student" : "Coordinator");
  const displayCollege = college.trim() || collegeForCourse(programsByCollege, course);

  return (
    <div className="pe-shell">
      <div className="pe-page">
        <header className="pe-header">
          <button type="button" className="pe-back" onClick={back} aria-label="Back"><I.coBack /></button>
          <h1>Edit profile</h1>
        </header>

        <div className={data ? "pe-body with-bar" : "pe-body"}>
          {loadError ? (<>
            <p className="pe-status" role="status">Couldn’t load your profile. Check your connection and try again.</p>
            <button type="button" className="k-button pe-btn" onClick={retry}>Try again</button>
          </>) : !data ? (
            loading && <p className="pe-status" role="status">Loading your profile…</p>
          ) : (
            <form id="pe-form" onSubmit={(e) => void save(e)} noValidate>
              {status && <p className="pe-status" role="status">{status}</p>}

              <div className="sh-glass pe-identity-card">
                <div className="pe-identity-row">
                  <button type="button" className="pe-avatar" onClick={() => go("profile/photo")} aria-label="Change profile photo">
                    <span className="k-avatar-ring" aria-hidden="true" /><span className="k-avatar-gap" aria-hidden="true" />
                    <span className="k-avatar-face">
                      {initials(displayName)}
                      {data.photoUrl && <img src={data.photoUrl} alt="" />}
                    </span>
                    <span className="k-avatar-badge" aria-hidden="true"><I.camera /></span>
                  </button>
                  <div className="pe-identity-copy">
                    <h2>{displayName}</h2>
                    {data.student ? (
                      (course || yearLevel) && <p className="pe-identity-sub">{[course, yearLevel].filter(Boolean).join(" · ")}</p>
                    ) : (
                      <p className="pe-identity-sub">BISU Balilihan Campus</p>
                    )}
                    <div className="pe-identity-meta">
                      {data.student && data.studentId ? <span className="k-id-chip">{data.studentId}</span> : !data.student && <KPill label="Coordinator" tone="violet" />}
                      {data.email && <span className="k-email">{data.email}</span>}
                    </div>
                    <button type="button" className="pe-photo-link" onClick={() => go("profile/photo")}>
                      <I.photo />Change photo
                    </button>
                  </div>
                </div>
              </div>

              <h2 className="pe-section-title">Personal details</h2>
              <div className="sh-glass pe-card">
                {data.student ? (<>
                  <div className="pe-name-grid">
                    <div className="pe-field-wrap">
                      <label className="pe-field-label" htmlFor="pe-firstName">First name</label>
                      <input id="pe-firstName" className={errors.firstName ? "pe-input pe-invalid" : "pe-input"} value={firstName}
                        maxLength={80} placeholder="First name"
                        onChange={(e) => { setFirstName(e.target.value); clearErr("firstName"); }} />
                      {errors.firstName && <p className="pe-field-err" role="alert">{errors.firstName}</p>}
                    </div>

                    <div className="pe-field-wrap">
                      <label className="pe-field-label" htmlFor="pe-lastName">Last name</label>
                      <input id="pe-lastName" className={errors.lastName ? "pe-input pe-invalid" : "pe-input"} value={lastName}
                        maxLength={80} placeholder="Last name"
                        onChange={(e) => { setLastName(e.target.value); clearErr("lastName"); }} />
                      {errors.lastName && <p className="pe-field-err" role="alert">{errors.lastName}</p>}
                    </div>
                  </div>

                  <div className="pe-field-wrap">
                    <label className="pe-field-label" htmlFor="pe-middleName">Middle name (optional)</label>
                    <input id="pe-middleName" className="pe-input" value={middleName}
                      maxLength={80} placeholder="Middle name"
                      onChange={(e) => setMiddleName(e.target.value)} />
                  </div>

                  <div className="pe-field-wrap last">
                    <span className="pe-field-label">Gender</span>
                    <div className="pe-choice-chips" role="radiogroup" aria-label="Gender">
                      {GENDER_OPTIONS.map((opt) => {
                        const on = gender === opt;
                        return (
                          <button key={opt} type="button" role="radio" aria-checked={on}
                            className={on ? "pe-choice-chip on" : "pe-choice-chip"}
                            onClick={() => setGender(opt)}>
                            {on && <I.coCheck />}{opt}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                </>) : (
                  <div className="pe-field-wrap last">
                    <label className="pe-field-label" htmlFor="pe-fullName">Full name</label>
                    <input id="pe-fullName" className={errors.fullName ? "pe-input pe-invalid" : "pe-input"} value={fullName}
                      maxLength={100} placeholder="Full name"
                      onChange={(e) => { setFullName(e.target.value); clearErr("fullName"); }} />
                    {errors.fullName && <p className="pe-field-err" role="alert">{errors.fullName}</p>}
                  </div>
                )}
              </div>

              {data.student && (<>
                <h2 className="pe-section-title">Academic details</h2>
                <div className="sh-glass pe-card">
                  <div className="pe-field-wrap">
                    <span className="pe-field-label">Course / Program</span>
                    <button id="pe-course" type="button"
                      className={errors.course ? "pe-picker-btn pe-invalid" : "pe-picker-btn"}
                      onClick={() => setCourseOpen(true)}
                      aria-haspopup="dialog" aria-expanded={courseOpen}>
                      <span className="pe-picker-copy">
                        <strong className={course ? "" : "muted"}>{course || "Choose your course"}</strong>
                        <small>{displayCollege || "Tap to choose from campus programs"}</small>
                      </span>
                      <I.chevronDown className="pe-picker-chev" />
                    </button>
                    {errors.course && <p className="pe-field-err" role="alert">{errors.course}</p>}
                  </div>

                  <div className="pe-field-wrap last">
                    <span className="pe-field-label">Year level</span>
                    <div className="pe-choice-chips" role="radiogroup" aria-label="Year level">
                      {yearOptions.map((yr) => {
                        const on = yearLevel.trim().toLowerCase() === yr.toLowerCase();
                        return (
                          <button key={yr} type="button" role="radio" aria-checked={on}
                            className={on ? "pe-choice-chip on" : "pe-choice-chip"}
                            onClick={() => { setYearLevel(yr); clearErr("yearLevel"); }}>
                            {on && <I.coCheck />}{yr}
                          </button>
                        );
                      })}
                    </div>
                    {errors.yearLevel && <p className="pe-field-err" role="alert">{errors.yearLevel}</p>}
                  </div>
                </div>
                <p className="pe-fine">Your Student ID and university email stay linked to your campus account.</p>
              </>)}

              <h2 className="pe-section-title">{data.student ? "Contact & interests" : "Contact"}</h2>
              <div className="sh-glass pe-card">
                <div className={data.student ? "pe-field-wrap" : "pe-field-wrap last"}>
                  <label className="pe-field-label" htmlFor="pe-contact">Contact number</label>
                  <input id="pe-contact" type="tel" className={errors.contactNumber ? "pe-input pe-invalid" : "pe-input"}
                    value={contactNumber} maxLength={20} placeholder="e.g. 0917 123 4567"
                    onChange={(e) => { setContactNumber(e.target.value); clearErr("contactNumber"); }} />
                  {errors.contactNumber && <p className="pe-field-err" role="alert">{errors.contactNumber}</p>}
                </div>

                {data.student && (
                  <div className="pe-field-wrap last">
                    <span className="pe-field-label">Interests (optional)</span>
                    <div className="pe-choice-chips" role="group" aria-label="Suggested interests">
                      {interestSuggestions.map((tag) => {
                        const on = hasToken(tag);
                        return (
                          <button key={tag} type="button" aria-pressed={on}
                            className={on ? "pe-choice-chip on" : "pe-choice-chip"}
                            onClick={() => toggleInterest(tag)}>
                            {on && <I.coCheck />}{tag}
                          </button>
                        );
                      })}
                    </div>
                    <label className="pe-sub-label" htmlFor="pe-interest">Or add your own, separated by commas</label>
                    <input id="pe-interest" className="pe-input" value={interest}
                      maxLength={300} placeholder="e.g. Robotics, Photography"
                      onChange={(e) => setInterest(e.target.value)} />
                  </div>
                )}
              </div>
            </form>
          )}
        </div>
      </div>

      {data && (
        <div className="pe-save-bar">
          {dirty && <span className="pe-save-hint">Unsaved changes</span>}
          <button type="submit" form="pe-form" className="k-button primary pe-save-btn" disabled={busy || !dirty}>
            {busy ? "Saving…" : "Save changes"}
          </button>
        </div>
      )}

      {courseOpen && (
        <CoursePickerSheet programsByCollege={programsByCollege} selectedCourse={course}
          onSelect={(chosenCourse, chosenCollege) => {
            setCourse(chosenCourse);
            setCollege(chosenCollege);
            clearErr("course");
          }}
          onClose={() => setCourseOpen(false)} />
      )}
    </div>
  );
}

export function ProfilePhotoPage() {
  const { uid, refresh } = useSession();
  const { data, loading, loadError, retry } = useProfileRecord();
  const [file, setFile] = useState<File | null>(null);
  const [previewUrl, setPreviewUrl] = useState("");
  const [status, setStatus] = useState("");
  const [busy, setBusy] = useState(false);
  const picker = useRef<HTMLInputElement>(null);

  useEffect(() => () => { if (previewUrl) URL.revokeObjectURL(previewUrl); }, [previewUrl]);

  const back = () => (history.length > 1 ? history.back() : go("profile"));

  function choose(files: FileList | null) {
    const picked = files?.[0];
    if (!picked) return;
    if (previewUrl) URL.revokeObjectURL(previewUrl);
    setFile(picked);
    setPreviewUrl(URL.createObjectURL(picked));
    setStatus("");
  }

  async function savePhoto() {
    if (!file || busy || !data) return;
    setBusy(true);
    setStatus("Saving…");
    try {
      const url = await uploadCloudinary(file, `kayara/profiles/${uid}`);
      if (!url.startsWith("https://")) throw new Error("Invalid photo link.");
      await writeProfile(uid, data.email, data.missing, { profileImageUrl: url });
      await refresh();
      back();
    } catch {
      setBusy(false);
      setStatus("Couldn’t save your changes. Try again.");
    }
  }

  const shownUrl = previewUrl || (data?.photoUrl.startsWith("https://") ? data.photoUrl : "");

  return (
    <div className="pe-shell">
      <div className="pe-page">
        <header className="pe-header">
          <button type="button" className="pe-back" onClick={back} aria-label="Back"><I.coBack /></button>
          <h1>Profile photo</h1>
        </header>

        <div className="pe-body">
          {loadError ? (<>
            <p className="pe-status" role="status">Couldn’t load your profile. Check your connection and try again.</p>
            <button type="button" className="k-button pe-btn" onClick={retry}>Try again</button>
          </>) : !data ? (
            loading && <p className="pe-status" role="status">Loading your profile…</p>
          ) : (<>
            {status && <p className="pe-status" role="status">{status}</p>}

            <div className="pe-photo-box" role="img" aria-label="Student profile picture">
              {shownUrl ? <img src={shownUrl} alt="" /> : <I.navProfile />}
            </div>

            <input ref={picker} type="file" accept="image/*" className="pe-file-input"
              onChange={(e) => { choose(e.target.files); e.target.value = ""; }} />

            <button type="button" className="k-button pe-btn" disabled={busy} onClick={() => picker.current?.click()}>
              Choose a photo
            </button>
            <button type="button" className="k-button primary pe-btn" disabled={!file || busy} onClick={() => void savePhoto()}>
              Save photo
            </button>
          </>)}
        </div>
      </div>
    </div>
  );
}

/** Shared identity card used by Details and My QR (AccountScreens.identity with campus instead of email). */
function ProfileIdentityCard({ data }: { data: LoadedProfile }) {
  const initials = (data.name || "Student").split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w.charAt(0)).join("").toUpperCase() || "?";
  const copyId = async () => { try { await navigator.clipboard.writeText(data.studentId); toast("School ID copied"); } catch { /* unavailable */ } };
  return (
    <div className="k-card k-identity">
      <div className="k-identity-top">
        <div className="k-avatar" aria-hidden="true">
          <span className="k-avatar-ring" /><span className="k-avatar-gap" />
          <span className="k-avatar-face">{initials}{data.photoUrl.startsWith("https://") && <img src={data.photoUrl} alt="" />}</span>
        </div>
        <div className="k-identity-copy">
          <h2>{data.name || "Student"}</h2>
          <div className="k-flow">
            {data.studentId && <button type="button" className="k-id-chip" onClick={() => void copyId()} aria-label={`School ID ${data.studentId}. Copy`}>{data.studentId}<I.copy /></button>}
            <span className="k-email">BISU Balilihan Campus</span>
          </div>
        </div>
      </div>
    </div>
  );
}

/** StudentProfilePage.DETAILS + StudentAccountDialog (Student ID popup). */
export function ProfileDetailsPage() {
  const { data, loading, loadError, retry } = useProfileRecord();
  const [idOpen, setIdOpen] = useState(false);
  const back = () => (history.length > 1 ? history.back() : go("profile"));
  const shown = (v: string) => v.trim() || "Not set";

  return (
    <div className="pe-shell">
      <div className="pe-page">
        <header className="pe-header">
          <button type="button" className="pe-back" onClick={back} aria-label="Back"><I.coBack /></button>
          <h1>Student ID &amp; details</h1>
        </header>
        <div className="pe-body">
          {loadError ? (<>
            <p className="pe-status" role="status">Couldn’t load your profile. Check your connection and try again.</p>
            <button type="button" className="k-button pe-btn" onClick={retry}>Try again</button>
          </>) : !data ? (
            loading && <p className="pe-status" role="status">Loading your profile…</p>
          ) : (<>
            <ProfileIdentityCard data={data} />
            <KGroup gap={16}>
              <div className="k-kv-row"><span>Email address</span><strong>{shown(data.email)}</strong></div>
              <div className="k-kv-row"><span>Contact number</span><strong>{shown(data.contact)}</strong></div>
              <div className="k-kv-row"><span>Year level</span><strong>{shown(data.year)}</strong></div>
              <div className="k-kv-row"><span>Course</span><strong>{shown(data.course)}</strong></div>
              <div className="k-kv-row"><span>Gender</span><strong>{shown(data.gender)}</strong></div>
            </KGroup>
            <button type="button" className="k-button pe-btn" onClick={() => setIdOpen(true)}>Student ID</button>
            <button type="button" className="k-button pe-btn" onClick={() => go("profile/qr")}>My QR</button>
            <button type="button" className="k-button primary pe-btn" onClick={() => go("profile/edit")}>Edit profile</button>
          </>)}
        </div>
      </div>

      {idOpen && data && (
        <div className="sh-scrim" role="presentation" onClick={() => setIdOpen(false)}>
          <div className="sh-dialog" role="dialog" aria-modal="true" aria-label="Student ID" onClick={(e) => e.stopPropagation()}>
            <h2>Student ID</h2>
            <div className="pe-id-card">
              <strong>{shown(data.name)}</strong>
              <p>Student ID: {shown(data.studentId)}</p>
              <p>{shown(data.course)}</p>
              <p>{shown(data.year)}</p>
              <p>BISU Balilihan Campus</p>
            </div>
            <div className="sh-dialog-actions">
              <button type="button" className="confirm" onClick={() => setIdOpen(false)}>OK</button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

const qrKey = (uid: string) => `univia-qr:${uid}`;

/** StudentProfilePage.QR + StudentProfileQr + StudentProfileQrStore. */
export function ProfileQrPage() {
  const { uid } = useSession();
  const { data, loading, loadError, retry } = useProfileRecord();
  const [uploadedQr, setUploadedQr] = useState<string>(() => {
    try { return localStorage.getItem(qrKey(uid)) || ""; } catch { return ""; }
  });
  const [generatedUrl, setGeneratedUrl] = useState("");
  const [status, setStatus] = useState("");
  const [busy, setBusy] = useState(false);
  const picker = useRef<HTMLInputElement>(null);

  useEffect(() => {
    try { setUploadedQr(localStorage.getItem(qrKey(uid)) || ""); } catch { setUploadedQr(""); }
  }, [uid]);

  useEffect(() => {
    if (!data) return;
    if (uploadedQr) {
      setStatus((prev) => (prev === "Your QR image is saved" ? prev : "Your uploaded QR image"));
      return;
    }
    if (!data.studentId.trim()) {
      setGeneratedUrl("");
      setStatus("Your student ID is not available yet. You can upload an existing QR image.");
      return;
    }
    const content = `${data.name}\nStudent ID: ${data.studentId}\nBISU Balilihan Campus`;
    let live = true;
    QRCode.toDataURL(content, {
      errorCorrectionLevel: "M",
      margin: 4,
      width: 480,
      color: { dark: "#11134F", light: "#FFFFFF" },
    }).then((url) => {
      if (live) { setGeneratedUrl(url); setStatus("Generated from your student details"); }
    }).catch(() => {
      if (live) setStatus("Your student ID is not available yet. You can upload an existing QR image.");
    });
    return () => { live = false; };
  }, [data, uploadedQr]);

  function useGenerated() {
    if (busy || !data?.studentId.trim()) return;
    try { localStorage.removeItem(qrKey(uid)); } catch { /* private mode */ }
    setUploadedQr("");
  }

  function importQr(files: FileList | null) {
    const file = files?.[0];
    if (!file || busy) return;
    setBusy(true);
    setStatus("Checking your QR image…");
    const reader = new FileReader();
    reader.onload = () => {
      const img = new Image();
      img.onload = () => {
        const max = 800;
        const scale = Math.min(1, max / Math.max(img.width || 1, img.height || 1));
        const canvas = document.createElement("canvas");
        canvas.width = Math.max(1, Math.round(img.width * scale));
        canvas.height = Math.max(1, Math.round(img.height * scale));
        canvas.getContext("2d")?.drawImage(img, 0, 0, canvas.width, canvas.height);
        const dataUrl = canvas.toDataURL("image/png");
        try { localStorage.setItem(qrKey(uid), dataUrl); } catch { /* quota */ }
        setUploadedQr(dataUrl);
        setStatus("Your QR image is saved");
        setBusy(false);
      };
      img.onerror = () => { setBusy(false); setStatus("Choose an image containing a clear QR code."); };
      img.src = String(reader.result || "");
    };
    reader.onerror = () => { setBusy(false); setStatus("Choose an image containing a clear QR code."); };
    reader.readAsDataURL(file);
  }

  const back = () => (history.length > 1 ? history.back() : go("profile/details"));
  const shownImg = uploadedQr || generatedUrl;

  return (
    <div className="pe-shell">
      <div className="pe-page">
        <header className="pe-header">
          <button type="button" className="pe-back" onClick={back} aria-label="Back"><I.coBack /></button>
          <h1>My QR</h1>
        </header>
        <div className="pe-body">
          {loadError ? (<>
            <p className="pe-status" role="status">Couldn’t load your profile. Check your connection and try again.</p>
            <button type="button" className="k-button pe-btn" onClick={retry}>Try again</button>
          </>) : !data ? (
            loading && <p className="pe-status" role="status">Loading your profile…</p>
          ) : (<>
            {status && <p className="pe-status" role="status">{status}</p>}
            <ProfileIdentityCard data={data} />
            <div className="pe-qr-box" role="img" aria-label="QR code containing your displayed name and student ID">
              {shownImg ? <img src={shownImg} alt="" /> : <I.idCard />}
            </div>
            <p className="pe-note">Choose an existing QR image, or generate one from your name and student ID. Uploaded QR images are saved on this device.</p>
            <input ref={picker} type="file" accept="image/*" className="pe-file-input"
              onChange={(e) => { importQr(e.target.files); e.target.value = ""; }} />
            <button type="button" className="k-button primary pe-btn" disabled={busy || !data.studentId.trim()} onClick={useGenerated}>
              Generate my QR
            </button>
            <button type="button" className="k-button primary pe-btn" disabled={busy} onClick={() => picker.current?.click()}>
              Upload QR image
            </button>
          </>)}
        </div>
      </div>
    </div>
  );
}

/** StudentProfilePage.MEMBERSHIPS (opened from Home -> My organizations -> See All). */
export function ProfileMembershipsPage() {
  const { memberships, orgs } = useSession();
  const approved = memberships.filter((m) => m.status === "approved" && orgs.has(m.organizationId));
  const back = () => (history.length > 1 ? history.back() : go("home"));
  return (
    <div className="pe-shell">
      <div className="pe-page">
        <header className="pe-header">
          <button type="button" className="pe-back" onClick={back} aria-label="Back"><I.coBack /></button>
          <h1>Memberships</h1>
        </header>
        <div className="pe-body">
          {approved.length === 0 ? (
            <p className="pe-note">You haven’t joined an organization yet.</p>
          ) : (
            <KGroup gap={12}>
              {approved.map((m) => {
                const org = orgs.get(m.organizationId);
                return (
                  <KRow key={m.id} title={org?.name || m.organizationName || "Organization"} meta="Member"
                    onClick={() => go(`orgs/${encodeURIComponent(m.organizationId)}`)} />
                );
              })}
            </KGroup>
          )}
        </div>
      </div>
    </div>
  );
}

/** StudentProfilePage.SETTINGS / AccountScreens.settings (shared across Student, Officer, President, Coordinator). */
export function ProfileSettingsPage() {
  const { user, profile } = useSession();
  const email = user?.email ?? text(profile?.email);
  const back = () => (history.length > 1 ? history.back() : go("profile"));
  return (
    <div className="pe-shell">
      <div className="pe-page">
        <header className="pe-header">
          <button type="button" className="pe-back" onClick={back} aria-label="Back"><I.coBack /></button>
          <h1>Settings</h1>
        </header>
        <div className="pe-body">
          <KSection title="App settings" />
          <KGroup gap={14}>
            <KRow lead={<KTile icon={I.bell} tone="violet" />} title="Notifications" meta="Choose which alerts Univia can send"
              onClick={() => toast("This device cannot open that settings page.")} />
            <KRow lead={<KTile icon={I.sliders} tone="blue" />} title="Permissions & storage" meta="Camera, photos and storage for Univia"
              onClick={() => toast("This device cannot open that settings page.")} />
          </KGroup>
          <p className="pe-fine">Both open your phone&apos;s settings for Univia. Essential account security emails are sent either way.</p>

          {email && (<>
            <KSection title="Account" />
            <KGroup gap={20}>
              <KRow lead={<KTile icon={I.shieldLine} tone="slate" />} title="Change password" meta={`We'll email a reset link to ${email}`}
                onClick={() => go("profile/password")} />
            </KGroup>
          </>)}

          <KSection title="About" />
          <KGroup gap={0}>
            <div className="k-kv-row"><span>App</span><strong>Univia</strong></div>
            <div className="k-kv-row"><span>Version</span><strong>1.1</strong></div>
            <div className="k-kv-row"><span>Campus</span><strong>BISU Balilihan Campus</strong></div>
          </KGroup>
        </div>
      </div>
    </div>
  );
}
