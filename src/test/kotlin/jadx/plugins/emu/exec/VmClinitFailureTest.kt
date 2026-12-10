package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * The replay fix: a limit-aborted initializer can stay FAILED for the rest of one VM, its static
 * fields read as Unknown, and it is not run again. Each entry point still gets its own step budget.
 */
class VmClinitFailureTest {
    private val source = TestDex.assemble(
        cls("LC;", """
        .field public static a:I
        .field public static b:I
        .method static constructor <clinit>()V
            .registers 2
            const/4 v0, 1
            sput v0, LC;->a:I
            const/4 v0, 0
            :loop
            const/16 v1, 0x1388
            if-ge v0, v1, :done
            add-int/lit8 v0, v0, 1
            goto :loop
            :done
            const/4 v0, 2
            sput v0, LC;->b:I
            return-void
        .end method
        """),
        cls("LSpin;", staticMethod("spin()I", 2, """
            const/4 v0, 0
            :loop
            const/16 v1, 0x3c
            if-ge v0, v1, :done
            add-int/lit8 v0, v0, 1
            goto :loop
            :done
            return v0
        """)),
    )

    private fun vm(limits: ExecLimits, hook: ExecHook? = null): Vm =
        Vm(source, HostBoundary(), limits, hook, null, Hooks(), null, HashMap(), false, emptyList())

    @Test
    fun limitAbortedClinitStaysFailedAndStaticsAreUnknown() {
        val runs = AtomicInteger()
        val hook = object : ExecHook {
            override fun onEnter(method: jadx.plugins.emu.exec.model.DexMethod, frame: Frame) {
                if (method.ref.name == "<clinit>") runs.incrementAndGet()
            }
            override fun onStep(method: jadx.plugins.emu.exec.model.DexMethod, insn: jadx.plugins.emu.exec.model.DalvikInsn, frame: Frame, pc: Int) {}
        }
        val vm = vm(ExecLimits(maxSteps = 100, maxMillis = 5_000L, maxDepth = 8), hook)
        vm.failClinitOnLimit = true

        assertInstanceOf(UnknownVal::class.java, vm.getStatic("LC;->a"))
        assertInstanceOf(UnknownVal::class.java, vm.getStatic("LC;->b"))
        assertEquals(1, runs.get(), "the failed initializer must not be replayed")

        vm.getStatic("LC;->a")
        assertEquals(1, runs.get(), "a second read must not replay it")
    }

    @Test
    fun withoutTheFlagTheAbortRetriesAsBefore() {
        val runs = AtomicInteger()
        val hook = object : ExecHook {
            override fun onEnter(method: jadx.plugins.emu.exec.model.DexMethod, frame: Frame) {
                if (method.ref.name == "<clinit>") runs.incrementAndGet()
            }
            override fun onStep(method: jadx.plugins.emu.exec.model.DexMethod, insn: jadx.plugins.emu.exec.model.DalvikInsn, frame: Frame, pc: Int) {}
        }
        val vm = vm(ExecLimits(maxSteps = 100, maxMillis = 5_000L, maxDepth = 8), hook)
        vm.getStatic("LC;->a")
        vm.getStatic("LC;->a")
        assertEquals(2, runs.get(), "the default E2 behavior retries")
    }

    @Test
    fun eachInvokeGetsItsOwnStepBudget() {
        val vm = vm(ExecLimits(maxSteps = 300, maxMillis = 5_000L, maxDepth = 8))
        val m = TestDex.method(source, "LSpin;", "spin()I")
        assertEquals(60, vm.invoke(m))
        assertEquals(60, vm.invoke(m), "the second entry point has a fresh step budget")
    }
}
