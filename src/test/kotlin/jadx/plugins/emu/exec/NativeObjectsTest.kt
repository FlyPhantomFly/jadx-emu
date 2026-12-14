package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.runtime.DvmObject
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A bridge reaches the fields of the objects a native is called with, and writes the ones the native changed. */
class NativeObjectsTest {
    private val src = TestDex.assemble(
        cls("LBase;", ".field public tag:I\n.method public constructor <init>()V\n.registers 1\nreturn-void\n.end method\n"),
        cls(
            "LO;",
            ".field public a:I\n.field public name:Ljava/lang/String;\n" +
                ".method public constructor <init>()V\n.registers 1\ninvoke-direct {p0}, LBase;-><init>()V\nreturn-void\n.end method\n" +
                ".method public static native adv(LO;)I\n.end method\n" +
                ".method public native self()I\n.end method\n",
            "LBase;",
        ),
        cls(
            "LT;",
            staticMethod("run()I", 3, "new-instance v0, LO;\ninvoke-direct {v0}, LO;-><init>()V\nconst/4 v1, 5\niput v1, v0, LO;->a:I\ninvoke-static {v0}, LO;->adv(LO;)I\nmove-result v1\niget v2, v0, LO;->a:I\nadd-int v1, v1, v2\nreturn v1") +
                staticMethod("viaReceiver()I", 3, "new-instance v0, LO;\ninvoke-direct {v0}, LO;-><init>()V\ninvoke-virtual {v0}, LO;->self()I\niget v1, v0, LO;->a:I\nreturn v1"),
        ),
    )

    private fun vm(b: NativeBridge) = EngineContext(src, ExecLimits(), HostBoundary(), Hooks()).newVm(nativeBridge = b, androidEnvUnknown = false)

    @Test fun aNativeSeesDeclaredFieldsSuperclassFirstAndItsWritesAreVisibleToTheCaller() {
        var seen: List<String>? = null
        var before: Any? = null
        val b = object : NativeBridge {
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? = error("plain form")
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?, objects: NativeObjects): Any? {
                val o = args[0] as DvmObject
                val fields = objects.instanceFields(o.type)!!
                seen = fields.map { it.ref.name }
                val a = fields.first { it.ref.name == "a" }.ref
                before = objects.get(o, a)
                objects.set(o, a, 6)
                return 100
            }
        }
        assertEquals(106, vm(b).invoke(src.method("LT;", "run()I")!!, emptyList()))
        assertEquals(listOf("tag", "a", "name"), seen)
        assertEquals(5, before)
    }

    @Test fun theReceiverIsAnEngineObjectAndItsFieldsCopyOutToo() {
        val b = object : NativeBridge {
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? = error("plain form")
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?, objects: NativeObjects): Any? {
                val o = receiver as DvmObject
                objects.set(o, objects.instanceFields(o.type)!!.first { it.ref.name == "a" }.ref, 9)
                return 0
            }
        }
        assertEquals(9, vm(b).invoke(src.method("LT;", "viaReceiver()I")!!, emptyList()))
    }

    @Test fun aBridgeWithOnlyThePlainCallStillRuns() {
        val b = object : NativeBridge {
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? = 1
        }
        assertEquals(1 + 5, vm(b).invoke(src.method("LT;", "run()I")!!, emptyList()))
    }

    @Test fun anOpaqueObjectReadsUnknownAndAnUnknownClassHasNoFieldList() {
        val b = object : NativeBridge {
            override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? = UnknownVal("I")
        }
        val v = vm(b)
        // the call could not run: the object becomes opaque and the caller reads Unknown, as before
        assertTrue(v.invoke(src.method("LT;", "run()I")!!, emptyList()) is UnknownVal)
        val objs = NativeObjects(v)
        assertNull(objs.instanceFields("Lno/Such;"))
        assertNotNull(objs.instanceFields("LO;"))
    }
}
