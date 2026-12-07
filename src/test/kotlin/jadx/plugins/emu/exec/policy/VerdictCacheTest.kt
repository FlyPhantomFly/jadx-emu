package jadx.plugins.emu.exec.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class VerdictCacheTest {
    @Test
    fun storesBothVerdicts() {
        val c = VerdictCache<String>(10)
        assertNull(c["a"])
        c.put("a", true)
        c.put("b", false)
        assertEquals(true, c["a"])
        assertEquals(false, c["b"])
        assertEquals(2, c.size)
    }

    @Test
    fun firstStoredVerdictForAKeyWins() {
        val c = VerdictCache<String>(10)
        c.put("a", true)
        c.put("a", false)
        assertEquals(true, c["a"])
        assertEquals(1, c.size)
    }

    @Test
    fun startsOverWhenFull() {
        val c = VerdictCache<Int>(4)
        for (i in 0 until 4) c.put(i, i % 2 == 0)
        assertEquals(4, c.size)
        assertEquals(true, c[0])
        c.put(4, true)
        assertEquals(1, c.size)
        assertNull(c[0])
        assertEquals(true, c[4])
        for (i in 5 until 100) { c.put(i, false); assertTrue(c.size <= 4) }
    }

    @Test
    fun answersStayCorrectUnderContention() {
        val c = VerdictCache<Int>(64)
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val start = CountDownLatch(1)
            val jobs = (0 until threads).map { t ->
                pool.submit(
                    Callable {
                        start.await()
                        var wrong = 0
                        for (round in 0 until 20_000) {
                            val k = (round * 31 + t * 7) % 500
                            val want = k % 3 == 0
                            val got = c[k]
                            if (got != null && got != want) wrong++
                            if (got == null) c.put(k, want)
                        }
                        wrong
                    },
                )
            }
            start.countDown()
            for (j in jobs) assertEquals(0, j.get(60, TimeUnit.SECONDS))
            assertTrue(c.size <= 64 + threads, "size ${c.size}")
        } finally {
            pool.shutdownNow()
        }
    }
}
