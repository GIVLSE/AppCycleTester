package com.sequmio.givlse.data

import org.json.JSONObject
import java.util.UUID

/** Forward-only data flow; branch references are stable across editor reordering. */
object ConditionalSteps {
    val actions = setOf("IF_EXISTS", "IF_NOT_EXISTS")
    const val NEXT = "NEXT"
    const val FAIL = "FAIL"
    val branchKeys = listOf("on_true", "on_false")

    fun newId(): String = UUID.randomUUID().toString()

    fun target(steps: List<ScenarioStep>, index: Int, value: String): Int? {
        require(index in steps.indices)
        if (value == FAIL) return null
        if (value == NEXT) return index + 1
        val target = steps.indexOfFirst { it.id == value }
        require(value.isNotBlank() && target > index) { "Step ${index + 1}: choose a later step" }
        return target
    }

    fun outcome(steps: List<ScenarioStep>, index: Int, condition: Boolean): Int? =
        target(steps, index, steps[index].params.optString(if (condition) "on_true" else "on_false"))

    fun validate(steps: List<ScenarioStep>) {
        if (steps.none { it.action in actions }) return
        val ids = steps.map { it.id }.filter { it.isNotBlank() }
        require(ids.size == ids.toSet().size && ids.all {
            it.length <= 80 && it.matches(Regex("[A-Za-z0-9_-]+")) && it != NEXT && it != FAIL
        }) { "Duplicate or invalid step IDs" }
        steps.forEachIndexed { i, s ->
            if (s.action in actions) branchKeys.forEach { key ->
                require(s.params.has(key)) { "Step ${i + 1}: configure both condition branches" }
                target(steps, i, s.params.optString(key))
            }
        }
        // All paths that reach the end must include at least one required assertion.
        // A branch explicitly configured to fail is not a successful path.
        val success = BooleanArray(steps.size + 1)
        val unverified = BooleanArray(steps.size + 1)
        success[steps.size] = true
        unverified[steps.size] = true
        for (i in steps.indices.reversed()) {
            val s = steps[i]
            val targets = if (s.action in actions)
                branchKeys.mapNotNull { target(steps, i, s.params.optString(it)) }
            else listOf(i + 1)
            success[i] = targets.any { success[it] }
            unverified[i] = !(s.action in ScenarioCodec.assertionActions && !s.optional) &&
                targets.any { unverified[it] }
        }
        require(success[0] && !unverified[0]) {
            "Every successful condition path must execute a required verification"
        }
    }

    fun ensureIds(rows: List<String>): List<String> = rows.map { raw ->
        JSONObject(raw).apply {
            if (optString("step_id").isBlank()) put("step_id", newId())
        }.toString()
    }

    fun referenced(rows: List<String>, index: Int): Boolean {
        val id = JSONObject(rows[index]).optString("step_id")
        return id.isNotBlank() && rows.any { raw ->
            val step = JSONObject(raw)
            step.optString("action") in actions && branchKeys.any {
                step.optJSONObject("params")?.optString(it) == id
            }
        }
    }

    fun label(rows: List<JSONObject>, index: Int, value: String): String = when (value) {
        NEXT -> "Continue"
        FAIL -> "Fail test"
        else -> rows.indexOfFirst { it.optString("step_id") == value }
            .let { if (value.isNotBlank() && it > index) "Step ${it + 1}" else "Invalid target" }
    }
}
