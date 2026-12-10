package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.model.DalvikInsn
import jadx.plugins.emu.exec.model.DexMethod
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 0.4.10: a call the emulator cannot run may have changed what it can reach. A symbol-only
 * reflective handle that nothing resolves, and a native no bridge can execute, mark the
 * receiver and every `DvmObject`/array argument Unknown one level deep; the caller then aborts at
 * the first branch on that Unknown instead of spinning on a stale field to the step limit.
 * Calls that did run - host calls, hook/stub results, known dex bodies - are not marked.
 */
class UnknownEffectsTest {
    private class StepCounter : ExecHook {
        var steps = 0
        override fun onEnter(method: DexMethod, frame: Frame) {}
        override fun onStep(method: DexMethod, insn: DalvikInsn, frame: Frame, pc: Int) {
            steps++
        }
    }

    private fun run(
        source: jadx.plugins.emu.exec.input.DexInputSource,
        cls: String,
        method: String,
        limits: ExecLimits = ExecLimits(maxSteps = 500, maxMillis = 5_000L, maxDepth = 16),
        hooks: Hooks = Hooks(),
        hook: ExecHook? = null,
    ): Pair<Any?, List<String>> {
        val lines = mutableListOf<String>()
        val sink = DiagnosticSink { d -> lines.add(d.detail) }
        val ec = TestDex.context(source, limits = limits, hooks = hooks)
        val vm = ec.newVm(limits, hook = hook, androidEnvUnknown = false, diagnostics = listOf(sink))
        val m = TestDex.method(source, cls, method)
        return vm.invoke(m) to lines
    }

    // ---- the symbol-only handle (Method.invoke) ------------------------------------------------

    private val symbolReceiverSource = TestDex.assemble(
        cls("LTarget;", """
        .field public a:I
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        """),
        cls("LApp;", staticMethod("go()V", 8, """
            new-instance v7, LTarget;
            invoke-direct {v7}, LTarget;-><init>()V
            const/4 v0, 0
            iput v0, v7, LTarget;->a:I
            const/4 v0, 0
            new-array v0, v0, [Ljava/lang/Class;
            const-string v1, "Lhidden/Nowhere;"
            invoke-static {v1}, Ljava/lang/Class;->forName(Ljava/lang/String;)Ljava/lang/Class;
            move-result-object v1
            const-string v2, "m"
            invoke-virtual {v1, v2, v0}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
            move-result-object v1
            const/4 v2, 0
            invoke-virtual {v1, v7, v2}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            const/4 v0, 0
            :loop
            iget v1, v7, LTarget;->a:I
            const/4 v2, 6
            if-ge v1, v2, :done
            add-int/lit8 v0, v0, 1
            goto :loop
            :done
            return-void
        """)),
    )

    @Test
    fun symbolHandleInvokeMarksTheReceiverFields() {
        val counter = StepCounter()
        val (res, lines) = run(symbolReceiverSource, "LApp;", "go()V", hook = counter)
        assertInstanceOf(UnknownVal::class.java, res)
        assertTrue(lines.any { it.startsWith("unknown branch") }, lines.toString())
        assertFalse(lines.any { it.contains("step limit") }, lines.toString())
        assertTrue(counter.steps < 100, "aborted after ${counter.steps} steps, not at the step limit")
    }

    private val symbolArraySource = TestDex.assemble(
        cls("LTarget;", """
        .field public a:I
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        """),
        cls("LApp;", staticMethod("go()V", 8, """
            new-instance v7, LTarget;
            invoke-direct {v7}, LTarget;-><init>()V
            const/4 v5, 1
            new-array v0, v5, [I
            const/4 v1, 0
            aput v1, v0, v1
            new-array v2, v5, [Ljava/lang/Object;
            aput-object v0, v2, v1
            const-string v3, "Lhidden/Nowhere;"
            invoke-static {v3}, Ljava/lang/Class;->forName(Ljava/lang/String;)Ljava/lang/Class;
            move-result-object v3
            const/4 v4, 0
            new-array v4, v4, [Ljava/lang/Class;
            const-string v5, "m"
            invoke-virtual {v3, v5, v4}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
            move-result-object v3
            const/4 v4, 0
            invoke-virtual {v3, v7, v2}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v3
            const/4 v4, 0
            :loop
            aget v5, v0, v4
            const/4 v6, 6
            if-ge v5, v6, :done
            add-int/lit8 v4, v4, 1
            goto :loop
            :done
            return-void
        """)),
    )

    @Test
    fun symbolHandleInvokeMarksArrayElements() {
        val counter = StepCounter()
        val (res, lines) = run(symbolArraySource, "LApp;", "go()V", hook = counter)
        assertInstanceOf(UnknownVal::class.java, res)
        assertTrue(lines.any { it.startsWith("unknown branch") }, lines.toString())
        assertFalse(lines.any { it.contains("step limit") }, lines.toString())
        assertTrue(counter.steps < 100, "aborted after ${counter.steps} steps, not at the step limit")
    }

    // ---- a declared native that no bridge can execute ----------------------------------------

    private val nativeSource = TestDex.assemble(
        cls("LNat;", """
        .field public b:I
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        .method public native run()V
        .end method
        """),
        cls("LApp;", staticMethod("go()V", 5, """
            new-instance v0, LNat;
            invoke-direct {v0}, LNat;-><init>()V
            invoke-virtual {v0}, LNat;->run()V
            const/4 v1, 0
            :loop
            iget v2, v0, LNat;->b:I
            const/4 v3, 6
            if-ge v2, v3, :done
            add-int/lit8 v1, v1, 1
            goto :loop
            :done
            return-void
        """)),
    )

    @Test
    fun unexecutedNativeMarksTheReceiverFields() {
        val counter = StepCounter()
        val (res, lines) = run(nativeSource, "LApp;", "go()V", hook = counter)
        assertInstanceOf(UnknownVal::class.java, res)
        assertTrue(lines.any { it.startsWith("unknown branch") }, lines.toString())
        assertFalse(lines.any { it.contains("step limit") }, lines.toString())
        assertTrue(counter.steps < 100, "aborted after ${counter.steps} steps, not at the step limit")
    }

    private val stubSource = TestDex.assemble(
        cls("LNat;", """
        .field public b:I
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        .method public native run()V
        .end method
        """),
        cls("LApp;", staticMethod("go()I", 3, """
            new-instance v0, LNat;
            invoke-direct {v0}, LNat;-><init>()V
            invoke-virtual {v0}, LNat;->run()V
            iget v1, v0, LNat;->b:I
            return v1
        """)),
    )

    @Test
    fun aHookResultDoesNotMark() {
        val hooks = Hooks().apply {
            hook("LNat;->run()V") { replace(Unit) }
        }
        val (res, lines) = run(stubSource, "LApp;", "go()I", hooks = hooks)
        assertEquals(0, res, "the hooked call supplied its result; the field must stay concrete: ${lines}")
    }

    @Test
    fun aStubResultDoesNotMark() {
        val hooks = Hooks().apply {
            stub("LNat;->run()V") { replace(Unit) }
        }
        val (res, lines) = run(stubSource, "LApp;", "go()I", hooks = hooks)
        assertEquals(0, res, "the stubbed call supplied its result; the field must stay concrete: ${lines}")
    }

    // ---- calls that did run keep their effects ------------------------------------------------

    private val knownBodySource = TestDex.assemble(
        cls("LBox;", """
        .field public a:I
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        .method public static set5(LBox;)V
            .registers 2
            const/4 v0, 5
            iput v0, p0, LBox;->a:I
            return-void
        .end method
        """),
        cls("LApp;", staticMethod("go()I", 3, """
            new-instance v0, LBox;
            invoke-direct {v0}, LBox;-><init>()V
            invoke-static {v0}, LBox;->set5(LBox;)V
            iget v1, v0, LBox;->a:I
            return v1
        """)),
    )

    @Test
    fun aKnownBodyKeepsItsEffects() {
        val (res, _) = run(knownBodySource, "LApp;", "go()I")
        assertEquals(5, res)
    }

    private val hostRanSource = TestDex.assemble(
        cls("LApp;", staticMethod("go()I", 4, """
            const/4 v0, 3
            new-array v0, v0, [I
            const/4 v1, 3
            const/4 v2, 0
            aput v1, v0, v2
            const/4 v1, 1
            const/4 v2, 1
            aput v1, v0, v2
            const/4 v1, 2
            const/4 v2, 2
            aput v1, v0, v2
            invoke-static {v0}, Ljava/util/Arrays;->sort([I)V
            const/4 v1, 0
            aget v1, v0, v1
            return v1
        """)),
    )

    @Test
    fun aHostCallThatRanLeavesTheArrayAlone() {
        val (res, _) = run(hostRanSource, "LApp;", "go()I")
        assertEquals(1, res, "Arrays.sort ran; its array result must stay concrete")
    }
}
