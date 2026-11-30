# Changes

## 0.4.3

Host calls now accept a `Char` (zero-extended) or a `Boolean` (0/1) for integral parameters. Before, either raised a `ClassCastException` in the marshaller and the call was refused; on one real APK a single loop produced about 2.4 million such refusals. No API changes.

## 0.4.2

- Calls that `Method.invoke` breaks down into `java.lang.Class` or `java.lang.reflect` member calls on an emulated target (for example `getComponentType`) now go through the emulated reflection layer instead of being denied by the host policy. The `Array.newInstance` refusals with unknown input that followed from those denials go away with them.
- Aborts, unknown-input refusals and `HOST_THREW` are logged at debug with their reason and call site, and the first five refusals for each callee stay visible instead of only the first.
- Class-initializer snapshots now run under the calling VM's limits.
- A time-limit abort now includes the VM's deadline state in its message.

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
