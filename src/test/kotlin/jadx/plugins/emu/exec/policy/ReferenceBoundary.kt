package jadx.plugins.emu.exec.policy

import jadx.plugins.emu.exec.HostBoundary
import java.lang.reflect.Executable
import java.lang.reflect.Field

/**
 * Frozen copy of the 0.4.4 `HostBoundary` decision logic over [ReferenceSignatureSet], with no caching. It is
 * the oracle for the differential tests. Do not optimise it; see [ReferenceSignatureSet].
 */
class ReferenceBoundary(
    private val deny: ReferenceSignatureSet = ReferenceSignatureSet.EMPTY,
    private val allow: ReferenceSignatureSet = ReferenceSignatureSet.EMPTY,
    private val restrictRandom: Boolean = true,
    private val restrictTime: Boolean = true,
    private val restrictEnv: Boolean = true,
    private val enabled: Boolean = true,
) {
    private val denied: ReferenceSignatureSet = ReferenceSignatureSet.union(
        listOfNotNull(
            bundled("emu-unsafe"),
            bundled("emu-random").takeIf { restrictRandom },
            bundled("emu-time").takeIf { restrictTime },
            bundled("emu-env").takeIf { restrictEnv },
            deny,
        ),
    )

    fun canHandle(cls: Class<*>): Boolean = enabled && inNamespace(cls) && (!denied.matchesClass(cls) || allow.matchesClass(cls))

    fun canExecute(m: Executable, receiverClass: Class<*>? = null): Boolean = denial(m, receiverClass) == null

    fun denial(m: Executable, receiverClass: Class<*>? = null): String? = when {
        !enabled -> HostBoundary.DISABLED
        !inNamespace(m.declaringClass) -> HostBoundary.OUTSIDE_NAMESPACE
        denied.matches(m, receiverClass) && !allow.matches(m, receiverClass) -> HostBoundary.DENIED
        else -> null
    }

    fun canRead(f: Field): Boolean = enabled && inNamespace(f.declaringClass) && (!denied.matches(f) || allow.matches(f))

    fun reallowed(): List<String> = allow.entries()

    fun inNamespace(cls: Class<*>): Boolean {
        val n = cls.name
        return n.startsWith("java.") || n.startsWith("javax.crypto.")
    }

    private companion object {
        fun bundled(name: String): ReferenceSignatureSet =
            ReferenceSignatureSet.parse(HostBoundary.bundledText(name) ?: throw IllegalStateException("missing bundled policy $name"), { HostBoundary.bundledText(it) })
    }
}
