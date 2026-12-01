# SEQ-SPARK-01 — Firestore Spark optimization

Baseline: Sequmio 1.5.3. Branch: feature/sequmio-firestore-spark-optimization.
Goal: lower Firestore document reads, storage and egress for free Test4Test without changing consent, test verdicts, or Google Play enrollment.

## Implementation / acceptance
- Community catalog: stable document-ID cursor, pages of 20, visible Load more and search limited to loaded pages; explicit refresh bypasses process cache. Joined/pending entries remain accessible outside discovery pages.
- Account-scoped process cache, 120-second TTL, bounded entries, invalidated after publish/unpublish/join/sign-out/account deletion. Authoritative Test Plan restore still uses server data; foreground refresh throttled, not initial login or explicit refresh.
- Private QA Progress: durable acknowledged day sets per app; normal runs only transact on changed dates, full server pull once per local day, explicit sign-in or manual recovery. Redundant sync work is skipped after acknowledgement. Legacy shared report recovery on first sync/manual recovery, not daily full history. Existing rolling 60-day window and consent retained. No administrative deletion of private qaProgress.
- QA Dashboard: newest-first server cursor, 100 case reports plus one lookahead; explicit partial-data warning for filters, totals, export. Cache small first pages, today preview and joined count. Existing failure/step details stay available. Daily summaries queried separately, owner-only, 30 daily summaries per server page, independent of detailed-report filters and with older pages available.
- Screenshot Evidence: already lazily fetched on opening; no Base64 in the dashboard query. New JPEG target 100 KB (hard ceiling 200 KB, old cloud images readable), no changes to opt-in or protected-window handling.
- Indexes: add descending owner/app/endedAt and owner/app/dayUtc composite indexes. Exempt large unused single-field values from indexing: testRuns.stepResults, apps.scenarioJson, apps.iconPng, scenarioVersions.scenarioJson. Keep existing indexes including runEvidence.imageBase64 exemption.
- Spark maintenance: external Admin SDK CLI, no Cloud Functions/TTL/Blaze requirement. Aggregate completed UTC days into owner-only dailyReports; retain summaries independently of raw reports. Delete evidence older than 30 days; delete reports after 90 days, only after complete UTC day summary and seal are committed. Report and associated evidence deleted atomically. Refuse incomplete day/budget overflow. Old create rule blocks expired report resurrection; existing identical retries unchanged. Dry-run by default, explicit matching project confirmation for apply.
- Deployment: no production data deletion, index deployment, rules deployment, release build version bump, or main merge in this branch task.

## Operations (after approval, on a trusted operator host)
Install functions dependencies; use ADC with least-privilege Firestore access. Never store a service-account key in the repo or ship it in Android. From functions/ run `npm run test:spark`.
Dry run: `npm run spark:maintenance -- --project=YOUR_PROJECT_ID`.
Apply only after reviewing candidate counts and confirming retention policy: `npm run spark:maintenance -- --project=YOUR_PROJECT_ID --confirm-project=YOUR_PROJECT_ID --apply`.
Options: `--day=YYYY-MM-DD`, `--max-reads=5000`, `--max-writes=400`, `--max-deletes=1000`. Budgets estimate document operations; leave room for index entry reads and concurrent app activity. Dry run previews the first deletion batch per category, not a full inventory. Retry the same command to resume; never reset sealed-day markers while raw data is incomplete. Prefer a daily single-instance external scheduler after staging validation; no schedule enabled by this PR.
Deploy indexes/rules before app rollout, and wait for indexes to be READY. Test with two accounts. Review the updated policy disclosures and inform users before enabling deletion. Run a single maintenance instance (no concurrent retention jobs). Export old reports if preservation is required.

## Regression checklist
- [ ] Android CI builds; unit tests pass.
- [ ] Firestore emulator rules tests including old report rejection, owner/tester isolation, account deletion.
- [ ] 21+ published apps; load pages without duplicates; search scope shown; pending and joined outside first page.
- [ ] Reinstall restores authoritative Test Plan, manual exclusions, QA Progress; sign out/in with a second account shows no cached private records.
- [ ] Run same app multiple times today; no additional progress transaction after acknowledgement; next day and manual recovery merge server/local dates; network failure retries.
- [ ] Dashboard latest first; 101+ reports; Load more, filters, partial marker, export, failure steps and evidence open/delete.
- [ ] Android 13 evidence unsupported and Android 14+ separate consent; existing 200 KB images open; new JPEG target.
- [ ] Maintenance emulator: dry run performs zero writes/deletes; 30/90-day boundaries; complete digest before deletion; repeat after interrupted deletion; no private progress loss; owner data deletion.
- [ ] Compare real Firebase Usage before/after fixed test workload. Do not claim measured savings without actual metrics.
