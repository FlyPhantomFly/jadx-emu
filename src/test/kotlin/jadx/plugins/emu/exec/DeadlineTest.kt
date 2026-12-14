package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/** The time limit belongs to a run: a VM that has not started one, or that has no limit, has not passed a deadline. */
class DeadlineTest {
    private val src = TestDex.assemble(cls("LA;", staticMethod("f()I", 1, "const/4 v0, 1\nreturn v0")))

    private fun vm(maxMillis: Long) = EngineContext(src, ExecLimits(maxMillis = maxMillis), HostBoundary(), Hooks()).newVm(androidEnvUnknown = false)

    @Test fun aVmThatHasRunNothingHasNotPassedItsDeadline() {
        assertFalse(vm(0).deadlineExceeded())
        assertFalse(vm(5_000).deadlineExceeded())
    }

    @Test fun noLimitMeansNoDeadlineAfterARun() {
        val v = vm(0)
        v.invoke(src.method("LA;", "f()I")!!, emptyList())
        assertFalse(v.deadlineExceeded())
    }
}
