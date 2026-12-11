package jadx.plugins.emu.exec

import jadx.plugins.emu.exec.model.MethodRef
import jadx.plugins.emu.exec.policy.SignatureSet
import jadx.plugins.emu.host.EmuOptions
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LogSinkDedupTest {
    private fun diag(kind: Diagnostic.Kind) =
        Diagnostic(kind, MethodRef("Ljava/lang/String;", "length", emptyList(), "I"), null, 0, "probe")

    @Test
    fun dedupIsKeyedOnKindAndCallee() {
        val sink = LogSink()
        repeat(6) {
            assertTrue(sink.shouldReport(diag(Diagnostic.Kind.UNCAUGHT)), "the first six stay visible")
        }
        assertFalse(sink.shouldReport(diag(Diagnostic.Kind.UNCAUGHT)), "the seventh repeat is deduped")
        assertTrue(
            sink.shouldReport(diag(Diagnostic.Kind.HOST_DENIED)),
            "a different kind at the same callee must not be swallowed by the dedup",
        )
    }
}
