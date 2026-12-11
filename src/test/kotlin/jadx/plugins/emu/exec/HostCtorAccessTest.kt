package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/** App code reaches public (and, through super, protected) host constructors only; a private one is refused by that rule, whatever the host JVM allows. */
class HostCtorAccessTest {
    private val source = TestDex.assemble(cls("LH;", staticMethod("priv()Ljava/lang/Object;", 1, """
            new-instance v0, Ljava/lang/Math;
            invoke-direct {v0}, Ljava/lang/Math;-><init>()V
            return-object v0
        """) + staticMethod("pub()Ljava/lang/Object;", 2, """
            new-instance v0, Ljava/lang/StringBuilder;
            const-string v1, "ok"
            invoke-direct {v0, v1}, Ljava/lang/StringBuilder;-><init>(Ljava/lang/String;)V
            invoke-virtual {v0}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;
            move-result-object v0
            return-object v0
        """)))

    @Test fun aPrivateHostConstructorIsRefusedByTheAccessRule() {
        val ctx = TestDex.context(source)
        val got = ArrayList<Diagnostic>()
        ctx.diagnostics.add(DiagnosticSink { got.add(it) })
        val r = ctx.newVm().invoke(TestDex.method(source, "LH;", "priv()Ljava/lang/Object;"))
        assertInstanceOf(UnknownVal::class.java, r, "got $r")
        // refused because app code cannot reach it, not because the host JVM happens to block setAccessible
        val d = got.single { it.ref.name == "<init>" }
        assertEquals(Diagnostic.Kind.HOST_NOT_FOUND, d.kind, d.toString())
    }

    @Test fun aPublicHostConstructorRuns() {
        assertEquals("ok", TestDex.context(source).newVm().invoke(TestDex.method(source, "LH;", "pub()Ljava/lang/Object;")))
    }
}
