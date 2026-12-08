# Sequmio 1.7.2 (53) — Floating element picker and clipboard step

- Choose on screen: compact draggable panel, with grip available before Pick Element / Pick position. Outside touches remain available to the target app during navigation.
- Selection controls remain movable after Pick; expanded verification options scroll. Moving does not clear the selection. Selection taps are consumed by the overlay.
- Copy to Clipboard: predefined nonblank text (up to 4000 characters), no selector required, no clipboard reading, no new permission. Add a separate Tap and verification to use the tested app's Paste/Import action. Android/OEM clipboard behavior requires device testing. The step replaces the tester's clipboard; do not publish private links or credentials. Older clients reject the new action until upgraded.
- Updated disclosure and privacy policy. Compilation and device acceptance pending.

## Community case synchronization
- Opening Test Plan or tapping Refresh cases checks current published suites; the existing foreground-resume throttle remains elsewhere. The plan shows the published suite version and sync status.
- Start Plan with community targets explicitly checks current memberships and publications on the server, merges the latest suite and saves it before execution. Network failure blocks community Start instead of running stale cases. Local-only runs remain available offline. No polling or background listener; this intentionally adds server reads on Test Plan entry and community Start.
- Preserve execution mode, user-selected timeout, order and repeat settings. Remap explicit case selections only where suite/name uniquely match; renamed, deleted or ambiguous cases require review. Unsupported/invalid published suites remain visible with a warning instead of silently removing their app. A changed target list requires review before starting. A running session retains its original suite.
- Unit tests cover version replacement, reordered/deleted selection and incompatible cases. Device verification on Redmi 10C and developer handset remains pending. No new Firestore fields on the server, rules or indexes.

## Google Play update notification
- Query Google Play In-App Updates availability on foreground resume, at most once per 15 minutes per Activity instance (recheck after opening Play). No Firebase request, background polling or new runtime permission. Play determines availability for the current account/device/track.
- A nonmodal Runner card shows the installed version name/build and available version code. Update now opens the Google Play listing; Later snoozes that build for 24 hours, persisted locally. A newer build is not suppressed by an older snooze. No automatic download, forced update or interruption of an active run, recording, pending manual verdict or completion dialog.
- Play does not provide the next version name in AppUpdateInfo; display the real version code instead. Unsupported Play environments, network failures and no update are silent. To validate end-to-end, install 1.7.2 from the eligible test track and publish a higher versionCode (or use internal app sharing for controlled validation). Device acceptance and compilation pending.
