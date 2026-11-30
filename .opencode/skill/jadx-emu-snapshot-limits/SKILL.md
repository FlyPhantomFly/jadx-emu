---
name: jadx-emu-snapshot-limits
description: Diagnose and fix clinit-snapshot VM limit poisoning in the jadx-emu engine — the cause of silent time-limit aborts on huge DexGuard clinits and downstream unknown values. Use when a run shows ABORTED ... time limit on classes the configured limits should cover, when static state of loaded classes reads as unknown despite concrete inputs, or after any change to EngineContext snapshot or Vm.ensureClinit.
---

# Clinit-snapshot VM limits (jadx-emu engine)

## Why

`Vm.ensureClinit(desc)` first asks the owning `EngineContext` for a statics snapshot
(`ctx.clinitStaticsFor(desc, limits)` in `src/main/kotlin/jadx/plugins/emu/exec/Vm.kt`,
around line 270). The snapshot is computed on a dedicated VM (`EngineContext.computeSnapshot`,
around line 89) and is **cached per class**. If that snapshot VM runs with limits smaller than
the calling VM's (historically the bare `ExecLimits()` default: 500k steps / 2000 ms), a big
DexGuard `<clinit>` aborts mid-run and the **partial statics are cached** — every later VM then
sees a truncated class state and everything downstream reads unknown.

## Detect (evidence, not guesses)

1. LogSink now reports reasons and call sites: run with `-v` and grep the run log for
   `jadx-emu: ABORTED` — the detail carries the reason (`time limit`, `unknown branch`, …),
   the callee, and `Lcaller;->m@offset`.
2. If the reason is `time limit` while your config sets `maxMillis=0` (unlimited), the VM
   does not carry your limits. Production output does not include the deadline state — the
   committed abort message is the plain `time limit`. To diagnose locally, add a temporary
   probe at `Interpreter.kt:108` (print `deadline`, `maxMillis`, `active`, `depth`) and
   revert it before committing; a `maxMillis=2000` on a 0-config run names the builder.
3. To name the builder, log VM creations in `Vm.<init>` with a creation stack and filter on
   the suspicious limits (a temporary, revert-before-commit probe of this kind located
   `EngineContext.computeSnapshot`).

## Fix

`computeSnapshot(desc, limits)` builds the snapshot VM with the **calling VM's** limits
(`Vm.ensureClinit` passes them); the default parameter keeps `clinitStaticsFor(desc)`
back-compatible. Do not widen the bare default instead — the point is that the snapshot
shares the budget of the run that triggered it.

## Verify

```bash
cd ~/github/jadx-emu && ./gradlew clean test          # 144 tests, 0 failures
# rerun the failing target: the `time limit` aborts on your classes are gone
# (any remaining ABORTED lines come from other components' own budgets)
```

**The engine LOG covers the engine VM only.** When an unpacker extension runs its own
(hidden-dex) VM, that VM's diagnostics bypass the engine LogSink entirely — they go to
the extension's `EngineDiagnostics` sink, which records **counters only** (kind @ callee;
the reason and `Lcaller;->m@offset` are discarded — see `EngineDiagnostics.kt`, and the
deliberate bypass comment in the extension's `HiddenDex.kt`, "its diagnostics go to
EngineDiagnostics, not the engine's log sink"). A verification may therefore never call
a run "abort-free" without naming which log it checked, and must ALWAYS also check the
per-run telemetry: the extension's `telemetry.json` is **reset at the start of every
run** and written at the end — copy it to a per-run name immediately after the run and
grep it for `engine.ABORTED` counters. `grep -c ABORTED <run.log> == 0` alone proves
nothing about the hidden VM.
