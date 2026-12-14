# Changes

## 0.4.32

A native bridge can reach the objects a native is called with. `NativeBridge` has a second `call` that also receives `NativeObjects`: the declared instance fields of an emulated class (superclass first), and a read and a write of a field of an object. A bridge that marshals an object copies its fields in before the native runs and writes the changed ones back, so what the native did is visible to the emulated caller as on a device. The plain `call` stays and is the default, so existing bridges run unchanged. `NativeObjectsTest`.

## 0.4.31

A VM that has not started a run has no deadline. The deadline started at 0, so `deadlineExceeded()` was true for a VM that had run nothing through `invoke`, even with `maxMillis=0` (no limit), and the unpacker reported a run as cut off by a 0 ms limit. `DeadlineTest`.

## 0.4.30

A bundle is read as an app. An `.apks`, `.xapk` or `.apkm` file is a zip of apks with no `classes.dex` of its own, so the engine's source was empty (0 methods) and a WARN asked for the base apk. The code of the base apk, then of each split that has any, is now loaded, with the base winning a duplicate class as on a device. A zip that has its own `classes*.dex` is read as before. `BundleInputTest`.

## 0.4.29

A class initializer calls its natives through the native bridge of the VM that triggered it. The initializer ran in its own snapshot VM, built without the bridge, so a `native` call in a `<clinit>` returned Unknown whatever backend was armed. The snapshot VM now takes the calling VM's bridge. `ClinitNativeTest`.

## 0.4.28

Reflection sees a class's methods that have no body. `getDeclaredMethod` and `getMethod` found only methods that can run, so asking an app class for its own `native` method, or an interface for an `abstract` one, threw `NoSuchMethodException`, where ART returns the method; the app's catch path then took the failure branch (an SDK's class initializer gave up on it). `getDeclaredMethods` and `getMethods` list them too. `Method.invoke` of a native goes to the native bridge, as a direct call does, and of an abstract method runs the receiver's own override. A method that is not declared still throws. `MethodSource.bodilessMethodsOf` carries the lookup (the default is none, so a custom source is unchanged). `ReflectBodilessMethodsTest`.

## 0.4.27

A layered source reports its natives. `isNative` asked for the first layer that has a body for the method, and a native has none, so it was false for every native and the native bridge never ran for an app loaded through a layered source (a fork with a patch layer, or two sources joined with `+`). It now takes the first layer that has the method either way: a layer that gives it a body replaces a native behind it, and one that declares it native keeps it native. This came in with 0.4.22. `LayeredNativeTest`.

## 0.4.26

A store the interpreter cannot place, at an unknown index or of an unknown value into a primitive array, makes the array's elements unknown wherever the array is held. Before, only the registers of the current frame were replaced with Unknown, so a copy held in a field or another frame kept its old elements and later reads answered with them. The array and its length stay known. `ArrayAliasTest`.

## 0.4.25

`aget`, `aput` and `array-length` on a null array throw `NullPointerException`, as ART does, and the app's handler runs. The null usually arrives as the `const/4 0` encoding, which is not an array, so before an element read or store gave Unknown and `array-length` went on without throwing. `NullArrayTest`.

## 0.4.24

A host constructor runs only when app code could reach it: public, or protected through a subclass's `super` call. A private or package-private one is refused by that rule (`HOST_NOT_FOUND`) instead of depending on whether the host JVM blocks `setAccessible`. `HostCtorAccessTest`.

## 0.4.23

The debug controller runs one method at a time: `EmuController.start` throws `IllegalStateException` while the previous run's thread is alive (paused, running or detached) instead of resetting the shared state under it and starting a second thread. `ControllerRestartTest`.

## 0.4.22

A layered source lists what it looks up. `method()` already took each method from the first layer that has it, so a patch layer could replace one method, but `methodsOf`, `methodsByName` and `isNative` took the whole class from the first layer that has the class, which hid the rest of a patched class from enumeration. They now merge the layers method by method too. `LayeredPatchTest`.

## 0.4.21

Each graph analysis is self-contained. `Dataflow` has one time budget per analysis, nested callee runs included (before, each nested run started a new full `maxMillis`), and makes fresh objects at allocation sites instead of reusing the previous analysis's. `PreciseTrace` keys objects by an id unique within the trace instead of the identity hash code, which can collide and merge different states. `GraphAnalysisStateTest`.

## 0.4.20

The abstract analyses keep reference marks. `Dataflow` and `PreciseTrace` carried register values from state to state but dropped the marks, so a boxed Integer 0 from a call read as null at the next `if-eqz`, `sput-object` or call, unlike the concrete interpreter. A merge of a boxed Integer 0 with the null encoding is now Unknown instead of zero. `GraphRefMarksTest`.

## 0.4.19

A reference-consuming instruction reads an unmarked boxed Integer as null only when it is zero. The verifier lets no other int stand in a reference slot, so a nonzero unmarked Integer is a real object whose producer did not mark it; before, any unmarked Integer was read as null. `RefOrNullZeroOnlyTest`.

## 0.4.18

`if-eqz` and `if-nez` on a register marked as a reference compare against null, as ART does. A boxed Integer 0 returned by a call or loaded with `aget-object` is an object, and the branch now takes the non-null side; before, it was read as the number zero, the same as the null encoding. The abstract step decides the same way. Only the unmarked literal zero still stands for null. `MarkedReferenceBranchTest` pins both paths. No API changes.

## 0.4.17

Split-dex loading follows Android. `classes.dex`, `classes2.dex` and so on load in numeric order, and the first definition of a class wins, with one WARN naming the ignored duplicate; before, zip order applied, the last duplicate won and `classes10.dex` could come before `classes2.dex`. A method that fails to decode is logged at WARN once per class instead of at DEBUG, and the temporary dex files, which are deleted after loading, no longer also register a delete-on-exit entry. `SplitDexOrderTest` pins the duplicate and the numeric order.

## 0.4.16

A class glob in a policy treats every regex metacharacter as a literal, not only `.` and `$`. A `|` no longer acts as alternation, and an unbalanced `(` no longer stops the parser with an exception. `GlobEscapeTest` pins both.

## 0.4.15

The user policy is parsed line by line. A malformed line is logged at WARN and skipped, and the valid entries are kept; before, one bad line dropped the whole user list. An `@includeBundled` line still pulls in the bundled policy. `PolicyParseTest` pins both.

## 0.4.14

Repeated diagnostics are deduplicated per kind and member. Before, the key was the member alone, so a few DEBUG events at a member hid a later WARN-level host denial at the same member. Repeats of one kind still show for the first few call sites. `LogSinkDedupTest` pins it.

## 0.4.13

A class initializer that could not finish runs once per run, not once per VM. With `Vm.failClinitOnLimit` set, the failure is shared by every VM of the same `EngineContext`, statics snapshot VMs included: a class that failed in a snapshot VM is not run again by the VM that asked for the snapshot, nor by another snapshot VM that needs it as a dependency, and its statics read as Unknown there too. Before, each fresh VM started the initializer over, so a failing loader initializer ran two or three times per run. A new context starts with no failures, and `EngineContext.resetClinitFailures()` clears them when one context is reused across runs. Without the flag nothing changes. `VmClinitFailureTest` pins one run across the snapshot and the calling VM, no rerun in a second VM of the same run, a rerun after a reset or in a new context, and the unchanged default.

## 0.4.12

A class initializer that cannot finish is no longer started over on every static access. With `Vm.failClinitOnLimit` set (the one-process mode), any abort of a `<clinit>` now keeps the class FAILED for that VM, with its statics reading as Unknown: an unknown branch or switch, a time limit and every other abort, not only the step and depth limits. A retry in the same VM repeats the same work and reaches the same abort; ART runs an initializer at most once per process. The statics snapshot VM now takes the calling VM's flag, so a dependency that cannot finish stays failed there too. Without the flag the E2 retry is unchanged. `VmClinitFailureTest` pins the unknown-branch case, its default retry, the snapshot path and the dependency inside a snapshot VM. No API changes.

## 0.4.11

The null encoding is complete. sput-object now stores the encoding as null, call and host-call arguments read an unmarked Integer 0 as null, a self-move keeps the provenance, a forked frame carries it through Frame.copy(), and a fused result register marks reference results. The abstract resolver sees the same null-encoding receiver through that forked frame, and its register replacements (an abstract `<init>` replacing the `UninitHost` placeholder) are adopted back into the caller's frame. No API changes. On FaceTec 10.0.30 with unpacker 2.3.2 the two gated runs have identical recovery and counters: the load phase is ~5 s, the sweep 26-27 s, and jadx's decompilation after the sweep 51-89 s depending on machine load (no single wall is quoted for that reason).

## 0.4.10

A call the emulator cannot run no longer leaves its inputs looking unchanged. When a reflective `Method.invoke` handle resolves to nothing (the symbol-only handle a hidden class produces), when a constructor cannot run, or when a declared native is not executed by a bridge or stub, the receiver and every object or array argument are marked: each declared instance field of a `DvmObject` reads Unknown, and every element of an array reads Unknown. The mark is one level deep - objects reachable through a marked field or element are not followed - and it describes what the call may have changed, not what it returned. Host calls that ran, hook/stub results and calls with a known dex body are not marked. A caller that loops on a field the unexecuted call would have advanced now aborts at the branch on the Unknown instead of running to the step limit. `UnknownEffectsTest` pins the receiver, object-argument, array-argument, native, hook/stub, known-body and host-ran shapes. No API changes (`DvmObject.fieldsOpaque` is internal).

## 0.4.9

A caller that wants Android's one-process behavior can keep a limit-aborted class initializer failed for the rest of a VM: set `Vm.failClinitOnLimit = true`, and a `<clinit>` that hits a step or depth limit stays failed instead of being retried, with its static fields reading as Unknown. The default remains 0.4.7's retry-on-next-call behavior. The unpacker's one-VM replay uses this. No API changes (an additive property and `ClinitState.FAILED`).

## 0.4.8

The bundled framework values cover two more API 33 queries, so code that branches on them no longer reads an Unknown and spins. `KeyEvent.getMaxKeyCode()` returns `304` (`LAST_KEYCODE` / `KEYCODE_DEMO_APP_4`) and `ViewConfiguration.getScrollFriction()` returns `0.015f` (`SCROLL_FRICTION`). No API changes.

## 0.4.7

An aborted class initializer is no longer cached as finished. A limit abort or a throwing initializer leaves the statics snapshot cache empty, so a later VM retries with its own limits, and the abort is reported. A half-initialized class is never read as finished. No API changes.

## 0.4.6

This release is the recovery chain. It ships as one version because its parts were validated together: split, the earlier versions are recovery-negative on the sample the chain was built for (`0.4.4` recovers none of FaceTec's four hidden dexes; the full chain recovers all four in-run). No API changes.

- **Reflective access checks (E13).** A reflective `Method.invoke` on a dex method applies ART's checks: a null receiver for an instance method throws `NullPointerException`; a wrong argument count throws `IllegalArgumentException` ("Wrong number of arguments; expected N, got M"); a null or unconvertible box for a primitive parameter throws `IllegalArgumentException`; a non-null argument not assignable to its reference parameter throws `IllegalArgumentException`. The errors are `DvmThrowable`, so an emulated try/catch sees them as ART's. An Unknown receiver or argument never throws.
- **Three-valued assignability (E14).** The reflective checks and `check-cast`/`Class.cast` throw only on a proven mismatch: the walk covers superclasses and interfaces from the VM source (hidden dexes included) with the host JVM as the fallback tier; a chain that leaves the known classes proceeds instead of throwing a spurious `ClassCastException`. The unmarked `Integer 0` null encoding is read with the register mark at the invoke site; a marked `Integer 0` receiver gets the receiver-assignability `IllegalArgumentException` (ART's order).
- **Abort locations (E12).** The unknown-branch and unknown-switch-selector aborts now name the register(s), the method and the pc (`unknown branch reg=r0 at LApp;->go()V@4`), so a wall is locatable from the ABORTED line alone.
- **Inherited field keys (E11).** A field reference that names a subclass for a field declared on a superclass reads and writes the declaring class's slot; before, the write and the read missed each other and the default value came back.
- **Exact reflective lookups (the R1 mechanism).** `getMethod`/`getDeclaredMethod` match the exact parameter types only; the same-arity fallback ran the wrong overload. A source-resolvable class with no exact match throws `NoSuchMethodException` (ART), which the app's catch takes; constructors are never returned by a method lookup.
- **The reflective dismantle runs the target's own hook chain.** A `Method.invoke` of a hooked member fires the same hooks the direct instruction gets (the virtual FS, the loader surface and the virtual clock all lost their reflective calls before).
- **The stub layer serves the reflective dismantle.** `HostExec.invokeResolved` consults the stubs before the host policy, so a stubbed member answers the same value whichever way it was reached.
- **A hook on `<init>` that supplies an object replaces the `new-instance` placeholder register**, so later calls on the constructed object see the object, not the placeholder.

On the FaceTec Demo 10.0.30 sample all four hidden dexes are recovered during the sweep; 0.4.4 recovered none. With sweepTopN=12, maxSteps=50,000,000, maxDepth=64 and maxMillis=0 a full jadx run takes about 5 minutes, against about 4 for 0.4.3 and about 8 for 0.4.4.

## 0.4.5

The host-boundary policy now remembers its answers. Whether a class is listed, as itself or through a supertype, is worked out once per class, and the verdict for each member and receiver class, and for each static field, is kept for the life of the boundary. Before, every host call matched the declaring class, the receiver class and all of their supertypes against each glob in the policy and built signature strings for each of them. That is the cost 0.4.4 exposed on code that loops over unknown values.

The answers are unchanged. A test compares the new code with a frozen copy of the 0.4.4 policy over about 120,000 member and receiver pairs from the JDK, under the default policy and a range of user deny and allow lists, cold, warm, after the cache has started over and from several threads. In a microbenchmark with the default policy, a check that took 2 to 27 microseconds takes well under a microsecond once the member has been seen. The cache holds about 131,000 verdicts per boundary and starts over when full.

No API changes.

## 0.4.4

Fixes the dalvik null encoding. `const/4 0` moved into another register as an object is the verifier's integer-literal zero, and reference-consuming instructions treat it as null. The engine now tracks which registers hold values produced as references and applies that rule only at `check-cast`, `aput-object`, an `invoke` receiver, `iput-object`/`sput-object` and `if-eqz`/`if-nez` (the last only for the literal-zero encoding). Before, an `Integer` 0 moved as an object failed array casts with a spurious `ClassCastException`. A boxed `Integer` that really is one, from a host return or a reference-typed parameter, still fails the cast. `move-result-object` now goes through the same handling as `move-result`. No API changes.

Run time: code that loops over unknown values can run much longer, because those loops now follow their real path instead of ending early on the spurious exception. On the one large APK we timed, a full sweep went from about 18-19 minutes (0.4.3) to about 90 minutes (0.4.4), and the extra time is spent in the host-boundary policy checks. Single workload, not a general figure.

## 0.4.3

Host calls now accept a `Char` (zero-extended) or a `Boolean` (0/1) for integral parameters. Before, either raised a `ClassCastException` in the marshaller and the call was refused; on one real APK a single loop produced about 2.4 million such refusals. No API changes.

## 0.4.2

- Calls that `Method.invoke` breaks down into `java.lang.Class` or `java.lang.reflect` member calls on an emulated target (for example `getComponentType`) now go through the emulated reflection layer instead of being denied by the host policy. The `Array.newInstance` refusals with unknown input that followed from those denials go away with them.
- Aborts, unknown-input refusals and `HOST_THREW` are logged at debug with their reason and call site, and the first five refusals for each callee stay visible instead of only the first.
- Class-initializer snapshots now run under the calling VM's limits.

No API changes.

## 0.4.1

Maintenance. No API changes; extensions built against 0.4.0 run unchanged.

- `Vm.invoke` reports a host-side failure as a `Diagnostic.Kind.HOST_THREW` diagnostic before returning `UNKNOWN` (the return value and the "never throws" contract are unchanged; consumers with a diagnostics list gain the signal).
- Published POM description typo fixed ("dalvik emulation").
- The repo now carries agent skills (`skills/`) documenting the release runbook, build/deploy troubleshooting, the extension API lanes, the mandatory cross-plugin impact assessment and an independent code-review procedure; `reports/` (review findings) is git-ignored.

## 0.4.0

Carries over what upstream added in beta.7, so the same calls are available here.

- `emu.loadDex(file)` and `emu.loadDex(bytes)` load extra code, for example a dex recovered at runtime. `emu.fork(...)` makes a child emulator with the same host policy, device values and diagnostics but its own static fields and, unless you pass some, its own hooks. `a + b` stacks method sources, trying the left side first, so a patch layer can replace one method and leave the rest of the class to the layers behind it.
- `Hooks.hookAfter(pattern)` is upstream's return-value hook. The handler reads `result` and calls `replace(...)` to change it. It runs on every path a call can complete on, including after a `hook` replaced the call and when a host object is constructed, and the first handler to replace ends the chain. Our own `Hooks.after` stays as it was, and when a call has both kinds, `after` runs first.
- `Vm.construct`, `getStatic`, `setStatic`, `getField` and `setField` create objects and read or write fields without running emulated code, and `isUnknown()` tests a value.
- `emu.host`, `emu.diagnostics`, `emu.method(descriptor)` and `emu.method(target)`.

Left out on purpose: upstream's Java-friendly reshaping (`Runnable`, `Consumer` and `Predicate` in place of Kotlin lambdas), its `internal` tightening of classes such as `NotHandled`, and its removal of `emu.world` and `emu.engine`. Extensions use all of those as they are, and taking them would break the extensions.

## 0.3.0

Extensions can now share a native backend. One extension registers it with `registerNativeBackend`, and any other looks it up with `emu.nativeBackend(id)`, so a backend such as unidbg can live in its own jar. Nothing that exists changes, and extensions built against 0.2.0 keep working.

The `NativeBridge` docs called the class name a descriptor. It's the internal name, `com/foo/Bar`. The code was already right.

## 0.2.0

The first release of the independent line, forked from nitanmarcel's jadx-emu (GPLv2) at upstream commit ba65619, plus the `Hooks.after` hook. Published as `io.github.flyphantomfly:jadx-emu`.
