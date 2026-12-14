package jadx.plugins.emu.exec

import jadx.plugins.emu.api.Hooks
import jadx.plugins.emu.exec.model.DexMethod
import jadx.plugins.emu.exec.model.MethodRef
import jadx.plugins.emu.exec.runtime.ClinitState
import jadx.plugins.emu.exec.runtime.defaultValueOf
import jadx.plugins.emu.exec.runtime.DvmObject
import jadx.plugins.emu.exec.runtime.DvmThrowable
import jadx.plugins.emu.exec.runtime.UNKNOWN
import jadx.plugins.emu.exec.runtime.UnknownVal
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Thrown to stop the current emulation run (limits exceeded, detached debugger, invalid pc).
 */
class VmAbort(message: String) : RuntimeException(message)

/**
 * Executes `native` methods on behalf of the emulator, e.g. by delegating to a native emulator.
 */
interface NativeBridge {
    /**
     * Invoke a native method.
     *
     * @param className internal name of the declaring class, as in `com/foo/Bar` (no leading `L`, no `;`)
     * @param signature method signature in `(args)ret` form
     * @param receiver the `this` value, or null for static natives
     * @return the result, or an [UnknownVal] if the call cannot be performed
     */
    fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any? = null): Any?

    /**
     * Invoke a native method with access to the VM's objects. The engine calls this form. A bridge that has to read or
     * change the fields of an object argument (or of the receiver) overrides it; the default ignores [objects] and
     * runs the plain [call].
     *
     * A bridge that changes an object's fields writes them through [NativeObjects.set] before it returns. It answers
     * [UnknownVal] or [NotHandled] only when it changed nothing, so the engine's mark for a call that could not run stays honest.
     */
    fun call(className: String, methodName: String, signature: String, args: List<Any?>, receiver: Any?, objects: NativeObjects): Any? =
        call(className, methodName, signature, args, receiver)
}

/**
 * The VM's objects as a native bridge may see them during one call: the declared instance fields of an emulated
 * object, and a way to read and write them. Values are the engine's own (a reference field holds a [DvmObject], a host
 * value, an array, a string, or null; a field the VM cannot vouch for reads as [UnknownVal]).
 */
class NativeObjects internal constructor(private val vm: Vm) {
    /**
     * The instance fields declared by [type] and its emulated superclasses, in declaration order with the superclass
     * first, or null when the VM's source does not know [type].
     */
    fun instanceFields(type: String): List<FieldMeta>? {
        if (vm.source.classInfo(type) == null) return null
        val chain = ArrayList<List<FieldMeta>>()
        var cur: String? = type
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur)) {
            val info = vm.source.classInfo(cur) ?: break
            chain.add(0, info.fields.filter { !it.isStatic })
            cur = info.superType
        }
        return chain.flatten()
    }

    /** The value of [field] on [obj]; [UnknownVal] when an earlier call with unknown effects made the object's fields opaque. */
    fun get(obj: DvmObject, field: jadx.plugins.emu.exec.model.FieldRef): Any? =
        if (obj.fieldsOpaque) UnknownVal(field.type)
        else if (obj.fields.containsKey(field.key)) obj.fields[field.key] else defaultValueOf(field.type)

    /** Stores [value] into [field] of [obj], as an `iput` would. */
    fun set(obj: DvmObject, field: jadx.plugins.emu.exec.model.FieldRef, value: Any?) {
        obj.fields[field.key] = value
    }
}

/**
 * Dalvik bytecode emulator.
 *
 * A `Vm` executes methods from [source], running host (JVM) code for classes allowed by [host] and
 * Android framework calls through the stubs in [hooks]. Values that cannot be computed become [UnknownVal]s
 * rather than errors. Instances are not thread-safe.
 *
 * @property source where classes and method bodies come from
 * @property host policy deciding which JVM classes may execute on the host
 * @property limits step, time and depth limits
 * @property hook optional instruction tracer
 * @property nativeBridge optional handler for `native` methods; without one they yield unknown values
 * @property hooks method hooks, framework stubs and device environment
 * @property ctx optional shared context supplying cached static-initializer state
 * @property statics static field storage, shared with the caller so state can outlive the VM
 * @property androidEnvUnknown when true, `Build.*` fields from [jadx.plugins.emu.api.AndroidEnv] read as unknown so that
 *   results do not depend on a particular device; set false for concrete emulation
 * @property diagnostics sinks for calls this VM could not execute
 * @property syntheticCaller class name reported by `getStackTrace()` frames, or null
 */
class Vm(
    val source: MethodSource,
    val host: HostBoundary = HostBoundary(),
    val limits: ExecLimits = ExecLimits(),
    val hook: ExecHook? = null,
    val nativeBridge: NativeBridge? = null,
    val hooks: Hooks = Hooks(),
    val ctx: EngineContext? = null,
    val statics: HashMap<String, HashMap<String, Any?>> = HashMap(),
    val androidEnvUnknown: Boolean = true,
    val diagnostics: List<DiagnosticSink> = emptyList(),
) {
    var syntheticCaller: String? = hooks.env.syntheticCaller

    /**
     * Executor for host-class calls under the [host] policy.
     */
    val hostExec = HostExec(host, this) { kind, ref, reason -> diagnose(kind, ref, reason) }
    internal var curMethod: DexMethod? = null
    internal var curOffset = -1

    /** Aborts (any [VmAbort], and the depth limit) seen by this VM; an aborted clinit uses this to stay failed. */
    internal var aborts = 0

    /**
     * When true, a `<clinit>` that aborts (a step, depth or time limit, an unknown branch, or any
     * other [VmAbort]) stays [ClinitState.FAILED] for this VM instead of being removed for a retry.
     * Its static fields read as Unknown. This is the one-process behavior: ART runs an initializer
     * at most once, and a retry in the same VM repeats the same work and reaches the same abort.
     * The failure is shared by every VM of the same [EngineContext], statics snapshot VMs included,
     * so a class that failed in one of them is not run again in another during the same run
     * ([EngineContext.resetClinitFailures] starts a new run on a reused context).
     */
    var failClinitOnLimit: Boolean = false

    internal fun diagnose(kind: Diagnostic.Kind, ref: MethodRef, detail: String) {
        if (diagnostics.isEmpty()) return
        val d = Diagnostic(kind, ref, curMethod, curOffset, detail)
        for (sink in diagnostics) sink.report(d)
    }
    private val clinitState = HashMap<String, ClinitState>()
    private val interp = Interpreter(this)

    /**
     * Arrays whose elements a call with unknown effects may have changed. Identity-keyed so an
     * alias in another register or field sees the same mark; one level deep (nested arrays are
     * not followed).
     */
    private val unknownElementArrays: MutableSet<Any> = Collections.newSetFromMap(IdentityHashMap())

    /** Whether [a]'s elements were marked unknown by a call with unknown effects. */
    internal fun arrayElementsUnknown(a: Any?): Boolean = a != null && unknownElementArrays.contains(a)

    /** Mark every element of [a] as unknown; the length stays known. Returns true if it was new. */
    internal fun markArrayElementsUnknown(a: Any): Boolean = unknownElementArrays.add(a)
    private var depth = 0
    private var active = 0
    private var deadline = Long.MAX_VALUE

    private fun newDeadline(): Long = if (limits.maxMillis <= 0) Long.MAX_VALUE else System.nanoTime() + limits.maxMillis * 1_000_000

    internal fun startDeadline() {
        if (active == 0) deadline = newDeadline()
    }

    /**
     * Run [method] as a top-level call.
     *
     * Initializes the declaring class first, applies [limits], and never throws: any abort or
     * uncaught emulated exception yields [UNKNOWN]. Called from a hook, it shares the outer run's time limit.
     *
     * @param args argument values in declaration order (wide values as a single `Long`/`Double`)
     * @param receiver the `this` value for instance methods
     */
    fun invoke(method: DexMethod, args: List<Any?> = emptyList(), receiver: Any? = null): Any? {
        val outer = active == 0
        active++
        try {
            if (outer) deadline = newDeadline()
            runCatching { ensureClinit(method.declClass) }
            if (outer) deadline = newDeadline()
            return try {
                interp.run(method, args, receiver)
            } catch (e: VmAbort) {
                diagnose(Diagnostic.Kind.ABORTED, method.ref, e.message ?: "aborted")
                UNKNOWN
            } catch (t: DvmThrowable) {
                diagnose(Diagnostic.Kind.UNCAUGHT, method.ref, "uncaught ${t.type}")
                UNKNOWN
            } catch (t: Throwable) {
                // never throws (see the KDoc): the result stays UNKNOWN, but a host-side failure is not the
                // same as a legitimately unknown value, so it is reported where the sink has a diagnostics list
                diagnose(Diagnostic.Kind.HOST_THREW, method.ref, t.toString())
                UNKNOWN
            }
        } finally {
            active--
        }
    }

    /**
     * Run [method] as a nested call within the current run.
     *
     * Unlike [invoke] this shares the caller's deadline, enforces [ExecLimits.maxDepth], and lets
     * emulated exceptions propagate to the caller. Works outside a run too.
     */
    fun call(method: DexMethod, args: List<Any?>, receiver: Any?): Any? {
        if (depth >= limits.maxDepth) {
            aborts++
            diagnose(Diagnostic.Kind.ABORTED, method.ref, "depth limit")
            return UnknownVal(method.ref.returnType)
        }
        if (active == 0) deadline = newDeadline()
        depth++
        active++
        try {
            return interp.run(method, args, receiver)
        } catch (e: VmAbort) {
            aborts++
            diagnose(Diagnostic.Kind.ABORTED, method.ref, e.message ?: "aborted")
            return UnknownVal(method.ref.returnType)
        } finally {
            depth--
            active--
        }
    }

    /**
     * Call `shortId` on [receiver], resolved on its runtime class.
     */
    fun invoke(receiver: Any, shortId: String, args: List<Any?> = emptyList()): Any? {
        val type = (receiver as? DvmObject)?.type ?: hostDescriptor(receiver.javaClass)
        if (receiver is DvmObject) interp.resolveVirtualFor(type, shortId)?.let { return call(it, args, receiver) }
        return hostExec.invokeInstance(MethodRef.of(type, shortId), receiver, args)
    }

    private fun hostDescriptor(cls: Class<*>): String = "L" + cls.name.replace('.', '/') + ";"

    /**
     * Emulate `new classDesc(args)` with the constructor of signature [ctorSig].
     *
     * @throws IllegalArgumentException if no such constructor exists
     */
    fun construct(classDesc: String, ctorSig: String = "()V", args: List<Any?> = emptyList()): DvmObject {
        val obj = DvmObject(classDesc)
        source.method(classDesc, "<init>$ctorSig")?.let { init ->
            invoke(init, args, obj)
            return obj
        }
        if (hooks.isFrameworkClass(classDesc) && FrameworkStubs.method(classDesc, "<init>$ctorSig") != null) return obj
        throw IllegalArgumentException("no <init>$ctorSig on $classDesc")
    }

    /**
     * Read static field `Lcls;->NAME`, initializing the class first; [UNKNOWN] if it cannot be read.
     */
    fun getStatic(pattern: String): Any? {
        val (cls, name) = splitField(pattern)
        val info = source.classInfo(cls)
        if (info == null) return hostStaticField(cls, name).let { if (it === NotHandled) UNKNOWN else it }
        runCatching { ensureClinit(cls) }
        val meta = findField(cls, name, static = true) ?: return UNKNOWN
        val statics = staticsOf(meta.ref.declClass)
        return if (statics.containsKey(meta.ref.key)) statics[meta.ref.key] else defaultValueOf(meta.ref.type)
    }

    /**
     * Write static field `Lcls;->NAME` of an application class, initializing the class first.
     */
    fun setStatic(pattern: String, value: Any?) {
        val (cls, name) = splitField(pattern)
        runCatching { ensureClinit(cls) }
        val meta = findField(cls, name, static = true)
        val (owner, key) = if (meta != null) meta.ref.declClass to meta.ref.key else cls to "$cls.$name"
        staticsOf(owner)[key] = value
    }

    /**
     * Read instance field [name] of [obj], resolved on its class chain.
     */
    fun getField(obj: DvmObject, name: String): Any? {
        val meta = findField(obj.type, name, static = false)
        if (obj.fieldsOpaque) return UnknownVal(meta?.ref?.type)
        val key = meta?.ref?.key ?: obj.fields.keys.firstOrNull { it.endsWith(".$name") } ?: return UNKNOWN
        return if (obj.fields.containsKey(key)) obj.fields[key] else defaultValueOf(meta?.ref?.type ?: "")
    }

    /**
     * Write instance field [name] of [obj], resolved on its class chain.
     */
    fun setField(obj: DvmObject, name: String, value: Any?) {
        val meta = findField(obj.type, name, static = false)
        obj.fields[meta?.ref?.key ?: obj.fields.keys.firstOrNull { it.endsWith(".$name") } ?: "${obj.type}.$name"] = value
    }

    private fun splitField(pattern: String): Pair<String, String> {
        val i = pattern.indexOf("->")
        require(i > 0 && i < pattern.length - 2) { "malformed field pattern: $pattern" }
        return pattern.substring(0, i) to pattern.substring(i + 2)
    }

    private fun findField(startType: String, name: String, static: Boolean): FieldMeta? {
        var cur: String? = startType
        while (cur != null) {
            val info = source.classInfo(cur) ?: return null
            info.fields.firstOrNull { it.ref.name == name && it.isStatic == static }?.let { return it }
            cur = info.superType
        }
        return null
    }

    /**
     * Static field storage of [declClass], created on first access. Keys are [jadx.plugins.emu.exec.model.FieldRef.key].
     */
    fun staticsOf(declClass: String): HashMap<String, Any?> = statics.getOrPut(declClass) { HashMap() }

    /**
     * Descriptors of classes whose static initializer has started or completed in this VM.
     */
    fun initialized(): Set<String> = clinitState.keys

    /**
     * Read a static field of a host or framework class.
     *
     * @return the value, or [NotHandled] if the field is stubbed as unknown, blocked by policy, or unreadable
     */
    fun hostStaticField(declClass: String, name: String): Any? {
        if (androidEnvUnknown && hooks.env.field(declClass, name) !== NotHandled) return NotHandled
        val stub = hooks.fieldValue(declClass, name)
        if (stub !== NotHandled) return stub
        return runCatching {
            val f = hostClass(declClass).getField(name)
            if (!host.canRead(f)) NotHandled else f.get(null)
        }.getOrDefault(NotHandled)
    }

    /**
     * Initialize class [desc] if it has not been initialized in this VM.
     *
     * Superclasses are initialized first. Static state comes from [ctx]'s snapshot when available,
     * otherwise from constant field initializers followed by running `<clinit>`. Unknown classes are ignored.
     */
    fun ensureClinit(desc: String) {
        if (clinitState[desc] != null) return
        val info = source.classInfo(desc) ?: return
        if (failedInThisRun(desc)) { markClinitAborted(desc); return }
        clinitState[desc] = ClinitState.RUNNING
        try {
            info.superType?.let { ensureClinit(it) }
            val snap = ctx?.clinitStaticsFor(desc, limits, failClinitOnLimit, nativeBridge)
            if (snap != null) {
                staticsOf(desc).putAll(snap)
                clinitState[desc] = ClinitState.DONE
                return
            }
            // the snapshot VM may have just failed it: one run per process, so take that failure
            if (failedInThisRun(desc)) { markClinitAborted(desc); return }
            if (info.staticInits.isNotEmpty()) staticsOf(desc).putAll(info.staticInits)
            val clinit = source.method(desc, "<clinit>()V")
            if (clinit != null) {
                // call() reports a limit abort as an Unknown result (it does not throw); an
                // unfinished initializer is not DONE, so a later call retries instead of
                // reading a half-initialized class as finished (E2). With failClinitOnLimit,
                // an aborted initializer is kept FAILED for the rest of this VM.
                val abortsBefore = aborts
                val r = call(clinit, emptyList(), null)
                if (r is UnknownVal) {
                    if (failClinitOnLimit && aborts > abortsBefore) {
                        markClinitAborted(desc)
                        clinitFailures?.recordClinitFailure(desc)
                    } else clinitState.remove(desc)
                    return
                }
            }
            clinitState[desc] = ClinitState.DONE
        } catch (t: Throwable) {
            // E2: an aborted/failed initializer is not DONE - a later call must retry, not read a
            // half-initialized class as finished.
            clinitState.remove(desc)
            throw t
        }
    }

    /**
     * The context whose failed initializers this VM shares: its own [ctx], or, for a statics snapshot
     * VM, the context that built it. Only used with [failClinitOnLimit].
     */
    internal var clinitFailures: EngineContext? = ctx

    private fun failedInThisRun(desc: String): Boolean = failClinitOnLimit && clinitFailures?.clinitFailed(desc) == true

    /** Whether [desc]'s initializer finished in this VM (E2: aborted runs remove the state). */
    internal fun clinitFinished(desc: String): Boolean = clinitState[desc] == ClinitState.DONE

    /**
     * Mark [desc]'s initializer failed for the rest of this VM. It is not run again and every
     * declared static field reads as Unknown; used after a limit abort when the caller wants the
     * one-process behavior instead of the engine's default retry.
     */
    fun markClinitAborted(desc: String) {
        val info = source.classInfo(desc) ?: return
        clinitState[desc] = ClinitState.FAILED
        val statics = staticsOf(desc)
        for (f in info.fields) if (f.isStatic) statics[f.ref.key] = UnknownVal(f.ref.type)
    }

    /**
     * Whether the [ExecLimits.maxMillis] deadline of the current run has passed.
     */
    fun deadlineExceeded(): Boolean = System.nanoTime() >= deadline
}
