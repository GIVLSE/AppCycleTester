package com.sequmio.givlse.data

import org.junit.Assert.*
import org.junit.Test

class QaRosterPolicyTest {
    @Test fun externalRosterExcludesOwnerAndDeduplicatesAccounts() {
        assertEquals(listOf("a","b","c"), QaRosterPolicy.externalIds("owner",
            listOf("a","owner","a","","b","c")))
    }
    @Test fun namesPreferSharedDisplayNameThenPublishedName() {
        assertEquals("Alice", QaRosterPolicy.displayName("Alice", "Publisher", 1))
        assertEquals("Publisher", QaRosterPolicy.displayName("", "Publisher", 1))
        assertEquals("QA tester 2", QaRosterPolicy.displayName("", null, 2))
    }

    @Test fun externalCountSubtractsLegacyOwnerMemberships() {
        assertEquals(3L, QaRosterPolicy.externalCount(4L,1L))
        assertEquals(4L, QaRosterPolicy.externalCount(4L,0L))
        assertEquals(0L, QaRosterPolicy.externalCount(0L,1L))
    }
}
