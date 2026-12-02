# Sequmio 1.6.0 (49) — Spark optimization / device test

Includes both commits from work/1.5.4 (011dc4b): BUG-154-01 permission path remains visible after confirmation; UI-154-03 removes Source code row in About. BUG-154-02 remains monitor-only, with no Runner lifecycle change.

Includes SEQ-SPARK-01 (see docs/SEQ-SPARK-01.md): catalog and dashboard server pagination, account-scoped cache, incremental QA Progress, screenshot target 100 KB, index exemptions, Spark maintenance CLI and retention tests.

Device-test build uses Android debug signing, not Play upload signing. Existing Play-installed app may require uninstall before debug install; Google sign-in requires the debug certificate SHA-1 to be registered for com.sequmio.givlse. No production deployment or cleanup is performed here. Deploy new Firestore indexes before comparing dashboard queries. Keep production data and consent settings unchanged.
