package com.sequmio.givlse.data

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CloudReadCacheTest {
    @Test fun isolatesAccountsAndExpires() {
        var now = 0L
        val cache = BoundedCloudReadCache({ now }, ttlMs = 100L)
        cache.put("alice","memberships","a",cache.token())
        assertEquals("a", cache.get<String>("alice","memberships"))
        assertNull(cache.get<String>("bob","memberships"))
        now = 100L
        assertNull(cache.get<String>("alice","memberships"))
    }

    @Test fun invalidationRejectsInFlightResponse() {
        val cache = BoundedCloudReadCache({ 0L })
        val token = cache.token()
        cache.put("alice","catalog:","old",token)
        cache.invalidate("alice")
        cache.put("alice","catalog:","stale",token)
        assertNull(cache.get<String>("alice","catalog:"))
        cache.put("alice","catalog:","new",cache.token())
        assertEquals("new",cache.get<String>("alice","catalog:"))
        cache.invalidateAll()
        assertNull(cache.get<String>("alice","catalog:"))
    }

    @Test fun boundsLargeReportPages() {
        val cache = BoundedCloudReadCache({ 0L })
        for (i in 1..3) cache.put("alice","dashboard:$i",i,cache.token())
        assertNull(cache.get<Int>("alice","dashboard:1"))
        assertEquals(2,cache.get<Int>("alice","dashboard:2"))
        assertEquals(3,cache.get<Int>("alice","dashboard:3"))
    }

    @Test fun onlyUnacknowledgedProgressNeedsTransaction() {
        val today = LocalDate.parse("2026-12-01")
        val first = today.minusDays(1).toString()
        val second = today.toString()
        assertFalse(QaProgressPolicy.needsPush(today,setOf(first),setOf(first)))
        assertTrue(QaProgressPolicy.needsPush(today,setOf(first,second),setOf(first)))
        assertTrue(QaProgressPolicy.needsPush(today,setOf(first),emptySet()))
        assertTrue(QaProgressPolicy.needsPush(today,setOf(first),setOf(first,today.minusDays(90).toString())))
        assertFalse(QaProgressPolicy.needsPush(today,emptySet(),emptySet()))
    }
}
