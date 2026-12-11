package jadx.plugins.emu.exec

import jadx.plugins.emu.exec.model.MethodRef
import jadx.plugins.emu.exec.policy.SignatureSet
import jadx.plugins.emu.host.EmuOptions
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class GlobEscapeTest {
    @Test
    fun globMetacharactersAreLiterals() {
        // class GLOBS are the regex path (an entry only becomes a glob when it contains '*')
        val alt = SignatureSet.parse("java.lang.*|java.lang.Integer")
        assertFalse(alt.matchesClass(Integer::class.java), "| must not act as alternation")
        // an unbalanced '(' used to throw a PatternSyntaxException out of the parser
        val paren = SignatureSet.parse("java.lang.*(")
        assertFalse(paren.matchesClass(String::class.java))
    }
}
