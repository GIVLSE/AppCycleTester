# Sequmio 1.8.0 (55) — QA Dashboard redesign

- Overview: PASS/FAIL verdict ring (other executions excluded from percentage), session count, current revision coverage, joined QA and tested device shortcuts; compact period and filter controls.
- Cases: one card per stable case ID; select current published revision, older loaded revisions or all revisions. Historic cases remain accessible. Failed step summaries are revision-specific.
- Reports: individual case executions, case/device/revision filters, failure shortcuts, step details and on-demand screenshots. Expected result labels are derived from the action type, not recovered private selectors. CSV/JSON exports preserve the filtered executions and include case ID.
- Tested devices and Advanced statistics are separate destinations; daily summaries are fetched on demand. Existing report pagination (100 documents plus lookahead) remains. Filters and revision selections use loaded data, not extra server queries. Partial result warning retained.
- New cases receive UUIDs. Legacy unique suite/name combinations receive a deterministic ID on editing/publishing. Historical records without IDs remain unchanged; previously renamed or ambiguously duplicated cases cannot be reliably reconstructed. Old clients omit case IDs in reports; upgrade QA devices for unambiguous grouping of new cases.
- Deploy updated firestore.rules before 1.8.0. The optional caseId on new testRuns is validated, old reports remain valid and immutable. No new index.
- Source changes and regression tests added; compilation, rule emulator and device acceptance pending. No manual CI trigger.
