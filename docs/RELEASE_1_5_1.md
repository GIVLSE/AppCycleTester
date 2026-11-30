# Sequmio 1.5.1 (45)
- QA Reports explicit consent in onboarding, community join and Runner start; required for managed community tests. Local tests remain available without consent.
- Account-scoped local metadata consent restored after sign-out/sign-in on the same installation. New installation requires explicit consent. Screenshot Evidence remains separately opt-in and is revoked on sign-out.
- Manual Sync progress forces a fresh cloud recovery, replays retained same-account local reports, displays last successful sync and real error codes; private progress does not depend on report consent.
- No new Firestore schema/index changes from 1.5.0. Deploy updated privacy policy before publishing.
- Device retest: existing consent migration, same-account re-login, account switch, declined consent/local tests, join/start gate, screenshots off, history replay, manual sync, reinstall cloud restoration and offline retry.
