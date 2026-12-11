package jadx.plugins.emu.exec

import jadx.plugins.emu.exec.model.MethodRef
import jadx.plugins.emu.exec.policy.SignatureSet
import jadx.plugins.emu.host.EmuOptions
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class PolicyParseTest {
    @Test
    fun oneMalformedLineDoesNotDropTheValidEntries() {
        val parsed = EmuOptions().parsePolicy(
            "hostBlock",
            """
            java.io.File#delete()
            com.foo.*#bar()
            java.lang.Runtime#exec(java.lang.String)
            """.trimIndent(),
        )
        assertTrue(parsed.matches(File::class.java.getMethod("delete")), "the valid file entry survives")
        assertTrue(
            parsed.matches(Runtime::class.java.getMethod("exec", String::class.java)),
            "the valid runtime entry survives",
        )
        assertFalse(parsed.matches(String::class.java.getMethod("length")), "unlisted members stay allowed")
    }

    @Test
    fun anIncludeLineStillResolvesTheBundledPolicy() {
        val whole = HostBoundary.parse("@includeBundled emu-unsafe")
        val parsed = EmuOptions().parsePolicy("hostBlock", "@includeBundled emu-unsafe\nbad line with (\n")
        assertTrue(parsed.matches(File::class.java.getMethod("delete")) == whole.matches(File::class.java.getMethod("delete")))
        assertTrue(parsed.matches(Runtime::class.java.getMethod("exec", String::class.java)), "the bundled entries survive")
    }
}
