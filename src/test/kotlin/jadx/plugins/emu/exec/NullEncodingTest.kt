package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.exec.runtime.DvmThrowable
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Test

/**
 * The dalvik null-encoding fix: `const/4 0` moved as an object (move-object) is the
 * verifier's IntegerLit value — a null reference when consumed by reference ops
 * (check-cast, aput-object, invoke receiver, iput/sput-object, if-eqz/nez), while the
 * same slot stays a real int for numeric ops. The conversion happens at the consuming
 * ops, never at const. A REAL boxed Integer (produced as a reference, e.g. via
 * move-result from a host Integer return) still fails a reference check-cast.
 */
class NullEncodingTest {
    private val c = "LT;"

    private val m = staticMethod("constZeroMovedAndCastToRefArray()Ljava/lang/Object;", 4, """
        const/4 v0, 0
        move-object v1, v0
        check-cast v1, [Ljava/lang/Object;
        return-object v1
    """) + staticMethod("constZeroAsInvokeReceiver()Ljava/lang/Object;", 4, """
        const/4 v0, 0
        invoke-virtual {v0}, LT;->id()Ljava/lang/Object;
        move-result-object v1
        return-object v1
    """) + staticMethod("constZeroAputObject()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [Ljava/lang/Object;
        const/4 v1, 0
        const/4 v2, 0
        aput-object v1, v0, v2
        aget-object v3, v0, v2
        return-object v3
    """) + staticMethod("constZeroIfEqzTaken()Ljava/lang/Object;", 4, """
        const/4 v0, 0
        move-object v1, v0
        if-eqz v1, :taken
        const-string v1, "not-taken"
        return-object v1
        :taken
        const-string v1, "taken"
        return-object v1
    """) + staticMethod("realIntegerStillThrowsCCE()Ljava/lang/Object;", 4, """
        const/4 v0, 0
        invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v1
        check-cast v1, [Ljava/lang/Object;
        return-object v1
    """) + staticMethod("realIntegerKeptAsObject()Ljava/lang/Object;", 4, """
        const/4 v0, 7
        invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v1
        return-object v1
    """) + staticMethod("numericUseOfConstZeroStaysInt()I", 3, """
        const/4 v0, 0
        add-int/lit8 v0, v0, 5
        return v0
    """) + staticMethod("hostIntegerParamIntoCheckCast()Ljava/lang/Object;", 4, """
        const/16 v0, 0
        invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v1
        invoke-static {v1}, LT;->id2(Ljava/lang/Integer;)Ljava/lang/Integer;
        move-result-object v1
        check-cast v1, [Ljava/lang/Object;
        return-object v1
    """) + staticMethod("id2ParamIsMarkedReference(Ljava/lang/Integer;)Ljava/lang/Object;", 3, """
        return-object p0
    """) + staticMethod("id()Ljava/lang/Object;", 2, """
        return-object p0
    """)

    // LT;.id2 is static and takes the Integer through a reference-typed param — the
    // callee's frame marks the slot REF (bindParams), so the callee returns the object
    // and the caller's check-cast still sees a real boxed Integer.
    private val id2 = staticMethod("id2(Ljava/lang/Integer;)Ljava/lang/Integer;", 2, """
        return-object p0
    """)

    private val instBody = """
        .field public static last:Ljava/lang/Object;
        .method public id()Ljava/lang/Object;
            .registers 2
            sput-object p0, LT;->last:Ljava/lang/Object;
            return-object p0
        .end method
    """ + staticMethod("staleMarkThenConstZeroCast()Ljava/lang/Object;", 4, """
        const/4 v0, 0
        invoke-static {v0}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v0
        const/4 v0, 0
        move-object v1, v0
        check-cast v1, [Ljava/lang/Object;
        return-object v1
    """)

    private val source = TestDex.assemble(cls(c, instBody + m + id2))

    /** The exact FaceTec chain: const/4 0 → move-object → check-cast to an array type
     *  — the null encoding passes the cast and the method returns null. */
    @Test
    fun constZeroMovedAndCastToRefArray_passesAsNull() {
        assertNull(TestDex.run(source, c, "constZeroMovedAndCastToRefArray()Ljava/lang/Object;"))
    }

    /** The invoke-receiver case: a const/4-0 receiver moved as an object reaches the
     *  emulated callee as null, not as a boxed Integer. */
    @Test
    fun constZeroAsInvokeReceiver_reachesCalleeAsNull() {
        assertNull(TestDex.run(source, c, "constZeroAsInvokeReceiver()Ljava/lang/Object;"))
    }

    /** aput-object of the null encoding stores a null element. */
    @Test
    fun constZeroAputObject_storesNull() {
        assertNull(TestDex.run(source, c, "constZeroAputObject()Ljava/lang/Object;"))
    }

    /** if-eqz on the null encoding is taken (null == 0 == "no object"). */
    @Test
    fun constZeroIfEqz_taken() {
        assertEquals("taken", TestDex.run(source, c, "constZeroIfEqzTaken()Ljava/lang/Object;"))
    }

    /** Negative: a REAL boxed Integer (produced as a reference via move-result) still
     *  throws ClassCastException against an array type. */
    @Test
    fun realIntegerStillThrowsCCE() {
        // the CCE is raised (assign=false) and, per Vm.invoke's contract, surfaces as
        // UNKNOWN with an UNCAUGHT diagnostic — not as a thrown exception
        assertInstanceOf(UnknownVal::class.java, TestDex.run(source, c, "realIntegerStillThrowsCCE()Ljava/lang/Object;"))
    }

    /** A real boxed Integer survives as an object when no reference op consumes it. */
    @Test
    fun realIntegerKeptAsObject() {
        assertEquals(7, TestDex.run(source, c, "realIntegerKeptAsObject()Ljava/lang/Object;"))
    }

    /** The stale-mark case: a register whose PREVIOUS occupant was reference-marked
     *  (here: a host Integer via move-result) is overwritten by const/4 0, moved as an
     *  object, and cast to an array type. The slot write must clear the provenance bit
     *  so the null encoding passes the cast; a stale REF mark would make the gate see a
     *  "reference" Integer(0) and throw the CCE (the DiskBasedCache1.attachBaseContext@81
     *  shape). */
    @Test
    fun staleRefMarkOverwrittenByConstZero_passesAsNull() {
        assertEquals(null, TestDex.run(source, c, "staleMarkThenConstZeroCast()Ljava/lang/Object;"))
    }

    /** The const itself is never converted: numeric use still sees 0. */
    @Test
    fun numericUseOfConstZeroStaysInt() {
        assertEquals(5, TestDex.run(source, c, "numericUseOfConstZeroStaysInt()I"))
    }

    /** A boxed Integer flowing through a reference-typed static param (bindParams marks
     *  the slot REF) arrives as the real object — and a caller-side check-cast to an
     *  array type still throws. */
    @Test
    fun hostIntegerParamIntoCheckCast_stillThrows() {
        assertInstanceOf(UnknownVal::class.java, TestDex.run(source, c, "hostIntegerParamIntoCheckCast()Ljava/lang/Object;"))
    }
}
