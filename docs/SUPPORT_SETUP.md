# Sequmio Support setup — 1.5.3

Before distribution, deploy current Firestore rules and the new supportMessageNotification function to the existing Firebase project. The existing dailyQaSummary function and its mail secrets are unchanged.

1. Firebase Console > Authentication > Users: find the intended Google account and copy its UID.
2. Firestore > Data: create collection supportConfig, document admin, with two string fields: uid (exact Firebase Authentication UID) and email (exact verified Google email). Set these in the console, never in the app or a public repository. The rules require both values and Google sign-in with verified email. No client may modify the config.
3. Deploy firestore.rules. No additional composite indexes are needed; supportThreads.updatedAt and messages.createdAt use standard single-field indexes.
4. Deploy only functions:supportMessageNotification (requires Cloud Functions deployment permissions, Blaze and an enabled Firebase Cloud Messaging API).
5. On the administrator's phone, sign in to the configured Google account, allow Android notifications, open Settings > Support and refresh if push registration is pending. Verify a device doc exists under supportConfig/admin/devices. Do not copy or publish its token.
6. Send a message from a different Google account. Confirm private chat and inbox appear, Android push opens Support, and administrator can reply. Check that a third account cannot read the conversation. Notifications contain no message content. Data-only FCM depends on connectivity, Google Play services, and Android background restrictions; force-stop can prevent delivery until reopening.

Cloud Functions deploy command (from the correct checked-out repo, after selecting the existing Sequmio Firebase project): firebase deploy --only functions:supportMessageNotification

The Android app registers administrator devices upon foreground/sign-in and opening Support. A token that changes while the app stays closed is refreshed on the next foreground. This version sends push to administrators only; no email notifications or user reply push are included.
