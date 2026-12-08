# Sequmio 1.7.2 (53) — Floating element picker and clipboard step

- Choose on screen: compact draggable panel, with grip available before Pick Element / Pick position. Outside touches remain available to the target app during navigation.
- Selection controls remain movable after Pick; expanded verification options scroll. Moving does not clear the selection. Selection taps are consumed by the overlay.
- Copy to Clipboard: predefined nonblank text (up to 4000 characters), no selector required, no clipboard reading, no new permission. Add a separate Tap and verification to use the tested app's Paste/Import action. Android/OEM clipboard behavior requires device testing. The step replaces the tester's clipboard; do not publish private links or credentials. Older clients reject the new action until upgraded.
- Updated disclosure and privacy policy. Compilation and device acceptance pending.
