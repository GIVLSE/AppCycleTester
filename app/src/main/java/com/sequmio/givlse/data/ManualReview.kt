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
                .let { it.isNotEmpty() && it.all { spec -> spec.requiresTesterVerdict } }
        }.getOrDefault(false)

    private fun targets(report: JSONObject) = report.optJSONArray("targets") ?: JSONArray()
    private fun cases(target: JSONObject) = target.optJSONArray("scenarios") ?: JSONArray()
    private fun isReviewableCase(row: JSONObject): Boolean {
        if (row.optString("status") != "PASS") return false
        val steps = row.optJSONArray("steps") ?: return false
        return when (row.optString("caseType")) {
            "MANUAL" -> steps.length() == 1 && steps.optJSONObject(0)?.optString("action") == ScenarioCodec.MANUAL_TEST &&
                steps.optJSONObject(0)?.optString("status") == "PASS"
            "GAME_PLAYBACK" -> steps.length() > 0 && (0 until steps.length()).all {
                steps.optJSONObject(it)?.optString("status") in setOf("PASS", "SKIPPED")
            }
            else -> false
        }
    }

    fun prepare(report: JSONObject) {
        val rows = targets(report)
        for (i in 0 until rows.length()) {
            val target = rows.optJSONObject(i) ?: continue
            if (target.optBoolean("pendingManualReview")) continue
            val cases = cases(target)
            // Never turn an incomplete playback into a functional PASS.
            // Only a wholly successful, tester-reviewed target is eligible for a verdict.
            val eligible = target.optBoolean("manualOnly") && target.optString("outcome") == "PASSED" &&
                target.optInt("failures") == 0 && cases.length() > 0 &&
                (0 until cases.length()).all { j -> cases.optJSONObject(j)?.let(::isReviewableCase) == true }
            if (!eligible) {
                var unverifiedGame = false
                for (j in 0 until cases.length()) {
                    val row = cases.optJSONObject(j) ?: continue
                    if (row.optString("caseType") == "GAME_PLAYBACK" && row.optString("status") == "PASS") {
                        val steps = row.optJSONArray("steps") ?: JSONArray()
                        val confirmed = (0 until steps.length()).any {
                            steps.optJSONObject(it)?.let { step ->
                                step.optString("action") == "TESTER_VERDICT" && step.optString("status") == "PASS"
                            } == true
                        }
                        if (!confirmed) {
                            row.put("status", "BLOCKED").put("reason", "Playback completed without a functional verdict")
                            unverifiedGame = true
                        }
                    }
                }
                if (unverifiedGame) {
                    target.put("outcome", ReportDetails.appOutcome(target).name)
                    if (target.optString("outcome") != "FAILED")
                        target.put("reason", "Playback completed without a functional verdict")
                }
                continue
            }
            // A completed timer is execution evidence, not a functional PASS.
            target.put("pendingManualReview", true).put("outcome", "NOT_EXECUTED")
                .put("reason", "Awaiting manual tester verdict")
            val detail = "Execution completed; awaiting tester verdict"
            for (j in 0 until cases.length()) {
                val row = requireNotNull(cases.optJSONObject(j))
                row.put("status", "PENDING_REVIEW").put("reason", detail)
                if (row.optString("caseType") == "MANUAL") {
                    val step = requireNotNull(row.optJSONArray("steps")?.optJSONObject(0))
                    step.put("status", "PENDING_REVIEW").put("message", detail).put("actualResult", detail)
                }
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
            val steps = requireNotNull(row.optJSONArray("steps"))
            if (row.optString("caseType") == "MANUAL") {
                val step = requireNotNull(steps.optJSONObject(0))
                step.put("status", verdict).put("message", detail)
                    .put("actualResult", detail).put("errorCode", if (passed) "" else "MANUAL_FAIL")
            } else if (row.optString("caseType") == "GAME_PLAYBACK") {
                // Do not rewrite recorded actions as failed assertions. Append a
                // separate tester verdict that is also exported in the QA report.
                steps.put(JSONObject().put("stepIndex", steps.length() + 1)
                    .put("scenarioName", row.optString("name")).put("suite", row.optString("suite"))
                    .put("scenarioVersion", row.optInt("version", 1))
                    .put("action", "TESTER_VERDICT").put("status", verdict)
                    .put("durationMs", 0).put("at", System.currentTimeMillis())
                    .put("expectedResult", "Tester confirms expected game behavior")
                    .put("actualResult", detail).put("message", detail)
                    .put("errorCode", if (passed) "" else "MANUAL_FAIL"))
            }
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
