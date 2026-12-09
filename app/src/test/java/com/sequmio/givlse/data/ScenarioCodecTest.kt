package com.sequmio.givlse.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScenarioCodecTest {
    private val pkg = "com.example.qa"

    private fun scenario(vararg steps: JSONObject, packageName: String = pkg): String =
        JSONObject()
            .put("schema_version", 1)
            .put("meta", JSONObject().put("name", "QA"))
            .put("target", JSONObject().put("package_name", packageName))
            .put("execution", JSONObject()
                .put("total_duration_sec", 30).put("loop_steps", false))
            .put("steps", JSONArray().apply { steps.forEach { put(it) } })
            .toString()

    private fun click(): JSONObject = JSONObject()
        .put("action", "CLICK")
        .put("selector", JSONObject().put("view_id", "$pkg:id/start"))

    private fun assertion(): JSONObject = JSONObject()
        .put("action", "ASSERT_EXISTS")
        .put("selector", JSONObject().put("view_id", "$pkg:id/ready"))

    private fun condition(yes: String = ConditionalSteps.NEXT, no: String = "done"): JSONObject =
        JSONObject().put("action", "IF_EXISTS").put("step_id", "cond")
            .put("selector", JSONObject().put("text", "Welcome"))
            .put("params", JSONObject().put("on_true", yes).put("on_false", no).put("timeout_ms", 3000))

    @Test fun conditionalPathsResolveAndSkipForward() {
        val spec = ScenarioCodec.parse(scenario(condition(), click().put("step_id", "tap"),
            assertion().put("step_id", "done")), pkg)
        assertEquals(1, ConditionalSteps.outcome(spec.steps, 0, true))
        assertEquals(2, ConditionalSteps.outcome(spec.steps, 0, false))
    }

    @Test fun branchTargetSurvivesReorder() {
        val spec = ScenarioCodec.parse(scenario(condition(), click().put("step_id", "tap"),
            click().put("step_id", "other"), assertion().put("step_id", "done")), pkg)
        assertEquals(3, ConditionalSteps.outcome(spec.steps, 0, false))
    }

    @Test fun rejectsBackwardMissingDuplicateAndOptionalConditions() {
        for (row in listOf(condition(no = "cond"), condition(no = "missing"), condition().put("optional", true))) {
            assertThrows(IllegalArgumentException::class.java) {
                ScenarioCodec.parse(scenario(row, assertion().put("step_id", "done")), pkg)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(condition(), click().put("step_id", "done"),
                assertion().put("step_id", "done")), pkg)
        }
    }

    @Test fun rejectsSuccessfulPathBypassingRequiredVerification() {
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(condition(no = "end"), assertion().put("step_id", "done"),
                click().put("step_id", "end")), pkg)
        }
    }

    @Test fun explicitFailureBranchIsAllowed() {
        val spec = ScenarioCodec.parse(scenario(condition(no = ConditionalSteps.FAIL),
            assertion().put("step_id", "done")), pkg)
        assertNull(ConditionalSteps.outcome(spec.steps, 0, false))
    }

    @Test fun missingSelectorAndInvalidTimeoutAreRejected() {
        val missing = condition().apply { remove("selector") }
        val timeout = condition().apply { getJSONObject("params").put("timeout_ms", 0) }
        for (row in listOf(missing, timeout)) {
            assertThrows(IllegalArgumentException::class.java) {
                ScenarioCodec.parse(scenario(row, assertion().put("step_id", "done")), pkg)
            }
        }
    }

    @Test fun acceptsNegativeCondition() {
        val spec = ScenarioCodec.parse(scenario(condition().put("action", "IF_NOT_EXISTS"),
            assertion().put("step_id", "done")), pkg)
        assertEquals("IF_NOT_EXISTS", spec.steps[0].action)
    }

    @Test fun legacyCaseMigrationRetainsRevisionAndAllocatesDistinctIds() {
        val old = scenario(click(), assertion())
        val migrated = ScenarioCodec.assignCaseIds(old)
        val spec = ScenarioCodec.parse(migrated, pkg)
        assertEquals(ScenarioCodec.legacyCaseId("SMOKE", "QA"), spec.caseId)
        assertEquals(1, spec.version)
        assertEquals(migrated, ScenarioCodec.assignCaseIds(migrated))
        val duplicate = ScenarioCodec.assignCaseIds(ScenarioCodec.compose(listOf(old, old)))
        val cases = ScenarioCodec.parseAll(duplicate, pkg)
        assertEquals(2, cases.map { it.caseId }.distinct().size)
        assertFalse(cases.any { it.caseId.startsWith("legacy-") })
    }
    @Test fun acceptsDeterministicClick() {
        val spec = ScenarioCodec.parse(scenario(click(), assertion()), pkg)
        assertEquals(pkg, spec.packageName)
        assertEquals("CLICK", spec.steps.first().action)
    }

    @Test fun coordinateOnlyClickRequiresValidPointAndNoSelector() {
        val blank = SmartScenarioSteps.newStep(SmartScenarioSteps.TAP_POSITION)
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(blank, assertion()), pkg)
        }
        val step = SmartScenarioSteps.replacePosition(blank, .4, .7)
        val parsed = ScenarioCodec.parse(scenario(step, assertion()), pkg).steps.first()
        assertEquals("CLICK", parsed.action)
        assertNull(parsed.selector)
        assertEquals(.7, parsed.fallback!!.getDouble("y_percent"), .00001)
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(step), pkg)
        }
        val mixed = JSONObject(step.toString()).put("selector", JSONObject().put("text", "Start"))
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(mixed, assertion()), pkg)
        }
        step.getJSONObject("fallback_coords").put("y_percent", 1.0)
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(step, assertion()), pkg)
        }
    }

    @Test fun manualCaseIsValidWithoutArtificialAssertionAndKeepsMixedOrder() {
        val manual = ScenarioCodec.manualCase(pkg, "Manual Test 1", 3)
        val auto = scenario(click(), assertion())
        val cases = ScenarioCodec.parseAll(ScenarioCodec.compose(listOf(auto, manual, auto)), pkg)
        assertEquals(listOf(false, true, false), cases.map { it.isManual })
        assertEquals(180, cases[1].totalDurationSec)
        assertTrue(cases[1].timeoutSeconds(10) > 180)
        assertEquals(2, ScenarioCodec.parse(ScenarioCodec.changeManualDuration(manual,pkg,5),pkg).version)
        assertEquals(300, ScenarioCodec.parse(ScenarioCodec.changeManualDuration(manual,pkg,5),pkg).totalDurationSec)
    }
    @Test fun invalidManualAndAutoWithoutAssertionAreRejected() {
        for (minutes in listOf(0,6)) assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.manualCase(pkg,"Manual",minutes)
        }
        val root = JSONObject(ScenarioCodec.manualCase(pkg,"Manual",1))
        root.getJSONArray("steps").put(click())
        assertThrows(IllegalArgumentException::class.java) { ScenarioCodec.parse(root.toString(),pkg) }
        assertThrows(IllegalArgumentException::class.java) { ScenarioCodec.parse(scenario(click()),pkg) }
    }

    @Test fun forbidsScenarioTargetingOtherPackage() {
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(click(), packageName = "com.other.app"), pkg)
        }
    }

    @Test fun rejectsWaitOnlyScript() {
        val wait = JSONObject().put("action", "WAIT")
            .put("params", JSONObject().put("duration_ms", 500))
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(wait), pkg)
        }
    }

    @Test fun rejectsMissingUiSelectors() {
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(JSONObject().put("action", "ASSERT_EXISTS")), pkg)
        }
    }

    @Test fun rejectsRecordedTextPlaceholder() {
        val text = JSONObject().put("action", "INPUT_TEXT")
            .put("selector", JSONObject().put("view_id", "$pkg:id/text"))
            .put("params", JSONObject().put("text", "REPLACE_WITH_TEST_TEXT"))
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(text), pkg)
        }
    }

    @Test fun acceptsSwipeWithNormalizedCoordinates() {
        val swipe = JSONObject().put("action", "SWIPE")
            .put("params", JSONObject()
                .put("start_x_percent", 0.5).put("start_y_percent", 0.8)
                .put("end_x_percent", 0.5).put("end_y_percent", 0.2))
        assertEquals("SWIPE", ScenarioCodec.parse(scenario(swipe, assertion()), pkg).steps.first().action)
    }

    @Test fun clipboardCopyRequiresExplicitTestTextAndVerification() {
        val value = "https://example.org/test"
        val step = SmartScenarioSteps.newStep(ScenarioCodec.COPY_TO_CLIPBOARD)
        step.getJSONObject("params").put("text", value)
        val parsed = ScenarioCodec.parse(scenario(step, click(), assertion()), pkg).steps.first()
        assertEquals(ScenarioCodec.COPY_TO_CLIPBOARD, parsed.action)
        assertEquals(value, parsed.params.getString("text"))
        assertNull(parsed.selector)
        assertNull(parsed.fallback)
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(step), pkg)
        }
    }
    @Test fun rejectsInvalidClipboardPayloadsAndSelectors() {
        for (value in listOf<Any>("", "  ", "a".repeat(4001), 123, JSONObject.NULL)) {
            val step = SmartScenarioSteps.newStep(ScenarioCodec.COPY_TO_CLIPBOARD)
            step.getJSONObject("params").put("text", value)
            assertThrows(IllegalArgumentException::class.java) {
                ScenarioCodec.parse(scenario(step, assertion()), pkg)
            }
        }
        val valid = SmartScenarioSteps.newStep(ScenarioCodec.COPY_TO_CLIPBOARD)
        valid.getJSONObject("params").put("text", "a".repeat(4000))
        assertEquals(4000, ScenarioCodec.parse(scenario(valid, assertion()), pkg)
            .steps.first().params.getString("text").length)
        for (invalid in listOf(
            JSONObject(valid.toString()).put("selector", JSONObject().put("text", "Paste")),
            JSONObject(valid.toString()).put("fallback_coords", JSONObject().put("x_percent", .5).put("y_percent", .5)),
            JSONObject(valid.toString()).apply { getJSONObject("params").put("source", "clipboard") })) {
            assertThrows(IllegalArgumentException::class.java) {
                ScenarioCodec.parse(scenario(invalid, assertion()), pkg)
            }
        }
    }
    @Test fun rejectsUnknownCommands() {
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(JSONObject().put("action", "SHELL")), pkg)
        }
    }

    @Test fun deniesActionOnlyScript() {
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(click()), pkg)
        }
    }

    @Test fun assertionTextRequiresExpectedValue() {
        val text = JSONObject().put("action", "ASSERT_TEXT")
            .put("selector", JSONObject().put("view_id", "$pkg:id/status"))
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(scenario(text), pkg)
        }
        text.put("params", JSONObject().put("expected", "Completed"))
        assertEquals("ASSERT_TEXT",
            ScenarioCodec.parse(scenario(text), pkg).steps.single().action)
    }

    @Test fun notExistsAndEnabledAreValidAssertions() {
        for (action in listOf("ASSERT_NOT_EXISTS", "ASSERT_ENABLED", "ASSERT_SCREEN")) {
            val row = JSONObject().put("action", action)
                .put("selector", JSONObject().put("view_id", "$pkg:id/ready"))
            assertEquals(action, ScenarioCodec.parse(scenario(row), pkg).steps.single().action)
        }
    }

    @Test fun invalidRegressionIsRejected() {
        val root = JSONObject(scenario(assertion()))
        root.getJSONObject("meta").put("suite", "REGRESSION")
        assertThrows(IllegalArgumentException::class.java) {
            ScenarioCodec.parse(root.toString(), pkg)
        }
        root.getJSONObject("meta").put("regression_approved", true)
        assertEquals("REGRESSION", ScenarioCodec.parse(root.toString(), pkg).suite)
    }

    @Test fun multiCaseBundleRetainsSuiteAndVersion() {
        val a = JSONObject(scenario(click(), assertion()))
        a.getJSONObject("meta").put("suite", "SMOKE").put("version", 2)
        val b = JSONObject(scenario(assertion()))
        b.getJSONObject("meta").put("suite", "FEATURE").put("version", 3)
        val bundle = ScenarioCodec.compose(listOf(a.toString(), b.toString()))
        val parsed = ScenarioCodec.parseAll(bundle, pkg)
        assertEquals(2, parsed.size)
        assertEquals("SMOKE", parsed[0].suite)
        assertEquals(2, parsed[0].version)
        assertEquals("FEATURE", parsed[1].suite)
        assertEquals(3, parsed[1].version)
    }
}
