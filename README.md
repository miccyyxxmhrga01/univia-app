# Univia App

**Univia App** is the campus organization platform for **BISU Balilihan**, built to streamline organization discovery, student membership applications, officer and president administration, document signing and review, and academic-year renewal across native **Android** (`app/`) and mobile-first **Web** (`webapp/` + `web/`).

- **Landing & Android APK Download:** https://univia-app-sigma.vercel.app
- **Web App (iOS / Browser):** https://univia-app-sigma.vercel.app/app

---

## Core Roles & Features

### Students
- **Home & Campus Feed:** Greeting header, joined organizations, announcements/updates feed, source & content-type filtering, search, reactions, comments, and bookmarks.
- **Organization Directory & Smart Match:** Searchable campus organizations, organization details, and interest-based recommendations.
- **Membership & New Organization Requests:** Join organizations via custom membership forms, track submission status (`All`, `Pending`, `Approved`, `Denied`), or submit a new organization request with required documents.
- **Messages & Notifications:** Joined-organization chats and real-time notification feed.
- **Profile & Student ID:** Edit student profile (with course & year selection), Student ID & QR code view, saved items, and AI assistant support (**Ask Univia**).

### Organization Presidents & Officers
- **Posts & Activities:** Create/manage organization posts (rich post composer & photo carousel) and publish or manage organization events.
- **Organization Profile & Membership Form:** Edit organization details and configure custom membership form fields.
- **Members & Officers:** Member directory with role/status filters, academic-year officer assignments, and term tracking.
- **Pending Applications:** Review, approve, reject, or request revisions on student membership applications.
- **Files & Document Library:** Folder-organized organization documents with batch uploads, search, and document sharing.
- **Academic-Year Renewal:** Track required renewal documents, upload requirements, monitor signing status, and submit renewal requests.

### Coordinators
- **Workspace Overview:** Organization oversight across campus chapters with **Home**, **Orgs**, **Requests**, **Reports**, and **Profile** tabs.
- **Application & Renewal Review:** Approve or deny new organization requests and academic-year renewals.
- **Document Signing & PDF Export:** Signature placement, signature attestations, and PDF export tools.

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| **Android App (`app/`)** | Kotlin, XML + Material Components (`com.google.android.material`), Glide, AndroidX Credentials / Google Sign-In, Firebase AI Logic (`minSdk 24`, `compileSdk 37`, `targetSdk 37`, Java 11, `applicationId: com.example.kayara`) |
| **Web App (`webapp/`)** | React 19, TypeScript 5.7, Vite 7 (`base: "/app/"`), `@supabase/supabase-js`, `pdfjs-dist`, `qrcode` |
| **Static Site & Hosting (`web/`)** | Static landing page & APK download portal deployed on Vercel (`web/vercel.json`) |
| **Backend & Storage (`supabase/`)** | Supabase Auth (Email/OTP signup verification & Google OAuth), PostgreSQL with migrations & RLS, `bbco-data` Edge Function, and Cloudinary media/document uploads |

---

## Repository Structure

```text
.
├── app/                # Native Android Kotlin/XML application
├── webapp/             # React + TypeScript + Vite web application (builds into web/app/)
├── web/                # Static landing/APK download page and Vercel configuration
├── supabase/           # Postgres migrations, bbco-data Edge Function, scripts, SQL tests
├── branding/           # Brand assets and UI reference mockups
├── design/             # Feature & UI design specifications
├── docs/               # Project documentation
├── PRODUCT.md          # Product scope, roles, and workflow commitments
└── DESIGN.md           # Design system and UI guidelines
```

---

## Getting Started

### Prerequisites
- **Android:** JDK 11+, Android Studio / Android SDK (`compileSdk 37`)
- **Web App:** Node.js & npm
- **Optional Tooling:** Python 3 (release packaging & test scripts), Supabase CLI, Vercel CLI

### 1. Android App (`app/`)

Run Gradle commands from the repository root (`./gradlew` on macOS/Linux, `gradlew.bat` on Windows):

```bash
# Compile Kotlin sources
./gradlew :app:compileDebugKotlin

# Build debug APK
./gradlew assembleDebug

# Run JVM unit tests
./gradlew testDebugUnitTest
```

> **Note:** Release signing properties (`UNIVIA_RELEASE_STORE_FILE`, `UNIVIA_RELEASE_STORE_PASSWORD`, `UNIVIA_RELEASE_KEY_ALIAS`, `UNIVIA_RELEASE_KEY_PASSWORD`) are read from your user-level `~/.gradle/gradle.properties` and are intentionally kept outside the repository.

### 2. Web App (`webapp/`)

The React web app builds directly into `web/app/` (git-ignored):

```bash
cd webapp
npm install

# Start local dev server
npm run dev

# Type-check and build production bundle into ../web/app
npm run build
```

### 3. Web Deployment & Release Packaging (`web/`)

1. Build the web app (`cd webapp && npm run build`) so `web/app/` is up to date.
2. *(Optional, for Android APK updates)* Build a signed release APK with `./gradlew assembleRelease` and stage it with `python web/tools/prepare_release.py`.
3. Deploy from `web/`:

```bash
cd web
vercel deploy --prod --scope univia
```

See [web/README.md](web/README.md) for the full release & APK staging checklist.

### 4. Backend & Database (`supabase/`)

Database migrations, RLS policies, SQL regression checks (`supabase/tests/`), and the `bbco-data` Edge Function live under `supabase/`. Client apps connect using Supabase Auth and the `bbco-data` Edge Function; service-role keys remain server-side only.

---

## Additional Documentation

- [PRODUCT.md](PRODUCT.md) — Product specification, roles, and workflow behavior
- [DESIGN.md](DESIGN.md) — Visual design system, tokens, and component conventions
- [web/README.md](web/README.md) — Web build, APK staging, and Vercel deployment guide
- [supabase/README.md](supabase/README.md) — Supabase database, Edge Function, and auth setup
- [supabase/REGISTRATION.md](supabase/REGISTRATION.md) — Student registration & OTP flow notes
