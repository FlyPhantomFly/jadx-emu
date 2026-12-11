package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A patch layer that replaces one method leaves the rest of the class visible: lookup and enumeration agree. */
class LayeredPatchTest {
    private val patch = TestDex.assemble(cls("LA;", staticMethod("f()I", 1, "const/4 v0, 1\nreturn v0")))
    private val base = TestDex.assemble(
        cls("LA;", staticMethod("f()I", 1, "const/4 v0, 2\nreturn v0") + staticMethod("g()I", 1, "const/4 v0, 3\nreturn v0")),
        cls("LB;", staticMethod("h()I", 1, "const/4 v0, 4\nreturn v0")),
    )
    private val layered = patch + base

    @Test fun enumerationListsWhatLookupFinds() {
        assertEquals(patch.method("LA;", "f()I"), layered.method("LA;", "f()I"), "the patch wins")
        assertEquals(base.method("LA;", "g()I"), layered.method("LA;", "g()I"), "the rest comes from behind")
        val of = layered.methodsOf("LA;")
        assertEquals(setOf("f()I", "g()I"), of.map { it.ref.shortId }.toSet())
        assertEquals(patch.method("LA;", "f()I"), of.first { it.ref.shortId == "f()I" })
        assertEquals(listOf(base.method("LA;", "g()I")), layered.methodsByName("LA;", "g"))
        assertEquals(3, layered.allMethods().size)
    }
}
