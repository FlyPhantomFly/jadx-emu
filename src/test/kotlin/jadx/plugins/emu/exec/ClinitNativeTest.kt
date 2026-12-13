package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A class initializer calls its natives through the same bridge as the code that triggered it. */
class ClinitNativeTest {
    private val src = TestDex.assemble(
        cls(
            "LA;",
            ".field public static X:I\n" +
                ".method public static native n(I)I\n.end method\n" +
                ".method static constructor <clinit>()V\n.registers 2\nconst/4 v0, 4\ninvoke-static {v0}, LA;->n(I)I\nmove-result v0\nsput v0, LA;->X:I\nreturn-void\n.end method\n",
        ),
        cls("LB;", staticMethod("read()I", 1, "sget v0, LA;->X:I\nreturn v0")),
    )

    private val bridge = object : NativeBridge {
        override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? = (args[0] as Int) * 10
    }

    @Test fun aClassInitializerReachesTheBridge() {
        val vm = EngineContext(src, ExecLimits(), HostBoundary(), Hooks()).newVm(nativeBridge = bridge, androidEnvUnknown = false)
        assertEquals(40, vm.invoke(src.method("LB;", "read()I")!!, emptyList()))
    }

    @Test fun withoutABridgeTheNativeStaysUnknown() {
        val vm = EngineContext(src, ExecLimits(), HostBoundary(), Hooks()).newVm(androidEnvUnknown = false)
        val r = vm.invoke(src.method("LB;", "read()I")!!, emptyList())
        assertEquals(true, r is UnknownVal, "got $r")
    }
}
