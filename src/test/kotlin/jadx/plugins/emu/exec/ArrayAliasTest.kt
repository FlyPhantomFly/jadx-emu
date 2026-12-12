package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/** A store at an unknown index makes the array's elements unknown wherever the array is held, not only in the frame. */
class ArrayAliasTest {
    private val source = TestDex.assemble(cls("LN;", staticMethod("unknownIndexAlias(I)I", 4, """
            const/4 v0, 2
            new-array v0, v0, [I
            sput-object v0, LN;->held:[I
            const/4 v2, 5
            aput v2, v0, p0
            sget-object v1, LN;->held:[I
            const/4 v3, 0
            aget v2, v1, v3
            return v2
        """) + "\n.field public static held:[I\n"))

    @Test fun aStoreAtAnUnknownIndexReachesEveryAlias() {
        val r = TestDex.context(source).newVm().invoke(TestDex.method(source, "LN;", "unknownIndexAlias(I)I"), listOf(UnknownVal("I")))
        assertInstanceOf(UnknownVal::class.java, r, "got $r")
    }
}
