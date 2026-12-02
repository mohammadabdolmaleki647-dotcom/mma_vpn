package com.mlmvpn.scanner.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogcatTest {
    @Test fun filtersWriterAndClassifiesErrors() {
        val numeric = "11-25 13:24:35.456 10123  1234  5678 E MyVpnService: start failed"
        val named = "11-25 13:24:35.456 u0_a5  1234  5678 F libc: Fatal signal"
        assertTrue(AppLogcat.belongsToUid(numeric, 10123))
        assertTrue(AppLogcat.isError(numeric))
        assertTrue(AppLogcat.belongsToUid(named, 10005))
        assertTrue(AppLogcat.isError(named))
        assertFalse(AppLogcat.belongsToUid(numeric, 1012))
        assertFalse(AppLogcat.belongsToUid(named, 10006))
        assertFalse(AppLogcat.belongsToUid("11-25 13:24:35.456  1234  5678 E tag: no uid", 10005))
        assertFalse(AppLogcat.isError("11-25 13:24:35.456 10123 1234 5678 W tag: retry"))
    }
}
