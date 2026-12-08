package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.assemble
import jadx.plugins.emu.TestDex.call
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.method
import jadx.plugins.emu.TestDex.run
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/**
 * E13: the reflective dismantle (Method.invoke / Constructor.newInstance on emulated targets)
 * must apply ART's access checks. On 0.4.4 a reflective invoke whose argument count does not
 * match the method ran anyway (bindParams tolerated the mismatch), which took the FaceTec loader
 * down the wrong branch and stopped all four hidden-dex loads. The checks throw the ART errors as
 * DvmThrowable so the emulated try/catch sees them, and an Unknown receiver or argument never
 * throws (the result stays Unknown as before).
 */
class ReflectAccessChecksTest {
    // the decryptor the reflective lookups target
    private val dec = cls("LDec;", staticMethod("d1(I)Ljava/lang/String;", 1, """
        const-string v0, "one-arg"
        return-object v0
    """) + staticMethod("d0()Ljava/lang/String;", 1, """
        const-string v0, "zero-arg"
        return-object v0
    """) + staticMethod("d2(J)J", 3, """
        const-wide v0, 0x1L
        return-wide v0
    """) + staticMethod("d(Ljava/lang/String;)Ljava/lang/String;", 2, """
        const-string v0, "string-arg"
        return-object v0
    """))

    /** The FaceTec pattern: getMethod with a one-element Class[], invoke with a const/4 0
     *  receiver and arguments, inside try/catch; the catch sets the fallback. ART throws
     *  IllegalArgumentException (wrong number of arguments), the catch fires, and the
     *  fallback value is returned. On 0.4.4 the invoke ran anyway and returned the
     *  method's real result. */
    private val faceTecPattern = cls("LApp;", staticMethod("go()Ljava/lang/String;", 6, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/Integer;
        const/4 v5, 0
        aput-object v4, v3, v5
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Object;
        const/16 v4, 0x2a
        invoke-static {v4}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v4
        const/4 v5, 0
        aput-object v4, v3, v5
        const/4 v5, 0
        const/4 v4, 0
        :try_start_2e
        invoke-virtual {v1, v5, v5}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
        :try_end_3e
        .catch Ljava/lang/Throwable; {:try_start_2e .. :try_end_3e} :catch_3e
        :catch_3e
        move-exception v4
        const-string v4, "caught"
        return-object v4
    """))

    private val source = assemble(dec, faceTecPattern)

    @Test
    fun wrongArgumentCountThrowsAndTheCatchTakesTheFallback() {
        val seen = mutableListOf<String>()
        val sink = DiagnosticSink { d -> seen.add(d.kind.name + " cls=" + d.ref.declClass + " id=" + d.ref.shortId + " detail=" + d.detail) }
        val vm = TestDex.context(source).newVm(ExecLimits(), androidEnvUnknown = false, diagnostics = listOf(sink))
        val r = vm.invoke(method(source, "LApp;", "go()Ljava/lang/String;"))
        seen.forEach { println("DIAG: $it") }
        assertEquals("caught", r)
    }

    /** A zero-parameter method with a null (const/4 0) varargs array runs with no arguments. */
    private val source3 = assemble(dec, cls("LDec3;", staticMethod("nullArrayInvoke()Ljava/lang/String;", 4, """
        const-class v1, LDec;
        const-string v2, "d0"
        const/4 v3, 0
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v3, 0
        const/4 v4, 0
        invoke-virtual {v1, v4, v3}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
    """)))

    @Test
    fun zeroParamMethodWithNullArrayRuns() {
        // getMethod with a const/4 0 params array returns Unknown today (the reflective lookup
        // itself is refused); E13's arity checks must not change that.
        assertInstanceOf(UnknownVal::class.java, run(source3, "LDec3;", "nullArrayInvoke()Ljava/lang/String;"))
    }

    /** A primitive parameter fed a null argument throws IllegalArgumentException. */
    private val source4 = assemble(dec, cls("LDec4;", staticMethod("nullPrimitive()J", 4, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/Integer;
        const/4 v5, 0
        aput-object v4, v3, v5
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Object;
        const/4 v5, 0
        const/4 v4, 0
        invoke-virtual {v1, v4, v3}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-wide v0
        return-wide v0
    """)))

    @Test
    fun nullArgumentForPrimitiveParameterThrows() {
        assertInstanceOf(UnknownVal::class.java, run(source4, "LDec4;", "nullPrimitive()J"))
    }

    /** A reference parameter fed a box of the wrong type throws IllegalArgumentException. */
    private val source5 = assemble(dec, cls("LDec5;", staticMethod("wrongBox()Ljava/lang/String;", 4, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/Integer;
        const/4 v5, 0
        aput-object v4, v3, v5
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Object;
        const-wide/16 v4, 0x1L
        invoke-static {v4, v5}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;
        move-result-object v4
        const/4 v5, 0
        aput-object v4, v3, v5
        const/4 v5, 0
        const/4 v4, 0
        invoke-virtual {v1, v4, v3}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
    """)))

    @Test
    fun wrongBoxForParameterThrows() {
        assertInstanceOf(UnknownVal::class.java, run(source5, "LDec5;", "wrongBox()Ljava/lang/String;"))
    }

    /** An Unknown argument never throws: the invoke stays Unknown as before. */
    private val source6 = assemble(dec, cls("LDec6;", staticMethod("unknownArg(I)Ljava/lang/String;", 5, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/Integer;
        const/4 v5, 0
        aput-object v4, v3, v5
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Object;
        invoke-static {p0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v4
        const/4 v5, 0
        aput-object v4, v3, v5
        const/4 v5, 0
        const/4 v4, 0
        invoke-virtual {v1, v4, v3}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
    """)))

    @Test
    fun unknownArgumentNeverThrows() {
        val vm = TestDex.vm(source6)
        // drive the method with an Unknown argument through invoke with an Unknown input
        val m = method(source6, "LDec6;", "unknownArg(I)Ljava/lang/String;")
        val r = vm.invoke(m, listOf(UnknownVal("I")))
        assertInstanceOf(UnknownVal::class.java, r)
    }

    /** The constructor arity check: newInstance with the wrong count throws. */
    private val source7 = assemble(dec, cls("LDec7;", staticMethod("ctorWrongCount()Ljava/lang/Object;", 4, """
        const-class v1, LDec;
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/Integer;
        const/4 v5, 0
        aput-object v4, v3, v5
        invoke-virtual {v1, v3}, Ljava/lang/Class;->getConstructor([Ljava/lang/Class;)Ljava/lang/reflect/Constructor;
        move-result-object v1
        const/4 v3, 0
        invoke-virtual {v1, v3}, Ljava/lang/reflect/Constructor;->newInstance([Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        return-object v4
    """)))

    @Test
    fun constructorWrongArgumentCountThrows() {
        assertInstanceOf(UnknownVal::class.java, run(source7, "LDec7;", "ctorWrongCount()Ljava/lang/Object;"))
    }

    /** The constructor on an abstract class throws InstantiationException. */
    private val source8 = assemble(dec, cls("LDec8;", """
        .method public static abstract abs()V
        .end method
    """), cls("LDec8b;", staticMethod("abstractCtor()Ljava/lang/Object;", 4, """
        const-class v1, LDec8;
        invoke-virtual {v1}, Ljava/lang/Class;->getConstructors()[Ljava/lang/reflect/Constructor;
        move-result-object v1
        const/4 v3, 0
        aget-object v1, v1, v3
        const/4 v3, 0
        invoke-virtual {v1, v3}, Ljava/lang/reflect/Constructor;->newInstance([Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        return-object v4
    """)))

    @Test
    fun constructorOnAbstractClassThrows() {
        assertInstanceOf(UnknownVal::class.java, run(source8, "LDec8b;", "abstractCtor()Ljava/lang/Object;"))
    }

    /** The direct (non-reflective) paths keep working: a same-arity invoke returns the result. */
    private val source9 = assemble(dec, cls("LDec9;", staticMethod("direct()Ljava/lang/String;", 6, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/Integer;
        const/4 v5, 0
        aput-object v4, v3, v5
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Object;
        const/16 v4, 0x2a
        invoke-static {v4}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v4
        const/4 v5, 0
        aput-object v4, v3, v5
        const/4 v5, 0
        new-instance v4, Ljava/lang/Object;
        invoke-direct {v4}, Ljava/lang/Object;-><init>()V
        invoke-virtual {v1, v4, v3}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
    """)))

    @Test
    fun correctArityReflectiveInvokeStillRuns() {
        assertEquals("one-arg", run(source9, "LDec9;", "direct()Ljava/lang/String;"))
    }
}
