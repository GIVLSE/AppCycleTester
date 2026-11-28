# Sequmio 1.3.8 (41) — Floating Test Indicator

- Optional movable 148 × 50 dp dark neon indicator: AUTO TEST + current case step, MANUAL TEST + remaining time, PAUSED + remaining time.
- Uses existing TYPE_ACCESSIBILITY_OVERLAY, no SYSTEM_ALERT_WINDOW or new permission. Only appears during user-started run with confirmed target app active and unlocked screen. Default ON; Settings toggle; remembers normalized position across runs and clamps inside system insets.
- Non-focusable, small touch region; hides before injected fallback taps/swipes, waits 60 ms when removed before dispatch, restores after callback; hides during optional window screenshot capture and on stop, completion, interruption, service teardown or screen off. Node actions keep existing behavior. Indicator failures must not abort the run.
- No Firebase rules or reporting payload changes. Existing 1.3.7 changes included. Physical retest on X15/10C required, especially overlay touch routing, coordinate fallback/swipe, target changes, pause/resume, permission dialogs, orientation, window capture and cleanup. User drag during injected gestures can be interrupted by hiding the indicator.
