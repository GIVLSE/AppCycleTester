# Sequmio 1.5.3 (47)

- Redesigned Permissions into five compact cards.
- Full accessibility consent is shown before explicit acceptance; previously granted consent remains.
- Unified Accessibility action, manufacturer-specific navigation path, and live Runner status.
- Consistent Notifications and Automatic return status switches; system settings remain authoritative.
- Kept recovery actions only when needed; removed duplicate shortcuts and footer actions.
- Screen timeout settings presented as a dedicated card.
- Back navigation remains available in the header and via Android Back.
- No Firestore changes.

Device checks: new consent/decline and existing consent, Android accessibility enabled/disabled and service disconnect, notification allow/deny/settings return on Android 13+, MIUI automatic return observed/unobserved and recommendation state, Samsung path, onboarding return, small screens and long consent scroll.

Additional settings refinements:
- Removed duplicate Android screen timeout row from Settings.
- Screenshot Evidence uses a consent-aware switch, respects QA Reports/account/Android 14+ prerequisites and updates immediately on explicit agreement or disable.
- Shared rounded dialog action buttons for consent, confirm, cancel, save, close and destructive actions. Navigation links remain links.
- Verify screenshot consent cancel/agree, disabling QA Reports, and dialogs on narrow screens before rollout.

QA sharing setup:
- Getting Started Step 3 shows QA Reports and Screenshot Evidence with independent actual statuses; the completion summary includes optional evidence.
- Shared informed-consent dialog recommends the primary Agree & enable both action (Android 14+) and offers QA Reports only or Cancel. Existing metadata consent never silently enables screenshots. Android 13 and earlier retain metadata-only support.
- Settings QA Reports also shows the evidence switch; onboarding, joining, and Runner use the same consent flow. Evidence remains optional.
- Device checks: fresh grant both; reports only; cancel; existing report-only accounts; Android 13/14+; disable evidence without disabling reports; disable reports clears pending screenshot consent; re-open onboarding without regranting declined evidence.

Support:
- Private authenticated conversations, administrator inbox and replies, live Firestore updates.
- Data-only FCM push to administrator's registered Android devices. Requires notification permission and Google Play services. Open Support by tapping alert. No email address in source; configure supportConfig/admin with exact verified Google email and Firebase Auth UID in Firebase Console.
- Deploy Firestore rules and supportMessageNotification Cloud Function before distributing. No new composite index. Do not change existing QA digest function.
- Verify real device push while app is foreground/background, admin authorization, two-user isolation, account cleanup, notification permission and sign-out. No CI until requested.
