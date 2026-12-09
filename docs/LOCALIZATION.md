# Localization — phase 1 (work in progress)

English is the default. Russian (ru), Norwegian Bokmål (nb), and general Spanish (es) share 90 translated resource keys in ui_strings.xml. Android 13+ exposes the system app language setting via locales_config.xml. Older Android versions use the device locale for now.

Only visible static UI labels were migrated in this phase. Keep Runner, QA Dashboard, QA Reports, PASS/FAIL, PASSED/FAILED/BLOCKED/SKIPPED, suite identifiers, JSON keys and Firestore values stable. Never localize stored IDs, action enums, package names, or user-authored case names. Translate display labels separately from underlying values.

Next: complete dynamic strings and plural resources, settings descriptions, editor, onboarding, permission and consent copy, errors, notifications, and in-app language choice. Audit the legacy accessibility service description separately. Validate all locale resource keys, Android build/lint, long translations, activity recreation and active-run safety before merging or releasing. No device/CI verification at this stage.
