package jadx.plugins.emu.exec

import jadx.plugins.emu.exec.runtime.WideHigh

/**
 * Register file of one method activation.
 *
 * @property regs register values; wide values occupy the lower register with [WideHigh] in the upper one
 * @property result value produced by the last invoke or `filled-new-array`, consumed by `move-result*`
 * @property resultType descriptor of [result]
 * @property pendingException exception delivered to a handler, consumed by `move-exception`
 */
class Frame(size: Int) {
    val regs: Array<Any?> = arrayOfNulls(size)

    /**
     * Per-slot reference provenance. Dalvik's `const/4 0` produces the special
     * "IntegerLit" value that the verifier unifies with null when a reference-consuming
     * instruction reads it. The engine's frame slots are untyped `Any?`, so a moved int 0
     * is indistinguishable from a host-boxed Integer by value alone; this bit tracks
     * which slots hold values PRODUCED as references (const-string/class, new-instance,
     * new-array, object field/array reads, reference-typed params, host returns with a
     * reference return type). Slots NOT marked hold int-ish values: when a
     * reference-consuming op reads an unmarked slot holding a boxed Integer, that is the
     * dalvik null encoding and it is treated as null. The bit is bookkeeping only — the
     * conversion happens at the consuming ops, never at const.
     */
    val ref: java.util.BitSet = java.util.BitSet(size)
    fun isRef(r: Int): Boolean = ref.get(r)
    fun markRef(r: Int) { ref.set(r) }

    var result: Any? = null
    var resultType: String? = null
    var pendingException: Any? = null

    /**
     * Read register [r].
     */
    fun get(r: Int): Any? = regs[r]

    /**
     * Write a non-wide value to register [r]. Clears the reference-provenance bit: slots
     * are int-ish by default; the reference-producing ops re-mark explicitly after the
     * write (the bit is bookkeeping — the conversion happens at the consuming ops).
     */
    fun set(r: Int, v: Any?) { regs[r] = v; ref.clear(r) }

    /**
     * Write a wide value to the register pair starting at [r].
     */
    fun setWide(r: Int, v: Any?) {
        regs[r] = v
        if (r + 1 < regs.size) regs[r + 1] = WideHigh
    }

    /**
     * Snapshot this frame: register values, reference provenance, result and pending exception.
     * Consumers that fork a step (abstract analyses) must use this instead of a fresh [Frame],
     * which would lose the provenance bits (E3e).
     */
    fun copy(): Frame = Frame(regs.size).also { c ->
        System.arraycopy(regs, 0, c.regs, 0, regs.size)
        c.ref.or(ref)
        c.result = result
        c.resultType = resultType
        c.pendingException = pendingException
    }

    /**
     * Adopt the register state of [other]. A caller that had to hand a modified view of this
     * frame to a consumer (an abstract resolver that may replace an `UninitHost` placeholder)
     * uses this to keep the consumer's register writes.
     */
    fun copyFrom(other: Frame) {
        System.arraycopy(other.regs, 0, regs, 0, regs.size)
        ref.clear()
        ref.or(other.ref)
        result = other.result
        resultType = other.resultType
        pendingException = other.pendingException
    }

    /**
     * Replace every register holding exactly [old] (by identity) with [new].
     * Used when an [jadx.plugins.emu.exec.runtime.UninitHost] placeholder becomes a real object.
     */
    fun replace(old: Any?, new: Any?) {
        if (old == null) return
        for (i in regs.indices) if (regs[i] === old) regs[i] = new
    }
}
