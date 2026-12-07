package jadx.plugins.emu.exec.policy

import jadx.plugins.emu.exec.HostBoundary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.lang.reflect.Executable
import java.util.Random
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The cached [HostBoundary] and [SignatureSet] against [ReferenceBoundary] and [ReferenceSignatureSet], the
 * frozen 0.4.4 logic, over the real JDK and several policies.
 */
class PolicyCacheTest {

    /**
     * One policy, buildable as both the cached and the reference implementation.
     */
    private class Policy(
        val name: String,
        val deny: String = "",
        val allow: String = "",
        val random: Boolean = true,
        val time: Boolean = true,
        val env: Boolean = true,
        val enabled: Boolean = true,
    ) {
        fun boundary() = HostBoundary(
            SignatureSet.parse(deny, { HostBoundary.bundledText(it) }), SignatureSet.parse(allow, { HostBoundary.bundledText(it) }),
            random, time, env, enabled,
        )

        fun reference() = ReferenceBoundary(
            ReferenceSignatureSet.parse(deny, { HostBoundary.bundledText(it) }), ReferenceSignatureSet.parse(allow, { HostBoundary.bundledText(it) }),
            random, time, env, enabled,
        )

        override fun toString() = name
    }

    private val handwritten = listOf(
        Policy("default"),
        Policy("unrestricted", random = false, time = false, env = false),
        Policy("disabled", enabled = false),
        Policy(
            "deny overlay",
            deny = """
                java.util.concurrent.**
                java.lang.String
                java.util.Collection
                java.lang.Object#toString()
                java.lang.Integer#valueOf(**)
                java.util.Map#get(java.lang.Object)
                java.lang.Math#abs(int)
                java.lang.Character#isDigit(char)
                java.lang.Integer#MAX_VALUE
                java.lang.reflect.*
                java.math.*
                java.util.List#<init>(**)
            """.trimIndent(),
        ),
        Policy(
            "allow overlay",
            allow = """
                java.lang.System#currentTimeMillis()
                java.lang.System#nanoTime()
                java.util.Random
                java.io.File
                java.lang.Runtime#**
                java.lang.Thread
                java.lang.System#out
                java.nio.file.**
            """.trimIndent(),
        ),
        Policy("allow classes only", allow = "java.util.Random\njava.io.File\njava.lang.Thread\njava.util.logging.Logger"),
        Policy("allow globs only", allow = "java.nio.file.**\njava.util.logging.*\njava.net.http.**"),
        Policy("allow members only", allow = "java.lang.System#currentTimeMillis()\njava.lang.System#nanoTime()\njava.io.File#delete()\njava.lang.System#out"),
        Policy("allow any overload only", allow = "java.lang.Runtime#exec(**)\njava.lang.System#getProperty(**)\njava.io.File#list(**)"),
        Policy(
            "deny and allow",
            deny = "java.util.**\njava.lang.Object#hashCode()\njava.io.Serializable",
            allow = "java.util.ArrayList\njava.util.Map#get(java.lang.Object)\njava.util.List\njava.lang.Object#hashCode(**)",
        ),
        Policy(
            "bundled includes",
            deny = "@includeBundled emu-env\n@includeBundled emu-time\n@includeBundled emu-random",
            random = false, time = false, env = false,
        ),
        Policy(
            "legacy syntax",
            deny = "Ljava/lang/String;->length\nLjava/util/ArrayList;\nLjava/lang/Math;->abs",
            allow = "Ljava/util/ArrayList;->size",
        ),
    )

    /**
     * Policies built from random members of the sample, so entries of every kind land on classes the test
     * actually probes: whole classes, exact members, any-overload members, fields and package globs.
     */
    private fun generated(seed: Long): Policy {
        val rnd = Random(seed)
        val classes = JdkSample.classes
        fun cls() = classes[rnd.nextInt(classes.size)]
        fun exec(c: Class<*>): String? {
            val ms = JdkSample.membersOf(c)
            if (ms.isEmpty()) return null
            val m = ms[rnd.nextInt(ms.size)]
            val name = if (m is java.lang.reflect.Constructor<*>) "<init>" else m.name
            return "${c.name}#$name(${m.parameterTypes.joinToString(",") { it.typeName }})"
        }
        fun lines(whole: Int, exact: Int, any: Int, fields: Int, globs: Int): String {
            val out = ArrayList<String>()
            repeat(whole) { out += cls().name }
            repeat(exact) { exec(cls())?.let { out += it } }
            repeat(any) { exec(cls())?.let { out += it.substringBefore('(') + "(**)" } }
            repeat(fields) { val c = cls(); JdkSample.fieldsOf(c).randomOrNull(rnd)?.let { out += "${c.name}#${it.name}" } }
            repeat(globs) {
                val pkg = cls().name.substringBeforeLast('.', "")
                if (pkg.isNotEmpty()) out += if (rnd.nextBoolean()) "$pkg.**" else "$pkg.*"
            }
            return out.joinToString("\n")
        }
        return Policy("generated $seed", deny = lines(40, 30, 20, 10, 6), allow = lines(15, 25, 15, 5, 2), random = rnd.nextBoolean(), time = rnd.nextBoolean())
    }

    private fun policy(name: String): Policy = handwritten.first { it.name == name }

    private fun <T> List<T>.randomOrNull(rnd: Random): T? = if (isEmpty()) null else this[rnd.nextInt(size)]

    private fun compare(policy: Policy, sample: List<Class<*>>) {
        val ref = policy.reference()
        val fast = policy.boundary()
        val first = JdkSample.probes(sample)
        val expected = first.map { ref.denial(it.member, it.receiver) }
        // cold: every lookup misses
        for ((i, p) in first.withIndex()) check(policy, "cold", fast.denial(p.member, p.receiver), expected[i], p)
        // warm: equal but not identical members, as a later host call would present them
        val again = JdkSample.probes(sample)
        assertEquals(first.size, again.size)
        for ((i, p) in again.withIndex()) check(policy, "warm", fast.denial(p.member, p.receiver), expected[i], p)
        // reversed, through canExecute
        for (i in again.indices.reversed()) {
            val p = again[i]
            assertEquals(expected[i] == null, fast.canExecute(p.member, p.receiver), "$policy canExecute ${p.member} recv=${p.receiver}")
        }
        // classes
        for (c in sample + JdkSample.extraClasses) {
            assertEquals(ref.canHandle(c), fast.canHandle(c), "$policy canHandle $c")
            assertEquals(ref.canHandle(c), fast.canHandle(c), "$policy canHandle again $c")
            assertEquals(ref.inNamespace(c), fast.inNamespace(c), "$policy inNamespace $c")
        }
        // static and instance fields
        for (c in sample + JdkSample.extraClasses) for (f in JdkSample.fieldsOf(c)) {
            val want = ref.canRead(f)
            assertEquals(want, fast.canRead(f), "$policy canRead cold $f")
            assertEquals(want, fast.canRead(c.getDeclaredField(f.name)), "$policy canRead warm $f")
        }
        assertEquals(ref.reallowed(), fast.reallowed(), "$policy reallowed")
    }

    private fun check(policy: Policy, phase: String, got: String?, want: String?, p: JdkSample.Probe) {
        if (got != want) fail<Unit>("$policy $phase: ${p.member} recv=${p.receiver} expected=$want got=$got")
    }

    @Test
    fun defaultPolicyMatchesReferenceOnAllSampledClasses() = compare(policy("default"), JdkSample.classes)

    @Test
    fun unrestrictedAndDisabledPoliciesMatchReference() {
        compare(policy("unrestricted"), JdkSample.spread(1000))
        compare(policy("disabled"), JdkSample.spread(300))
    }

    @Test
    fun userEntriesMatchReference() {
        for (p in handwritten.filter { it.name !in setOf("default", "unrestricted", "disabled") }) compare(p, JdkSample.spread(1000))
    }

    @Test
    fun answersStayCorrectAcrossCacheResets() {
        // more distinct (member, receiver) pairs than the cache holds, so it starts over at least once
        val policy = policy("default")
        val ref = policy.reference()
        val fast = policy.boundary()
        val receivers = listOf(null, Any::class.java, String::class.java, java.util.ArrayList::class.java, java.io.File::class.java)
        val members = JdkSample.classes.flatMap { JdkSample.membersOf(it) }
        val expected = ArrayList<String?>(members.size * receivers.size)
        for (m in members) for (r in receivers) expected += ref.denial(m, r)
        assertTrue(expected.size > 150_000, "need more pairs than the cache holds, got ${expected.size}")
        var i = 0
        for (m in members) for (r in receivers) { assertEquals(expected[i], fast.denial(m, r), "pass 1 $m recv=$r"); i++ }
        assertTrue(fast.cachedVerdicts() < expected.size, "the cache should have started over")
        i = expected.size
        for (m in members.asReversed()) for (r in receivers.asReversed()) { i--; assertEquals(expected[i], fast.denial(m, r), "pass 2 $m recv=$r") }
    }

    @Test
    fun generatedPoliciesMatchReference() {
        for (seed in 1L..6L) compare(generated(seed), JdkSample.spread(800))
    }

    @Test
    fun matchesClassAgreesForEveryKindOfClass() {
        for (p in handwritten + generated(11) + generated(12)) {
            val ref = ReferenceSignatureSet.parse(p.deny, { HostBoundary.bundledText(it) })
            val fast = SignatureSet.parse(p.deny, { HostBoundary.bundledText(it) })
            for (c in JdkSample.classes + JdkSample.extraClasses) {
                val want = ref.matchesClass(c)
                assertEquals(want, fast.matchesClass(c), "${p.name} matchesClass $c")
                assertEquals(want, fast.matchesClass(c), "${p.name} matchesClass again $c")
            }
            assertEquals(ref.isEmpty(), fast.isEmpty())
            assertEquals(ref.entries(), fast.entries())
        }
    }

    @Test
    fun concurrentLookupsOnAColdBoundaryAgreeWithReference() {
        val policy = policy("deny and allow")
        val ref = policy.reference()
        val probes = JdkSample.probes(JdkSample.spread(1500))
        val expected = probes.map { ref.denial(it.member, it.receiver) }
        val fast = policy.boundary()
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val start = CountDownLatch(1)
            val jobs = (0 until threads).map { t ->
                pool.submit(
                    Callable {
                        val order = probes.indices.shuffled(Random(t.toLong()))
                        start.await()
                        var bad: String? = null
                        for (i in order) {
                            val p = probes[i]
                            val got = fast.denial(p.member, p.receiver)
                            if (got != expected[i] && bad == null) bad = "${p.member} recv=${p.receiver} expected=${expected[i]} got=$got"
                            if (i % 7 == 0) fast.canHandle(p.member.declaringClass)
                        }
                        bad
                    },
                )
            }
            start.countDown()
            for (j in jobs) assertNull(j.get(120, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun concurrentClassChecksOnAColdSetAgreeWithReference() {
        val text = policy("deny overlay").deny
        val ref = ReferenceSignatureSet.parse(text)
        val fast = SignatureSet.parse(text)
        val classes = JdkSample.classes + JdkSample.extraClasses
        val want = classes.map { ref.matchesClass(it) }
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val start = CountDownLatch(1)
            val jobs = (0 until threads).map { t ->
                pool.submit(
                    Callable {
                        val order = classes.indices.shuffled(Random(100L + t))
                        start.await()
                        order.count { fast.matchesClass(classes[it]) != want[it] }
                    },
                )
            }
            start.countDown()
            for (j in jobs) assertEquals(0, j.get(120, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
    }

    private fun m(cls: Class<*>, name: String, vararg params: Class<*>): Executable = cls.getMethod(name, *params)

    private open class MyList : java.util.ArrayList<String>()

    @Test
    fun nullAndClassReceiversAreDifferentKeys() {
        val size = m(java.util.AbstractCollection::class.java, "size")
        val deny = "java.util.ArrayList"
        for (order in listOf(listOf(null, java.util.ArrayList::class.java), listOf(java.util.ArrayList::class.java, null))) {
            val h = HostBoundary(deny = SignatureSet.parse(deny))
            for (recv in order) {
                val want = if (recv == null) null else HostBoundary.DENIED
                assertEquals(want, h.denial(size, recv), "recv=$recv in order $order")
                assertEquals(want, h.denial(size, recv), "recv=$recv again in order $order")
            }
            assertEquals(HostBoundary.DENIED, h.denial(size, MyList::class.java), "subclass of a denied class")
            assertNull(h.denial(size, java.util.LinkedList::class.java), "unrelated class")
            assertNull(h.denial(size, null), "null after the others")
        }
    }

    @Test
    fun overloadsAreDifferentKeys() {
        val text = "java.lang.String#valueOf(int)"
        val ofInt = m(String::class.java, "valueOf", Int::class.javaPrimitiveType!!)
        val ofChar = m(String::class.java, "valueOf", Char::class.javaPrimitiveType!!)
        for (flip in listOf(false, true)) {
            val h = HostBoundary(deny = SignatureSet.parse(text))
            val pair = if (flip) listOf(ofChar, ofInt) else listOf(ofInt, ofChar)
            repeat(2) {
                for (e in pair) assertEquals(if (e === ofInt) HostBoundary.DENIED else null, h.denial(e), "$e")
            }
        }
    }

    @Test
    fun freshCopiesOfAMemberShareOneEntry() {
        val h = HostBoundary()
        repeat(500) { assertNull(h.denial(String::class.java.getMethod("length"))) }
        assertEquals(1, h.cachedVerdicts())
        repeat(500) { assertEquals(HostBoundary.DENIED, h.denial(System::class.java.getMethod("nanoTime"))) }
        assertEquals(2, h.cachedVerdicts())
        repeat(500) { assertTrue(h.canRead(Int::class.javaObjectType.getField("MAX_VALUE"))) }
        assertEquals(3, h.cachedVerdicts())
    }

    @Test
    fun answersOutsideTheCacheAreNotStored() {
        val outside = m(org.junit.jupiter.api.Assertions::class.java, "fail")
        val h = HostBoundary()
        repeat(3) { assertEquals(HostBoundary.OUTSIDE_NAMESPACE, h.denial(outside)) }
        assertFalse(h.canRead(javax.swing.JFrame::class.java.getField("EXIT_ON_CLOSE")))
        val off = HostBoundary.disabled()
        repeat(3) {
            assertEquals(HostBoundary.DISABLED, off.denial(m(String::class.java, "length")))
            assertFalse(off.canRead(Int::class.javaObjectType.getField("MAX_VALUE")))
        }
        assertEquals(0, h.cachedVerdicts())
        assertEquals(0, off.cachedVerdicts())
    }

    @Test
    fun allowOverridesDenyAndStaysStable() {
        val h = HostBoundary(allow = SignatureSet.parse("java.lang.System#currentTimeMillis()"))
        val now = m(System::class.java, "currentTimeMillis")
        val nano = m(System::class.java, "nanoTime")
        repeat(3) {
            assertNull(h.denial(now))
            assertEquals(HostBoundary.DENIED, h.denial(nano))
            assertFalse(h.canRead(System::class.java.getField("out")))
        }
        val reallowed = HostBoundary(allow = SignatureSet.parse("java.lang.System#out"))
        repeat(2) { assertTrue(reallowed.canRead(System::class.java.getField("out"))) }
        assertFalse(reallowed.canRead(System::class.java.getField("err")))
    }

    @Test
    fun separateBoundariesDoNotShareVerdicts() {
        val len = m(String::class.java, "length")
        val strict = HostBoundary(deny = SignatureSet.parse("java.lang.String#length()"))
        val plain = HostBoundary()
        repeat(2) {
            assertEquals(HostBoundary.DENIED, strict.denial(len))
            assertNull(plain.denial(len))
        }
        assertTrue(strict.canHandle(String::class.java))
    }
}
