---
name: jadx-emu-real-target-gate
description: Real-APK recovery and timing gate for the jadx-emu family. Use before releasing any engine, unpacker or native-unidbg change that can alter emulation results, and before writing any sweep timing into CHANGES.md or a README.
---

# Real-target gate: recovery first, timing second

SMOKE proves the unpacker on a small fixture. It says nothing about a real protected APK, and it is the only real-run check the impact gate requires. 0.4.4 shipped with the FaceTec run skipped, and it recovers none of FaceTec's four hidden dexes where 0.4.3 recovers all four. Nobody noticed for a week because the unpacker reports what is on disk, not what the run recovered.

## Rules

1. **One fresh JVM per measured run.** `HiddenDex` remembers every dex it loaded for the life of the JVM, so a second sweep in the same jadx-gui session loads and writes nothing new.
2. **Isolated home.** Set both `HOME` and `JAVA_TOOL_OPTIONS=-Duser.home=$ISO`; the JVM reads `user.home` from passwd.
3. **Empty output directory.** Before each run, move `$ISO/.config/jadx/plugins-data/jadx-emu/data/dexguard-unpacker/<apk-hash>/` aside (rename it with a run suffix). The unpacker never clears it, counts `hidden-*.dex` already there, and logs "written to" even when it skipped the write.
4. **Count in-run recovery from two sources.** The number of `loaded hidden dex` lines in the run log and `counters["dex.loaded"]` in `telemetry.json` must agree. A file on disk counts only if its mtime is after the run started.
5. **Identity.** A recovered file is named `hidden-<first 12 hex of the sha256 of the original bytes>.dex` and holds a header-repaired copy, so compare the names and also record each file's own sha256.
6. **Parse every recovered dex** (baksmali, `dexdump`, or `DexInputSource.load` in a test). A matching name on a file that does not parse is a failure.
7. **Native refusals.** Before blaming the engine for a recovery change, count `unidbg:` lines in the log by reason (receiver fields, unknown argument, failed). Releases before native-unidbg 0.1.3 log the refusals at DEBUG only.

## FaceTec reference run

* APK `FaceTecDemo_10.0.30-dev-2026013005.apk`, the props from `reports/ab-timing-2026-11-29.md` and its run logs (`nativeBackend=unidbg`, `scanMode=dex`, `sweepTopN=12`, `maxMillis=0`, `telemetry=true`), 500k per-method step cap, 7200 s wall timeout.
* Expected in-run recovery: four dexes named `af32c5c1237f`, `d5d699c4eb2e`, `d7c5a53d1879` and `e0169c20cff6`, loaded while `ptc.<clinit>` and `bf.<clinit>` run. 0.4.3 does this. Released 0.4.4 aborts both initializers on an unknown branch and loads none.

## Timing protocol (only after recovery passes)

* Two clean runs per build without JFR. Wall time comes only from these. Run-to-run spread was about 4 percent on 2026-11-29, so run an A/A pair before reading anything into a difference under 10 percent.
* One JFR run per build, for sample shares only. A JFR run's wall time is not a timing.
* Compare telemetry counters between builds (`dex.loaded`, `engine.ABORTED`, `engine.UNCAUGHT`, the refusal counters). If they differ, the builds did different work: report that instead of a ratio.
* Record the engine and extension jar sha256, props, caps, JDK and machine for every run.

## Output and stop condition

Write `reports/real-target-<version>-<date>.md` (git-ignored) with one row per run: build, in-run loads, names, parse result, clean wall times, counters, JFR shares. Link it from the impact note. Do not tag or publish while in-run recovery is lower than the previous release's.
