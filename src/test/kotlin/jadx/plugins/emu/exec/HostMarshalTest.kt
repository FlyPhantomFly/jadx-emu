package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Host-call argument marshalling for integral params, mirroring the FaceTec
 * DiskBasedCache1.b@2f pattern (aget-char → Integer.valueOf(I)) plus the small-integral
 * and reverse (host-return-value) directions.
 *
 * Before the marshal fix: `marshal("I", v)` did `v as Number` — a Kotlin Char/Boolean
 * value in an int slot threw ClassCastException inside the marshal (HOST_THREW), the
 * poisoned argument cascaded (the FaceTec loop: 2.38M refusals). Byte/Short arrive as
 * java Numbers and already sign-extend through toInt/toLong — those tests document the
 * existing behavior. The reverse direction: host methods returning Character/Boolean/
 * Byte/Short (boxed host objects) feed the same integral slots downstream.
 */
class HostMarshalTest {
    private val c = "LT;"

    private val m = staticMethod("charToIntegerBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [C
        const/16 v1, 0x41
        const/4 v2, 0
        aput-char v1, v0, v2
        aget-char v3, v0, v2
        invoke-static {v3}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v3
        return-object v3
    """) + staticMethod("charToLongBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [C
        const/16 v1, 0x41
        const/4 v2, 0
        aput-char v1, v0, v2
        aget-char v3, v0, v2
        invoke-static {v3}, Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;
        move-result-object v3
        return-object v3
    """) + staticMethod("charToShortBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [C
        const/16 v1, 0x41
        const/4 v2, 0
        aput-char v1, v0, v2
        aget-char v3, v0, v2
        invoke-static {v3}, Ljava/lang/Short;->valueOf(S)Ljava/lang/Short;
        move-result-object v3
        return-object v3
    """) + staticMethod("charToByteBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [C
        const/16 v1, 0x41
        const/4 v2, 0
        aput-char v1, v0, v2
        aget-char v3, v0, v2
        invoke-static {v3}, Ljava/lang/Byte;->valueOf(B)Ljava/lang/Byte;
        move-result-object v3
        return-object v3
    """) + staticMethod("booleanToIntegerBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [Z
        const/4 v1, 1
        const/4 v2, 0
        aput-boolean v1, v0, v2
        aget-boolean v3, v0, v2
        invoke-static {v3}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v3
        return-object v3
    """) + staticMethod("byteToIntegerBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [B
        const/16 v1, -3
        const/4 v2, 0
        aput-byte v1, v0, v2
        aget-byte v3, v0, v2
        invoke-static {v3}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v3
        return-object v3
    """) + staticMethod("shortToIntegerBox()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [S
        const/16 v1, -1000
        const/4 v2, 0
        aput-short v1, v0, v2
        aget-short v3, v0, v2
        invoke-static {v3}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v3
        return-object v3
    """) +
            // reverse direction: host RETURN values (boxed Character/Boolean/Byte/Short)
            // feeding the same integral slots
            staticMethod("hostCharReturnThroughBox()Ljava/lang/Object;", 4, """
        const-string v0, "abc"
        const/4 v1, 1
        invoke-virtual {v0, v1}, Ljava/lang/String;->charAt(I)C
        move-result v2
        invoke-static {v2}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v2
        return-object v2
    """) + staticMethod("hostBooleanReturnThroughBox()Ljava/lang/Object;", 3, """
        const-string v0, ""
        invoke-virtual {v0}, Ljava/lang/String;->isEmpty()Z
        move-result v1
        invoke-static {v1}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v1
        return-object v1
    """) + staticMethod("hostByteReturnThroughBox()Ljava/lang/Object;", 3, """
        const-string v0, "7"
        invoke-static {v0}, Ljava/lang/Byte;->parseByte(Ljava/lang/String;)B
        move-result v1
        invoke-static {v1}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v1
        return-object v1
    """) + staticMethod("hostShortReturnThroughBox()Ljava/lang/Object;", 3, """
        const-string v0, "300"
        invoke-static {v0}, Ljava/lang/Short;->parseShort(Ljava/lang/String;)S
        move-result v1
        invoke-static {v1}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
        move-result-object v1
        return-object v1
    """) +
            // integral engine value into a char param (String.valueOf(C)C → host String)
            staticMethod("intIntoCharParam()Ljava/lang/Object;", 5, """
        const/4 v0, 1
        new-array v0, v0, [I
        const/16 v1, 65
        const/4 v2, 0
        aput v1, v0, v2
        aget v3, v0, v2
        invoke-static {v3}, Ljava/lang/String;->valueOf(C)Ljava/lang/String;
        move-result-object v3
        return-object v3
    """)

    private val source = TestDex.assemble(cls(c, m))

    @Test
    fun charIntoIntegerParam_zeroExtended() {
        // mirrors DiskBasedCache1.b@2f
        assertEquals(65, TestDex.run(source, c, "charToIntegerBox()Ljava/lang/Object;"))
    }

    @Test
    fun charIntoLongParam_zeroExtended() {
        assertEquals(65L, TestDex.run(source, c, "charToLongBox()Ljava/lang/Object;"))
    }

    @Test
    fun charIntoShortParam_zeroExtendedLowByte() {
        assertEquals(65.toShort(), TestDex.run(source, c, "charToShortBox()Ljava/lang/Object;"))
    }

    @Test
    fun charIntoByteParam_lowByte() {
        assertEquals(65.toByte(), TestDex.run(source, c, "charToByteBox()Ljava/lang/Object;"))
    }

    @Test
    fun booleanIntoIntegerParam_0And1() {
        assertEquals(1, TestDex.run(source, c, "booleanToIntegerBox()Ljava/lang/Object;"))
    }

    @Test
    fun byteIntoIntegerParam_signExtended() {
        assertEquals(-3, TestDex.run(source, c, "byteToIntegerBox()Ljava/lang/Object;"))
    }

    @Test
    fun shortIntoIntegerParam_signExtended() {
        assertEquals(-1000, TestDex.run(source, c, "shortToIntegerBox()Ljava/lang/Object;"))
    }

    /** Reverse direction: a host method's Character return feeds an integral slot. */
    @Test
    fun hostCharReturnValueFeedsIntegerParam() {
        assertEquals(98, TestDex.run(source, c, "hostCharReturnThroughBox()Ljava/lang/Object;"))
    }

    /** Reverse direction: a host method's Boolean return feeds an integral slot. */
    @Test
    fun hostBooleanReturnValueFeedsIntegerParam() {
        assertEquals(1, TestDex.run(source, c, "hostBooleanReturnThroughBox()Ljava/lang/Object;"))
    }

    /** Reverse direction: a host method's Byte return feeds an integral slot. */
    @Test
    fun hostByteReturnValueFeedsIntegerParam() {
        assertEquals(7, TestDex.run(source, c, "hostByteReturnThroughBox()Ljava/lang/Object;"))
    }

    /** Reverse direction: a host method's Short return feeds an integral slot. */
    @Test
    fun hostShortReturnValueFeedsIntegerParam() {
        assertEquals(300, TestDex.run(source, c, "hostShortReturnThroughBox()Ljava/lang/Object;"))
    }

    /** Integral engine value into a char param (existing C handling). */
    @Test
    fun intIntoCharParam() {
        assertEquals("A", TestDex.run(source, c, "intIntoCharParam()Ljava/lang/Object;"))
    }
}
