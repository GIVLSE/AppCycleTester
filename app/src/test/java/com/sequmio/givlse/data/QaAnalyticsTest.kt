package com.sequmio.givlse.data

import org.junit.Assert.*
import org.junit.Test

class QaAnalyticsTest {
    private fun row(id: String, status: String, run: String = "run", tester: String = "qa",
        step: List<QaStep> = emptyList()) = QaRun(id,"pkg",status,"1","Phone",33,"SMOKE","Case","1",1000L,tester,step,run)
    @Test fun sessionsAreNotCaseExecutions() {
        val rows = listOf(row("a","PASS"),row("b","FAIL"),row("c","PASS",tester="other"))
        assertEquals(2, QaAnalytics.sessions(rows).size)
        assertEquals(1, QaAnalytics.sessions(rows).count { it.status == "FAIL" })
    }
    @Test fun passRateExcludesIncomplete() {
        assertEquals(50.0, QaAnalytics.rate(listOf(row("a","PASS"),row("b","FAIL"),row("c","INCOMPLETE")))!!,0.01)
        assertNull(QaAnalytics.rate(listOf(row("a","STOPPED"))))
    }
    @Test fun coverageUsesVersion() {
        val rows = listOf(row("a","PASS"))
        assertEquals(1 to 2, QaAnalytics.coverage(rows, listOf(QaCaseKey("SMOKE","Case","1"),QaCaseKey("SMOKE","Case","2"))))
    }
    @Test fun revisionsAreGroupedByStableIdentityAndDefaultToPublished() {
        val id = ScenarioCodec.newCaseId()
        val rows = listOf(row("a","PASS").copy(caseId = id), row("b","FAIL").copy(caseId = id, scenario = "Renamed", versions = "2"))
        val published = QaCaseKey("SMOKE", "Renamed", "3", id)
        val group = QaAnalytics.caseGroups(rows, listOf(published)).single()
        assertEquals(listOf("3", "2", "1"), group.revisions.map { it.version })
        assertEquals(published, group.published)
        assertEquals("Renamed", group.title)
        assertEquals(0 to 1, QaAnalytics.coverage(rows, listOf(published)))
    }
    @Test fun legacyReportsConnectToMigratedCaseButNotUnrelatedNewCase() {
        val rows = listOf(row("a", "PASS"))
        val migrated = QaCaseKey("FEATURE", "Renamed", "2", ScenarioCodec.legacyCaseId("SMOKE", "Case"))
        assertEquals(1, QaAnalytics.caseGroups(rows, listOf(migrated)).size)
        val unrelated = QaCaseKey("SMOKE", "Case", "1", ScenarioCodec.newCaseId())
        assertEquals(2, QaAnalytics.caseGroups(rows, listOf(unrelated)).size)
        assertEquals(0 to 1, QaAnalytics.coverage(rows, listOf(unrelated)))
    }
    @Test fun groupedFailureCountsCasesNotRepeatedStepRows() {
        val step = QaStep(4,"ASSERT_EXISTS","FAIL",5L,"missing","Case")
        assertEquals(2, QaAnalytics.failures(listOf(row("a","FAIL",step=listOf(step,step)),row("b","FAIL",step=listOf(step)))).single().second.size)
    }
    @Test fun csvEscapesFormulaAndJsonKeepsDetails() {
        val rows = listOf(row("a","FAIL",step=listOf(QaStep(1,"CLICK","FAIL",2L,"=formula","Case"))))
        assertTrue(QaAnalytics.export(rows,true).contains("'=formula"))
        assertTrue(QaAnalytics.export(rows,false).contains("=formula"))
    }
    @Test fun mixedNeedsComparableConfiguration() {
        assertTrue(QaAnalytics.mixed(listOf(row("a","PASS"),row("b","FAIL"))))
        assertFalse(QaAnalytics.mixed(listOf(row("a","PASS"),row("b","FAIL").copy(androidApi=36))))
    }
}
