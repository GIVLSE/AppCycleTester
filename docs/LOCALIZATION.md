# Localization — 1.9.0 development

Base release: 1.8.0. Internal testing candidate: 1.9.0 (versionCode 57). Verify that this versionCode is unused in Google Play Console before upload. English (en), Russian (ru), Norwegian Bokmål (nb), neutral Spanish (es), Brazilian Portuguese (pt-BR), German (de), French (fr), Indonesian (id), Hindi (hi), Vietnamese (vi), Turkish (tr), and Japanese (ja). 779 translatable string resources, 3 plural resource groups. App and service brand names are non-translatable.

Settings → Language is a dedicated page. Android 13+ uses LocaleManager; Android 8–12 applies a localized context to MainActivity and localized service/worker strings. The selector blocks changes while tests or recording are active or pending; external system changes require testing.

Localized: navigation, Settings/Profile, Runner, Plan, History, QA Dashboard, catalog/developer workflow, Scenario Editor, setup/onboarding, Accessibility/QA Reports/Screenshot Evidence consent, evidence, QA Progress, discussions, support, picker, and runner/reminder/support notifications.

Preserve Runner, QA Dashboard, QA Reports, PASS/FAIL, PASSED/FAILED/BLOCKED/SKIPPED, suite identifiers, action identifiers and JSON keys, Firestore values, test names, package names, device/build metadata, technical diagnostics and raw Event Log. ScenarioUiCopy maps editor-owned display labels; never persist translations into test JSON. Filter sentinels remain canonical. Some legacy notices/validation errors and generated summaries still display English; this is not a guarantee of complete string extraction or linguistic QA.

`python3 scripts/check_localization.py` checks locale key parity, placeholders, plural signatures and Kotlin resource references. Included in Android CI. Before release: build and lint, smoke on Android 13 and newer/older supported versions, verify language persistence/recreation, all eleven new locales, long text/consents, active-run safety, and Firestore/Runner regressions. No signed artifact or device acceptance yet.

Recheck: catalog resource references fixed. Localized known notices at display time; underlying error and success classifications preserved. Added additional editor, duration, progress and onboarding labels. Raw exception details and historical report content stay unchanged.

Brazilian Portuguese covers every extracted string and plural resource. Regional locale selection uses the full BCP 47 tag so that pt-BR is retained by the in-app language picker. Portuguese (Portugal) is not a separately supported locale. Native-speaker review and device acceptance remain pending.

German uses standard German (de), informal du address, and covers all extracted resources including the three plural groups. Check text wrapping and clipping on smaller screens during device acceptance.

French uses standard French (fr) with formal vous address and covers all extracted strings and three plural groups. Native-speaker review and device acceptance are pending.

Indonesian uses standard Bahasa Indonesia (id), with legacy in tag normalization. Device acceptance pending.

Hindi uses standard Hindi (hi), Devanagari script and the same extracted resource inventory. Native review and device typography acceptance pending.

Vietnamese uses standard Vietnamese (vi). Native review and device acceptance pending.

Turkish uses standard Turkish (tr), with polite instructions. Native review and device acceptance pending.

Japanese uses standard Japanese (ja), polite user-facing instructions and localized count labels. Native review, line breaking and device acceptance pending.

## Internal testing candidate

CI run 48355001383 for a9fa15f passed the localization resource checker, JVM unit tests, debug APK and unsigned release bundle. The subsequent candidate commit changes only version metadata and this document. Before upload, verify the permanent Play upload signature and Firebase configuration. Test upgrade from 1.8.0, all twelve language selections and system default, language retention across restart, on-device typography, blocked language changes during active tests/recording, and a complete Runner/QA Reports smoke test. Promote the same tested AAB to closed testing only after acceptance. Main remains unchanged until acceptance. Play Console versionCode availability and device acceptance are not verified by CI.

## Internal testing regression — language switching (build 57)

Build 56 user report: changing from Russian to Norwegian caused a black screen and temporary English Settings; navigating away and back showed the new locale. The exact device-side timing has not been captured. Build 57 handles locale/layoutDirection configuration changes in MainActivity so Android 13+ can recompose without Activity recreation, observes LocalConfiguration in the language UI, updates the radio selection immediately, and disables AAB language splitting so every translation is installed up front. Android 8–12 retains explicit Activity recreation; the launch window uses the app background instead of black. No changes to Runner or persisted test data. Regression acceptance: install the Play-delivered build, switch Russian → Norwegian → Japanese → system default without leaving Settings, repeat with network disabled, check all radio selections and screen text, then restart. Also check Android 8–12 where available, and verify active-run/recording guards. CI and device acceptance of build 57 are pending.
