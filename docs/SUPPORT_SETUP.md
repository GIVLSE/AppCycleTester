# Sequmio Support setup — 1.5.3 (Spark)

Deploy the current Firestore rules and create supportConfig/admin with uid and email (verified Google account). No Cloud Functions, FCM, composite indexes or Blaze are required. Existing dailyQaSummary is unchanged.

On the administrator device, sign in with the configured Google account, allow Android notifications, open Settings > Support. Send a message from another account and verify the inbox and local notification. While the app is running, a Firestore listener detects incoming messages; WorkManager checks the latest 100 threads at intervals of at least 15 minutes when closed. Android may delay checks or stop them until reopening after force-stop. Only the latest outstanding user message per thread triggers an alert; duplicates are suppressed on each device. No message text appears in alerts. No reply push or email is included. Users who are not administrators do not schedule polling.

Verify account isolation, sign-out, notification permission, and foreground/background behavior on a physical device before production rollout.
