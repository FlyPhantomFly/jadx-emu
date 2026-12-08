package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * E12: the unknown-branch abort names its location - the register(s), the method and the pc -
 * so the ABORTED log line alone locates the wall (the bare "unknown branch" message carried
 * none of them, and every FaceTec sweep then needed a full instrumented rebuild to find the
 * branch).
 */
class E12AbortLocationTest {
    private val source = TestDex.assemble(
        cls("LSource;", staticMethod("get()I", 1, """
        const/16 v0, 0x2a
        return v0
    """)),
        cls("LApp;", staticMethod("go()V", 2, """
        invoke-static {}, LSource;->get()I
        move-result v0
        if-eqz v0, :skip
        const/4 v0, 1
        :skip
        return-void
    """)),
    )

    @Test
    fun unknownBranchAbortNamesItsLocation() {
        val lines = mutableListOf<String>()
        val sink = DiagnosticSink { d -> lines.add(d.detail) }
        val hooks = Hooks().apply {
            hookAfter("LSource;->get()I") { replace(UnknownVal("I")) }
        }
        val ec = TestDex.context(source, hooks = hooks)
        val vm = ec.newVm(ec.limits, androidEnvUnknown = false, diagnostics = listOf(sink))
        vm.invoke(TestDex.method(source, "LApp;", "go()V"))
        val aborts = lines.filter { it.startsWith("unknown branch") }
        assertTrue(aborts.any { it.startsWith("unknown branch reg=r0 at LApp;->go()V@") }, lines.toString())
    }
}
