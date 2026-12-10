package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.run
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.model.DalvikInsn
import jadx.api.plugins.input.insns.Opcode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * E3: the 0.4.4 null encoding missed several consumers. Each test exercises one gap and fails
 * before its fix: `sput-object` (a), call arguments (b), host-call arguments (c), a self-move
 * (d), a forked frame (e) and the fused result register of jar/class input (f).
 */
class E3NullEncodingGapsTest {
    private val source = TestDex.assemble(
        cls("LApp;", """
        .field public static s:Ljava/lang/Object;

        .method public static id(Ljava/lang/Object;)Ljava/lang/Object;
            .registers 1
            return-object p0
        .end method

        .method public static sputObject()Ljava/lang/Object;
            .registers 2
            const/4 v0, 0
            sput-object v0, LApp;->s:Ljava/lang/Object;
            sget-object v0, LApp;->s:Ljava/lang/Object;
            return-object v0
        .end method

        .method public static argument()Ljava/lang/String;
            .registers 3
            const/4 v0, 0
            invoke-static {v0}, LApp;->id(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            :try_start
            check-cast v0, Ljava/lang/String;
            return-object v0
            :try_end
            .catch Ljava/lang/Throwable; {:try_start .. :try_end} :h
            :h
            move-exception v0
            const-string v0, "caught"
            return-object v0
        .end method

        .method public static hostArgument()Ljava/lang/String;
            .registers 2
            const/4 v0, 0
            invoke-static {v0}, Ljava/lang/String;->valueOf(Ljava/lang/Object;)Ljava/lang/String;
            move-result-object v0
            return-object v0
        .end method

        .method public static selfMove()I
            .registers 2
            const/4 v0, 7
            invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v0
            move-object v0, v0
            invoke-virtual {v0}, Ljava/lang/Integer;->intValue()I
            move-result v0
            return v0
        .end method
    """),
    )

    @Test
    fun e3aSputObjectStoresTheNullEncodingAsNull() {
        assertNull(run(source, "LApp;", "sputObject()Ljava/lang/Object;"))
    }

    @Test
    fun e3bCallArgumentIsTheNullEncoding() {
        assertNull(run(source, "LApp;", "argument()Ljava/lang/String;"))
    }

    @Test
    fun e3cHostCallArgumentIsTheNullEncoding() {
        assertEquals("null", run(source, "LApp;", "hostArgument()Ljava/lang/String;"))
    }

    @Test
    fun e3dSelfMoveKeepsTheProvenance() {
        assertEquals(7, run(source, "LApp;", "selfMove()I"))
    }

    @Test
    fun e3eFrameCopyKeepsTheProvenance() {
        val f = Frame(4)
        f.set(1, 7)
        f.markRef(1)
        f.result = "r"
        f.resultType = "Ljava/lang/String;"
        val c = f.copy()
        assertTrue(c.isRef(1), "the copy must keep the reference bit")
        assertEquals(7, c.get(1))
        assertEquals("Ljava/lang/String;", c.resultType)
    }

    @Test
    fun e3fFusedResultRegisterIsMarkedAsAReference() {
        val f = Frame(2)
        f.result = "x"
        f.resultType = "Ljava/lang/String;"
        val insn = DalvikInsn(Opcode.MOVE_RESULT, 0, IntArray(0), 0L, -1, null, null, resultReg = 0)
        Interpreter(TestDex.vm(source)).applyResultReg(insn, f)
        assertTrue(f.isRef(0), "a fused reference result must be marked like MOVE_RESULT")
        assertEquals("x", f.get(0))
    }
}
