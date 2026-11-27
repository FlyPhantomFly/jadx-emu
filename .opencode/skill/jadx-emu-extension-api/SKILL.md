---
name: jadx-emu-extension-api
description: Understand the jadx-emu engine API surface and how the four extensions bind to engine versions (0.2.0, 0.3.0, 0.4.0, 0.4.1). Use when adding or changing an extension, bumping an extension's EMU_VERSION, calling Vm/EmuContext/Hooks/nativeBackend methods, resisting upstream API churn, or checking what the 0.4.0 API deliberately omits before a patch bump. Covers family layout, dependency direction, native backend lookup rules, extension deploy/smoke gates and the upstream-parity rule.
---

# jadx-emu engine API & extension compatibility

## Why this exists

The engine is maintained alongside four extensions in `~/github`. Extensions depend on the engine, never on each other, and they compile against a published engine version (`io.github.flyphantomfly:jadx-emu`). Changing an API shape without coordinating the version lanes breaks all of them, which is why the "left out on purpose" list matters as much as the additions.

## Family layout

| Repo | Kind | Engine binding in `build.gradle.kts` |
|---|---|---|
| `jadx-emu` | the engine (this repo) | publishes 0.2.0 / 0.3.0 / 0.4.0 / 0.4.1 (0.4.1 also on Maven Central, tag `v0.4.1`) |
| `jadx-emu-dexguard-unpacker` | extension `dexguard-unpacker`; also runs `scripts/deploy-engine.sh` | `EMU_VERSION`, default `0.4.1` (2.3.0+; `requiredEmuVersion` 0.3.0) |
| `jadx-emu-native-unidbg` | native backend `unidbg` | `EMU_VERSION`, default `0.3.0`; `requiredEmuVersion` 0.3.0 (`NativeBackend`/`NativeRequest` in `api/`) |
| `jadx-emu-string-deobfuscator` | extension `strings` | **hardcoded `0.2.0`, no env override** |
| `jadx-emu-string-sites` | extension reporting string-decryption sites | `EMU_VERSION`, default `0.2.0` (Dataflow + DiagnosticSink) |

Three extensions have an `EMU_VERSION` env override; `string-deobfuscator` is hardcoded to `0.2.0` and has no override. `deploy-engine.sh` publishes the current engine to `~/.m2`; extensions then build against it. Backends are looked up by id (`emu.nativeBackend(id)`) through the engine's registry, not linked directly. (The extension-side `NativeBackendProvider` SPI was removed in 2.3.0 — it had no implementation since 2.1.0; the unpacker now resolves backends through this registry.)

**Mandatory rule:** every engine change must be evaluated against all four of these plugins before it is committed, tagged or pushed. `jadx-emu-impact` defines the required assessment — do not treat API knowledge alone as compliance.

## Dependency direction

Engine ← extensions. Extensions never depend on each other. A native backend is discovered at runtime by id; the provider and the consumer can be in different jars that initialize in any order.

## Version lanes (what each API level gives you)

- **0.2.0** — first independent release (forked from upstream commit `ba65619`); published as `io.github.flyphantomfly:jadx-emu`; adds `Hooks.after` (the `result -> newResult` return-value hook).
- **0.3.0** — `registerNativeBackend` / `emu.nativeBackend(id)` so a backend such as unidbg lives in its own jar. Additive: extensions built against 0.2.0 keep working. Docs fix: a `NativeBridge` class name is an internal name (`com/foo/Bar`), not a descriptor.
- **0.4.0** — carries upstream beta.7 functionality:
  - `emu.loadDex(file|bytes)` returns a method source; `emu.source + loaded` stacks sources (left side tried first, so a patch layer can override one method); `emu.fork(source = ...)` makes a child with the same host policy, device values and diagnostics but its own statics and hooks.
  - `Hooks.hookAfter(pattern)` reads `result`, calls `replace(x)`, runs on every completion path including after a `hook` replacement and host construction; first handler to replace wins. `Hooks.after` remains; when both exist, `after` runs first.
  - `Vm.construct/getStatic/setStatic/getField/setField` and `isUnknown()`.
  - `emu.host`, `emu.diagnostics`, `emu.method(descriptor)`, `emu.method(target)`.

## Deliberate omissions — do not re-add on a patch bump

From `CHANGES.md`, 0.4.0 intentionally left out upstream's Java-friendly reshaping: `Runnable`/`Consumer`/`Predicate` in place of Kotlin lambdas, `internal` tightening of classes such as `NotHandled`, explicitApi mechanics, and removal of `emu.world` / `emu.engine`. The four extensions use the current shapes; re-adding these would break them. Only a deliberate major-version lane could pick them up.

The upstream engine lives at `~/github/nitan/jadx-emu` (`612a8af` = beta.7 as of 2026-11-08). Do not push there and do not rebase our engine onto it. Parity verdict for 0.4.0 vs beta.7: full functional coverage; the differences are exactly the documented omissions and explicitApi/@Jvm* reshaping. Nothing to carry forward unless the user reopens an omission.

## Native backends

- An extension registers with `ctx.registerNativeBackend(MyBackend())`.
- A consumer looks it up **when it creates a VM, not in `init`** — extensions initialize in jar-name order, so the provider may not be ready at `init` time.
- A `NativeRequest(apk, methods, libraries)` must name both the methods and the libraries. Any native method not named is left alone and behaves as if no backend exists.
- Pass the opened bridge to `newVm(nativeBridge = bridge)`.

## Hooks

`hooks.hookAfter(pattern) { result; replace(x) }` and `hooks.after(pattern) { result -> newResult }` both run only for calls made **from emulated code**, not for the method you start a VM with. Use them to observe or replace return values; do not expect them to intercept the entry method.

## Verify an extension against the engine

Set `EMU_VERSION` to the engine version being shipped and run the repo's own gates:

```bash
cd ~/github/jadx-emu-dexguard-unpacker && ./scripts/deploy.sh && ./scripts/smoke.sh      # SMOKE: PASS
cd ~/github/jadx-emu-string-sites && EMU_VERSION=X.Y.Z ./scripts/deploy.sh && ./scripts/smoke.sh
cd ~/github/jadx-emu-native-unidbg && EMU_VERSION=X.Y.Z ./scripts/deploy.sh
# jadx-emu-string-deobfuscator has no script:
cd ~/github/jadx-emu-string-deobfuscator && ./gradlew clean test jar
```

The jadx log must say `jadx-emu X.Y.Z loaded`. Extension jars live in `~/.config/jadx/plugins-data/jadx-emu/extensions/`; AUTO extensions stay off until enabled by id with `-P"jadx-emu.extensions.enabled=<id>"`, while ON_DEMAND ones work from the context menu. An extension declares an `EmuExtension` service in `META-INF/services/jadx.plugins.emu.api.EmuExtension`.

## Definition of done for an API change

- The change is additive for the target lane, or the extension's `EMU_VERSION` is bumped deliberately.
- No deliberately omitted upstream shape was reintroduced on a patch bump.
- Every extension builds and its smoke gate passes against the new engine.
- `README.md` / `CHANGES.md` reflect any new public API.
- The four-plugin impact note from `jadx-emu-impact` exists with evidence-backed verdicts. Check `string-deobfuscator` first: it is hardcoded to `0.2.0` and imports deep internals (`AbsHeap`, `CallResolver`, `Frame`, `Interpreter`, `graph.entryFrameRegs`, `model.*`), so a refactor can break it even when the public API is untouched. `dexguard-unpacker` and `native-unidbg` import `NotHandled`, which is why upstream's `internal` tightening stays omitted.

## References (in this repo)

- `README.md` — extension authoring, loadDex/fork/source stacking, native backends and hooks with examples.
- `CHANGES.md` — per-version additions and the "left out on purpose" list.
- `AGENTS.md` — family layout, engine alignment and upstream-parity verdict.
- `src/main/kotlin/jadx/plugins/emu/api/` — the public API package.
- `skills/jadx-emu-impact/SKILL.md` — mandatory per-plugin assessment, API surfaces and stop conditions.
