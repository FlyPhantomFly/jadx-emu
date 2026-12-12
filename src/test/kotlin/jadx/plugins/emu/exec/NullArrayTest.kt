package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** An array access on null throws NullPointerException, as ART does, and the app's handler runs. */
class NullArrayTest {
    private val source = TestDex.assemble(cls("LN;", staticMethod("aget()I", 3, """
            const/4 v0, 0
            const/4 v1, 0
            :try_start
            aget v2, v0, v1
            :try_end
            .catch Ljava/lang/NullPointerException; {:try_start .. :try_end} :npe
            const/4 v2, 1
            return v2
            :npe
            const/4 v2, 2
            return v2
        """) + staticMethod("aput()I", 3, """
            const/4 v0, 0
            const/4 v1, 0
            :try_start
            aput v1, v0, v1
            :try_end
            .catch Ljava/lang/NullPointerException; {:try_start .. :try_end} :npe
            const/4 v2, 1
            return v2
            :npe
            const/4 v2, 2
            return v2
        """) + staticMethod("alen()I", 3, """
            const/4 v0, 0
            :try_start
            array-length v2, v0
            :try_end
            .catch Ljava/lang/NullPointerException; {:try_start .. :try_end} :npe
            const/4 v2, 1
            return v2
            :npe
            const/4 v2, 2
            return v2
        """)))

    private fun run(id: String, vararg args: Any?) = TestDex.context(source).newVm().invoke(TestDex.method(source, "LN;", id), args.toList())

    @Test fun agetOnNullThrows() = assertEquals(2, run("aget()I"))
    @Test fun aputOnNullThrows() = assertEquals(2, run("aput()I"))
    @Test fun arrayLengthOnNullThrows() = assertEquals(2, run("alen()I"))
}
