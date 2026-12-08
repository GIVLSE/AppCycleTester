package com.sequmio.givlse.data

import com.sequmio.givlse.model.ExecutionMode
import com.sequmio.givlse.model.TestTarget
import org.json.JSONArray
import org.json.JSONObject

internal data class ManualReviewRequest(val reportId: String, val targetIndex: Int, val label: String)

internal object ManualReview {
    const val MAX_COMMENT = 160
    fun isManualOnly(target: TestTarget): Boolean = target.executionMode != ExecutionMode.FIXED_DURATION &&
        runCatching {
            ScenarioCodec.selectCases(target.scenarioJson.orEmpty(), target.packageName, target.selectedCaseKeys)
                .let { it.isNotEmpty() && it.all { spec -> spec.isManual } }
        }.getOrDefault(false)

    private fun targets(report: JSONObject) = report.optJSONArray("targets") ?: JSONArray()
    private fun cases(target: JSONObject) = target.optJSONArray("scenarios") ?: JSONArray()
    fun prepare(report: JSONObject) {
        val rows = targets(report)
        for (i in 0 until rows.length()) {
            val target = rows.optJSONObject(i) ?: continue
            val cases = cases(target)
            // Never override a runner error, interrupted case or automated assertion.
            if (!target.optBoolean("manualOnly") || target.optString("outcome") != "PASSED" ||
                target.optInt("failures") != 0 || cases.length() == 0 ||
                !(0 until cases.length()).all { j ->
                    cases.optJSONObject(j)?.let {
                        it.optString("caseType") == "MANUAL" && it.optString("status") == "PASS" &&
                            it.optJSONArray("steps")?.let { steps ->
                                steps.length() == 1 && steps.optJSONObject(0)?.optString("action") == ScenarioCodec.MANUAL_TEST &&
                                    steps.optJSONObject(0)?.optString("status") == "PASS"
                            } == true
                    } == true
                }) continue
            // A completed timer is execution evidence, not a functional PASS.
            target.put("pendingManualReview", true).put("outcome", "NOT_EXECUTED")
                .put("reason", "Awaiting manual tester verdict")
            val detail = "Manual duration completed; awaiting tester verdict"
            for (j in 0 until cases.length()) {
                val row = requireNotNull(cases.optJSONObject(j))
                row.put("status", "PENDING_REVIEW").put("reason", detail)
                val step = requireNotNull(row.optJSONArray("steps")?.optJSONObject(0))
                step.put("status", "PENDING_REVIEW").put("message", detail)
                    .put("actualResult", detail)
            }
            val aggregate = target.optJSONArray("steps") ?: JSONArray()
            for (j in 0 until aggregate.length()) {
                val step = aggregate.optJSONObject(j) ?: continue
                if (step.optString("action") == ScenarioCodec.MANUAL_TEST)
                    step.put("status", "PENDING_REVIEW").put("message", detail).put("actualResult", detail)
            }
        }
    }
    fun pending(report: JSONObject): List<ManualReviewRequest> {
        val rows = targets(report)
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            if (!row.optBoolean("pendingManualReview")) null else ManualReviewRequest(
                report.optString("id"), i, row.optString("label").ifBlank { row.optString("packageName") })
        }
    }
    fun apply(report: JSONObject, index: Int, passed: Boolean, comment: String) {
        val target = requireNotNull(targets(report).optJSONObject(index))
        require(target.optBoolean("pendingManualReview")) { "Review already resolved" }
        val note = comment.trim()
        require(passed || note.isNotBlank()) { "Describe what went wrong" }
        require(note.length <= MAX_COMMENT) { "Comment is too long" }
        val verdict = if (passed) "PASS" else "FAIL"
        val detail = if (passed) "Manual app PASS: confirmed by tester" else "Manual app FAIL: " + note
        val cases = cases(target)
        for (i in 0 until cases.length()) {
            val row = requireNotNull(cases.optJSONObject(i))
            row.put("status", verdict).put("reason", detail)
            val step = requireNotNull(row.optJSONArray("steps")?.optJSONObject(0))
            step.put("status", verdict).put("message", detail)
                .put("actualResult", detail).put("errorCode", if (passed) "" else "MANUAL_FAIL")
        }
        // The local aggregate is a separate JSON copy after process recreation.
        val steps = target.optJSONArray("steps") ?: JSONArray()
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.optString("action") == ScenarioCodec.MANUAL_TEST)
                step.put("status", verdict).put("message", detail)
                    .put("actualResult", detail).put("errorCode", if (passed) "" else "MANUAL_FAIL")
        }
        target.put("pendingManualReview", false)
            .put("outcome", if (passed) "PASSED" else "FAILED").put("reason", detail)
        val events = report.optJSONArray("events") ?: JSONArray()
        events.put(JSONObject().put("at", System.currentTimeMillis())
            .put("message", target.optString("label").ifBlank { target.optString("packageName") } + ": " + detail))
        report.put("events", events)
    }
}
