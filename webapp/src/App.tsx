import { lazy, Suspense } from "react";
import { useSession } from "./lib/session";
import { useRoute, go } from "./lib/hooks";
import { emailError, usePolicy } from "./lib/registration";
import { SignIn } from "./screens/SignIn";
import { pendingVerification } from "./screens/Register";
import { PasswordRecovery, Registration, ResetPassword, registrationDone } from "./screens/Registration";
import { CampusFeed, StudentDock, StudentHeader, StudentHome } from "./screens/StudentHome";
import { MessagesTab, OrgsTab, ProfileTab, RequestsTab, SavedPosts } from "./screens/StudentTabs";
import { NotificationsPage, OrgPage, OrgPosts, PostComments } from "./screens/StudentDetails";
import { StudentChat } from "./screens/StudentChat";
import { StudentDocuments } from "./screens/StudentDocuments";
import { CreateEvent, OrgEvents } from "./screens/OrgEvents";
import { EditProfilePage, ProfileDetailsPage, ProfileMembershipsPage, ProfilePhotoPage, ProfileQrPage, ProfileSettingsPage } from "./screens/ProfileEdit";
import { OrgRequestPage } from "./screens/OrgRequest";
import { Orgs, OrgDetail } from "./screens/Orgs";
import { text } from "./lib/format";
import { Apply } from "./screens/Apply";
import { Comments } from "./screens/Comments";
import { Applications } from "./screens/Applications";
import { Messages, Chat } from "./screens/Messages";
import { Notifications, useNotifications } from "./screens/Notifications";
import { Profile } from "./screens/Profile";
import { Icon } from "./ui/icons";
import { Problem } from "./ui/ui";

const OfficerWorkspace = lazy(() => import("./screens/OfficerWorkspace").then((m) => ({ default: m.OfficerWorkspace })));
const Manage = lazy(() => import("./screens/Manage").then((m) => ({ default: m.Manage })));
const Coordinator = lazy(() => import("./screens/Coordinator").then((m) => ({ default: m.Coordinator })));
const DocumentView = lazy(() => import("./screens/Documents").then((m) => ({ default: m.DocumentView })));
const DocumentsInbox = lazy(() => import("./screens/Documents").then((m) => ({ default: m.DocumentsInbox })));


function Bell() {
  const feed = useNotifications();
  const unread = (feed.data ?? []).filter((n) => n.data.read !== true).length;
  return (
    <button className="bell" onClick={() => go("notifications")} aria-label={unread ? `Notifications, ${unread} unread` : "Notifications"}>
      <Icon name="bell" size={21} />{unread > 0 && <span className="badge">{unread > 9 ? "9+" : unread}</span>}
    </button>
  );
}

function Shell() {
  const route = useRoute();
  const { access, uid, user, profile } = useSession();
  const [tab, id, sub] = route;
  if (tab === "manage") return <Manage route={route} />;
  if (tab === "officer") return <OfficerWorkspace route={route} />;
  if (tab === "profile" && id === "edit") return <EditProfilePage />;
  if (tab === "profile" && id === "photo") return <ProfilePhotoPage />;
  if (tab === "profile" && id === "details") return <ProfileDetailsPage />;
  if (tab === "profile" && id === "qr") return <ProfileQrPage />;
  if (tab === "profile" && id === "memberships") return <ProfileMembershipsPage />;
  if (tab === "profile" && id === "settings") return <ProfileSettingsPage />;
  if (tab === "profile" && id === "password") return (
    <PasswordRecovery initialEmail={user?.email ?? text(profile?.email)} fromSettings
      onBack={() => (history.length > 1 ? history.back() : go("profile/settings"))} />
  );
  // Coordinators land in their workspace unless they also have a Student profile and navigated to Student tabs/details.
  if (access?.coordinator && (tab === "coord" || (!access.hasProfile && tab !== "doc" && tab !== "documents" && tab !== "orgs" && tab !== "feed" && tab !== "post" && !(tab === "messages" && id)))) {
    return <Coordinator route={route} />;
  }
  const manages = (access?.organizations.length ?? 0) > 0;
  if (tab === "orgs" && id === "new") return <OrgRequestPage resubmitId={sub || ""} />;
  if (tab === "orgs" && id && sub === "apply") return <div className="student-shell bare no-dock"><main><Apply key={JSON.stringify([uid, id])} orgId={id} /></main></div>;
  if (tab === "orgs" && id && sub === "events") return <div key={`events-${id}-${route[3] ?? ""}`} className="k-reveal">{route[3] === "new" ? <CreateEvent orgId={id} /> : <OrgEvents orgId={id} />}</div>;
  const full = (tab === "messages" && id) || tab === "notifications" || tab === "post" || tab === "doc";
  let page;
  switch (tab) {
    case "orgs": page = id ? <OrgDetail id={id} /> : <Orgs />; break;
    case "applications": page = <Applications />; break;
    case "messages": page = id ? <Chat orgId={id} /> : <Messages />; break;
    case "notifications": page = <Notifications />; break;
    case "post": page = id ? <Comments postId={id} /> : <StudentHome />; break;
    case "profile": page = <Profile />; break;
    case "documents": page = <DocumentsInbox />; break;
    case "doc": page = id && sub ? <DocumentView source={id} id={sub} /> : <DocumentsInbox />; break;
    default: page = <StudentHome />;
  }
  // Android Student Home: its own header (logo, role chip, bell), the copied page and the floating dock.
  const known = ["orgs", "applications", "messages", "notifications", "post", "profile", "documents", "doc", "feed", "saved"];
  if (!tab || tab === "home" || !known.includes(tab)) return (
    <div className="student-shell"><StudentHeader /><main><StudentHome /></main><StudentDock tab="home" /></div>
  );
  if (tab === "feed") return <div className="student-shell"><main><CampusFeed /></main><StudentDock tab="home" /></div>;
  // The group chat, document viewer and documents inbox are their own full-screen activities on Android.
  if (tab === "messages" && id) return <StudentChat key={id} orgId={id} />;
  if (tab === "doc") return id && sub ? <DocumentView key={`${id}/${sub}`} source={id} id={sub} /> : <DocumentsInbox />;
  if (tab === "documents") return <DocumentsInbox />;
  // Pages opened from the tabs: full screen without the dock, as on Android.
  const detail = tab === "orgs" && id && !sub ? <OrgPage id={id} /> : tab === "orgs" && id && sub === "posts" ? <OrgPosts id={id} />
    : tab === "orgs" && id && sub === "forms" ? <StudentDocuments key={JSON.stringify([uid, id])} orgId={id} path={route.slice(3)} />
    : tab === "notifications" ? <NotificationsPage /> : tab === "post" && id ? <PostComments postId={id} /> : null;
  if (detail) return <div className="student-shell bare no-dock"><main className="k-reveal" key={route.join("/")}>{detail}</main></div>;
  // Android student tabs: each page draws its own title; the floating dock stays.
  const tabPage = tab === "orgs" && !id ? <OrgsTab /> : tab === "applications" ? <RequestsTab /> : tab === "messages" && !id ? <MessagesTab />
    : tab === "profile" ? <ProfileTab /> : tab === "saved" ? <SavedPosts /> : null;
  // Profile (and its Saved posts) open full screen without the dock, as on Android.
  if (tabPage && (tab === "profile" || tab === "saved")) return <div className="student-shell bare no-dock"><main>{tabPage}</main></div>;
  if (tabPage) return <div className="student-shell bare"><main>{tabPage}</main><StudentDock tab={tab ?? "home"} /></div>;
  return (
    <div className={full ? "shell full" : "shell"}>
      {!full && (
        <div className="appbar">
          <div className="brand"><img src="/assets/univia-logo.png" alt="" width={34} height={34} /><span><strong>Univia</strong><small>Student</small></span></div>
          <div className="bar-actions">{manages && <a className="switch" href="#/manage">President</a>}<Bell /></div>
        </div>
      )}
      <main className={full && tab !== "messages" && tab !== "post" ? "padded" : undefined}>{page}</main>
      {!full && <StudentDock tab={tab ?? "home"} />}
    </div>
  );
}

const Boot = ({ label }: { label?: string }) => <div className="boot"><img src="/assets/univia-logo.png" alt="Univia" width={72} height={72} />{label && <p>{label}</p>}</div>;

export function App() {
  const { ready, user, access, accessError, refresh, signOut, recovery, linkProblem } = useSession();
  const { policy, error: policyError } = usePolicy();
  const route = useRoute();
  if (!ready) return <Boot />;
  if (recovery) return <ResetPassword policy={policy} policyError={policyError} />;
  if (!user) {
    switch (route[0]) {
      case "signup": return <Registration phase="account" policy={policy} policyError={policyError} />;
      case "verify": return <Registration phase="verify" verifyEmail={pendingVerification()} />;
      case "forgot": return <PasswordRecovery />;
      default: return <SignIn notice={linkProblem} />;
    }
  }
  if (!access) {
    if (accessError) {
      if (/verify your email/i.test(accessError)) return <Registration phase="verify" verifyEmail={user.email ?? ""} signedIn />;
      return (
        <main className="signin">
          <div className="card signin-card">
            <h2>Can't open your account</h2>
            <Problem message={accessError} retry={() => void refresh()} />
            <button className="secondary" onClick={() => void signOut()}>Sign out</button>
          </div>
        </main>
      );
    }
    return <Boot label="Opening your account…" />;
  }
  if (!access.coordinator && !access.onboardingComplete) {
    // New accounts follow the campus rules, as in the Android sign-up (for example a personal Google account).
    if (!policy) return policyError ? <main className="signin"><div className="card signin-card"><Problem message={policyError} /></div></main> : <Boot label="Setting up…" />;
    const blocked = emailError(policy, user.email ?? "");
    if (blocked) return (
      <main className="signin">
        <div className="card signin-card">
          <h2>Use your university account</h2>
          <p className="muted">{blocked} Register with your university email, or use a university Google account.</p>
          <button className="primary" onClick={() => void signOut()}>Sign out</button>
        </div>
      </main>
    );
    return <Registration phase="setup" policy={policy} />;
  }
  // The Android welcome screen stays up after Finish setup until "Go to my dashboard".
  if (registrationDone()) return policy ? <Registration phase="setup" policy={policy} /> : <Registration phase="done" />;
  return <Suspense fallback={<Boot label="Loading…" />}><Shell /></Suspense>;
}
