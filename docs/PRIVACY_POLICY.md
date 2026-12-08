# Sequmio Privacy Policy

**Effective date:** December 8, 2026

**App:** Sequmio (\`com.sequmio.givlse\`)

**Developer:** Vladislav Girskii (GIVLSE)

**Public web version:** https://givlse.github.io/AppCycleTester/privacy.html (requires GitHub Pages to be enabled)

Sequmio allows users to automate switching between selected Android applications for manual QA testing or user-selected automated UI scenarios.

## Data used locally
- Launchable installed applications: display names, package identifiers and launcher activity names for the app picker.
- Test plans: selection and order of apps, timers, repeat mode and total-duration limit.
- Floating Test Indicator preferences: enabled state and last screen position, stored locally.
- Active window package identifiers and timestamps, observed through Android Accessibility Service to verify foreground app changes.
- Optional Google account: Firebase user ID, display name, email, profile photo URL and last login (only after account sign-in); My App draft fields remain local.
- Execution log records, structured per-session JSON/CSV reports with app package IDs, timing, retry counts, PASS/FAIL status, and user consent acknowledgement.

Local plans and run history are stored on-device. From v1.1, automatic upload of sanitized QA run metadata requires explicit consent; starting in v1.5.1 it is required for joining and running community tests, but local testing does not require it. Only after explicit consent and Google sign-in does Sequmio send device model/manufacturer, Android API, tested app version/build, pseudonymous tester UID, scenario/suite/version, PASS/FAIL step statuses and timings to the application's developer via Firebase Cloud Firestore. No screen text or typed values captured from tested apps, passwords or screenshots are included in automatic metadata reports. Starting in 1.7.1, the tester can explicitly submit a manual-only test verdict and a failure comment; these are stored locally and shared with the tested app's developer if report sharing is enabled. Do not include credentials or personal data in feedback. Optional automatic screenshot evidence requires separate consent. Without consent, local data is not automatically uploaded. The app has no advertising or behavioral analytics. Optional Google sign-in uses Firebase Authentication and stores the user's basic account profile in Firebase Cloud Firestore; Google/Firebase process identity information. Sign-in is not required for local Runner. Developers can export their received technical metadata as JSON/CSV from QA Dashboard.

## Accessibility permission
The user must explicitly consent to Sequmio's in-app disclosure and enable the Sequmio Runner service in Android Accessibility settings. The service is used to open apps, detect active windows, inspect visible UI node IDs/text/descriptions while a user-selected E2E scenario runs, and perform scripted taps, swipes, Back and predefined text input. V0.8 can optionally record UI accessibility events in the developer's selected app to create an editable scenario. Only selectors/approximate gestures and placeholders for typed text are stored locally; typed characters and password fields are excluded. The recorder does not record raw touch streams or screenshots/audio/video, and the service does not automatically approve system permission dialogs. Optional failure evidence requires separate consent. The user can disable the service at any time.

## Foreground service and display
Tests use a user-started foreground service (Android specialUse type), optional notification access to show a Stop action, and a temporary partial CPU wake lock. These do not bypass a locked screen or keep third-party apps visible.

## Data retention and deletion
Plans remain until modified or local app data is deleted. Run history is a rolling recent-event log, plus up to 40 recent structured session reports; unresolved manual verdicts may be retained beyond that limit until reviewed. Clear Sequmio's app storage or uninstall it to remove local data.

## Children
Sequmio is intended for developers and testers, not children.

## Changes
If new data collection or additional screen capture or sharing features are introduced, the policy and in-app disclosure will be updated first.

## Privacy contact
Vladislav Girskii (GIVLSE): https://github.com/GIVLSE/AppCycleTester/issues

## Optional account management
Sign out in Settings to clear the session on the device. Cloud profile removal may be requested through the project support tracker. Public listings, joining tests and sharing scenarios are described below. My App draft data is local until published.

## Community app listings and memberships (V0.6)

If enabled by the owner, Firebase Firestore stores developer-submitted app names, package identifiers, public testing links, scenario JSON, owner user IDs and display names. Users can publish or unpublish from My App. Signed-in testers may self-confirm joining third-party tests. Sequmio stores a tester UID, app package name, join time and self-confirmed participation in Firestore; from 1.7.1 the listing owner can view the confirmed tester roster and each tester's publicly published apps. Private drafts and account email addresses are not shown. Sequmio does not independently verify Google Group membership, Play opt-in or actual testing. Local test execution logs remain on the device unless intentionally shared.

## Scenario security and storage
Published scenario definitions may contain predefined UI action parameters and selectors stored in Firestore; other testers can download them. Avoid placing secrets, passwords or personal data in published scenarios. Scenario execution runs locally, only inside the selected package. Automatic metadata reports do not contain screen contents; separately consented automatic failure screenshot sharing is described below.

## Local UI event recorder (V0.8)
Recording starts only after the developer explicitly selects Record UI actions in My App and ends with the floating Stop control. Captured action metadata is stored in the local My App draft and is not uploaded unless the developer subsequently publishes the scenario. The recorder cannot capture all gestures or custom-drawn UI, and typed contents are never copied into scenario fields.

## Account deletion (V0.9)
Use Settings → Profile → Delete my Sequmio account to request removal of your Firestore profile, published listings, self-confirmed memberships and Firebase authentication record. Cloud account deletion requires a valid sign-in and may require recent reauthentication. Local test reports and My App drafts are removed by clearing app storage or uninstalling Sequmio. To request deletion outside the app, visit https://givlse.github.io/AppCycleTester/delete-account.html.

## V1.1 distributed QA, optional cloud data and daily emails

The QA uploader uses Android WorkManager and Firebase. Automatic report sharing is OFF until a signed-in tester explicitly enables it in onboarding, community setup or Settings and confirms the disclosure. Consent is saved locally per account and retained when signing out; sign-out pauses uploads and revokes screenshot sharing. A new installation requires consent again. WorkManager may retry when connectivity is restored. The developer sees only technical run metadata and a tester UID, not the tester's account email. Automatic step reports never upload screen contents or typed text captured from tested apps. Explicitly submitted manual feedback is included in reports when sharing is enabled. Optional evidence sharing is separate.

Developer dashboards load test runs and build/version comparison statistics from Firestore. A separately deployed scheduled Cloud Function generates daily UTC summaries. Developers can opt into daily emails; email delivery requires a configured provider, and uses the developer's account email and aggregate QA statistics. Reports remain in Firebase until deleted or administrative retention is enabled. The planned retention process removes detailed QA reports after 90 days and retains daily aggregate counts (without tester identifiers) independently; clearing local Android data does not delete existing cloud reports. Cloud account deletion attempts to remove the user's submitted reports, owned reports, scenario snapshots, app listings, daily digests, and Firebase login. Secure deletion requests can also be initiated via the account deletion page.

Do not put credentials or personal information in published test scenarios. Assertions should check predictable non-sensitive UI test values.

## QA progress, reminders and automatic Screenshot Evidence (v1.3.6)

The tracker records daily testing dates and optional approximate local-time reminders. It does not verify Google Play participation or automatically start tests.

Automatic Screenshot Evidence is OFF by default and requires new, separate opt-in plus QA report sharing. On Android 14+ only the selected community/owned app window may be captured at a confirmed required assertion FAIL during a user-started test. Protected windows and detected editable/password fields are skipped; sensitive pixels may still appear. Use non-sensitive test data. Images are automatically sent to Firebase for the report owner without per-image confirmation. Up to 20 pending JPEGs/account, 200 KB each, may be stored temporarily in private no-backup app storage for retries; removed after acknowledged delivery, consent revocation or 24h expiry subject to Android scheduling. No History/gallery image archive. Legacy local-only captures are removed on upgrade without upload. The submitted image is associated with the report/app IDs, failed step, timestamp and reporter/owner IDs; only those participants may access or delete it subject to rules. The owner can delete evidence in Dashboard. Sign-out or disabling QA Reports clears pending evidence and revokes future automatic capture. Already shared copies remain until deletion or administrative cleanup; the planned cloud screenshot retention is 30 days. Account deletion includes uploaded and received evidence.

## Floating Test Indicator (v1.3.8)

An optional movable indicator shows test mode, step progress, countdown or pause status over the active selected application during a user-started run. It uses the existing Accessibility Service overlay and is enabled by default; it can be disabled in Settings. The enabled preference and last position are stored locally and are not uploaded. Dragging adjusts position only, without recording touch history. The indicator is hidden during injected gestures, failure screenshot capture and after run completion. No separate display-over-other-apps permission is required.

## Account-synced QA Progress (v1.3.9)

For signed-in accounts, the app privately synchronizes tested app package identifiers and calendar dates in Firebase. It merges dates from devices, restores them after reinstall/sign-in, and may reconstruct recent dates from the account's previously shared PASS/FAIL reports. The private progress documents are readable only by the account owner; no screenshots, test content, or device information are stored in these documents. Private progress is independent of report sharing. QA report sharing is required for community testing, and screenshot sharing remains separately optional. Reminder settings remain local. Progress is retained until account deletion or administrative cleanup, with recent-date pruning on app progress updates. Account deletion removes these private documents. Progress is not Google Play enrollment verification.

## Community discussion (1.5.0)
Joined testers and listing owners may voluntarily post comments and replies. Their Google display name and photo URL, Firebase UID, comment text, app identifier and timestamps are stored in Firestore and visible to discussion participants. Email is not shared. Reports and block lists are private to their author and authorized service administrators; developers may remove comments on their own listings. Objectionable content is prohibited; use in-app reporting or the support contact above. Deleting an account removes its comments, reports and block list. Google Play feedback opens Google Play and is handled under Google's policies; Sequmio neither submits nor verifies ratings.

## Private support (1.5.3)
Signed-in users may send private support messages to the configured Sequmio administrator. Firebase stores the account UID, display name, message text and timestamps. Only that account and the verified administrator may read the conversation. Do not send passwords or sensitive personal information. Administrator devices periodically check Firestore for new support messages and display local notifications without message text. Account deletion removes the user's support conversation.

## Scripted clipboard copy (1.7.2)
A user-started automated test can overwrite the Android clipboard with predefined test text stored in its scenario. Sequmio does not read or restore previous clipboard contents, or include copied values in QA run reports. Published scenario values are accessible to community testers; use only non-sensitive test text and public test links. Android and other apps may expose or read clipboard contents according to system rules. No additional permission or clipboard monitoring is used.
