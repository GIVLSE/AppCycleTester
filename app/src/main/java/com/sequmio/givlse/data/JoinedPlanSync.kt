package com.sequmio.givlse.data

import com.sequmio.givlse.model.*

/** Joined plans belong to the tester UID, not the publisher UID.
 * ownerUid is the existing persisted account-scope field for managed targets.
 */
internal object JoinedPlanSync {
    private fun remote(uid: String, app: PublishedApp, installed: InstalledApp): TestTarget? =
        runCatching {
            require(app.status == "published" && app.ownerUid != uid && app.packageName == installed.packageName)
            // Keep an incompatible published suite visible instead of dropping its app
            // from the plan. Start preflight blocks unsupported automatic cases.
            val cases = runCatching { ScenarioCodec.parseAll(app.scenarioJson, app.packageName) }.getOrNull()
            TestTarget(installed.packageName, installed.activityClass, app.name,
                cases?.sumOf { it.totalDurationSec }?.coerceIn(1, 7200) ?: 300, app.scenarioJson,
                "community", executionMode = ExecutionMode.RUN_TEST_CASES, ownerUid = uid,
                publishedScenarioVersion = app.scenarioVersion)
        }.getOrNull()

    private fun refresh(old: TestTarget, fresh: TestTarget): TestTarget {
        val keys = remapSelection(old, fresh)
        val mode = if (old.scenarioJson.isNullOrBlank()) fresh.executionMode else old.executionMode
        val duration = if (mode == ExecutionMode.RUN_TEST_CASES) runCatching {
            ScenarioCodec.selectCases(fresh.scenarioJson.orEmpty(), fresh.packageName, keys)
                .sumOf { it.totalDurationSec }.coerceIn(1, 7200)
        }.getOrDefault(fresh.durationSeconds) else old.durationSeconds
        return fresh.copy(executionMode = mode, durationSeconds = duration,
            scenarioTimeoutSeconds = old.scenarioTimeoutSeconds, selectedCaseKeys = keys)
    }

    // Preserve explicit selections by unique case name/suite when positions change.
    // Never silently switch to all cases when a selected case was removed or renamed.
    private fun remapSelection(old: TestTarget, fresh: TestTarget): List<String>? {
        val selected = old.selectedCaseKeys ?: return null
        if (old.scenarioJson == fresh.scenarioJson) return selected
        return runCatching {
            val before = ScenarioCodec.parseAll(old.scenarioJson.orEmpty(), old.packageName)
            val after = ScenarioCodec.parseAll(fresh.scenarioJson.orEmpty(), fresh.packageName)
            val keys = selected.map { key ->
                val previous = before.withIndex().single { ScenarioCodec.caseKey(it.index, it.value) == key }.value
                val identity = previous.caseId.ifBlank { ScenarioCodec.legacyCaseId(previous.suite, previous.name) }
                fun identityOf(spec: ScenarioSpec) = spec.caseId.ifBlank { ScenarioCodec.legacyCaseId(spec.suite, spec.name) }
                require(before.count { identityOf(it) == identity } == 1)
                val next = after.withIndex().single { identityOf(it.value) == identity }
                ScenarioCodec.caseKey(next.index, next.value)
            }
            keys.distinct()
        }.getOrDefault(emptyList())
    }

    fun automaticIssue(target: TestTarget): String? {
        if (target.origin != "community" || target.executionMode == ExecutionMode.FIXED_DURATION) return null
        return runCatching {
            ScenarioCodec.parseAll(target.scenarioJson.orEmpty(), target.packageName)
        }.fold(onSuccess = {
            if (runCatching { ScenarioCodec.selectCases(target.scenarioJson.orEmpty(), target.packageName, target.selectedCaseKeys) }.isFailure)
                "Published cases changed; review your selection." else null
        }, onFailure = {
            "Published cases are incompatible or invalid. Update Sequmio or contact the developer."
        })
    }

    fun merge(plan: TestPlan, uid: String?, published: List<PublishedApp>?,
        installed: List<InstalledApp>, excluded: Set<String>): TestPlan {
        val available = installed.associateBy { it.packageName }
        val imports = if (uid == null || published == null) emptyMap() else published
            .filterNot { it.packageName in excluded }
            .mapNotNull { app -> available[app.packageName]?.let { remote(uid, app, it) } }
            .associateBy { it.packageName }
        val next = plan.targets.mapNotNull { old ->
            if (old.origin != "community") return@mapNotNull old
            if (uid == null || (old.ownerUid != null && old.ownerUid != uid) ||
                old.packageName in excluded) return@mapNotNull null
            // Legacy unscoped rows can only be adopted using verified membership.
            if (published == null) return@mapNotNull old.takeIf { it.ownerUid == uid }
            val fresh = imports[old.packageName] ?: return@mapNotNull null
            refresh(old, fresh)
        }.toMutableList()
        imports.values.forEach { fresh ->
            if (next.none { it.packageName == fresh.packageName }) next.add(fresh)
        }
        return plan.copy(targets = next)
    }

    fun addExplicit(plan: TestPlan, uid: String, app: PublishedApp, installed: InstalledApp): TestPlan {
        val fresh = remote(uid, app, installed) ?: return plan
        val old = plan.targets.firstOrNull { it.packageName == fresh.packageName }
        // Do not replace an owner's managed target with a community target.
        if (old?.origin == "owner") return plan
        val updated = if (old != null && old.origin == "community" &&
            (old.ownerUid == uid || old.ownerUid == null)) refresh(old, fresh) else fresh
        return plan.copy(targets = if (old == null) plan.targets + updated else
            plan.targets.map { if (it.packageName == updated.packageName) updated else it })
    }
}
