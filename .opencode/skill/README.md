# jadx-emu agent skills (opencode: `.opencode/skill/`)

These skills are the structured, triggerable form of the maintenance notes in this repo's `AGENTS.md`. They live at `.opencode/skill/` — the location opencode v2.4.1 discovers project skills from (verified live; repo-root `skills/` is NOT discovered). They are intentionally narrow so an agent consults only the one it needs.

## Mandatory rule: every engine change is assessed against the four plugins

`~/github/jadx-emu-dexguard-unpacker`, `~/github/jadx-emu-native-unidbg`, `~/github/jadx-emu-string-deobfuscator` and `~/github/jadx-emu-string-sites` all consume this engine. **Every** engine change — fix, refactor, dependency bump, resource change or release — must be evaluated for its effect on all four before it is committed, tagged or pushed. [`jadx-emu-impact`](jadx-emu-impact/SKILL.md) defines the required assessment, per-plugin evidence and stop conditions.

| Skill | Use it for |
|---|---|
| [`code-reviewer`](code-reviewer/SKILL.md) | Independent, read-only code review of this repo or any sibling plugin repo. Produces evidence-backed findings in `reports/`. |
| [`jadx-emu-impact`](jadx-emu-impact/SKILL.md) | Mandatory cross-plugin impact assessment for any engine change. The four plugins, their API surfaces, evidence-backed verdicts and stop conditions. |
| [`jadx-emu-release`](jadx-emu-release/SKILL.md) | The stage → test → verify → tag → push runbook. Any release, version bump, `stage()`, `git push` or `git tag`. |
| [`jadx-emu-build`](jadx-emu-build/SKILL.md) | Build, test, deploy, install and troubleshooting (`./gradlew`, `deploy-engine.sh`, the FrameworkStubs gotcha, the single-jar rule). |
| [`jadx-emu-extension-api`](jadx-emu-extension-api/SKILL.md) | Engine API surface and the four extensions' version lanes, `EMU_VERSION`, native backends and deliberate omissions. |
| [`jadx-emu-snapshot-limits`](jadx-emu-snapshot-limits/SKILL.md) | Clinit-snapshot VM limit poisoning: silent time-limit aborts on huge DexGuard clinits and downstream unknown values. |
| [`jadx-emu-logsink-observability`](jadx-emu-logsink-observability/SKILL.md) | LogSink upgrade work: surfacing abort reasons, emulated call sites and repeated refusals. |
| [`jadx-emu-real-target-gate`](jadx-emu-real-target-gate/SKILL.md) | Real-APK recovery and timing gate for any engine, unpacker or native-unidbg change that can alter emulation results, and before any sweep timing goes into CHANGES.md or a README. |

## Placement gotcha (read before a release)

This `.opencode/skill/` directory is tracked content, but the release flow's `stage()` deletes everything in the working tree that is not in the source release tree (`$SRC`). Before any release, make sure `.opencode/skill/` is present in `$SRC/jadx-emu/`. It is not a "keeper" like `AGENTS.md`/`CLAUDE.md` (those are git-ignored and synced separately): it must live in the release tree itself or staging will wipe it. The step-2 parity diff catches this — it will list `.opencode/skill/` as differing. See `jadx-emu-release`.
