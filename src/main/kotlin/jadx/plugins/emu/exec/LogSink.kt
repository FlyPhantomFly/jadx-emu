package jadx.plugins.emu.exec

import org.slf4j.LoggerFactory
import java.util.Collections

/**
 * Logs deny-list hits at WARN and other unexecuted host calls at DEBUG, once per callee.
 */
class LogSink : DiagnosticSink {
    private val reported: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val counts: MutableMap<String, Int> = java.util.concurrent.ConcurrentHashMap()

    override fun report(d: Diagnostic) {
        when (d.kind) {
            Diagnostic.Kind.HOST_DENIED -> once(d) { LOG.warn("jadx-emu: {} is denied by host policy; use host.allow, a stub or a hook to run it", callee(d)) }
            Diagnostic.Kind.HOST_OUTSIDE_NAMESPACE, Diagnostic.Kind.HOST_NOT_FOUND, Diagnostic.Kind.MISSING_STUB ->
                once(d) { LOG.debug("jadx-emu: {} not executed: {}", callee(d), d.detail) }
            Diagnostic.Kind.HANDLER_FAILED -> once(d) { LOG.warn("jadx-emu: hook or stub for {} failed: {}", callee(d), d.detail) }
            // aborts and unknown-input refusals are the two things that silently stall a recovery; the
            // diagnostic detail carries the exact reason ("step limit", "depth limit", "unknown args", …)
            Diagnostic.Kind.ABORTED, Diagnostic.Kind.UNCAUGHT, Diagnostic.Kind.HOST_UNKNOWN_INPUT, Diagnostic.Kind.HOST_THREW ->
                once(d) { LOG.debug("jadx-emu: {} {}: {} at {}", d.kind, callee(d), d.detail, d.site ?: "(top level)") }
            else -> {}
        }
    }

    private fun callee(d: Diagnostic): String = "${d.ref.declClass}->${d.ref.shortId}"

    private inline fun once(d: Diagnostic, log: () -> Unit) {
        if (shouldReport(d)) log()
    }

    /**
     * Dedup keyed on KIND plus callee: six DEBUG events for a callee must not swallow a later
     * WARN-level HOST_DENIED at the same member. Repeats of one kind stay visible for the first
     * few call sites.
     */
    internal fun shouldReport(d: Diagnostic): Boolean {
        val key = "${d.kind}:${callee(d)}"
        if (reported.add(key)) return true
        val n = counts.merge(key, 1, Int::plus) ?: 0
        return n <= 5
    }

    private companion object {
        val LOG = LoggerFactory.getLogger(LogSink::class.java)
    }
}
