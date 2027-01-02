# Running the 0.18.2 build (FB-20 to FB-27)

This is the driver for one unattended Claude Code session on the owner's build
machine. The design it builds is
`docs/superpowers/specs/2026-12-21-reliable-fighter-design.md` (approved by
the owner). Read that file and `CLAUDE.md` first. Where this file and the
design disagree, the design wins on *what* to build and this file wins on
*how* to run.

## Ground rules for the whole run

- Work on one branch, `release/0.18.2`, made from `main`. Every block commits
  on it. No per-block branches for this release.
- Commits are local. Never `git push`. Stage named paths only, never
  `git add -A` or `git add .`.
- Never bump the version in `pom.xml` or the Gradle files. Changelog lines go
  under the existing `## v0.18.2 (unreleased)` heading at the top of
  `CHANGELOG.md`, below the FB-17 to FB-19 fixes already there.
- Never deploy to the live server and never run `amp_restart.py`. The owner
  does that after the run.
- Nothing private in the repo: no hostnames, IPs, tokens or player data.
- Keep the rules in `CLAUDE.md` (brain/body split, platform-free core,
  config documented in place, every placement through `UndoService`, reduced
  mode not widened, `console_command` the only console path).
- Do not stop to ask the owner questions. When a choice is left to the builder
  by the design, make it, note it in the block's spec under "Builder's calls",
  and carry on. Stop only for the stop conditions below.

## Phase 0: set up (once)

1. `git status` must be clean. `git fetch origin && git checkout main && git pull --ff-only`.
2. `git checkout -b release/0.18.2`.
3. Confirm the build works before changing anything:
   `cd jarvis-core && mvn -q -o test` (fall back to online `mvn -q test` once
   if the offline cache is missing something), and
   `mvn -q -o package -pl jarvis-paper -am -DskipTests` from the repo root.
   Record the test count. If either fails before any change, stop and report.
4. Update `.claude/skills/feature-block/SKILL.md` for this release line:
   step 1 branches from `main`, or runs on `release/0.18.2` when this driver
   is in use; step 3's changelog heading is "the next unreleased 0.18.x" with
   the "never 0.19.0" clause kept. Commit: `0.18.2 run: feature-block skill
   for the 0.18.2 line`.

## Phase 1: write the block specs (once)

From the design's section "How the work is cut", write eight spec files in
`docs/dev/feature-blocks/`, in the same format as `FB-16-orphan-npcs.md`
(Problem, Change, Audit first, Files, Tests, Config, In-game test, Results):

- `FB-20-combat-harness.md`: design section 8
- `FB-21-no-friendly-fire.md`: section 1
- `FB-22-move-watchdog.md`: section 2
- `FB-23-fight-around-owner.md`: section 3
- `FB-24-call-for-help.md`: section 4
- `FB-25-rank-power-taunt.md`: section 5
- `FB-26-water.md`: section 6
- `FB-27-diagnostics.md`: section 7

Each spec: the header line gives lane, size, branch `release/0.18.2`, and
depends-on from the design's table. "Tests" names the scenario tests from
section 8 that the block owns. "In-game test" copies the matching steps from
the design's "In-game acceptance". Leave "Results" empty.

Add the eight rows to the table in `docs/dev/feature-blocks/README.md` with
status `planned`, and a Lane H line (`npc/Defender`, `npc/combat/`,
`npc/ButlerService` movement, `jarvis-paper` combat listeners) for them.
Commit: `0.18.2 run: specs for FB-20 to FB-27`.

## Phase 2: build the blocks (in order)

FB-20, FB-21, FB-22, FB-23, FB-24, FB-25, FB-26, FB-27.

For each block, run the `/feature-block FB-NN` loop (test-engineer, then
feature-implementer, then code-reviewer), with these changes for this run:

- No new branch: stay on `release/0.18.2`.
- After implementation, always run both:
  `cd jarvis-core && mvn -q -o test` and, from the root,
  `mvn -q -o package -pl jarvis-paper -am -DskipTests`.
  If a `core/platform/` interface changed, also run `./gradlew build` in
  `jarvis-fabric` and `jarvis-neoforge` (stubs only; they must compile).
- Commit with the block id first: `FB-NN: <short name>`, then three plain
  sentences on what changed and why, in the style the owner asks for in
  `CLAUDE.md`.
- Set the block's README row to `built` (never `tested`; only the owner sets
  that after playing).
- Write a three-line entry for the block in `docs/dev/feature-blocks/RUN-0.18.2-log.md`:
  commit sha, test count, builder's calls.

## Stop conditions

Stop the run, commit whatever is green, and write the reason at the top of
`RUN-0.18.2-log.md` when any of these happens:

- Tests or the Paper package stay red after two fix rounds on one block.
- The code reviewer says NEEDS WORK twice on one block.
- A block's audit finds the design's picture of the code is wrong in a way
  that changes what gets built (not a detail the builder can settle).
- A needed dependency is missing from the offline cache and the online build
  also fails.

Never skip, disable or delete a test to get green.

## Phase 3: hand off (once, at the end)

1. Run the full checks one last time (core tests, Paper package, and the mod
   builds if any platform interface changed).
2. Write the hand-off at the top of `RUN-0.18.2-log.md`, in the shape
   `CLAUDE.md` asks for:
   - what changed, block by block, in one or two sentences each;
   - test command and result;
   - package command and the jar path (`jarvis-paper/target/jarvis-paper-0.18.1.jar`;
     the version is bumped at release time, not here);
   - deploy steps (back up the live jar, copy to `plugins/update/`, restart
     with the owner's restart script);
   - the in-game acceptance script from the design, numbered 1 to 11;
   - every builder's call made during the run.
3. Commit: `0.18.2 run: hand-off`. Print the hand-off to the terminal.
