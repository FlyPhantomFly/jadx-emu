package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.run
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * E11: a field reference may name a subclass for a field declared on a superclass (the
 * obfuscated/repackaged dex pattern). The engine keyed field reads and writes by the named
 * class, so a write through the declaring class and a read through the subclass (or the
 * reverse) missed each other and produced the default value instead of the stored one.
 */
class E11InheritedFieldKeysTest {
    private val source = TestDex.assemble(
        cls("LBase;", """
        .field public static s:Ljava/lang/String;
        .field public f:Ljava/lang/String;
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
    """),
        cls("LSub;", """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, LBase;-><init>()V
            return-void
        .end method
    """, "LBase;"),
        cls("LApp;", staticMethod("go()Ljava/lang/String;", 3, """
        const-string v0, "hi"
        sput-object v0, LBase;->s:Ljava/lang/String;
        sget-object v0, LSub;->s:Ljava/lang/String;
        return-object v0
    """) + staticMethod("goInstance()Ljava/lang/String;", 5, """
        new-instance v0, LSub;
        invoke-direct {v0}, LSub;-><init>()V
        const-string v1, "hey"
        iput-object v1, v0, LBase;->f:Ljava/lang/String;
        iget-object v1, v0, LSub;->f:Ljava/lang/String;
        return-object v1
    """)),
    )

    @Test
    fun staticInheritedFieldNamedViaSubclassReadsBack() {
        assertEquals("hi", run(source, "LApp;", "go()Ljava/lang/String;"))
    }

    @Test
    fun instanceInheritedFieldNamedViaSubclassReadsBack() {
        assertEquals("hey", run(source, "LApp;", "goInstance()Ljava/lang/String;"))
    }
}
