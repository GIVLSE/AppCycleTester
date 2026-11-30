# Sequmio 1.4.0 (43)

- Six dark onboarding screens based on the approved mockup, with Google sign-in, real permission state, optional notifications, workflow explanation and direct navigation.
- Accessibility setup reuses the existing prominent disclosure and Android settings; no automatic consent, no forced login, no test starts from onboarding.
- Persistent, collapsible Getting Started checklist derived from account, connection, validated details/scenarios and published listings.
- Existing configured installations are not interrupted; Settings > Getting Started reopens the guide. Dismissal persists locally.
- Includes 1.3.9 QA Progress sync fix (requires Firestore rules and testerUid/endedAt index deployment).
- Android device retest required for layout, login/permissions and navigation.
