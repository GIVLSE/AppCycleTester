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

    private fun gameReport(): JSONObject = report().apply {
        val target = getJSONArray("targets").getJSONObject(0)
        val action = JSONObject().put("action", "CLICK").put("status", "PASS").put("durationMs", 120)
        target.put("steps", JSONArray().put(JSONObject(action.toString())))
        target.getJSONArray("scenarios").getJSONObject(0)
            .put("caseType", "GAME_PLAYBACK").put("steps", JSONArray().put(action))
    }

    @Test fun gamePlaybackRequiresVerdictAndRetainsActionResult() {
        val r = gameReport()
        ManualReview.prepare(r)
        ManualReview.prepare(r) // recovery of a terminal checkpoint is idempotent
        assertEquals(1, ManualReview.pending(r).size)
        val scenario = r.getJSONArray("targets").getJSONObject(0).getJSONArray("scenarios").getJSONObject(0)
        assertEquals("PENDING_REVIEW", scenario.getString("status"))
        ManualReview.apply(r, 0, false, "Game freezes")
        assertEquals("FAIL", scenario.getString("status"))
        val steps = scenario.getJSONArray("steps")
        assertEquals("PASS", steps.getJSONObject(0).getString("status"))
        assertEquals("TESTER_VERDICT", steps.getJSONObject(1).getString("action"))
        assertEquals("FAIL", steps.getJSONObject(1).getString("status"))
    }

    @Test fun incompleteGameDoesNotPublishFunctionalPass() {
        val r = gameReport()
        val target = r.getJSONArray("targets").getJSONObject(0)
        target.put("outcome", "FAILED")
        ManualReview.prepare(r)
        assertEquals("BLOCKED", target.getJSONArray("scenarios").getJSONObject(0).getString("status"))
        assertTrue(ManualReview.pending(r).isEmpty())
    }

    @Test fun noReviewForMixedOrUnsuccessfulExecution() {
        listOf(report(false), report(status = "BLOCKED")).forEach {
            ManualReview.prepare(it)
            assertTrue(ManualReview.pending(it).isEmpty())
        }
    }
}
