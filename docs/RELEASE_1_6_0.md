# Sequmio 1.6.0 (50) — Play upload release candidate

Application source: cdd5ec184e06148ac56ca9cd9c684df46bab3a25. This release branch changes documentation only relative to the device-tested source.

Includes work/1.5.4 fixes (011dc4b), SEQ-SPARK-01 Firestore optimization (catalog/dashboard pagination, account-scoped read cache, incremental QA Progress, screenshot size optimization, index exemptions, maintenance tooling), and BUG-160-02 account-scoped QA Reports consent prompt and persistence.

## Device QA (reported by operator, December 2026)

Full A/B retest measured 77 vs 13 project-wide Firestore reads across selected test windows. Preparation is excluded; 67 reads occurred in optimized dashboard preparation and the following minute, and 2 boundary-minute reads were included in the optimized total. This is not a whole-session or daily billing savings claim.

Optimized Redmi 10C: 6/6 completed runs, 12/12 delivered QA reports with all steps; Automatic Return 0/6. Google sign-in restored after registering the debug certificate; QA Reports consent retest passed. Debug signing is not Play upload signing.

## Release gates

- BUG-160-04 Automatic Return: OPEN; physical-device retest required. Full release acceptance remains NO-GO.
- Verify required composite indexes (testRuns: ownerUid ASC, appId ASC, endedAt DESC; dailyReports: ownerUid ASC, appId ASC, dayUtc DESC) are enabled in production before rollout.
- Verify Play-distributed Google sign-in with the Play app-signing certificate registered for com.sequmio.givlse.
- Build and verify signed AAB using the existing isolated Play upload signing workflow and permanent upload key.
- No production data cleanup, rules deployment, billing change, main merge, or Google Play publication is performed by this preparation.

## Release notes

- Optimized Firestore usage with smarter caching and paginated catalog and dashboard queries.
- Improved QA progress synchronization and QA Reports consent handling.
- Updated settings and permission guidance.
