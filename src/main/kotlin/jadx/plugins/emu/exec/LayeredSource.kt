@file:JvmName("MethodSources")

package jadx.plugins.emu.exec

import jadx.plugins.emu.exec.model.DexMethod
import jadx.plugins.emu.exec.model.MethodRef

/**
 * A [MethodSource] that looks things up in [layers] in order, first hit wins, method by method: a patch layer can
 * replace one method of a class and the rest still comes from the layers behind it. Lookup, enumeration and
 * [isNative] agree, so a method [method] finds is the one [methodsOf], [methodsByName] and [allMethods] list.
 */
class LayeredSource(val layers: List<MethodSource>) : MethodSource {
    override fun method(classDesc: String, shortId: String): DexMethod? =
        layers.firstNotNullOfOrNull { it.method(classDesc, shortId) }

    override fun classInfo(classDesc: String): ClassInfo? =
        layers.firstNotNullOfOrNull { it.classInfo(classDesc) }

    override fun methodsByName(classDesc: String, name: String): List<DexMethod> =
        merged { it.methodsByName(classDesc, name) }

    override fun methodsOf(classDesc: String): List<DexMethod> =
        merged { it.methodsOf(classDesc) }

    override fun allMethods(): List<DexMethod> = merged { it.allMethods() }

    override fun bodilessMethodsOf(classDesc: String): List<MethodRef> {
        val seen = HashSet<String>()
        val out = ArrayList<MethodRef>()
        // a method a layer gives a body is not bodiless; the first layer to mention a signature decides
        val withBody = layers.flatMap { it.methodsOf(classDesc) }.mapTo(HashSet()) { it.ref.shortId }
        for (layer in layers) for (m in layer.bodilessMethodsOf(classDesc)) if (m.shortId !in withBody && seen.add(m.shortId)) out.add(m)
        return out
    }

    /** The layer in front decides: one that gives the method a body replaces a native behind it, one that declares it native keeps it native. */
    override fun isNative(classDesc: String, shortId: String): Boolean {
        for (layer in layers) {
            if (layer.method(classDesc, shortId) != null) return false
            if (layer.isNative(classDesc, shortId)) return true
        }
        return false
    }

    /** The methods [of] lists across the layers, each `class->shortId` from the first layer that has it. */
    private inline fun merged(of: (MethodSource) -> List<DexMethod>): List<DexMethod> {
        if (layers.size == 1) return of(layers[0])
        val seen = HashSet<String>()
        val out = ArrayList<DexMethod>()
        for (layer in layers) for (m in of(layer)) if (seen.add("${m.declClass}->${m.ref.shortId}")) out.add(m)
        return out
    }
}

/**
 * This source with [other] behind it: classes present in both come from this one.
 */
operator fun MethodSource.plus(other: MethodSource): MethodSource {
    val a = if (this is LayeredSource) layers else listOf(this)
    val b = if (other is LayeredSource) other.layers else listOf(other)
    return LayeredSource(a + b)
}
