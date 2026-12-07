---
name: jadx-emu-impact
description: Mandatory cross-plugin impact assessment for EVERY change to the jadx-emu engine. Use whenever the engine's source, public or internal API, build config, bundled resources, behavior or version changes — including bug fixes, refactors, dependency bumps and releases — and before any commit, tag or push. Requires evaluating how the change affects jadx-emu-dexguard-unpacker, jadx-emu-native-unidbg, jadx-emu-string-deobfuscator and jadx-emu-string-sites, with per-plugin evidence and build/smoke verification.
---

# Cross-plugin impact assessment (mandatory for every engine change)

## The rule

The engine and these four repos are one family. Every change to `jadx-emu` must be evaluated against how it affects the plugins in:

- `~/github/jadx-emu-dexguard-unpacker`
- `~/github/jadx-emu-native-unidbg`
- `~/github/jadx-emu-string-deobfuscator`
- `~/github/jadx-emu-string-sites`

This applies to **every** engine change, not just releases: a bug fix, a refactor, a dependency bump, a resource change, a new hook or a version bump all count. The engine is published to `~/.m2` and the extensions compile against it, so a shape or behavior change can break all four at once.

No engine change is complete until this assessment is done and written down. "I don't think it affects them" is not an assessment. A green engine test suite is not evidence about the plugins — the engine tests do not compile them.

## The four consumers

| Repo | Engine binding (`build.gradle.kts`) | Engine surface it actually uses |
|---|---|---|
| `jadx-emu-dexguard-unpacker` | `EMU_VERSION` env, default `0.2.0` | Broadest: `EmuExtension*`, `Hooks`, `MethodCall`, `Diagnostic/Sink`, `EngineContext`, `ExecLimits`, `MethodSource`, `NativeBridge`, `NotHandled`, `Vm`, `Dvm*`, `DexInputSource`, `DexMethod`, `DvmObject`, `UnknownVal` |
| `jadx-emu-native-unidbg` | `EMU_VERSION` env, default `0.3.0` | `NativeBackend`, `NativeRequest`, `NativeBridge`, `NotHandled`, `Hooks`, `EngineContext`, `ExecLimits`, `HostBoundary`, `UnknownVal` |
| `jadx-emu-string-deobfuscator` | **No override — hardcoded `0.2.0`** | Deepest internals: `AbsHeap`, `CallResolver`, `ExecHook`, `Frame`, `Interpreter`, `graph.entryFrameRegs`, `NotHandled`, `Vm`, `MethodSource`, `model.*`, `runtime.*` |
| `jadx-emu-string-sites` | `EMU_VERSION` env, default `0.2.0` | `Hooks`, `Diagnostic/Sink`, `Dataflow`, `DataflowResult`, `EngineContext`, `ExecLimits`, `HostBoundary`, `MethodSource`, `Vm`, `DexInputSource`, `DexMethod` |

Notes that matter for impact:

- `string-deobfuscator` is pinned to `0.2.0` with no env override and imports internal classes. It is the most likely to break on a refactor and the hardest to bump — check it first.
- `dexguard-unpacker` and `native-unidbg` import `NotHandled`. Upstream's `internal` tightening was deliberately left out for exactly this reason.
- All four use `EmuExtension`, `EmuExtensionContext`, `EmuExtensionInfo` and `ExtensionMode`. Changing those shapes breaks every plugin.

## Procedure

Work in order of fragility: `string-deobfuscator` → `dexguard-unpacker` → `native-unidbg` → `string-sites`.

1. **Inventory the engine change.** List changed files, and classify each change as: public API shape, internal API shape, behavior/semantics, build/dependency, bundled resource, or version. Name the exact symbols touched (e.g. `Vm.construct`, `Hooks.hookAfter`, `NotHandled`, `DexInputSource.load`). A change with no symbol list has not been inventoried.

2. **Static impact check per plugin.** For each of the four, search its `src/` for imports and uses of the changed symbols, then check its `build.gradle.kts` engine binding (the table above). Record which plugins touch which changed symbols. A plugin that does not import a changed symbol can still be affected by a behavior change — check semantics separately.

3. **Build and smoke per plugin.** Publish the changed engine first (`deploy-engine.sh`), then run the gates below with `EMU_VERSION` set to the engine version being shipped. For `string-deobfuscator` there is no script: `./gradlew clean test jar` from its repo. A plugin that fails to compile or smoke is a blocker, regardless of the static verdict. For any change that can alter emulation results (interpreter ops, Frame/stack handling, host or native dispatch, limits), also run the real-target gate (`jadx-emu-real-target-gate`): a FaceTec run under that skill's protocol, comparing in-run recovery and counters against the previous release. A gate that loses recovery is a blocker even when every unit test passes.

4. **Record a verdict per plugin.** Each verdict must carry evidence (symbol/file + command + outcome):
   - `AFFECTED — NEEDS CHANGE`: a symbol or behavior it uses changed; a fix landed in that repo.
   - `AFFECTED — COMPATIBLE`: it uses the changed area, but the change is additive or semantically safe; build and smoke pass.
   - `UNAFFECTED`: no imported symbol and no behavioral overlap, with the search that proves it.

5. **Handle cross-repo changes in their own lane.** A fix belongs in the plugin's repo with its own version bump, not as a compatibility shim smuggled into the engine. Keep the engine lane and extension lanes separate; never rebase one onto the other.

## Build and smoke commands

```bash
# publish the changed engine first
cd ~/github/jadx-emu-dexguard-unpacker && ./scripts/deploy-engine.sh ~/github/jadx-emu

cd ~/github/jadx-emu-dexguard-unpacker && ./scripts/deploy.sh && ./scripts/smoke.sh      # SMOKE: PASS
cd ~/github/jadx-emu-string-sites && EMU_VERSION=X.Y.Z ./scripts/deploy.sh && ./scripts/smoke.sh
cd ~/github/jadx-emu-native-unidbg && EMU_VERSION=X.Y.Z ./scripts/deploy.sh
cd ~/github/jadx-emu-string-deobfuscator && ./gradlew clean test jar
```

Gate: `SMOKE: PASS` / `BUILD SUCCESSFUL` everywhere, and the jadx log says `jadx-emu X.Y.Z loaded`. First failure stops the change.

## Stop conditions — do not commit, tag or push while any is true

- Any of the four plugins was not assessed, or has no verdict with evidence.
- Any plugin fails to build, test or smoke against the changed engine.
- A plugin needs a change that has not landed in its own repo.
- The `EMU_VERSION` used for a gate does not match the engine version being shipped.
- A change that can alter emulation results has not passed the real-target gate (in-run recovery equal to the previous release, per `jadx-emu-real-target-gate`).
- An upstream API shape (explicitApi, `@Jvm*`/`Runnable`/`Consumer`/`Predicate` reshaping, `internal` tightening, removal of `emu.world` / `emu.engine`) was introduced on a patch bump.

The release runbook's step 5 is this same gate; `jadx-emu-release` points here. Do not consider step 5 optional or reducible to "run the scripts."

## Output

Write a short impact note to `~/handoff/jadx-emu-impact-<version-or-date>.md` (outside all repos — no tracked files): the symbol inventory, the four verdicts with evidence, the commands run and their outcomes, and any follow-up work in plugin repos. Reference it from the release/PR description.

## References (outside this repo, but part of the rule)

- `~/github/jadx-emu-dexguard-unpacker/build.gradle.kts`, `~/github/jadx-emu-native-unidbg/build.gradle.kts`, `~/github/jadx-emu-string-deobfuscator/build.gradle.kts`, `~/github/jadx-emu-string-sites/build.gradle.kts` — engine bindings.
- This repo's `AGENTS.md` — family layout, engine alignment and upstream-parity verdict.
- This repo's `CHANGES.md` — deliberate omissions that protect the plugins.
- `jadx-emu-release` (step 5) and `jadx-emu-extension-api` (version lanes).
