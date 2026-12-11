package jadx.plugins.emu.exec.input

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Split-dex loading must match Android - `classes.dex`, `classes2.dex`, ... in NUMERIC order
 * and the first definition of a class wins. Before, the zip entry order applied and the last
 * duplicate won (classes10.dex could also sort before classes2.dex lexicographically).
 */
class SplitDexOrderTest {
    private fun dexWith(value: Int): ByteArray =
        TestDex.assembleFile(cls("LC;", staticMethod("f()I", 1, """
            const/16 v0, $value
            return v0
        """))).readBytes()

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File {
        val f = Files.createTempFile("splitdex", ".zip").toFile().apply { deleteOnExit() }
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
        return f
    }

    @Test
    fun duplicateAcrossDexesFirstWins() {
        val zip = zipOf("classes.dex" to dexWith(1), "classes2.dex" to dexWith(2))
        val src = DexInputSource.load(zip)
        assertEquals(1, TestDex.run(src, "LC;", "f()I"), "classes.dex's definition must win")
    }

    @Test
    fun numericOrderNotLexicographic() {
        // written in this order; classes10 must not beat classes2
        val zip = zipOf("classes2.dex" to dexWith(2), "classes10.dex" to dexWith(10))
        val src = DexInputSource.load(zip)
        assertEquals(2, TestDex.run(src, "LC;", "f()I"), "classes2.dex sorts before classes10.dex")
    }
}
