package jadx.plugins.emu.exec.policy

import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files

/**
 * Real JDK material for the policy tests: the `java.*` and `javax.crypto.*` classes of `java.base` (loaded
 * without initialisation), their declared members, and (member, receiver) probes built from them.
 */
object JdkSample {
    /**
     * A member and the class of the object it is called on, as the engine would pass them to the policy.
     */
    class Probe(val member: Executable, val receiver: Class<*>?)

    val classes: List<Class<*>> by lazy {
        val fs = FileSystems.getFileSystem(URI.create("jrt:/"))
        val names = ArrayList<String>()
        for (root in listOf("/modules/java.base/java", "/modules/java.base/javax/crypto")) {
            Files.walk(fs.getPath(root)).use { paths ->
                paths.map { it.toString() }.filter { it.endsWith(".class") }
                    .forEach { names += it.removePrefix("/modules/java.base/").removeSuffix(".class").replace('/', '.') }
            }
        }
        names.sort()
        names.mapNotNull { runCatching { Class.forName(it, false, null) }.getOrNull() }
    }

    /**
     * Classes that are outside the host namespace, plus array, primitive and interface types.
     */
    val extraClasses: List<Class<*>> = listOf(
        javax.swing.JFrame::class.java, javax.net.ssl.SSLContext::class.java, org.junit.jupiter.api.Assertions::class.java,
        kotlin.Pair::class.java, Int::class.javaPrimitiveType!!, Void.TYPE,
        IntArray::class.java, Array<String>::class.java, Array<Array<ByteArray>>::class.java,
        Runnable::class.java, java.util.Map.Entry::class.java, Thread.State::class.java,
    )

    /**
     * Declared methods and constructors of [c], sorted so that a run is the same on every JVM (reflection does
     * not promise an order). New objects each call.
     */
    fun membersOf(c: Class<*>): List<Executable> = runCatching {
        ArrayList<Executable>().apply { addAll(c.declaredMethods); addAll(c.declaredConstructors) }.sortedBy { it.toString() }
    }.getOrDefault(emptyList())

    fun fieldsOf(c: Class<*>): List<Field> = runCatching { c.declaredFields.sortedBy { it.name } }.getOrDefault(emptyList())

    /**
     * Up to [maxClasses] evenly spread classes, so a limit keeps the mix of packages.
     */
    fun spread(maxClasses: Int): List<Class<*>> {
        val all = classes
        if (all.size <= maxClasses) return all
        val step = all.size.toDouble() / maxClasses
        return List(maxClasses) { all[(it * step).toInt()] }
    }

    /**
     * Probes for the members of [sample]: each with no receiver, with its own class, with two subtypes and with
     * one unrelated class. Members are fetched again on every call, as the engine does, so two calls give equal
     * but not identical objects in the same order.
     */
    fun probes(sample: List<Class<*>>): List<Probe> {
        val subtypes = HashMap<Class<*>, MutableList<Class<*>>>()
        for (d in classes) {
            val seen = HashSet<Class<*>>()
            val todo = ArrayDeque<Class<*>>().apply { add(d) }
            while (todo.isNotEmpty()) {
                val c = todo.removeLast()
                if (!seen.add(c)) continue
                if (c !== d) subtypes.getOrPut(c) { ArrayList() }.let { if (it.size < 2) it += d }
                c.superclass?.let { todo.addLast(it) }
                c.interfaces.forEach { todo.addLast(it) }
            }
        }
        val foreign = listOf(java.util.ArrayList::class.java, java.io.File::class.java, Thread::class.java, String::class.java, Any::class.java)
        val out = ArrayList<Probe>()
        var n = 0
        for (c in sample) for (m in membersOf(c)) {
            out += Probe(m, null)
            out += Probe(m, c)
            subtypes[c]?.forEach { out += Probe(m, it) }
            out += Probe(m, foreign[n++ % foreign.size])
        }
        return out
    }
}
