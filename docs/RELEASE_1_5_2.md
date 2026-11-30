# Sequmio 1.5.2 (46)

- Accepting community rules immediately submits the pending comment; Cancel preserves the draft.
- Styled Agree and Cancel buttons.
- Repair stale private profile before comment creation; display actionable Firestore errors and keep failed drafts.
- Entire published app card opens details, while Google Play remains a separate action. Own app Runner shortcut is available on its details screen.
- Added Firestore discussion regression coverage.

Based on 1.5.1. Before distributing, deploy the current firestore.rules and firestore.indexes.json to the existing Sequmio Firebase project and check that the appComments index is READY. Emulator tests do not verify live production deployment.
