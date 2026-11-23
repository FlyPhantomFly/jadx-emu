---
name: jadx-emu-build
description: Build, test, deploy, install and troubleshoot the jadx-emu engine plugin locally. Use when the user wants to run the test suite, build the plugin jar, publish to ~/.m2, install the plugin into jadx, or diagnose a build/test failure — especially FrameworkStubs failing to load android-13-stub.jar, a missing jadx-java-input test dependency, a misleading "no <init>()V on L...;" error, or more than one installed jadx-emu plugin jar.
---

# jadx-emu build, test, deploy & troubleshoot

## Quick commands (run from this repo unless noted)

| Goal | Command |
|---|---|
| Clean build + full suite | `./gradlew clean test` (expect **142 tests**, no failures) |
| Plugin jar | `./gradlew shadowJar` → `build/libs/jadx-emu-<version>-plugin.jar` |
| Engine + installed plugin | `cd ~/github/jadx-emu-dexguard-unpacker && ./scripts/deploy-engine.sh ~/github/jadx-emu` |
| Build only (no install) | `./gradlew shadowJar publishToMavenLocal` |

Requirements: jadx 1.5.6 and JDK 21 (toolchain and `jvmTarget = JVM_21` are pinned in `build.gradle.kts`).

## Verify

- `./gradlew clean test` uses JUnit 5 and must not touch the network. The suite is GUI-free; `TestDex` assembles smali into a dex in memory.
- The expected suite size is 142 tests. A materially smaller number usually means a classpath problem, not that tests were removed — investigate before trusting a green run.
- `shadowJar` produces `jadx-emu-<version>-plugin.jar` with `archiveClassifier = "plugin"` and `mergeServiceFiles()` (needed for the `EmuExtension` service file).

## Deploy & install

`deploy-engine.sh` (lives in the dexguard-unpacker repo, not here) runs `clean test publishToMavenLocal shadowJar`, publishes `io.github.flyphantomfly:jadx-emu` to `~/.m2`, and installs the fat jar to `~/.config/jadx/plugins/installed/jadx-emu.jar`.

- Expected ending: `engine ok: exactly one jadx-emu jar`. More than one installed jar is a failure — remove the stale ones.
- Restart jadx after installing. On startup the log must say `jadx-emu <version> loaded: N extension(s) found in ..., N active`. That line is the real proof the plugin you built is the one running.
- Output/artifact conventions: `~/.config/jadx/plugins-data/jadx-emu/`, with extension jars under `extensions/` and per-extension artifacts under `<ext-id>/<input hash>/`.
- Logging uses slf4j with prefixes like `jadx-emu: ...`.

## Troubleshooting: FrameworkStubs and the java-input test dependency

This is the highest-value gotcha in this repo. `FrameworkStubs` loads `/framework/android-13-stub.jar` (a 2.5 MB, git-tracked API-33 signature jar under `src/main/resources/framework/`) through jadx's `JavaInputPlugin`, which is a `compileOnly` dependency.

- **Symptom:** every `Vm.construct`/`constructObject` of a framework class fails with a misleading `no <init>()V on L...;`. Loads may also log an slf4j warning.
- **Cause:** the test runtime classpath lacks `io.github.skylot:jadx-java-input:$jadxVersion`, so `FrameworkStubs.source` silently becomes `null`.
- **Fix:** keep this line in `build.gradle.kts` (it is a step-2 keeper in the release runbook, so re-sync it into the release tree after unzip):

  ```kotlin
  testImplementation("io.github.skylot:jadx-java-input:$jadxVersion")
  ```

- **Runtime is unaffected:** jadx's fat jar bundles the java input plugin. This is a test-classpath issue only.

## Other checks worth doing

- `git ls-files src/main/resources/framework/android-13-stub.jar` — confirm the stub jar is tracked; a missing jar breaks framework construction in both tests and unpacking flows.
- Keep method keys in short-id form, e.g. `"<init>(Ljava/lang/String;)V"`. `DexInputSource` and `FrameworkStubs` both live in `exec/input/DexInputSource.kt` / `exec/FrameworkStubs.kt`.
- After **any** engine change — not just API changes — consult `jadx-emu-impact`. Every change must be assessed against `jadx-emu-dexguard-unpacker`, `jadx-emu-native-unidbg`, `jadx-emu-string-deobfuscator` and `jadx-emu-string-sites`, with evidence-backed verdicts and a written note, before commit/tag/push. `jadx-emu-release` step 5 is the release form of that gate.

## Definition of done

- `./gradlew clean test` green at the expected test count.
- `shadowJar` produced exactly one plugin jar with the expected name.
- `deploy-engine.sh` ended with `engine ok: exactly one jadx-emu jar`.
- jadx (restarted) logged `jadx-emu <version> loaded` with the expected extension count.
- The cross-plugin impact note exists with four verdicts (`jadx-emu-impact`).

## References (in this repo)

- `AGENTS.md` — "Build & verify" and "Runtime facts" sections.
- `build.gradle.kts` — dependencies, toolchain, publishing, `version`.
- `README.md` — install and startup log line.
- `src/main/kotlin/jadx/plugins/emu/exec/FrameworkStubs.kt` — stub loading.
- `src/main/kotlin/jadx/plugins/emu/exec/input/DexInputSource.kt` — framework/dex loading and key format.
