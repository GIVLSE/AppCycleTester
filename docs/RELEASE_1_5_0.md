# Sequmio 1.5.0 (44)

- Google account profile avatars with initials fallback.
- Collapsed Joined workflow and Add / Update Runner; reinstall link when missing.
- Voluntary Google Play feedback link (no Sequmio ratings).
- Community discussion for joined testers and listing owners, replies, deletion, report comment/user, block and unblock.
- Firestore rules/index and privacy updates.

Before rollout: deploy and validate Firestore rules/indexes, verify comments, account deletion and owner permissions on real accounts; assign a moderator to review contentReports in Firebase Console and act promptly. Test both installed and missing app states. Build with existing Firebase variables and sign with the original permanent upload key. Do not generate a replacement key.
