package com.sequmio.givlse.data

import org.json.JSONArray
import org.json.JSONObject

/** Edit individual fields without dropping legacy params, selectors or metadata. */
internal object SmartScenarioSteps {
    const val TAP_POSITION = "TAP_POSITION" // Editor-only; wire format remains CLICK.
    val actions = listOf("CLICK", TAP_POSITION, "INPUT_TEXT", ScenarioCodec.COPY_TO_CLIPBOARD, "SWIPE", "WAIT", "SYSTEM_BACK")
    fun editorAction(step: JSONObject): String = if (step.optString("action") == "CLICK" &&
        step.optJSONObject("params")?.optBoolean("position_only") == true) TAP_POSITION else step.optString("action")
    fun positionCoordinatesValid(step: JSONObject): Boolean {
        val coords = step.optJSONObject("fallback_coords") ?: return false
        return listOf("x_percent", "y_percent").all { coords.has(it) && coords.optDouble(it) >= 0.0 && coords.optDouble(it) < 1.0 }
    }
    fun replacePosition(step: JSONObject, x: Double, y: Double): JSONObject =
        JSONObject(step.toString()).apply {
            require(x >= 0.0 && x < 1.0 && y >= 0.0 && y < 1.0) { "Choose a valid screen position" }
            put("action", "CLICK")
            remove("selector")
            put("label", "Screen position")
            put("params", (optJSONObject("params") ?: JSONObject()).put("position_only", true))
            put("fallback_coords", JSONObject().put("x_percent", x).put("y_percent", y))
        }
    val conditions = listOf("IF_EXISTS", "IF_NOT_EXISTS")
    val checks = listOf("ASSERT_EXISTS", "ASSERT_NOT_EXISTS", "ASSERT_TEXT", "ASSERT_ENABLED", "ASSERT_SCREEN")

    fun title(action: String): String = when (action) {
        "IF_EXISTS" -> "IF element exists"
        "IF_NOT_EXISTS" -> "IF element does not exist"
        "CLICK" -> "Tap element"
        TAP_POSITION -> "Tap position"
        "INPUT_TEXT" -> "Enter text"
        ScenarioCodec.COPY_TO_CLIPBOARD -> "Copy to Clipboard"
        "SWIPE" -> "Swipe / scroll"
        "WAIT" -> "Wait"
        "SYSTEM_BACK" -> "Go back"
        "ASSERT_EXISTS" -> "Element is visible"
        "ASSERT_NOT_EXISTS" -> "Element is not visible"
        "ASSERT_TEXT" -> "Text equals"
        "ASSERT_ENABLED" -> "Element is enabled"
        "ASSERT_SCREEN" -> "Screen marker is visible"
        else -> action
    }
    fun explanation(action: String): String = when (action) {
        "IF_EXISTS" -> "Check for a visible element (text, ID or description); choose the next step based on the result."
        "IF_NOT_EXISTS" -> "Check that an element is absent throughout the wait; choose the next step based on the result."
        "CLICK" -> "Tap a button or other UI element."
        TAP_POSITION -> "Tap a screen point without an accessibility selector. Layout and orientation must match."
        "INPUT_TEXT" -> "Enter a safe test value into a text field."
        ScenarioCodec.COPY_TO_CLIPBOARD -> "Copy predefined test text into Android's clipboard. Add a separate Tap element or Tap position step to use the target app's Paste or Import button."
        "SWIPE" -> "Move a finger in a selected direction."
        "WAIT" -> "Pause before the next action."
        "SYSTEM_BACK" -> "Press Android Back."
        "ASSERT_EXISTS" -> "Pass when the chosen element appears."
        "ASSERT_NOT_EXISTS" -> "Pass when a previously identified element disappears."
        "ASSERT_TEXT" -> "Pass when the element's current text equals the expected value."
        "ASSERT_ENABLED" -> "Pass when the selected element is enabled."
        "ASSERT_SCREEN" -> "Pass when a distinctive element of the expected screen is visible."
        else -> ""
    }
    fun elementLabel(step: JSONObject): String {
        val selector = step.optJSONObject("selector") ?: JSONObject()
        return step.optString("label").ifBlank {
            selector.optString("text").ifBlank { selector.optString("content_desc") }
                .ifBlank { selector.optString("view_id").substringAfterLast('/').replace('_', ' ') }
        }
    }
    fun requiresElement(action: String) = action == "CLICK" || action == "INPUT_TEXT" || action in checks || action in conditions
    fun hasSelector(step: JSONObject): Boolean {
        val selector = step.optJSONObject("selector") ?: return false
        return listOf("view_id", "text", "content_desc").any { selector.optString(it).isNotBlank() }
    }
    fun warning(step: JSONObject): String? {
        val action = step.optString("action")
        val params = step.optJSONObject("params") ?: JSONObject()
        if (editorAction(step) == TAP_POSITION) {
            if (step.has("selector") || !positionCoordinatesValid(step)) return "Choose a screen position"
            return null
        }
        if (requiresElement(action) && !hasSelector(step) &&
            (action != "CLICK" || step.optJSONObject("fallback_coords") == null))
            return "Choose an element"
        if (step.optJSONObject("selector")?.optString("text") == "REPLACE_WITH_VISIBLE_TEXT")
            return "Choose a real element"
        if (action == "ASSERT_TEXT" && (params.optString("expected").isBlank() ||
                params.optString("expected") == "EXPECTED_TEXT")) return "Set expected text"
        if (action == ScenarioCodec.COPY_TO_CLIPBOARD) {
            if (step.has("selector") || step.has("fallback_coords")) return "Clipboard copy does not use an element"
            if (!ScenarioCodec.validClipboardText(params.opt("text"))) return "Enter 1–4000 characters of test text"
        }
        if (action == "INPUT_TEXT" && (params.optString("text").isBlank() ||
                params.optString("text") == "REPLACE_WITH_TEST_TEXT")) return "Enter a safe test value"
        if ((action in checks || action in conditions) && params.has("timeout_ms") &&
            params.optLong("timeout_ms", 0) !in 1000L..30000L) return "Set a timeout of 1–30 seconds"
        return null
    }
    fun newStep(action: String): JSONObject = JSONObject().put("action", if (action == TAP_POSITION) "CLICK" else action)
        .put("delay_before_ms", 300).put("optional", false).apply {
            if (action == TAP_POSITION) put("params", JSONObject().put("position_only", true))
            if (action == "WAIT") put("params", JSONObject().put("duration_ms", 1000))
            if (action == "SWIPE") put("params", swipe("Up"))
            if (action in checks) put("params", JSONObject().put("timeout_ms", 5000))
            if (action in conditions) put("params", JSONObject().put("timeout_ms", 3000)
                .put("on_true", ConditionalSteps.NEXT).put("on_false", ConditionalSteps.NEXT))
            if (action == "INPUT_TEXT") put("params", JSONObject().put("clear_before", true))
            if (action == ScenarioCodec.COPY_TO_CLIPBOARD) put("params", JSONObject().put("text", ""))
        }
    fun swipe(direction: String): JSONObject {
        val coords = when (direction) {
            "Down" -> listOf(0.5, 0.25, 0.5, 0.75)
            "Left" -> listOf(0.75, 0.5, 0.25, 0.5)
            "Right" -> listOf(0.25, 0.5, 0.75, 0.5)
            else -> listOf(0.5, 0.75, 0.5, 0.25)
        }
        return JSONObject().put("start_x_percent", coords[0]).put("start_y_percent", coords[1])
            .put("end_x_percent", coords[2]).put("end_y_percent", coords[3]).put("duration_ms", 450)
    }
    fun direction(params: JSONObject): String {
        val dx = params.optDouble("end_x_percent", .5) - params.optDouble("start_x_percent", .5)
        val dy = params.optDouble("end_y_percent", .25) - params.optDouble("start_y_percent", .75)
        return if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
            if (dx < 0) "Left" else "Right"
        } else if (dy < 0) "Up" else "Down"
    }
    fun replaceElement(step: JSONObject, selector: JSONObject, label: String,
        x: Double, y: Double, expected: String = ""): JSONObject =
        JSONObject(step.toString()).apply {
            if (selector.length() > 0) put("selector", selector) else remove("selector")
            put("label", label.take(100))
            if (optString("action") == "CLICK") put("fallback_coords",
                JSONObject().put("x_percent", x).put("y_percent", y))
            if (optString("action") == "ASSERT_TEXT" && expected.isNotBlank()) {
                val p = optJSONObject("params") ?: JSONObject()
                put("params", p.put("expected", expected))
            }
        }
    fun rows(root: JSONObject): List<String> {
        val a = root.optJSONArray("steps") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it).toString() }
    }
    fun writeRows(root: JSONObject, steps: List<String>) {
        val arr = JSONArray()
        steps.forEachIndexed { i, raw -> arr.put(JSONObject(raw).put("order", i + 1)) }
        root.put("steps", arr)
    }
}
