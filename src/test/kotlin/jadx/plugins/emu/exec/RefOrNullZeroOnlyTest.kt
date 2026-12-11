package jadx.plugins.emu.exec

import jadx.api.plugins.input.insns.Opcode
import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * The null encoding is the literal zero only. The verifier lets no other int stand in a reference slot, so a nonzero
 * Integer there is a real boxed object whose register lost its mark; reading it as null invents a null.
 */
class RefOrNullZeroOnlyTest {
    private val source = TestDex.assemble(
        cls("LApp;", """
        .field public static s:Ljava/lang/Object;
        .method public static put(Ljava/lang/Object;)V
            .registers 1
            sput-object p0, LApp;->s:Ljava/lang/Object;
            return-void
        .end method
        """),
    )

    private fun storedBy(value: Int): Any? {
        val m = source.method("LApp;", "put(Ljava/lang/Object;)V")!!
        val vm = EngineContext(source, ExecLimits()).newVm(ExecLimits())
        var stored: Any? = "untouched"
        val heap = object : AbsHeap {
            override fun newInstance(site: String, type: String): Any? = null
            override fun iget(obj: Any?, key: String, type: String): Any? = null
            override fun iput(obj: Any?, key: String, v: Any?) {}
            override fun sget(declClass: String, key: String, type: String): Any? = null
            override fun sput(declClass: String, key: String, v: Any?) { stored = v }
        }
        val frame = Frame(m.registersCount)
        frame.set(0, value)                       // unmarked: a value whose producer did not mark it
        val i = m.insns.indexOfFirst { it.opcode == Opcode.SPUT }
        Interpreter(vm).absStep(m, m.insns[i], frame, i, null, heap)
        return stored
    }

    @Test fun anUnmarkedZeroIsNull() = assertNull(storedBy(0))

    @Test fun anUnmarkedNonzeroIntegerStaysTheObject() = assertEquals(5, storedBy(5))
}
