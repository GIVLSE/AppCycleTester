package com.sequmio.givlse.data

import org.json.JSONArray
import org.json.JSONObject

data class ScenarioStep(
    val action: String,
    val delayBeforeMs: Long,
    val params: JSONObject,
    val selector: JSONObject?,
    val fallback: JSONObject?,
    val optional: Boolean,
    val id: String = ""
)
data class ScenarioSpec(
    val packageName: String,
    val name: String,
    val totalDurationSec: Int,
    val loopSteps: Boolean,
    val steps: List<ScenarioStep>,
    val suite: String = "SMOKE",
    val version: Int = 1,
    val regressionApproved: Boolean = false,
    val gamePlayback: Boolean = false,
    val caseId: String = ""
) {
    val isManual: Boolean get() = steps.singleOrNull()?.action == ScenarioCodec.MANUAL_TEST
    val requiresTesterVerdict: Boolean get() = isManual || gamePlayback
    /** Manual duration is a minimum foreground requirement, not an auto-action timeout. */
    fun timeoutSeconds(override: Int): Int = if (isManual)
        maxOf(com.sequmio.givlse.model.ExecutionPolicy.timeout(totalDurationSec, 0), override)
    else com.sequmio.givlse.model.ExecutionPolicy.timeout(totalDurationSec, override)
}

/**
 * Strict, data-only JSON scenario. Never executes code loaded from the network.
 * Only known deterministic Android UI actions are accepted.
 */
object ScenarioCodec {
    const val MANUAL_TEST = "MANUAL_TEST"
    const val COPY_TO_CLIPBOARD = "COPY_TO_CLIPBOARD"
    const val MAX_CLIPBOARD_TEXT = 4000
    internal fun validClipboardText(value: Any?): Boolean =
        value is String && value.isNotBlank() && value.length <= MAX_CLIPBOARD_TEXT
    val allowedSuites = setOf("SMOKE", "REGRESSION", "FEATURE")
    val assertionActions = setOf("ASSERT_EXISTS", "ASSERT_NOT_EXISTS",
        "ASSERT_TEXT", "ASSERT_ENABLED", "ASSERT_SCREEN")
    private val actions = setOf("WAIT","CLICK","SWIPE","INPUT_TEXT","SYSTEM_BACK", MANUAL_TEST, COPY_TO_CLIPBOARD) +
        assertionActions + ConditionalSteps.actions

    /** Legacy scenarios retain the original five-second assertion retry window. */
    fun assertionTimeoutMs(params: JSONObject): Long = params.optLong("timeout_ms", 5000L)
        .coerceIn(1000L, 30_000L)

    fun newCaseId(): String = java.util.UUID.randomUUID().toString()

    /** A deterministic bridge to old reports that contain only suite/name. */
    fun legacyCaseId(suite: String, name: String): String =
        "legacy-" + java.util.UUID.nameUUIDFromBytes((suite + "\u0000" + name).toByteArray(Charsets.UTF_8))

    fun validCaseId(id: String): Boolean = id.matches(Regex("(legacy-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))

    // Allocate IDs for existing cases only on explicit publish. Duplicate legacy
    // labels cannot be attributed safely, so give each a distinct new identity.
    fun assignCaseIds(raw: String): String {
        val cases = split(raw)
        if (cases.isEmpty()) return raw
        val roots = cases.map { JSONObject(it) }
        fun label(root: JSONObject): String {
            val m = root.optJSONObject("meta") ?: JSONObject()
            return legacyCaseId(m.optString("suite", "SMOKE").uppercase(), m.optString("name", "Smoke test").take(120))
        }
        val counts = roots.groupingBy(::label).eachCount()
        val used = roots.mapNotNull { it.optJSONObject("meta")?.optString("case_id")?.takeIf(::validCaseId) }.toMutableSet()
        var changed = false
        roots.forEach { root ->
            val meta = root.optJSONObject("meta") ?: JSONObject()
            if (meta.optString("case_id").isBlank()) {
                val legacy = label(root)
                val id = if (counts[legacy] == 1 && legacy !in used) legacy else newCaseId()
                used.add(id)
                meta.put("case_id", id)
                root.put("meta", meta)
                changed = true
            }
        }
        return if (changed) compose(roots.map { it.toString() }) else raw
    }

    /** One JSON scenario or a bundle of independent smoke/regression/feature scenarios. */
    fun split(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val root = JSONObject(raw)
        val scenarios = root.optJSONArray("scenarios")
        if (scenarios == null) return listOf(root.toString())
        return (0 until scenarios.length()).map { scenarios.getJSONObject(it).toString() }
    }

    fun compose(scenarios: List<String>): String {
        require(scenarios.size in 1..12) { "Specify 1–12 test cases" }
        if (scenarios.size == 1) return JSONObject(scenarios[0]).toString()
        val arr = JSONArray()
        scenarios.forEach { arr.put(JSONObject(it)) }
        return JSONObject().put("schema_version", 1)
            .put("scenarios", arr).toString()
    }

    fun parseAll(raw: String, expectedPackage: String): List<ScenarioSpec> {
        require(raw.length <= 48_000) { "Test suite exceeds 48 KB" }
        val scenarios = split(raw)
        require(scenarios.size in 1..12) { "Specify 1–12 test cases" }
        val parsed = scenarios.map { parse(it, expectedPackage) }
        val explicitIds = parsed.map { it.caseId }.filter { it.isNotBlank() }
        require(explicitIds.distinct().size == explicitIds.size) { "Duplicate case IDs" }
        require(parsed.sumOf { it.steps.size } <= 150) { "Too many combined test steps" }
        require(parsed.none { it.gamePlayback } || parsed.all { it.requiresTesterVerdict }) {
            "Game playback cannot be mixed with automatically verified application cases"
        }
        return parsed
    }

    // Position disambiguates legacy duplicate names; revisions retain selection.
    fun caseKey(index: Int, spec: ScenarioSpec): String =
        index.toString() + ":" + spec.suite + ":" + spec.name

    fun selectCases(raw: String, expectedPackage: String, keys: List<String>?): List<ScenarioSpec> {
        val all = parseAll(raw, expectedPackage)
        if (keys == null) return all
        val selected = all.filterIndexed { index, spec -> caseKey(index, spec) in keys }
        require(selected.isNotEmpty() && selected.size == keys.distinct().size) {
            "Selected test cases changed; review the plan"
        }
        return selected
    }

    /**
     * The editor knows the listing type even when a recorded/legacy case lacks
     * game_playback metadata. Stamp it at the save/run/validate boundary, then
     * use the strict wire-format parser. Never infer a game from missing assertions.
     */
    internal fun prepareEditedCase(root: JSONObject, expectedPackage: String, appType: AppType): String {
        val data = JSONObject(root.toString())
        val meta = data.optJSONObject("meta") ?: JSONObject()
        val steps = data.optJSONArray("steps")
        val manual = steps?.length() == 1 &&
            steps.optJSONObject(0)?.optString("action")?.uppercase() == MANUAL_TEST
        if (appType == AppType.GAME && !manual) {
            meta.put("game_playback", true)
            if (meta.optString("suite").uppercase() == "REGRESSION")
                meta.put("suite", "FEATURE").put("regression_approved", false)
        } else {
            meta.remove("game_playback")
        }
        data.put("meta", meta)
        return data.toString().also { parse(it, expectedPackage) }
    }

    fun parse(json: String, expectedPackage: String): ScenarioSpec {
        require(json.length in 50..48_000) { "Scenario JSON must be 50–48,000 characters" }
        val data = JSONObject(json)
        require(data.optInt("schema_version") == 1) { "Unsupported scenario schema" }
        val target = data.getJSONObject("target")
        val packageName = target.getString("package_name")
        require(packageName == expectedPackage) { "Scenario package does not match My App" }
        val execution = data.optJSONObject("execution") ?: JSONObject()
        val duration = execution.optInt("total_duration_sec", 300)
        require(duration in 5..7200) { "Scenario duration must be 5–7200 seconds" }
        val rows = data.optJSONArray("steps") ?: JSONArray()
        require(rows.length() in 1..50) { "Specify 1–50 scenario steps" }
        val steps = mutableListOf<ScenarioStep>()
        for (i in 0 until rows.length()) {
            val step = rows.getJSONObject(i)
            val action = step.getString("action").uppercase()
            require(action in actions) { "Unknown action: $action" }
            val delay = step.optLong("delay_before_ms", 0)
            require(delay in 0..30_000) { "Step delay exceeds 30 seconds" }
            val params = step.optJSONObject("params") ?: JSONObject()
            val selector = step.optJSONObject("selector")
            val fallback = step.optJSONObject("fallback_coords")
            when (action) {
                MANUAL_TEST -> require(rows.length() == 1 && duration in 60..300 && duration % 60 == 0 &&
                    execution.optDouble("total_duration_sec") == duration.toDouble() &&
                    !execution.optBoolean("loop_steps", false) && delay == 0L &&
                    !step.optBoolean("optional", false) && !step.has("selector") && !step.has("fallback_coords") &&
                    params.length() == 0) { "Manual test requires one dedicated step and 1–5 whole minutes" }
                "WAIT" -> require(params.optLong("duration_ms", 0) in 100..30_000) {
                    "WAIT duration must be 100–30,000 ms"
                }
                "CLICK" -> {
                    if (params.optBoolean("position_only")) {
                        require(!step.has("selector") && SmartScenarioSteps.positionCoordinatesValid(step)) {
                            "Tap position requires coordinates in [0,1) and no selector"
                        }
                    } else require(validSelector(selector) || validCoordinates(fallback)) {
                        "CLICK requires selector or normalized coordinates"
                    }
                }
                in ConditionalSteps.actions -> {
                    require(validSelector(selector) &&
                        selector?.optString("text") != "REPLACE_WITH_VISIBLE_TEXT") {
                        "Conditional step requires a real UI selector"
                    }
                    require(!params.has("timeout_ms") || params.optLong("timeout_ms", 0) in 1000L..30_000L) {
                        "Condition timeout must be 1–30 seconds"
                    }
                    require(!step.optBoolean("optional", false)) { "Conditions cannot be optional" }
                }
                in assertionActions -> {
                    require(!params.has("timeout_ms") || params.optLong("timeout_ms", 0L) in 1000L..30_000L) {
                        "Verification timeout must be 1–30 seconds"
                    }
                    require(validSelector(selector) &&
                        selector?.optString("text") != "REPLACE_WITH_VISIBLE_TEXT") {
                        "$action requires a real UI selector, not a template placeholder"
                    }
                    if (action == "ASSERT_TEXT") {
                        val expected = params.optString("expected")
                        require(expected.isNotBlank() && expected.length <= 200 &&
                            expected != "EXPECTED_TEXT") {
                            "ASSERT_TEXT needs an expected UI value"
                        }
                    }
                }
                COPY_TO_CLIPBOARD -> {
                    require(!step.has("selector") && !step.has("fallback_coords") &&
                        params.keys().asSequence().toSet() == setOf("text") &&
                        validClipboardText(params.opt("text"))) {
                        "Copy to Clipboard needs 1–4000 characters of nonblank test text and no selector"
                    }
                }
                "INPUT_TEXT" -> {
                    require(validSelector(selector)) { "Text input needs a selector" }
                    val value = params.optString("text")
                    require(value.length in 1..1000 && value != "REPLACE_WITH_TEST_TEXT") {
                        "Replace recorded text placeholder with safe test data"
                    }
                }
                "SWIPE" -> require(
                    listOf("start_x_percent","start_y_percent","end_x_percent","end_y_percent")
                        .all { key -> params.has(key) && params.optDouble(key) in 0.0..1.0 }
                ) { "SWIPE coordinates must be normalized to [0,1]" }
            }
            steps.add(ScenarioStep(action, delay, params, selector, fallback,
                step.optBoolean("optional", false), step.optString("step_id")))
        }
        val manual = steps.singleOrNull()?.action == MANUAL_TEST
        val meta = data.optJSONObject("meta") ?: JSONObject()
        val gamePlayback = meta.optBoolean("game_playback", false)
        if (gamePlayback) {
            require(!manual && steps.none { it.action in assertionActions || it.action in ConditionalSteps.actions || it.action == MANUAL_TEST }) {
                "Game playback supports actions only; remove verifications and conditions"
            }
            require(steps.any { it.action in setOf("CLICK", "SWIPE", "INPUT_TEXT", "SYSTEM_BACK") && !it.optional }) {
                "Add at least one required game interaction"
            }
        } else require(manual || steps.any { it.action in assertionActions }) {
            "Add an expected-result assertion; actions alone are not a QA test"
        }
        ConditionalSteps.validate(steps)
        val name = meta.optString("name", "Smoke test").take(120)
        val suite = meta.optString("suite", "SMOKE").uppercase()
        val version = meta.optInt("version", 1)
        require(suite in allowedSuites) { "Unsupported test suite" }
        require(version in 1..1000000) { "Scenario version must be positive" }
        val caseId = meta.optString("case_id")
        require(caseId.isBlank() || validCaseId(caseId)) { "Invalid case ID" }
        val approved = meta.optBoolean("regression_approved", false)
        require(!(manual || gamePlayback) || suite != "REGRESSION") { "Tester-reviewed cases cannot be approved as automated regression tests" }
        require(suite != "REGRESSION" || approved) {
            "Regression suite needs explicit approval after a real local PASS"
        }
        return ScenarioSpec(packageName, name, duration,
            execution.optBoolean("loop_steps", false), steps,
            suite, version, approved, gamePlayback, caseId)
    }

    private fun validSelector(s: JSONObject?): Boolean =
        s != null && listOf("view_id","text","content_desc")
            .any { s.optString(it).isNotBlank() }

    private fun validCoordinates(c: JSONObject?): Boolean =
        c != null && c.has("x_percent") && c.has("y_percent") &&
            c.optDouble("x_percent") in 0.0..1.0 &&
            c.optDouble("y_percent") in 0.0..1.0

    fun isManualCase(raw: String): Boolean = runCatching {
        JSONObject(raw).optJSONArray("steps")?.optJSONObject(0)?.optString("action") == MANUAL_TEST
    }.getOrDefault(false)

    fun manualCase(packageName: String, name: String, minutes: Int): String {
        require(minutes in 1..5) { "Choose 1–5 minutes" }
        val root = JSONObject()
            .put("schema_version", 1)
            .put("meta", JSONObject().put("name", name.take(120)).put("suite", "FEATURE").put("version", 1).put("case_id", newCaseId()))
            .put("target", JSONObject().put("package_name", packageName))
            .put("execution", JSONObject().put("total_duration_sec", minutes * 60).put("loop_steps", false))
            .put("steps", JSONArray().put(JSONObject().put("order", 1).put("action", MANUAL_TEST)))
        return root.toString().also { parse(it, packageName) }
    }

    fun changeManualDuration(raw: String, packageName: String, minutes: Int): String {
        require(minutes in 1..5)
        val spec = parse(raw, packageName)
        require(spec.isManual)
        if (spec.totalDurationSec == minutes * 60) return raw
        val root = JSONObject(raw)
        root.getJSONObject("execution").put("total_duration_sec", minutes * 60)
        val meta = root.getJSONObject("meta")
        meta.put("version", spec.version + 1)
        return root.toString().also { parse(it, packageName) }
    }

    fun starter(packageName: String): String {
        val data = JSONObject()
            .put("schema_version", 1)
            .put("meta", JSONObject().put("name", "My first UI test").put("case_id", newCaseId())
                .put("suite", "SMOKE").put("version", 1)
                .put("regression_approved", false))
            .put("target", JSONObject().put("package_name", packageName))
            .put("execution", JSONObject()
                .put("total_duration_sec", 300)
                .put("loop_steps", true))
            .put("steps", JSONArray()
                .put(JSONObject()
                    .put("order", 1).put("action", "WAIT")
                    .put("params", JSONObject().put("duration_ms", 1000)))
                .put(JSONObject()
                    .put("order", 2).put("action", "ASSERT_EXISTS")
                    .put("selector", JSONObject().put("text", "REPLACE_WITH_VISIBLE_TEXT"))
                ))
        return data.toString(2)
    }
}
