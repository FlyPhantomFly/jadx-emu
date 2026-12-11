package jadx.plugins.emu.exec

import jadx.api.plugins.input.insns.Opcode
import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * `if-eqz`/`if-nez` on a reference register compare against null, as on ART. A boxed Integer 0 is a real
 * object: once its register is marked as a reference (a call result, an `aget-object`), the branch must take
 * the non-null side. Only the unmarked literal zero is the null encoding.
 */
class MarkedReferenceBranchTest {
    private val source = TestDex.assemble(
        cls("LApp;", """
        .method public static boxedZeroFromCall()I
            .registers 2
            const/4 v0, 0
            invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v0
            if-nez v0, :nonnull
            const/4 v1, 0
            return v1
            :nonnull
            const/4 v1, 1
            return v1
        .end method

        .method public static boxedZeroFromArray()I
            .registers 4
            const/4 v0, 1
            new-array v0, v0, [Ljava/lang/Object;
            const/4 v1, 0
            invoke-static {v1}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v2
            aput-object v2, v0, v1
            aget-object v2, v0, v1
            if-eqz v2, :isnull
            const/4 v3, 1
            return v3
            :isnull
            const/4 v3, 0
            return v3
        .end method

        .method public static literalNull()I
            .registers 2
            const/4 v0, 0
            if-nez v0, :nonnull
            const/4 v1, 1
            return v1
            :nonnull
            const/4 v1, 0
            return v1
        .end method
        """),
    )

    private fun run(name: String): Any? {
        val vm = EngineContext(source, ExecLimits()).newVm(ExecLimits())
        return vm.invoke(source.method("LApp;", "$name()I")!!)
    }

    @Test fun aBoxedZeroReturnedByACallIsNotNull() = assertEquals(1, run("boxedZeroFromCall"))

    @Test fun aBoxedZeroLoadedFromAnArrayIsNotNull() = assertEquals(1, run("boxedZeroFromArray"))

    @Test fun theLiteralZeroIsStillNull() = assertEquals(1, run("literalNull"))

    @Test fun theAbstractBranchAgrees() {
        // the abstract step decides the same branch for a marked boxed zero
        val m = source.method("LApp;", "boxedZeroFromCall()I")!!
        val vm = EngineContext(source, ExecLimits()).newVm(ExecLimits())
        val interp = Interpreter(vm)
        val frame = Frame(m.registersCount)
        frame.set(0, 0); frame.markRef(0)
        val ifIdx = m.insns.indexOfFirst { it.opcode == Opcode.IF_NEZ }
        val res = interp.absStep(m, m.insns[ifIdx], frame, ifIdx)
        assertEquals(listOf(m.insns[ifIdx].target), res.successors.toList())
    }
}
