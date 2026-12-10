package com.sequmio.givlse.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GamePlaybackTest {
    private val pkg = "com.example.game"
    private fun game(): JSONObject = JSONObject(ScenarioCodec.starter(pkg)).apply {
        getJSONObject("meta").put("game_playback", true).put("suite", "FEATURE")
        getJSONObject("execution").put("loop_steps", false)
        put("steps", JSONArray().put(SmartScenarioSteps.replacePosition(
            SmartScenarioSteps.newStep(SmartScenarioSteps.TAP_POSITION), .5, .5)))
    }

    @Test fun gameActionsAreTesterReviewed() {
        val spec = ScenarioCodec.parse(game().toString(), pkg)
        assertTrue(spec.gamePlayback)
        assertTrue(spec.requiresTesterVerdict)
        assertFalse(spec.isManual)
    }

    @Test fun applicationCannotUseActionOnlyScenario() {
        val raw = game().apply { getJSONObject("meta").remove("game_playback") }
        assertThrows(IllegalArgumentException::class.java) { ScenarioCodec.parse(raw.toString(), pkg) }
    }

    @Test fun editedGameWithTwelveRecordedPositionsNeedsNoAssertion() {
        val raw = game().apply {
            getJSONObject("meta").remove("game_playback")
            val steps = JSONArray()
            repeat(12) { index ->
                steps.put(SmartScenarioSteps.replacePosition(
                    SmartScenarioSteps.newStep(SmartScenarioSteps.TAP_POSITION),
                    (index + 1) / 13.0, .5))
            }
            put("steps", steps)
        }
        val saved = ScenarioCodec.prepareEditedCase(raw, pkg, AppType.GAME)
        val spec = ScenarioCodec.parseAll(saved, pkg).single()
        assertEquals(12, spec.steps.size)
        assertTrue(spec.steps.all { it.action == "CLICK" && it.params.optBoolean("position_only") })
        assertTrue(spec.gamePlayback)
        assertTrue(spec.requiresTesterVerdict)
        assertFalse(spec.isManual)
        assertTrue(JSONObject(saved).getJSONObject("meta").getBoolean("game_playback"))
        assertFalse(raw.getJSONObject("meta").has("game_playback"))
    }

    @Test fun editorDoesNotRelaxApplicationAssertionRule() {
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.prepareEditedCase(game(), pkg, AppType.APPLICATION)
        }
    }

    @Test fun editorKeepsGameManualReviewAndRejectsInvalidActions() {
        val manual = JSONObject(ScenarioCodec.manualCase(pkg, "Manual game", 1))
        val spec = ScenarioCodec.parse(
            ScenarioCodec.prepareEditedCase(manual, pkg, AppType.GAME), pkg)
        assertTrue(spec.isManual)
        assertTrue(spec.requiresTesterVerdict)
        assertFalse(spec.gamePlayback)
        val invalid = game().apply {
            getJSONObject("meta").remove("game_playback")
            put("steps", JSONArray().put(JSONObject().put("action", "WAIT")
                .put("params", JSONObject().put("duration_ms", 1000))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.prepareEditedCase(invalid, pkg, AppType.GAME)
        }
    }

    @Test fun gameCannotContainUiVerification() {
        val raw = game().apply { getJSONArray("steps").put(JSONObject().put("action", "ASSERT_EXISTS")
            .put("selector", JSONObject().put("text", "Example"))) }
        assertThrows(IllegalArgumentException::class.java) { ScenarioCodec.parse(raw.toString(), pkg) }
    }
}
