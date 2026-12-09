# Localization — phase 4 (work in progress)

Base release: 1.8.0. Development target: 1.9.0. English (en), Russian (ru), Norwegian Bokmål (nb), and general Spanish (es) share 326 string keys and 3 plural keys.

Settings → Language (dedicated page): system default or one of the four supported languages. Android 13+ uses the platform LocaleManager. Android 8–12 stores the UI preference locally and recreates MainActivity with a localized configuration context. No global Locale.setDefault or Firebase writes. Legacy service and worker localization is not implemented yet. The in-app picker is unavailable during active/starting tests, recording, pending verdicts, or account operations. System language changes outside the app still require regression testing.

Phase 1: navigation and common static UI labels. Phase 2: settings descriptions, profile controls, account deletion confirmation, QA Reports consent, in-app language selector.

Keep Runner, QA Dashboard, QA Reports, PASS/FAIL, PASSED/FAILED/BLOCKED/SKIPPED, suite identifiers, JSON keys, Firestore values and user-authored test names stable. Do not localize stored IDs or action enums.

Phase 3: dedicated Language page, localized Runner/Test Plan/History UI labels, formatted counters and plural resources. Raw stored report reasons, event logs, and execution/timing labels remain English pending separate display mapping.

Remaining: full onboarding, accessibility disclosure, screenshot evidence dialog, editor, recording overlays, dynamic messages, report display, notifications, and resource plurals. Review the legacy accessibility service description separately. Verify translation accuracy (especially consent), build/lint, activity recreation, old/new Android versions and running-test safety before release. No build or device verification performed yet.

Phase 4: QA Dashboard, Community catalog, and developer listing static labels and selected formatted fields. Dashboard filter sentinels remain stable; only displayed labels are translated. Further translation needed for joining/recording instructions, dynamic validation errors, consent and user-authored report content. Build/device validation pending.
