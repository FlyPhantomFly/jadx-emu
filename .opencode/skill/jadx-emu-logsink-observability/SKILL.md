---
name: jadx-emu-logsink-observability
description: Upgrade the jadx-emu LogSink to surface abort reasons, emulated call sites and repeated refusals — the instrumentation that locates value-level walls in an emulated run. Use when a sweep stalls or produces unknowns and the telemetry counters alone (kind @ callee) do not say WHY, or when a refusal appears once and later identical call sites stay hidden behind dedup.
---

# LogSink instrumentation recipe (jadx-emu engine)

## The three upgrades (all landed in `src/main/kotlin/jadx/plugins/emu/exec/LogSink.kt`)

1. **Reasons**: log `ABORTED` / `UNCAUGHT` / `HOST_UNKNOWN_INPUT` / `HOST_THREW` at DEBUG with
   `d.detail` — the detail carries the exact reason (`time limit`, `unknown branch`,
   `unknown arguments`, `uncaught <type>`). The stock sink logged only denials and stubs.
2. **Call sites**: append `d.site` (`Lcaller;->m@offset`) — telemetry counters say WHAT was
   refused; the site says WHERE in the emulated code, which is what makes the smali traceable.
3. **Repeat visibility**: dedup per callee once, then keep the first N repeats (the landed
   version uses a per-callee counter, first 6). A once-per-callee dedup hides later call sites
   of the same callee — on FaceTec that concealed four distinct `Array.newInstance` refusals.

## Verify

```bash
cd ~/github/jadx-emu && ./gradlew clean test    # 144 tests
# a -v run now emits, per refusal:
#   DEBUG - jadx-emu: <KIND> <callee>: <reason> at <Lcaller;->m@offset>
```

**Scope warning — the engine LogSink sees the engine VM only.** An unpacker extension's
hidden-dex VM routes its diagnostics to the extension's `EngineDiagnostics` sink
(counters only — reason and `d.site` are dropped there) and deliberately bypasses the
engine log (`HiddenDex.kt`'s "its diagnostics go to EngineDiagnostics, not the engine's
log sink"). So this recipe, by itself, cannot see hidden-VM aborts or refusals. Any
"abort-free" claim must name which log it means and must be paired with a check of the
per-run telemetry: copy the extension's `telemetry.json` to a per-run name right after
the run (it is reset at the start of every run) and grep it for `engine.ABORTED` /
`engine.HOST_UNKNOWN_INPUT` counters. To get reason+site for the hidden VM too, extend
`EngineDiagnostics.report` to count a `engine.detail <KIND> @ <ref> @ <site>
reason=<detail>` key (temporary instrumentation — strip it after the analysis).

## Classification notes

- The `host.allow` Runtime unlock (`java.lang.Runtime#getRuntime/totalMemory/freeMemory/maxMemory`)
  that peeled the first layer is recorded in the run report
  (`reports/SUMMARY-2026-11-22-2.md`, Addendum 6) — notes only: the general recipe is
  "read the HOST_DENIED warnings, re-allow exactly the named members in `jadx-emu.host.allow`"
  which the LogSink WARN already states verbatim.
