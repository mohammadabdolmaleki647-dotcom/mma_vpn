package com.mlmvpn.scanner.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * The phone's half of an app patch, against a patch made by tools/store/apkpatch.py from two small
 * zips: the rebuilt file must be the new one byte for byte, and a patch for anything else must be
 * refused instead of producing an APK.
 */
class ApkPatchTest {

    private fun res(name: String): File {
        val f = File.createTempFile("apkpatch", name)
        f.deleteOnExit()
        javaClass.classLoader!!.getResourceAsStream("store/$name")!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }

    private val newSha = "0f9c8b44f55c4b5f5cae4aaae3279b42800f824a01b3f306bbc0d4c3122f0b05"

    @Test
    fun rebuildsTheNewApkExactly() {
        val out = File.createTempFile("rebuilt", ".apk").apply { deleteOnExit() }
        ApkPatch.apply(res("old.bin"), res("new.mmapatch"), out, newSha)
        assertArrayEquals(res("new.bin").readBytes(), out.readBytes())
    }

    @Test
    fun refusesAPatchForAnotherInstalledApk() {
        val out = File.createTempFile("rebuilt", ".apk").apply { deleteOnExit() }
        try {
            ApkPatch.apply(res("new.bin"), res("new.mmapatch"), out, newSha)
            fail("applied to the wrong APK")
        } catch (e: ApkPatch.BadPatch) {
            assertTrue(out.length() == 0L)
        }
    }

    @Test
    fun refusesAPatchForAnotherVersion() {
        val out = File.createTempFile("rebuilt", ".apk").apply { deleteOnExit() }
        try {
            ApkPatch.apply(res("old.bin"), res("new.mmapatch"), out, "00".repeat(32))
            fail("accepted a patch for another version")
        } catch (_: ApkPatch.BadPatch) {
        }
    }
}
