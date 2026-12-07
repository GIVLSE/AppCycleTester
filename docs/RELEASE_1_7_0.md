# Sequmio 1.7.0 (51) — Conditional steps (development candidate)

- New visual editor Condition action: IF element exists / IF element does not exist, matching accessible text, view ID or content description.
- TRUE / FALSE branches: continue, jump forward to a stable step ID, or explicitly fail.
- Wait 1–30 seconds for presence. A positive match selects the presence branch immediately; absence is evaluated after the timeout only on an available, complete target-app UI snapshot. Unavailable or incomplete final snapshot is BLOCKED, not FALSE.
- Forward-only branches; invalid or deleted targets and duplicate IDs are rejected. Every successful path must contain a required assertion.
- Existing linear scenarios remain valid; older clients reject the unknown conditional actions rather than execute them. Do not publish conditional community scenarios until affected testers upgrade to 1.7.0.
- Conditional results use existing PASS with TRUE/FALSE in actualResult and Event Log, intentionally bypassed steps use SKIPPED / CONDITION_SKIPPED. No new Firestore reads or writes per step.
- Recorded scenarios can be edited using the existing visual element picker and earlier recorded selectors; no automatic conditional inference in Recorder.
- Checks remain scoped to the selected target app, not Android system dialogs or other apps. No arbitrary scripts, loops or backward jumps added.
- Physical-device acceptance pending; known 1.6.0 Automatic Return issue not addressed in this feature.

## Coordinate taps (BUG-170-05)
- Tap position in Scenario Editor; navigate to game, pick an exact point and confirm. Stores normalized display coordinates as existing CLICK/fallback_coords without an accessibility selector; no new runtime action or permission.
- Recorder Tap button explicitly picks one point and replays the tap once while recording. No passive/raw touch monitoring, OCR or screenshot capture.
- Coordinate actions depend on screen layout and orientation; a successful gesture is not a verification. Existing assertion requirement is unchanged.
- Device acceptance pending: Retro Snake, portrait screens on both Redmi devices, cancel/pause/stop, no taps outside target, existing accessible element recording and conditional steps.

## Delete template (BUG-170-04)
- My App: saved unpublished templates show Delete template in place of Unpublish, with explicit confirmation naming the app/package. Disabled during recording/running tests, unsaved form edits or failed account sync.
- Local-only templates: remove the selected account/package draft, baseline and status keys; select another remaining template or New app. No Firestore writes. Other templates, installed apps and QA reports are untouched.
- Previously published: Unpublish first, then archive the server listing transactionally as its owner before deleting the local template. Retain ownership, scenario versions, memberships, comments and QA reports; allow later publication without version reset. On 1.7.0 restore, archived cloud copies are skipped/removed; fresh local-only drafts for the same package remain possible.
- Deploy updated Firestore rules before enabling cloud archive in production. Until deployment, archive failure is shown and local draft is retained. Older clients do not understand archived status and may still display the private listing in My App; upgrade those devices to 1.7.0.
- Unit and Firestore emulator coverage added; device/CI verification pending. Package/link mismatch validation is a separate issue.

## Manual test cases
- My App > Add test case offers Auto test (existing Recorder) or Manual test (1–5 whole minutes). Manual cases can be edited and deleted in the existing list. Mixed cases run in their saved order via the same scenario queue.
- MANUAL_TEST is a dedicated single-step case; normal automated cases still require assertions. Manual duration counts consecutive eligible foreground samples, never sends gestures, and does not claim a functional verdict. PASS means the required foreground duration was completed; reports and logs explicitly identify this limited meaning.
- Floating indicator shows MANUAL TEST and remaining time; existing target interruptions, overall limit, stop and recovery apply. Manual case timeout has a safe minimum independent of a shorter auto timeout. Explicit plan repeats repeat manual cases too; no separate calendar-day enforcement.
- Existing auto-only JSON remains unchanged. Older clients reject MANUAL_TEST as unknown: upgrade testers before publishing mixed/manual suites. No new Firestore rules, indices or permissions. Device verification and CI pending.
