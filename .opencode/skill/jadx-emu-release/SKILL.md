---
name: jadx-emu-release
description: Stage, test, verify, tag and push a jadx-emu engine release. Use whenever the user asks to release, stage, push, publish, tag or bump the version of the jadx-emu engine, or mentions the stage/test/push runbook, a release tree, deploy-engine.sh, EMU_VERSION gates, "push to master", or a vX.Y.Z tag. This is a consequential, ordered workflow: consult it before running any stage(), git push or git tag in this repo.
---

# jadx-emu release (stage → test → push)

## Why this is strict

`stage()` copies a source release tree (`$SRC`) over the working tree: it deletes every tracked file and every top-level entry except `.git`, then extracts the release archive. A wrong `SRC`, an unsynced keeper, or a skipped gate can silently delete work or publish a broken engine. The four extensions compile against published engine coordinates, so a bad push breaks them all.

Treat every step as a gate with an expected output. Run **one command at a time**. If reality differs from the expected output, stop and report it — never push past a failed step.

## Hard rules

- `AGENTS.md` and `CLAUDE.md` are git-ignored: never commit, stage or push them. They survive release cycles only through the step-2 sync into `$SRC`. Adding/removing that rule means editing `.gitignore` (that change *is* committed) — do not "helpfully" commit the docs.
- Tags are append-only: never re-tag or re-push an existing tag (`v0.2.0`, `v0.3.0`, `v0.4.0` already exist). If a fix is needed, bump the patch version instead.
- The staged file set must match the release tree exactly. Count the `git status --short` lines and match every name. The junk check must print nothing.
- This repo's `.opencode/skill/` directory is tracked, so it must be present in `$SRC/jadx-emu/` too or `stage()` will delete it. It is not a git-ignored keeper; include it in the release tree and in the step-2 parity check.
- **Every engine change is assessed against all four consumer plugins before commit/tag/push.** This is not limited to releases. Consult `jadx-emu-impact`, produce the written impact note, and treat step 5 as a hard gate. A green engine test suite is not evidence about the plugins.

## The runbook

Substitute `X.Y.Z` with the version being shipped. Keep master.

### Step 1 — Fresh release tree

```bash
cd ~/github && rm -rf jadx-emu-X.Y.Z-engine && unzip -q jadx-emu-X.Y.Z-engine.zip && SRC=~/github/jadx-emu-X.Y.Z-engine
```

`unzip` resets `SRC` to the released bytes. Anything that lives only in the clone — local hotfixes, `.gitignore` rules, `AGENTS.md`/`CLAUDE.md`, and this `.opencode/skill/` directory — is deleted by `stage()` later. Sync the keepers first (step 2).

### Step 2 — Sync repo-side keepers into `SRC`, then prove parity

For the engine, sync into `$SRC/jadx-emu/` at the same relative paths:

- `build.gradle.kts` (must contain the test-classpath fix: `testImplementation("io.github.skylot:jadx-java-input:$jadxVersion")`)
- `src/main/kotlin/jadx/plugins/emu/exec/FrameworkStubs.kt`
- `.gitignore`, `AGENTS.md`, `CLAUDE.md`
- `.opencode/skill/` (this directory — tracked content, not a keeper)

Sync `AGENTS.md`/`CLAUDE.md` even though they are ignored: `stage()` copies the whole tree, and without the sync the docs are wiped from disk. Then prove parity per repo:

```bash
diff -rq "$SRC"/<repo> ~/github/<repo> --exclude=.git --exclude=build --exclude=.gradle --exclude=.kotlin
```

Expected output: **nothing**. Anything printed is content that staging would overwrite or delete — stop and review.

### Step 3 — Stage (use this exact function, unchanged)

```bash
stage() { local repo="$HOME/github/$1" tree="$SRC/$1"; [ -d "$repo/.git" ] && [ -f "$tree/LICENSE" ] || { echo "bad path for $1"; return 1; }; ( cd "$repo" && git pull -q && git ls-files -z | xargs -0 rm -f && find . -maxdepth 1 ! -name .git ! -name . -exec rm -rf {} + && tar -C "$tree" -cf - . | tar -xmf - && git add -A && git status --short && echo "-- junk check (should print nothing):" && { git diff --cached --name-only | grep -E '(^|/)(build|\.gradle|\.kotlin)/|\.class$' || true; } ); }
stage jadx-emu
```

Expected: the status list is **exactly** the release's file set — count the lines and match every name. For the 0.4.0 tree as originally documented this was 19 lines (13 M + 6 A); with `.opencode/skill/` in the release tree the count grows by those files, so match against the tree, not the historical number. The junk check prints nothing. `AGENTS.md`/`CLAUDE.md` must **not** appear in the list, but must still exist on disk afterwards (`ls AGENTS.md CLAUDE.md`). If `.gitignore` shows as `M`, the `SRC` tree's `.gitignore` was not synced — stop, sync, re-stage. Any mismatch → stop and report.

### Step 4 — Build, test and install the engine

```bash
cd ~/github/jadx-emu-dexguard-unpacker && ./scripts/deploy-engine.sh ~/github/jadx-emu
```

This runs `clean test publishToMavenLocal shadowJar`, publishes to `~/.m2`, and installs the plugin jar to `~/.config/jadx/plugins/installed/jadx-emu.jar`. The engine's 142-test suite runs inside this step. Expected ending: `engine ok: exactly one jadx-emu jar`. Restart jadx after.

### Step 5 — Mandatory cross-plugin impact gate

This step is the release form of the `jadx-emu-impact` rule, which applies to **every** engine change. Before running the commands below, complete the written impact assessment: inventory the changed engine symbols, check each of the four plugins for use of them, and record an evidence-backed verdict per plugin. The note lives at `~/handoff/jadx-emu-impact-<version>.md`, outside all repos. Do not proceed to step 6 while any verdict is missing or any plugin needs an unlanded fix.

`EMU_VERSION` must equal the engine version being shipped.

```bash
cd ~/github/jadx-emu-dexguard-unpacker && EMU_VERSION=X.Y.Z ./scripts/deploy.sh && ./scripts/smoke.sh      # must end: SMOKE: PASS
cd ~/github/jadx-emu-string-sites && EMU_VERSION=X.Y.Z ./scripts/deploy.sh && ./scripts/smoke.sh
cd ~/github/jadx-emu-native-unidbg && EMU_VERSION=X.Y.Z ./scripts/deploy.sh
```

Pass `EMU_VERSION` for the unpacker too: its `build.gradle.kts` default is the minimum it supports (0.2.0), so without the override its suite compiles against a stale engine jar while smoke runs against the installed one — the gate would not notice a breaking engine change.

`jadx-emu-string-deobfuscator` has no script; when it changes use `./gradlew clean test jar`.

Gate: `SMOKE: PASS` / `BUILD SUCCESSFUL` everywhere, and the jadx log says `jadx-emu X.Y.Z loaded`. On the first failure, stop — do not push. Passing the scripts alone is not sufficient; the written impact note with all four verdicts is part of this gate.

### Step 6 — Commit, tag, push (per repo, one at a time)

Message format: `<version>: <theme> (<contents>)`.

```bash
cd ~/github/<repo>
git commit -m "<version>: <theme> (<contents>)" && git push origin master
git tag -a v<version> -m "<repo name> <version>" && git push origin v<version>
```

Never re-tag or re-push an existing tag. `AGENTS.md`/`CLAUDE.md` are never in a commit (ignored). If docs change, only `.gitignore` may legitimately appear as `M` alongside real work.

### Step 7 — Close the loop

Refresh the `SRC` release directory from the pushed tree so the next `stage()` starts in parity, and re-check the step-2 keeper list. Release zips will not contain `.gitignore` rules, `AGENTS.md`, `CLAUDE.md` or `.opencode/skill/` unless they were added to the tree the zip was cut from.

## Checklist

Copy this into your working notes and tick each item.

1. [ ] Identify `X.Y.Z` and the release zip; confirm no existing tag for it.
2. [ ] Create fresh `$SRC` from the zip (Step 1).
3. [ ] Sync keepers + `.opencode/skill/` into `$SRC/jadx-emu/` (Step 2).
4. [ ] Run the parity `diff`; if it prints anything, go back to step 3.
5. [ ] Run `stage jadx-emu`; if the status list or junk check is wrong, go back to step 3 and re-stage.
6. [ ] Run `deploy-engine.sh`; if it fails, fix locally and go back to step 6 (re-stage only if tree content changed).
7. [ ] Complete the cross-plugin impact assessment (`jadx-emu-impact`) and write the four verdicts to `~/handoff/jadx-emu-impact-<version>.md`. If any verdict is missing, go back to step 5.
8. [ ] Run all extension gates with the right `EMU_VERSION`; on first failure stop and go back to step 6.
9. [ ] Commit, push, tag, push tag for each repo; verify with the command below.
10. [ ] Refresh `$SRC` from the pushed tree and re-check keepers (Step 7).

## Final verification gate

```bash
git log --oneline -2 && git tag | tail -3 && git status -sb | head -1
```

Expected: the tag list shows the new tag, the status line ends with `up to date with origin/master`, and the tree is clean. If not, stop and report.

Also confirm the impact note exists at `~/handoff/jadx-emu-impact-<version>.md` and contains four verdicts. No tag is complete without it.

## Common failure modes

- Trusting a release zip to contain the keepers or `.opencode/skill/` — it will not; sync them.
- Reading `19 lines` from the old worked example as a fixed expectation — it changes when the tracked file set changes.
- Running all extension gates at once instead of stopping at the first failure.
- Using an `EMU_VERSION` that does not match the engine being shipped.
- Re-tagging an existing version instead of bumping the patch.
- Assuming a green `diff` gate means the docs are on disk — check `ls AGENTS.md CLAUDE.md` after staging.
- Treating step 5 as "just run the scripts" — the written impact assessment with four evidence-backed verdicts is part of the gate.
- Assuming a green engine suite proves the plugins are fine — the engine tests do not compile them.

## References (in this repo)

- `AGENTS.md` — canonical runbook, family layout, runtime facts and house rules.
- `README.md` — install, extension usage and engine API examples.
- `CHANGES.md` — what each version added and what was deliberately omitted.
- `build.gradle.kts` — `version`, publishing config, test dependencies.
- `.opencode/skill/jadx-emu-impact/SKILL.md` — mandatory four-plugin impact assessment (step 5).
