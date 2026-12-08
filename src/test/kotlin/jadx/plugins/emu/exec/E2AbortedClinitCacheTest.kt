package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.api.Hooks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * E2: a `<clinit>` that hits a limit (or throws) leaves partial statics. It must not be cached
 * as a finished snapshot: a later VM with its own limits must retry, and the failure must be
 * visible as a diagnostic. Before, the aborted run's partial statics were served to every later
 * VM from the same context with no diagnostic.
 */
class E2AbortedClinitCacheTest {
    private val source = TestDex.assemble(cls("LC;", """
        .field public static a:I
        .field public static b:I
        .method static constructor <clinit>()V
            .registers 3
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
    """))

    @Test
    fun abortedClinitIsNotCachedAsFinished() {
        val diags = mutableListOf<Diagnostic>()
        val ec = EngineContext(source, ExecLimits(), HostBoundary(), Hooks())
        ec.diagnostics += DiagnosticSink { diags.add(it) }

        // the small-limit VM aborts inside the loop (after a=1, before b=2)
        val small = ec.newVm(ExecLimits(maxSteps = 100, maxMillis = 5_000L, maxDepth = 8), androidEnvUnknown = false)
        assertEquals(0, small.getStatic("LC;->b"), "the aborted initializer never reached b")
        assertTrue(
            diags.any { it.kind == Diagnostic.Kind.ABORTED && it.detail.contains("not cached") },
            "the abort must be surfaced: ${diags.map { it.detail }}",
        )

        // a later VM with room to finish must retry and see the finished initializer
        val big = ec.newVm(ExecLimits(maxSteps = 1_000_000, maxMillis = 30_000L, maxDepth = 32), androidEnvUnknown = false)
        assertEquals(2, big.getStatic("LC;->b"), "the finished initializer's value must not be masked by the aborted cache")
    }
}
