# Profile photo setup mockup

Native implementation now lives in the Android registration flow. See [profile setup](../../profile-setup.md) for the implemented photo controls, college/program catalog and validation. This folder preserves the original design preview.

Open `index.html` directly in Chrome or Edge. It uses the repository's bundled Poppins fonts, Univia mark and campus imagery; no packages, external requests, server or account are needed. Choose a local JPG, PNG or WebP to try the circular preview. The campus image in the state selector is sample content, not a student portrait.

For just the phone interface, open `index.html?device`. `overview.png` shows the full design board; `mobile.png` shows the phone interface; `selected.png` and `recovery.png` show the selected-photo and recovery states.

## Placement and scope

Keep the current registration sequence: Account → Verify → Profile → Personalize → Success → Dashboard. Place the optional photo above the required student details in Profile (step 3). The current `StudentSignUpActivity.profile()` already does this; older registration design documents still describe a photo in Personalize. Source code takes precedence here.

This proposal only refines the photo interface. It adds no required personal fields, avatar catalog, camera permission, crop editor, registration step or dependencies. Required student information remains below the photo. The chooser opens the system file picker, followed by a circular confirmation preview. Cancel retains the old selection; Use this photo commits; Change replaces; Remove restores the default without resetting fields. Text and icon cues accompany state changes. Buttons have 48px minimum targets, keyboard focus is visible, dialogs use native focus management, and motion respects reduced-motion preferences.

## Existing app flow checked

- `StudentSignUpActivity.kt`: Profile holds photo selection; Personalize holds interests/notifications; both completion actions call `completeWithPhoto()`.
- `RegistrationModel.kt`: Profile fields save before Personalize; completion is server-confirmed; photo URI is ViewModel state.
- `RegistrationFlow.kt` and `RegistrationNavigation.kt`: verified identity and server-owned completion decide routing and access.
- `data/RegistrationAvatar.kt`: current upload re-encodes JPEG, handles orientation, strips metadata, and restricts encoded output to 2 MiB.

The mockup uses local object URLs and simulates upload recovery. Its 10 MiB input limit is a browser-preview limit, not the native upload contract. The Continue action validates the visible required HTML fields and shows a reviewer note. It does not reproduce campus policy, email/Student ID coupling, authentication, server validation or subsequent screens. It never claims an account was created. Refresh discards local selections and draft text.

## Handoff issues to fix during native implementation

1. The existing picker callback updates only the image. On a first selection it does not refresh the Add/Change label or expose Remove, and the placeholder padding/tint can remain on the loaded photo. Update the photo section in place and clear placeholder styling.
2. Current failure copy offers a default avatar or skipping personalization, but the skip action still calls `completeWithPhoto()` with the same URI. Implement an explicit Continue without photo action that clears the pending URI and URL before calling completion. Keep student details and preferences, guard repeated taps, and wait for server completion before Success.
3. The selected URI currently survives ordinary configuration recreation through the ViewModel, but is not process-persistent. Keep the default path usable after process death; if persistent drafts are required, use the existing authenticated account scope and appropriate retained URI access or private temporary storage.

No Android source, backend, account or project configuration was changed by this mockup task.

## Checks

Open `index.html?test` to run the small browser self-check. A `test-results` report is appended to the page. It covers supported/unsupported/empty/oversized/corrupt files, preview confirmation, cancel and replacement, removal, draft preservation, optionality, required-field validation, upload-failure recovery and repeat-tap protection.

Final verification (2026-11-16): 22 checks passed in an isolated Edge renderer, with zero JavaScript exceptions. Phone layouts at 375 × 812, 320 × 640 and 812 × 375 had no horizontal overflow and retained scrollable student details. Reduced-motion removes transitions. Default, selected and recovery states were rendered for visual inspection. Logs are under `build/profile-photo-mockup/`. The HTML mockup follows the app's intentional light theme. Native hardware, Android font scaling, actual uploads, account creation and server integration were not tested or changed.
