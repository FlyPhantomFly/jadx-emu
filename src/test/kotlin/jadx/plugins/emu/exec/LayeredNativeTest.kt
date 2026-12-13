package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A native method declared in any layer is native for the layered source, and a layer that gives it a body replaces it. */
class LayeredNativeTest {
    private val patch = TestDex.assemble(cls("LA;", staticMethod("f()I", 1, "const/4 v0, 1\nreturn v0")))
    private val base = TestDex.assemble(
        cls("LA;", staticMethod("call(I)I", 2, "invoke-static {p0}, LA;->n(I)I\nmove-result v0\nreturn v0") + ".method public static native n(I)I\n.end method\n"),
    )
    private val layered = patch + base

    @Test fun aNativeInALowerLayerIsNative() {
        assertTrue(layered.isNative("LA;", "n(I)I"))
        assertFalse(layered.isNative("LA;", "f()I"))
        assertFalse(layered.isNative("LA;", "missing()I"))
    }

    @Test fun aLayerThatGivesTheMethodABodyReplacesTheNative() {
        val body = TestDex.assemble(cls("LA;", staticMethod("n(I)I", 2, "const/4 v0, 7\nreturn v0")))
        assertFalse((body + base).isNative("LA;", "n(I)I"))
        assertTrue((base + body).isNative("LA;", "n(I)I"), "the layer in front decides: here it declares the native")
    }

    @Test fun aLayeredSourceRunsItsNativesThroughTheBridge() {
        val bridge = object : NativeBridge {
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? = (args[0] as Int) * 3
        }
        val vm = EngineContext(layered, ExecLimits(), HostBoundary(), Hooks()).newVm(nativeBridge = bridge, androidEnvUnknown = false)
        assertEquals(21, vm.invoke(layered.method("LA;", "call(I)I")!!, listOf(7)))
    }
}
