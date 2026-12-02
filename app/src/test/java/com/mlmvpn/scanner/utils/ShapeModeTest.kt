package com.mlmvpn.scanner.utils

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapeModeTest {

    @Test
    fun poolEntriesAreWellFormed() {
        assertTrue(ShapeMode.POOL_SIZE >= 8)
        (0 until ShapeMode.POOL_SIZE).forEach { seed ->
            val p = ShapeMode.params(seed)
            assertTrue(p.packets.isNotEmpty())
            assertTrue(p.lengths.isNotEmpty())
            assertTrue(p.delays.isNotEmpty())
        }
    }

    @Test
    fun paramsAreStableForASeedAndMoveWithIt() {
        assertEquals(ShapeMode.params(42), ShapeMode.params(42))
        assertNotEquals(ShapeMode.params(0), ShapeMode.params(1))
        // the pool wraps: a seed one full cycle later lands on the same shape
        assertEquals(ShapeMode.params(0), ShapeMode.params(ShapeMode.POOL_SIZE))
    }

    @Test
    fun rotatedAddsTheAttemptNumber() {
        assertEquals(ShapeMode.params(7), ShapeMode.rotated(7, 0))
        assertEquals(ShapeMode.params(7 + 3), ShapeMode.rotated(7, 3))
    }

    @Test
    fun fragmentForReturnsTheBaseWhenDisabled() {
        val base = JSONObject().put("type", "fragment").put("settings", JSONObject().put("packets", "tlshello"))
        assertSame(base, ShapeMode.fragmentFor(base, enabled = false))
        assertSame(base, ShapeMode.fragmentFor(base, enabled = false, sessionSeed = 5, rotation = 2))
    }

    @Test
    fun fragmentForReplacesThePatternButKeepsTheTypeWhenEnabled() {
        val base = JSONObject()
            .put("type", "fragment")
            .put("settings", JSONObject().put("packets", "tlshello").put("lengths", org.json.JSONArray(listOf("1"))).put("delays", org.json.JSONArray(listOf("0"))))
        val out = ShapeMode.fragmentFor(base, enabled = true, sessionSeed = 3)
        assertEquals("fragment", out.optString("type"))
        val settings = out.getJSONObject("settings")
        val expected = ShapeMode.params(3)
        assertEquals(expected.packets, settings.getString("packets"))
        assertEquals(expected.lengths.size, settings.getJSONArray("lengths").length())
        assertEquals(expected.delays.size, settings.getJSONArray("delays").length())
        // the base object is not mutated
        assertEquals("tlshello", base.getJSONObject("settings").getString("packets"))
    }

    @Test
    fun fragmentForKeepsACustomType() {
        val base = JSONObject().put("type", "weird").put("settings", JSONObject())
        assertEquals("weird", ShapeMode.fragmentFor(base, enabled = true, sessionSeed = 1).optString("type"))
    }

    @Test
    fun differentSessionsGetDifferentShapes() {
        val base = JSONObject().put("type", "fragment").put("settings", JSONObject())
        val a = ShapeMode.fragmentFor(base, enabled = true, sessionSeed = 0).toString()
        val b = ShapeMode.fragmentFor(base, enabled = true, sessionSeed = 1).toString()
        assertNotEquals(a, b)
    }

    @Test
    fun describeJoinsTheThreeParts() {
        val p = ShapeMode.Params("tlshello", listOf("0", "104"), listOf("10"))
        assertEquals("tlshello · 0,104 · 10", ShapeMode.describe(p))
    }
}
