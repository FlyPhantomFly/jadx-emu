package jadx.plugins.emu.exec.policy

import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe memo of yes/no policy answers, holding about [maxEntries] before it starts over (a few more can
 * slip in while several threads are storing at once).
 *
 * Only pure answers belong here: the same key must always give the same verdict, and computing one must
 * have no side effects. Two threads that miss on the same key both compute it and store the same answer.
 * The cache is cleared rather than evicted entry by entry, which is enough because a project only ever asks
 * about a few thousand distinct members.
 */
internal class VerdictCache<K : Any>(private val maxEntries: Int) {
    private val verdicts = ConcurrentHashMap<K, Boolean>()

    /**
     * The stored verdict for [key], or null if none.
     */
    operator fun get(key: K): Boolean? = verdicts[key]

    /**
     * Remember [verdict] for [key], clearing the cache first if it is full.
     */
    fun put(key: K, verdict: Boolean) {
        if (verdicts.size >= maxEntries) verdicts.clear()
        verdicts.putIfAbsent(key, verdict)
    }

    val size: Int get() = verdicts.size
}
