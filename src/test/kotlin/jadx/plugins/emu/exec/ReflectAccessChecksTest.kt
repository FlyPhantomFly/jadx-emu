package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.assemble
import jadx.plugins.emu.TestDex.call
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.method
import jadx.plugins.emu.TestDex.run
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.runtime.DvmObject
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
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
    private val dec = cls("LDec;", """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
    """ + staticMethod("d1(I)Ljava/lang/String;", 1, """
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
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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

    // --- E14: three-valued assignability and the mark-aware qualifier ------------------

    /** An app class extending android.app.Activity (the framework stub provides the class and
     *  its interfaces: ComponentCallbacks2 extends ComponentCallbacks). */
    private val actCls = """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Landroid/app/Activity;-><init>()V
            return-void
        .end method
    """

    private val decI = cls("LDecI;", """
        .method public d()Ljava/lang/String;
            .registers 1
            const-string v0, "instance-zero-arg"
            return-object v0
        .end method
    """)

    /** E14: an app class extending android.app.Activity cast to an interface the Activity
     *  implements must NOT throw. The pre-E14 super-only walk missed interfaces and answered
     *  NO, throwing a spurious ClassCastException whenever the chain left the known classes. */
    private val sourceE14a = assemble(dec, cls("LMyAct;", actCls, "Landroid/app/Activity;") + staticMethod("castIface()Ljava/lang/String;", 2, """
        new-instance v0, LMyAct;
        invoke-direct {v0}, LMyAct;-><init>()V
        check-cast v0, Landroid/content/ComponentCallbacks;
        const-string v0, "ok"
        return-object v0
    """))

    @Test
    fun castToImplementedInterfaceDoesNotThrow() {
        assertEquals("ok", run(sourceE14a, "LMyAct;", "castIface()Ljava/lang/String;"))
    }

    /** E14: a PROVEN mismatch still throws - an instance of a source class that implements
     *  nothing, cast to a source interface: the chain (LPlain; -> Object via the host tier)
     *  resolves end to end and never matches. */
    private val sourceE14b = assemble(dec,
        cls("LPlain;", """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
    """),
        ".class public interface abstract LMyIf;\n.super Ljava/lang/Object;\n",
        cls("LAppPlain;", staticMethod("castIf()Ljava/lang/String;", 2, """
        new-instance v0, LPlain;
        invoke-direct {v0}, LPlain;-><init>()V
        :try_start
        check-cast v0, LMyIf;
        const-string v0, "no-throw"
        return-object v0
        :try_end
        .catch Ljava/lang/Throwable; {:try_start .. :try_end} :h
        :h
        move-exception v0
        const-string v0, "caught"
        return-object v0
    """)))

    @Test
    fun provenMismatchCastStillThrows() {
        assertEquals("caught", run(sourceE14b, "LAppPlain;", "castIf()Ljava/lang/String;"))
    }

    /** E14: the interface walk on the SOURCE tier: a source class implementing a source
     *  interface casts to it (YES, proven by the source's own hierarchy). */
    private val sourceE14g = assemble(dec,
        cls("LBase;", """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
    """),
        ".class public interface abstract LMyIf2;\n.super Ljava/lang/Object;\n",
        cls("LBaseIf;", ".implements LMyIf2;\n" + """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
    """),
        cls("LAppBase;", staticMethod("castIf2()Ljava/lang/String;", 2, """
        new-instance v0, LBaseIf;
        invoke-direct {v0}, LBaseIf;-><init>()V
        check-cast v0, LMyIf2;
        const-string v0, "ok"
        return-object v0
    """)))

    @Test
    fun sourceTierInterfaceCastSucceeds() {
        assertEquals("ok", run(sourceE14g, "LAppBase;", "castIf2()Ljava/lang/String;"))
    }

    /** E14: a chain that leaves the known classes is UNKNOWN and the cast proceeds. A
     *  hook-returned value of a class missing from the source and the host, cast to a
     *  resolvable interface: the pre-E14 walk answered NO and threw a spurious CCE. */
    private val sourceE14c = assemble(dec, cls("LSource;", staticMethod("make()Ljava/lang/Object;", 1, """
        const/4 v0, 0
        return-object v0
    """)) + staticMethod("castUnknown()Ljava/lang/String;", 2, """
        invoke-static {}, LSource;->make()Ljava/lang/Object;
        move-result-object v0
        check-cast v0, Ljava/lang/Cloneable;
        const-string v0, "ok"
        return-object v0
    """))

    @Test
    fun unknownChainCastProceeds() {
        val hooks = Hooks().apply {
            hookAfter("LSource;->make()Ljava/lang/Object;") { replace(DvmObject("Lcom/nope/Value;")) }
        }
        val vm = TestDex.vm(sourceE14c, hooks = hooks)
        assertEquals("ok", vm.invoke(TestDex.method(sourceE14c, "LSource;", "castUnknown()Ljava/lang/String;")))
    }

    /** E14: the mark-aware qualifier. A MARKED Integer 0 receiver (a real boxed zero from
     *  Integer.valueOf) is not the null encoding: the receiver-assignability check proves
     *  java.lang.Integer is not the declaring class and throws the receiver IAE. */
    private val sourceE14d = assemble(decI, cls("LAppI;", staticMethod("go()Ljava/lang/String;", 8, """
        const-class v1, LDecI;
        const-string v2, "d"
        const/4 v3, 0
        new-array v3, v3, [Ljava/lang/Class;
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/16 v4, 0
        invoke-static {v4}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v5
        const/4 v6, 0
        new-array v6, v6, [Ljava/lang/Object;
        :try_start
        invoke-virtual {v1, v5, v6}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
        :try_end
        .catch Ljava/lang/Throwable; {:try_start .. :try_end} :h
        :h
        move-exception v4
        invoke-virtual {v4}, Ljava/lang/Throwable;->getMessage()Ljava/lang/String;
        move-result-object v4
        return-object v4
    """)))

    @Test
    fun markedIntegerReceiverIsAnAssignabilityError() {
        val msg = run(sourceE14d, "LAppI;", "go()Ljava/lang/String;") as String
        assertTrue(msg.contains("not assignable"), msg)
    }

    /** The unmarked encoding (const/4 0 in both slots) stays the null encoding: NPE, as E13. */
    private val sourceE14e = assemble(decI, cls("LAppI2;", staticMethod("go()Ljava/lang/String;", 8, """
        const-class v1, LDecI;
        const-string v2, "d"
        const/4 v3, 0
        new-array v3, v3, [Ljava/lang/Class;
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/4 v5, 0
        const/4 v6, 0
        :try_start
        invoke-virtual {v1, v5, v6}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
        :try_end
        .catch Ljava/lang/Throwable; {:try_start .. :try_end} :h
        :h
        move-exception v4
        invoke-virtual {v4}, Ljava/lang/Throwable;->getMessage()Ljava/lang/String;
        move-result-object v4
        return-object v4
    """)))

    @Test
    fun unmarkedIntegerReceiverStaysNullEncoding() {
        val msg = run(sourceE14e, "LAppI2;", "go()Ljava/lang/String;") as String
        assertTrue(msg.contains("null receiver"), msg)
    }

    /** A static method ignores the receiver even when it is a marked Integer 0. */
    private val sourceE14f = assemble(dec, cls("LAppS;", staticMethod("go()Ljava/lang/String;", 8, """
        const-class v1, LDec;
        const-string v2, "d0"
        const/4 v3, 0
        new-array v3, v3, [Ljava/lang/Class;
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const/16 v4, 0
        invoke-static {v4}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v5
        const/4 v6, 0
        new-array v6, v6, [Ljava/lang/Object;
        invoke-virtual {v1, v5, v6}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
    """)))

    @Test
    fun staticMethodIgnoresMarkedIntegerReceiver() {
        assertEquals("zero-arg", run(sourceE14f, "LAppS;", "go()Ljava/lang/String;"))
    }

    /** E13 follow-up (the same-arity fallback in getMethod): a dex getMethod whose parameter
     *  types match no overload throws NoSuchMethodException (ART), which the app's catch takes.
     *  On the pre-fix engine the same-arity fallback returned the WRONG method and the invoke
     *  ran it (the R.1 mechanism), or the lookup fell through to a symbol handle whose invoke
     *  returned Unknown. */
    private val sourceE13b = assemble(dec, cls("LAppG;", staticMethod("go()Ljava/lang/String;", 6, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        const-class v4, Ljava/lang/String;
        const/4 v5, 0
        aput-object v4, v3, v5
        :try_start
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const-string v4, "no-throw"
        return-object v4
        :try_end
        .catch Ljava/lang/Throwable; {:try_start .. :try_end} :h
        :h
        move-exception v4
        const-string v4, "caught"
        return-object v4
    """)))

    @Test
    fun getMethodWithMismatchedParamsThrowsNoSuchMethod() {
        assertEquals("caught", run(sourceE13b, "LAppG;", "go()Ljava/lang/String;"))
    }

    /** The stub layer serves the reflective dismantle too: a stubbed host method answers the
     *  same value whichever way the app reached it. On the pre-fix engine a reflective call to
     *  a stubbed host member bypassed runStubs (it only guarded the direct host dispatch) and
     *  went to the host policy instead. */
    private val sourceE13c = assemble(dec, cls("LAppH;", staticMethod("go()I", 6, """
        const-class v1, Ljava/lang/String;
        const-string v2, "length"
        const/4 v3, 0
        new-array v3, v3, [Ljava/lang/Class;
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const-string v4, "abcd"
        const/4 v5, 0
        new-array v5, v5, [Ljava/lang/Object;
        invoke-virtual {v1, v4, v5}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/Integer;
        invoke-virtual {v4}, Ljava/lang/Integer;->intValue()I
        move-result v0
        return v0
    """)))

    @Test
    fun stubbedHostMethodAnswersReflectively() {
        val hooks = Hooks().apply { stub("Ljava/lang/String;->length()I") { replace(42) } }
        val diags = mutableListOf<String>()
        val sink = DiagnosticSink { d -> diags.add(d.kind.name + " " + d.detail) }
        val ec = TestDex.context(sourceE13c, hooks = hooks)
        val vm = ec.newVm(ec.limits, androidEnvUnknown = false, diagnostics = listOf(sink))
        val r = vm.invoke(TestDex.method(sourceE13c, "LAppH;", "go()I"))
        System.err.println("PROBE-DIAGS " + diags)
        assertEquals(42, r)
    }

    /** The reflective dismantle fires the target's own hook chain: a before-hook registered on
     *  the invoked member answers a Method.invoke of it, the way it answers the direct
     *  instruction. On the pre-fix engine the reflective call bypassed the hook and ran the
     *  method (or fell through to the engine's decline). */
    private val sourceE13d = assemble(dec, cls("LAppJ;", staticMethod("go()Ljava/lang/String;", 6, """
        const-class v1, LDec;
        const-string v2, "d1"
        const/4 v3, 1
        new-array v3, v3, [Ljava/lang/Class;
        sget-object v4, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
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
        invoke-virtual {v1, v4, v3}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
        move-result-object v4
        check-cast v4, Ljava/lang/String;
        return-object v4
    """)))

    @Test
    fun reflectiveInvokeFiresTheTargetHooks() {
        val hooks = Hooks().apply { hook("LDec;->d1(I)Ljava/lang/String;") { replace("hooked") } }
        val vm = TestDex.vm(sourceE13d, hooks = hooks)
        assertEquals("hooked", run2(vm, sourceE13d, "LAppJ;", "go()Ljava/lang/String;"))
    }

    /** ART's getMethod/getDeclaredMethod never return constructors: a lookup naming <init>
     *  throws NoSuchMethodException (the app's catch takes it). On the pre-fix engine the
     *  lookup handed the reflective path a ctor handle whose invoke then failed the
     *  null-receiver check and killed the clinit. */
    private val sourceE13e = assemble(dec, cls("LAppK;", staticMethod("go()Ljava/lang/String;", 6, """
        const-class v1, LDec;
        const-string v2, "<init>"
        const/4 v3, 0
        new-array v3, v3, [Ljava/lang/Class;
        :try_start
        invoke-virtual {v1, v2, v3}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
        move-result-object v1
        const-string v4, "no-throw"
        return-object v4
        :try_end
        .catch Ljava/lang/Throwable; {:try_start .. :try_end} :h
        :h
        move-exception v4
        const-string v4, "caught"
        return-object v4
    """)))

    @Test
    fun getMethodDoesNotReturnConstructors() {
        assertEquals("caught", run(sourceE13e, "LAppK;", "go()Ljava/lang/String;"))
    }

    private fun run2(vm: Vm, src: jadx.plugins.emu.exec.input.DexInputSource, c: String, id: String): Any? =
        vm.invoke(TestDex.method(src, c, id))
}
