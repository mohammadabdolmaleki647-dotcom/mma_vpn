package com.mlmvpn.scanner.engines.configs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UntestedPolicyTest {
    @Test fun onlyNeverTestedEntriesAreEligible() {
        assertTrue(UntestedPolicy.eligible(0, 0L))
        assertFalse(UntestedPolicy.eligible(87, 123L))
        assertFalse(UntestedPolicy.eligible(-1, 123L))
        assertFalse(UntestedPolicy.eligible(0, 123L))
        assertFalse(UntestedPolicy.eligible(87, 0L))
    }
}
