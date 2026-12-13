package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/**
 * Reflection sees the methods a class declares without a body: ART's getDeclaredMethod and getMethod return a
 * `native` or `abstract` method, and Method.invoke reaches the native bridge or the receiver's own override.
 */
class ReflectBodilessMethodsTest {
    private val lookup = """
            const-class v0, LN;
            const-string v1, "%NAME%"
            const/4 v2, 1
            new-array v2, v2, [Ljava/lang/Class;
            sget-object v3, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
            const/4 v4, 0
            aput-object v3, v2, v4
            invoke-virtual {v0, v1, v2}, Ljava/lang/Class;->getDeclaredMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
            move-result-object v0
    """

    private val source = TestDex.assemble(
        cls("LN;", staticMethod("find()Ljava/lang/Object;", 5, lookup.replace("%NAME%", "c") + "\n            return-object v0") +
            staticMethod("findMissing()I", 5, """
            :s
            """ + lookup.replace("%NAME%", "nope") + """
            :e
            const/4 v0, 1
            return v0
            :h
            move-exception v0
            const/4 v0, 2
            return v0
            .catch Ljava/lang/NoSuchMethodException; {:s .. :e} :h
        """) + staticMethod("viaNative(I)Ljava/lang/Object;", 6, lookup.replace("%NAME%", "c") + """
            const/4 v1, 0
            const/4 v2, 1
            new-array v2, v2, [Ljava/lang/Object;
            invoke-static {p0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v3
            const/4 v4, 0
            aput-object v3, v2, v4
            invoke-virtual {v0, v1, v2}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """) + staticMethod("count()I", 3, """
            const-class v0, LN;
            invoke-virtual {v0}, Ljava/lang/Class;->getDeclaredMethods()[Ljava/lang/reflect/Method;
            move-result-object v0
            array-length v0, v0
            return v0
        """) + ".method public static native c(I)C\n.end method\n"),
        ".class public interface abstract LI;\n.super Ljava/lang/Object;\n.method public abstract run(I)I\n.end method\n",
        cls("LImpl;", """
            .method public constructor <init>()V
                .registers 1
                invoke-direct {p0}, Ljava/lang/Object;-><init>()V
                return-void
            .end method
            .method public run(I)I
                .registers 3
                mul-int/lit8 v0, p1, 5
                return v0
            .end method
        """).replace(".super Ljava/lang/Object;", ".super Ljava/lang/Object;\n.implements LI;"),
        cls("LA;", staticMethod("viaAbstract(I)Ljava/lang/Object;", 7, """
            const-class v0, LI;
            const-string v1, "run"
            const/4 v2, 1
            new-array v2, v2, [Ljava/lang/Class;
            sget-object v3, Ljava/lang/Integer;->TYPE:Ljava/lang/Class;
            const/4 v4, 0
            aput-object v3, v2, v4
            invoke-virtual {v0, v1, v2}, Ljava/lang/Class;->getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
            move-result-object v0
            new-instance v1, LImpl;
            invoke-direct {v1}, LImpl;-><init>()V
            const/4 v2, 1
            new-array v2, v2, [Ljava/lang/Object;
            invoke-static {p0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v3
            const/4 v4, 0
            aput-object v3, v2, v4
            invoke-virtual {v0, v1, v2}, Ljava/lang/reflect/Method;->invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """)),
    )

    private val bridge = object : NativeBridge {
        val seen = ArrayList<String>()
        override fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?): Any? {
            seen += "$className.$methodName$signature"
            return ((args[0] as Int) * 3).toChar()
        }
    }

    private fun vm() = TestDex.context(source).newVm(nativeBridge = bridge, androidEnvUnknown = false)

    @Test fun getDeclaredMethodFindsANativeMethod() {
        assertInstanceOf(DvmMethodHandle::class.java, vm().invoke(TestDex.method(source, "LN;", "find()Ljava/lang/Object;")))
    }

    @Test fun aMethodThatIsNotDeclaredStillThrowsNoSuchMethod() {
        assertEquals(2, vm().invoke(TestDex.method(source, "LN;", "findMissing()I")))
    }

    @Test fun invokingTheNativeHandleReachesTheBridge() {
        val r = vm().invoke(TestDex.method(source, "LN;", "viaNative(I)Ljava/lang/Object;"), listOf(7))
        assertEquals(21.toChar(), r)
        assertEquals(listOf("N.c(I)C"), bridge.seen)
    }

    @Test fun getDeclaredMethodsListsTheNativeMethod() {
        assertEquals(5, vm().invoke(TestDex.method(source, "LN;", "count()I")))   // four bodies and the native
    }

    @Test fun anAbstractMethodIsFoundAndInvokedOnTheReceiversOverride() {
        assertEquals(35, vm().invoke(TestDex.method(source, "LA;", "viaAbstract(I)Ljava/lang/Object;"), listOf(7)))
    }
}
