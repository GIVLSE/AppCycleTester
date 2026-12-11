package com.sequmio.givlse.data

import org.junit.Assert.*
import org.junit.Test

class DeveloperPageTest {
    private val valid = MyAppDraft("GridHunter","com.gridhunter.vpn","VPN",
        "https://groups.google.com/g/test","https://play.google.com/apps/testing/com.gridhunter.vpn",
        "https://play.google.com/store/apps/details?id=com.gridhunter.vpn")

    @Test fun newAppStartsWithoutTypeAndCannotSaveUntilExplicitSelection() {
        assertNull(MyAppDraft().initialTypeSelection())
        assertTrue(valid.validateDetails(null).contains("Select an application type"))
        assertTrue(valid.validateDetails(AppType.APPLICATION).isEmpty())
        val game = valid.copy(appType = AppType.GAME)
        assertTrue(game.validateDetails(AppType.GAME).isEmpty())
        assertTrue(game.validateDetails(AppType.APPLICATION).isNotEmpty())
    }
    @Test fun existingDraftsKeepTheirTypeOnEdit() {
        assertEquals(AppType.APPLICATION, valid.initialTypeSelection())
        assertEquals(AppType.GAME, valid.copy(appType = AppType.GAME).initialTypeSelection())
        assertEquals(AppType.APPLICATION, AppType.fromStored(null))
    }
    @Test fun detailsSaveDoesNotRequireRecordedCases() {
        assertTrue(valid.validateDetails().isEmpty())
        assertTrue(valid.validateForPublish().isNotEmpty())
    }
    @Test fun saveListsAllMissingLinksAndDescription() {
        val errors = valid.copy(description = "", googleGroupUrl = "", optInUrl = "",
            playStoreUrl = "").validateDetails()
        assertEquals(4, errors.size)
        assertTrue(errors.any { it.contains("Google Group") })
        assertTrue(errors.any { it.contains("Become a tester") })
        assertTrue(errors.any { it.contains("Google Play") })
    }
    @Test fun wrongLinkTypeIsRejected() {
        assertTrue(valid.copy(optInUrl = valid.playStoreUrl).validateDetails().isNotEmpty())
    }
    @Test fun cloudRestoreUsesRemoteWhenNoLocalDraft() {
        assertEquals(valid, reconcileOwnedDraft(null, null, valid))
    }
    @Test fun cloudRestoreRefreshesCleanCopy() {
        val remote = valid.copy(description = "Updated on another device")
        assertEquals(remote, reconcileOwnedDraft(valid, valid, remote))
    }
    @Test fun cloudRestorePreservesLocalEdits() {
        val local = valid.copy(description = "Unpublished local changes")
        val remote = valid.copy(description = "Cloud changes")
        assertEquals(local, reconcileOwnedDraft(local, valid, remote))
        assertEquals(local, reconcileOwnedDraft(local, null, remote))
    }
    @Test fun cloudRestorePreservesRecordedCases() {
        val local = valid.copy(scenarioJson = "local case")
        assertEquals(local, reconcileOwnedDraft(local, valid, valid))
    }
    @Test fun cloudTypeChangeMergesWithUnpublishedCases() {
        val local = valid.copy(scenarioJson = "12 recorded positions")
        val remote = valid.copy(appType = AppType.GAME, description = "Cloud description")
        val merged = mergeOwnedDraft(local, valid, remote)
        assertEquals(local.copy(appType = AppType.GAME, description = remote.description), merged.draft)
        assertTrue(merged.conflicts.isEmpty())
    }
    @Test fun legacyGameTypeRepairAfterBaselineWasAlreadyAdvanced() {
        val remote = valid.copy(appType = AppType.GAME)
        val local = valid.copy(scenarioJson = "12 recorded positions")
        val repaired = mergeOwnedDraft(local, remote, remote, repairLegacyGameType = true)
        assertEquals(local.copy(appType = AppType.GAME), repaired.draft)
        assertTrue(repaired.conflicts.isEmpty())
        assertEquals(local, mergeOwnedDraft(local, remote, remote).draft)
    }
    @Test fun migratedGameRecordingCanBeSavedWithoutExpectedResult() {
        val root = org.json.JSONObject(ScenarioCodec.starter(valid.packageName))
        val steps = org.json.JSONArray()
        repeat(12) { index ->
            steps.put(SmartScenarioSteps.replacePosition(
                SmartScenarioSteps.newStep(SmartScenarioSteps.TAP_POSITION),
                (index + 1) / 13.0, .5))
        }
        root.put("steps", steps)
        val local = valid.copy(scenarioJson = root.toString())
        val remote = valid.copy(appType = AppType.GAME)
        val migrated = mergeOwnedDraft(local, remote, remote, repairLegacyGameType = true).draft
        assertEquals(local.scenarioJson, migrated.scenarioJson)
        val edited = ScenarioCodec.prepareEditedCase(
            org.json.JSONObject(migrated.scenarioJson), migrated.packageName, migrated.appType)
        val spec = ScenarioCodec.parseAll(edited, migrated.packageName).single()
        assertEquals(12, spec.steps.size)
        assertTrue(spec.requiresTesterVerdict)
        assertTrue(spec.gamePlayback)
        assertTrue(migrated.copy(scenarioJson = edited).validateForPublish().isEmpty())
    }
    @Test fun legacyGameWithoutBaselineKeepsLocalContent() {
        val local = valid.copy(scenarioJson = "recorded positions")
        val remote = valid.copy(appType = AppType.GAME, scenarioJson = "cloud cases")
        val merged = mergeOwnedDraft(local, null, remote, repairLegacyGameType = true)
        assertEquals(local.copy(appType = AppType.GAME), merged.draft)
        assertEquals(setOf("scenarioJson"), merged.conflicts)
    }
    @Test fun simultaneousScenarioEditsKeepLocalAndPersistConflictAcrossRefresh() {
        val local = valid.copy(scenarioJson = "local cases")
        val remote = valid.copy(scenarioJson = "cloud cases")
        val merged = mergeOwnedDraft(local, valid, remote)
        assertEquals(local, merged.draft)
        assertEquals(setOf("scenarioJson"), merged.conflicts)
        val repeated = mergeOwnedDraft(merged.draft, remote, remote, merged.conflicts)
        assertEquals(merged, repeated)
        assertTrue(mergeOwnedDraft(remote, remote, remote, merged.conflicts).conflicts.isEmpty())
    }
    @Test fun intentionalLocalTypeEditIsPreservedWithoutLegacyRepair() {
        val remote = valid.copy(appType = AppType.GAME)
        assertEquals(valid, mergeOwnedDraft(valid, remote, remote).draft)
        val local = valid.copy(appType = AppType.GAME)
        assertEquals(local, mergeOwnedDraft(local, valid, valid, repairLegacyGameType = true).draft)
    }
    @Test fun independentMetadataChangesMergeAndSameFieldConflictKeepsLocal() {
        val local = valid.copy(description = "local")
        val remote = valid.copy(description = "remote", appName = "Updated")
        val result = mergeOwnedDraft(local, valid, remote)
        assertEquals(local.copy(appName = "Updated"), result.draft)
        assertEquals(setOf("description"), result.conflicts)
    }
    @Test fun publishedAppRestoresAllEditableFields() {
        val app = PublishedApp(valid.packageName, valid.appName, valid.description, "uid", "Owner",
            valid.googleGroupUrl, valid.optInUrl, valid.playStoreUrl, "case json", "draft")
        assertEquals(valid.copy(scenarioJson = "case json"), app.toDraft())
    }
    @Test fun templateDeleteRequiresUnpublishedStatus() {
        assertTrue(TemplateDeletionPolicy.canDelete(null))
        assertTrue(TemplateDeletionPolicy.canDelete("draft"))
        assertFalse(TemplateDeletionPolicy.canDelete("published"))
        assertFalse(TemplateDeletionPolicy.canDelete("archived"))
    }
    @Test fun deletionSelectsOnlyRemainingTemplateOrEmpty() {
        val other = valid.copy(packageName = "com.example.other")
        assertEquals(other.packageName, TemplateDeletionPolicy.nextSelection(valid.packageName, valid.packageName, listOf(other)))
        assertEquals("", TemplateDeletionPolicy.nextSelection(valid.packageName, valid.packageName, emptyList()))
        assertEquals(other.packageName, TemplateDeletionPolicy.nextSelection(other.packageName, valid.packageName, listOf(other)))
    }
    @Test fun archivedListingDoesNotEraseNewLocalOnlyDraft() {
        assertFalse(TemplateDeletionPolicy.removeArchivedLocalCopy(null, false))
        assertTrue(TemplateDeletionPolicy.removeArchivedLocalCopy("draft", true))
        assertTrue(TemplateDeletionPolicy.removeArchivedLocalCopy("published", true))
        assertTrue(TemplateDeletionPolicy.removeArchivedLocalCopy(null, true))
    }
    @Test fun sharedCaseRowsAreGroupedIntoTesterRuns() {
        val summary = QaTodaySummary.fromCases(listOf(
            QaPreviewCase("a","1","PASS"), QaPreviewCase("a","1","FAIL"),
            QaPreviewCase("b","1","PASS"), QaPreviewCase("b","1","PASS"),
            QaPreviewCase("a","2","INCOMPLETE")))
        assertEquals(QaTodaySummary(1,1,1), summary)
        assertEquals(3, summary.total)
        assertEquals(0, QaTodaySummary.fromCases(emptyList()).total)
    }
}
