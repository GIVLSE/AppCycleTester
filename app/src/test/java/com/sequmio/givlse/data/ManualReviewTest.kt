package com.sequmio.givlse.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ManualReviewTest {
    private fun report(manual: Boolean = true, status: String = "PASS"): JSONObject {
        val step = JSONObject().put("action", ScenarioCodec.MANUAL_TEST).put("status", status).put("durationMs", 60000)
        val scenario = JSONObject().put("caseType", "MANUAL").put("status", status)
            .put("steps", JSONArray().put(step))
        val target = JSONObject().put("manualOnly", manual).put("outcome", "PASSED")
            .put("scenarios", JSONArray().put(scenario)).put("steps", JSONArray().put(JSONObject(step.toString())))
        return JSONObject().put("id", "r").put("targets", JSONArray().put(target))
    }

    @Test fun failRequiresCommentAndPreservesTiming() {
        val r = report()
        ManualReview.prepare(r)
        assertEquals(1, ManualReview.pending(r).size)
        val pendingTarget = r.getJSONArray("targets").getJSONObject(0)
        assertEquals("PENDING_REVIEW", pendingTarget.getJSONArray("scenarios").getJSONObject(0).getString("status"))
        assertEquals(com.sequmio.givlse.model.AppPoolOutcome.NOT_EXECUTED, ReportDetails.appOutcome(pendingTarget))
        assertThrows(IllegalArgumentException::class.java) { ManualReview.apply(r, 0, false, " ") }
        ManualReview.apply(r, 0, false, "Game freezes")
        val target = r.getJSONArray("targets").getJSONObject(0)
        val scenario = target.getJSONArray("scenarios").getJSONObject(0)
        assertEquals("FAIL", scenario.getString("status"))
        val step = scenario.getJSONArray("steps").getJSONObject(0)
        assertEquals(60000, step.getInt("durationMs"))
        assertEquals("Manual app FAIL: Game freezes", step.getString("message"))
        assertEquals("FAILED", target.getString("outcome"))
        assertTrue(ManualReview.pending(r).isEmpty())
    }

    @Test fun passAndNoDuplicateReview() {
        val r = report()
        ManualReview.prepare(r)
        ManualReview.apply(r, 0, true, "")
        assertTrue(ManualReview.pending(r).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { ManualReview.apply(r, 0, false, "late") }
    }

    @Test fun noReviewForMixedOrUnsuccessfulExecution() {
        listOf(report(false), report(status = "BLOCKED")).forEach {
            ManualReview.prepare(it)
            assertTrue(ManualReview.pending(it).isEmpty())
        }
    }
}
