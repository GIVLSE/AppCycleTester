# Sequmio 1.5.4 (48) — working bug list

## BUG-154-01 — Automatic return setting path hidden after confirmation
Status: FIXED in source; awaiting device retest.
On Xiaomi/Redmi/POCO, always show App info → Other permissions → Open new windows while running in the background, regardless of the last return result. Label the confirmed status as Confirmed by last run. The switch opens App info and continues to reflect the observed outcome, not an OEM permission read. Do not modify Runner or the observation logic.
Retest: path visible in CONFIRMED, NOT_OBSERVED and UNKNOWN; verify next run updates status after toggling the OEM permission.

## BUG-154-02 — Runner disconnect after revoking background-window permission
Status: NOT REPRODUCIBLE / monitor.
Observed once while disabling Open new windows while running in the background; second attempt did not reproduce. No confirmed causal relationship. Do not change accessibility lifecycle based on this observation. If repeated, collect pidof, appops 10021, enabled_accessibility_services, dumpsys accessibility and logcat for SequmioRunner/ActivityManager before and after the change. Distinguish permission disablement, process death/restart and service unbind.

## UI-154-03 — Remove Source code link from About
Status: FIXED in source; awaiting device retest.
Remove the Source code row and its preceding divider from About. Keep Privacy Policy, Terms of Service, Account and data deletion, and version/build information unchanged.

Working branch only; no signed AAB until explicitly requested.
