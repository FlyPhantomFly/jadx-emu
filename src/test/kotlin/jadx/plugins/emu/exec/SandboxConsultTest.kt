package jadx.plugins.emu.exec

import jadx.plugins.emu.TestDex
import jadx.plugins.emu.TestDex.cls
import jadx.plugins.emu.TestDex.staticMethod
import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.runtime.UnknownVal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Sandbox safety and the reflective consult edges:
 * - a stubbed host member answers through the reflective dismantle (invokeResolved) and the
 *   host code NEVER runs (the StringBuilder stays empty) - the stub layer precedes the policy;
 * - a stub answers a method the policy denies (java.io.File.canWrite), so the filesystem is
 *   reached only through the stubs;
 * - a hook on <init> that supplies an object replaces the new-instance placeholder register
 *   (otherwise every later call on the object sees the UninitHost).
 */
class SandboxConsultTest {
    private val source = TestDex.assemble(cls("LEmpty;", staticMethod("x()V", 1, "return-void")))

    @Test
    fun stubbedHostMethodNeverRunsTheHostCode() {
        val hooks = Hooks().apply {
            stub("Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;") { replace("stub") }
        }
        val ec = TestDex.context(source, hooks = hooks)
        val vm = ec.newVm(ec.limits, androidEnvUnknown = false)
        val sb = StringBuilder()
        val m = java.lang.StringBuilder::class.java.getMethod("append", String::class.java)
        val r = vm.hostExec.invokeResolved(m, sb, listOf("abc"), "Ljava/lang/StringBuilder;")
        assertEquals("stub", r)
        assertEquals(0, sb.length, "the host append must not have run")
    }

    @Test
    fun stubAnswersADeniedFileMethodWithoutTouchingTheFilesystem() {
        val hooks = Hooks().apply { stub("Ljava/io/File;->canWrite()Z") { replace(true) } }
        val ec = TestDex.context(source, hooks = hooks)
        val vm = ec.newVm(ec.limits, androidEnvUnknown = false)
        val m = java.io.File::class.java.getMethod("canWrite")
        // /etc/passwd is not writable by the test user: true proves the stub answered and the
        // host (denied by the emu-unsafe policy anyway) was not consulted
        val r = vm.hostExec.invokeResolved(m, File("/etc/passwd"), emptyList(), "Z")
        assertEquals(true, r)
    }

    @Test
    fun deniedFileMethodWithoutAStubStaysUnknown() {
        val ec = TestDex.context(source)
        val vm = ec.newVm(ec.limits, androidEnvUnknown = false)
        val m = java.io.File::class.java.getMethod("canWrite")
        val r = vm.hostExec.invokeResolved(m, File("/etc/passwd"), emptyList(), "Z")
        assertInstanceOf(UnknownVal::class.java, r, "the policy denies the File probe family")
    }

    private val arrayListApp = cls("LAppA;", staticMethod("go()I", 2, """
        new-instance v0, Ljava/util/ArrayList;
        invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V
        invoke-virtual {v0}, Ljava/util/ArrayList;->size()I
        move-result v0
        return v0
    """))

    @Test
    fun ctorHookObjectReplacesTheNewInstancePlaceholder() {
        val hooks = Hooks().apply {
            hook("Ljava/util/ArrayList;-><init>()V") { replace(ArrayList<Any?>()) }
        }
        val src = TestDex.assemble(arrayListApp)
        val vm = TestDex.vm(src, hooks = hooks)
        assertEquals(0, vm.invoke(TestDex.method(src, "LAppA;", "go()I")))
    }

}
