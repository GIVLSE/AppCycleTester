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

    @Test fun gameCannotContainUiVerification() {
        val raw = game().apply { getJSONArray("steps").put(JSONObject().put("action", "ASSERT_EXISTS")
            .put("selector", JSONObject().put("text", "Example"))) }
        assertThrows(IllegalArgumentException::class.java) { ScenarioCodec.parse(raw.toString(), pkg) }
    }
}
