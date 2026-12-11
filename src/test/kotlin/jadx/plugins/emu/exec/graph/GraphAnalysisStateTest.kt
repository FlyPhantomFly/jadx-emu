package jadx.plugins.emu.exec.graph

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Test

/** Each analysis starts clean: its allocation sites make new objects, not the previous analysis's. */
class GraphAnalysisStateTest {
    private val c = "LG;"
    private val source = TestDex.assemble(cls(c, staticMethod("boxedZeroBranch()I", 2, """
            const/4 v0, 0
            invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v0
            if-eqz v0, :isnull
            const/4 v1, 1
            return v1
            :isnull
            const/4 v1, 2
            return v1
        """) + staticMethod("merge(Z)Ljava/lang/Object;", 2, """
            if-eqz p0, :lit
            const/4 v0, 0
            invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object v0
            goto :join
            :lit
            const/4 v0, 0
            :join
            return-object v0
        """) + staticMethod("alloc()Ljava/lang/Object;", 1, """
            new-instance v0, LG;
            invoke-direct {v0}, LG;-><init>()V
            return-object v0
        """) + """
        .method public constructor <init>()V
            .registers 1
            invoke-direct {p0}, Ljava/lang/Object;-><init>()V
            return-void
        .end method
        """))

    @Test fun eachAnalysisAllocatesItsOwnObjects() {
        val m = TestDex.method(source, c, "alloc()Ljava/lang/Object;")
        val df = Dataflow(TestDex.context(source).newVm())
        val a = df.analyze(m).returnValue
        val b = df.analyze(m).returnValue
        assertNotSame(a, b)
    }
}
