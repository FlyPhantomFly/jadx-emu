package jadx.plugins.emu.exec.debug

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A controller runs one method at a time: a second start while the first is paused is refused. */
class ControllerRestartTest {
    private val source = TestDex.assemble(cls("LC;", staticMethod("f()I", 1, """
            const/4 v0, 1
            return v0
        """)))

    @Test fun aSecondStartWhilePausedIsRefused() {
        val ctl = EmuController()
        val vm = TestDex.context(source).newVm(hook = ctl)
        val m = TestDex.method(source, "LC;", "f()I")
        ctl.start(vm, m)
        assertTrue(ctl.awaitStop())
        assertThrows(IllegalStateException::class.java) { ctl.start(vm, m) }
        ctl.detach()
    }
}
