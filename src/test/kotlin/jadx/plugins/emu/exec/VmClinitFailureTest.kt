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
        // An initializer that aborts on an unknown branch (not a step or depth limit): its condition
        // comes from a class the source does not have. It counts its runs through a host call.
        cls("LU;", """
        .field public static a:I
        .method static constructor <clinit>()V
            .registers 2
            invoke-static {}, Ljava/lang/System;->nanoTime()J
            const/4 v0, 1
            sput v0, LU;->a:I
            invoke-static {}, Lcom/absent/Nope;->x()I
            move-result v0
            if-eqz v0, :done
            const/4 v0, 2
            sput v0, LU;->a:I
            :done
            return-void
        .end method
        """),
        // Initializers that read the failing class U's static several times: the snapshot VM that
        // computes their statics initializes U on the first read.
        cls("LV5;", """
        .field public static b:I
        .method static constructor <clinit>()V
            .registers 2
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sput v0, LV5;->b:I
            return-void
        .end method
        """),
        cls("LV10;", """
        .field public static b:I
        .method static constructor <clinit>()V
            .registers 2
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sget v0, LU;->a:I
            sput v0, LV10;->b:I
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
    fun unknownBranchAbortedClinitStaysFailedAndIsNotReplayed() {
        val runs = AtomicInteger()
        val hook = object : ExecHook {
            override fun onEnter(method: jadx.plugins.emu.exec.model.DexMethod, frame: Frame) {
                if (method.ref.name == "<clinit>") runs.incrementAndGet()
            }
            override fun onStep(method: jadx.plugins.emu.exec.model.DexMethod, insn: jadx.plugins.emu.exec.model.DalvikInsn, frame: Frame, pc: Int) {}
        }
        val vm = vm(ExecLimits(maxSteps = 10_000, maxMillis = 5_000L, maxDepth = 8), hook)
        vm.failClinitOnLimit = true

        assertInstanceOf(UnknownVal::class.java, vm.getStatic("LU;->a"))
        vm.getStatic("LU;->a")
        vm.getStatic("LU;->a")
        assertEquals(1, runs.get(), "an initializer that could not finish runs once per VM, as on ART")
    }

    @Test
    fun withoutTheFlagAnUnknownBranchAbortRetriesAsBefore() {
        val runs = AtomicInteger()
        val hook = object : ExecHook {
            override fun onEnter(method: jadx.plugins.emu.exec.model.DexMethod, frame: Frame) {
                if (method.ref.name == "<clinit>") runs.incrementAndGet()
            }
            override fun onStep(method: jadx.plugins.emu.exec.model.DexMethod, insn: jadx.plugins.emu.exec.model.DalvikInsn, frame: Frame, pc: Int) {}
        }
        val vm = vm(ExecLimits(maxSteps = 10_000, maxMillis = 5_000L, maxDepth = 8), hook)
        vm.getStatic("LU;->a")
        vm.getStatic("LU;->a")
        assertEquals(2, runs.get(), "the default E2 behavior retries")
    }

    @Test
    fun withSnapshotsTheFailedClinitDoesNotRebuildASnapshotVmPerAccess() {
        // The sweep's shape: a VM with an EngineContext tries a statics snapshot (a fresh VM) before
        // running the initializer itself. Count every run, snapshot VMs included, via the shared hooks.
        val hooks = Hooks()
        val runs = AtomicInteger()
        hooks.hook("Ljava/lang/System;->nanoTime") { runs.incrementAndGet() }
        val limits = ExecLimits(maxSteps = 10_000, maxMillis = 5_000L, maxDepth = 8)
        val vm = EngineContext(source, limits, HostBoundary(), hooks).newVm(limits, androidEnvUnknown = false)
        vm.failClinitOnLimit = true
        vm.getStatic("LU;->a")
        val once = runs.get()
        repeat(5) { vm.getStatic("LU;->a") }
        assertEquals(once, runs.get(), "later reads neither replay the initializer nor rebuild a snapshot VM")
    }

    @Test
    fun theSnapshotVmKeepsAFailedDependencyFailedToo() {
        // The snapshot VM is part of the same run: with the flag, a dependency that cannot finish is
        // initialized once there as well, so the work does not grow with the number of reads.
        fun unknownRuns(desc: String): Int {
            val hooks = Hooks()
            val runs = AtomicInteger()
            hooks.hook("Ljava/lang/System;->nanoTime") { runs.incrementAndGet() }
            val limits = ExecLimits(maxSteps = 10_000, maxMillis = 5_000L, maxDepth = 8)
            val vm = EngineContext(source, limits, HostBoundary(), hooks).newVm(limits, androidEnvUnknown = false)
            vm.failClinitOnLimit = true
            vm.getStatic("$desc->b")
            return runs.get()
        }
        assertEquals(unknownRuns("LV5;"), unknownRuns("LV10;"), "U's initializer runs per read in the snapshot VM")
    }

    private fun countingContext(): Pair<EngineContext, AtomicInteger> {
        val hooks = Hooks()
        val runs = AtomicInteger()
        hooks.hook("Ljava/lang/System;->nanoTime") { runs.incrementAndGet() }
        val limits = ExecLimits(maxSteps = 10_000, maxMillis = 5_000L, maxDepth = 8)
        return EngineContext(source, limits, HostBoundary(), hooks) to runs
    }

    private fun EngineContext.runVm(): Vm = newVm(limits, androidEnvUnknown = false).also { it.failClinitOnLimit = true }

    @Test
    fun aFailedInitializerRunsOnceAcrossTheSnapshotAndTheCallingVm() {
        // The snapshot VM is the first VM to run U's initializer; when it fails there, the calling VM
        // of the same run takes the failure instead of running the initializer a second time.
        val (ctx, runs) = countingContext()
        val vm = ctx.runVm()
        assertInstanceOf(UnknownVal::class.java, vm.getStatic("LU;->a"))
        assertEquals(1, runs.get(), "one run per process, as on ART")
    }

    @Test
    fun aFailedInitializerIsNotRerunInAnotherVmOfTheSameRun() {
        val (ctx, runs) = countingContext()
        ctx.runVm().getStatic("LU;->a")
        val first = runs.get()
        val vm2 = ctx.runVm()
        assertInstanceOf(UnknownVal::class.java, vm2.getStatic("LU;->a"), "the statics of a failed class read as Unknown")
        assertEquals(first, runs.get(), "VM 2 of the same run does not rerun it")
    }

    @Test
    fun aNewRunRerunsAFailedInitializer() {
        val (ctx, runs) = countingContext()
        ctx.runVm().getStatic("LU;->a")
        val first = runs.get()
        ctx.resetClinitFailures()
        ctx.runVm().getStatic("LU;->a")
        assertEquals(2 * first, runs.get(), "after the reset at the start of a run, it runs again")
        val (other, otherRuns) = countingContext()
        other.runVm().getStatic("LU;->a")
        assertEquals(first, otherRuns.get(), "a new context starts with no failures")
    }

    @Test
    fun withoutTheFlagNoFailureIsShared() {
        val (ctx, runs) = countingContext()
        ctx.newVm(ctx.limits, androidEnvUnknown = false).getStatic("LU;->a")
        val first = runs.get()
        ctx.newVm(ctx.limits, androidEnvUnknown = false).getStatic("LU;->a")
        assertEquals(2 * first, runs.get(), "the default retry is unchanged")
    }

    @Test
    fun eachInvokeGetsItsOwnStepBudget() {
        val vm = vm(ExecLimits(maxSteps = 300, maxMillis = 5_000L, maxDepth = 8))
        val m = TestDex.method(source, "LSpin;", "spin()I")
        assertEquals(60, vm.invoke(m))
        assertEquals(60, vm.invoke(m), "the second entry point has a fresh step budget")
    }
}
