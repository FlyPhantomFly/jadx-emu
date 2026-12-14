package jadx.plugins.emu.exec.input

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A bundle (`.apks`, `.xapk`, `.apkm`) is a zip of apks. Its code is the dex of the base apk, then of the splits
 * that carry any: the base wins on a duplicate class, as on a device, and a split with no dex adds nothing.
 */
class BundleInputTest {
    private fun dexOf(vararg classes: String): ByteArray = TestDex.assembleFile(*classes).readBytes()

    private fun f(cls: String, value: Int) = cls(cls, staticMethod("f()I", 1, "const/16 v0, $value\nreturn v0"))

    private fun zipBytes(vararg entries: Pair<String, ByteArray>): ByteArray {
        val o = ByteArrayOutputStream()
        ZipOutputStream(o).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return o.toByteArray()
    }

    private fun bundle(ext: String, vararg entries: Pair<String, ByteArray>): File =
        Files.createTempFile("bundle", ext).toFile().apply { deleteOnExit(); writeBytes(zipBytes(*entries)) }

    private val base = zipBytes("classes.dex" to dexOf(f("LC;", 1), f("LB;", 2)))
    private val feature = zipBytes("classes.dex" to dexOf(f("LC;", 9), f("LF;", 3)))
    private val config = zipBytes("lib/arm64-v8a/libx.so" to ByteArray(4), "AndroidManifest.xml" to ByteArray(4))

    @Test fun anApksBundleLoadsItsBaseAndItsSplitsWithCode() {
        // entry order puts the splits first on purpose
        val src = DexInputSource.load(bundle(".apks", "split_config.arm64_v8a.apk" to config, "split_feature.apk" to feature, "base.apk" to base))
        assertEquals(2, TestDex.run(src, "LB;", "f()I"))
        assertEquals(3, TestDex.run(src, "LF;", "f()I"), "a split with code is loaded")
        assertEquals(1, TestDex.run(src, "LC;", "f()I"), "the base apk wins a duplicate class")
    }

    @Test fun otherBundleExtensionsAreReadTheSame() {
        val src = DexInputSource.load(bundle(".xapk", "base.apk" to base, "manifest.json" to ByteArray(2)))
        assertEquals(2, TestDex.run(src, "LB;", "f()I"))
    }

    @Test fun aBundleWithNoDexLoadsNothingAndAPlainApkIsUnchanged() {
        val empty = DexInputSource.load(bundle(".apks", "split_config.arm64_v8a.apk" to config))
        assertNull(empty.method("LB;", "f()I"))
        val plain = DexInputSource.load(bundle(".apk", "classes.dex" to dexOf(f("LB;", 2)), "inner.apk" to feature))
        assertNotNull(plain.method("LB;", "f()I"))
        assertNull(plain.method("LF;", "f()I"), "a zip that has its own classes.dex is not unpacked further")
    }
}
