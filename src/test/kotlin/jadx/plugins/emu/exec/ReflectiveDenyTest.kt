package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.policy.SignatureSet
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The host policy holds through reflection: Method.invoke, Constructor.newInstance and Field.get reach no denied member. */
class ReflectiveDenyTest {
    private val source = TestDex.assemble(cls("LR;", staticMethod("viaMethod()Ljava/lang/Object;", 4, """
            const-string v0, "java.lang.String"
            invoke-static {v0}, Ljava/lang/Class;->forName(Ljava/lang/String;)Ljava/lang/Class;
            move-result-object v0
            const-string v1, "toUpperCase"
            const/4 v2, 0
            new-array v2, v2, [Ljava/lang/Class;
            invoke-virtual {v0, v1, v2}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
            move-result-object v0
            const-string v1, "abc"
            const/4 v2, 0
            new-array v2, v2, [Ljava/lang/Object;
            invoke-virtual {v0, v1, v2}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """) + staticMethod("viaCtor()Ljava/lang/Object;", 4, """
            const-class v0, Ljava/util/ArrayList;
            const/4 v2, 0
            new-array v2, v2, [Ljava/lang/Class;
            invoke-virtual {v0, v2}, Ljava/lang/Class;->getConstructor([Ljava/lang/Class;)Ljava/lang/reflect/Constructor;
            move-result-object v0
            const/4 v2, 0
            new-array v2, v2, [Ljava/lang/Object;
            invoke-virtual {v0, v2}, Ljava/lang/reflect/Constructor;->newInstance([Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """) + staticMethod("viaField()Ljava/lang/Object;", 4, """
            const-class v0, Ljava/lang/Integer;
            const-string v1, "MAX_VALUE"
            invoke-virtual {v0, v1}, Ljava/lang/Class;->getField(Ljava/lang/String;)Ljava/lang/reflect/Field;
            move-result-object v0
            const/4 v1, 0
            invoke-virtual {v0, v1}, Ljava/lang/reflect/Field;->get(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """)))
    private val deny = HostBoundary(deny = SignatureSet.parse("java.lang.String#toUpperCase()\njava.util.ArrayList#<init>()\njava.lang.Integer#MAX_VALUE"))

    private fun run(m: String, host: HostBoundary): Pair<Any?, List<Diagnostic>> {
        val ctx = TestDex.context(source, host = host)
        val got = ArrayList<Diagnostic>()
        ctx.diagnostics.add(DiagnosticSink { got.add(it) })
        return ctx.newVm().invoke(TestDex.method(source, "LR;", "$m()Ljava/lang/Object;")) to got
    }

    @Test fun allowedMembersRunThroughReflection() {
        assertEquals("ABC", run("viaMethod", HostBoundary()).first)
        assertEquals(arrayListOf<Any>(), run("viaCtor", HostBoundary()).first)
        assertEquals(Int.MAX_VALUE, run("viaField", HostBoundary()).first)
    }

    @Test fun deniedMembersStayDeniedThroughReflection() {
        for (m in listOf("viaMethod", "viaCtor", "viaField")) {
            val (r, d) = run(m, deny)
            assertInstanceOf(UnknownVal::class.java, r, "$m gave $r")
            if (m != "viaField") assertTrue(d.any { it.kind == Diagnostic.Kind.HOST_DENIED }, "$m: $d")
        }
    }
}
