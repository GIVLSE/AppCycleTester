package com.sequmio.givlse

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Translate known UI-owned messages without modifying stored values or error classification. */
@Composable
internal fun localizedNotice(value: String): String = when (value) {
    "Community catalog is unavailable until Firebase is configured." -> stringResource(R.string.audit_catalog_unconfigured)
    "Added to Runner." -> stringResource(R.string.audit_added_runner)
    "Joined (self-confirmed). Added to Runner." -> stringResource(R.string.audit_joined_runner)
    "QA Reports and Screenshot Evidence enabled. Confirm to finish joining." -> stringResource(R.string.audit_reports_evidence_join)
    "QA Reports enabled. Confirm to finish joining." -> stringResource(R.string.audit_reports_join)
    "Import failed: an account draft already exists or no device draft is available." -> stringResource(R.string.audit_import_error)
    "Published successfully. Your app is now in App List." -> stringResource(R.string.audit_published_success)
    "Save valid app details before recording." -> stringResource(R.string.audit_save_details_first)
    "Existing test cases could not be read." -> stringResource(R.string.audit_read_cases_error)
    "Maximum 12 test cases reached." -> stringResource(R.string.audit_max_cases)
    "Manual test case added." -> stringResource(R.string.audit_manual_added)
    "Listing unpublished." -> stringResource(R.string.audit_unpublished)
    "Test case deleted." -> stringResource(R.string.audit_case_deleted)
    "Unable to save manual test" -> stringResource(R.string.audit_manual_save_error)
    "Android access is enabled, but Runner is not connected. Retry connection below." -> stringResource(R.string.audit_runner_disconnected)
    "Добавьте хотя бы одно приложение" -> stringResource(R.string.audit_plan_empty)
    "Время приложения: от 1 секунды до 120 минут" -> stringResource(R.string.audit_plan_duration)
    "Invalid scenario timeout" -> stringResource(R.string.audit_plan_timeout)
    "Selected execution mode requires test cases" -> stringResource(R.string.audit_plan_cases_required)
    "Select at least one test case" -> stringResource(R.string.audit_plan_select_case)
    "Количество циклов: от 1 до 999" -> stringResource(R.string.audit_plan_cycle_count)
    "Общий лимит: от 0 до 10080 минут" -> stringResource(R.string.audit_plan_total_limit)
    "Could not load daily summaries. Try again." -> stringResource(R.string.audit_daily_summaries_error)
    "Could not load QA. Try again." -> stringResource(R.string.audit_qa_load_error)
    "Could not load more QA. Try again." -> stringResource(R.string.audit_qa_more_error)
    else -> when {
        value.startsWith("Catalog unavailable: ") -> stringResource(R.string.audit_catalog_error, value.removePrefix("Catalog unavailable: "))
        value.startsWith("Could not load more: ") -> stringResource(R.string.audit_load_more_error, value.removePrefix("Could not load more: "))
        value.startsWith("Join failed: ") -> stringResource(R.string.audit_join_error, value.removePrefix("Join failed: "))
        value.startsWith("Publish failed: ") -> stringResource(R.string.audit_publish_error, value.removePrefix("Publish failed: "))
        value.startsWith("Unpublish failed: ") -> stringResource(R.string.audit_unpublish_error, value.removePrefix("Unpublish failed: "))
        value.startsWith("Delete failed: ") -> stringResource(R.string.audit_delete_error, value.removePrefix("Delete failed: "))
        value.startsWith("Scenario invalid: ") -> stringResource(R.string.audit_scenario_invalid, value.removePrefix("Scenario invalid: "))
        value.startsWith("Invalid JSON: ") -> stringResource(R.string.audit_invalid_json, value.removePrefix("Invalid JSON: "))
        value.startsWith("Load more failed: ") -> stringResource(R.string.audit_load_more_failed, value.removePrefix("Load more failed: "))
        else -> value
    }
}
