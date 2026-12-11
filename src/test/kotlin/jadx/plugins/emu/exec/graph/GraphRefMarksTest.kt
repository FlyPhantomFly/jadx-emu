package jadx.plugins.emu.exec.graph

import jadx.api.plugins.input.insns.Opcode
import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/** The abstract analyses keep reference marks across states, as the concrete interpreter does. */
class GraphRefMarksTest {
    private val c = "LG;"
    private val source = TestDex.assemble(cls(c, staticMethod("boxedZeroBranch()I", 2, """
            const/4 v0, 0
            invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v0
            if-eqz v0, :isnull
            const/4 v1, 1
            return v1
            :isnull
            const/4 v1, 2
            return v1
        """) + staticMethod("merge(Z)Ljava/lang/Object;", 2, """
            if-eqz p0, :lit
            const/4 v0, 0
            invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v0
            goto :join
            :lit
            const/4 v0, 0
            :join
            return-object v0
        """) + staticMethod("alloc()Ljava/lang/Object;", 1, """
            new-instance v0, LG;
            invoke-direct {v0}, LG;-><init>()V
            return-object v0
        """) + """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        """))

    @Test fun preciseTraceKeepsTheMarkOfABoxedZero() {
        val m = TestDex.method(source, c, "boxedZeroBranch()I")
        val facts = PreciseTrace(TestDex.context(source).newVm()).trace(m)
        val branch = m.insns.first { it.opcode == Opcode.IF_EQZ }
        val fall = m.insns[m.insns.indexOf(branch) + 1].offset
        // a boxed Integer 0 is an object, so if-eqz falls through; with the mark dropped it read as null
        assertEquals(setOf(fall), facts.takenTargets[branch.offset])
    }

    @Test fun dataflowJoinOfABoxedZeroAndNullIsUnknown() {
        val m = TestDex.method(source, c, "merge(Z)Ljava/lang/Object;")
        val res = Dataflow(TestDex.context(source).newVm()).analyze(m)
        assertInstanceOf(UnknownVal::class.java, res.returnValue, "joined ${res.returnValue}")
    }
}
