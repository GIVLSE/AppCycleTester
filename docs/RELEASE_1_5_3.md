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
