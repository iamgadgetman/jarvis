# Jarvis 0.18.2: a fighter you can rely on (design)

Status: ready for owner approval. Date: 2026-12-21.
Follows: 0.18.1. Precedes: 0.19.0, which drops Citizens (outline at the end).

## Why

The owner's feedback from play on the Paper server:

- Ordered to attack or defend, by command or from the bell, Jarvis does not move
  to the enemies. He shoots whichever one is in range of where he is standing.
- He has trouble keeping up when following, and trouble finding a path on
  "come here".
- His arrows often hit the owner when both are fighting mobs. The owner is
  often set on fire, by his arrows or by mobs he has set alight.
- He does not know when or how to swim, cannot follow the owner underwater,
  and may no longer place sea lanterns when lighting an area.
- He gets lost and never comes back. The owner has to take his loot, dismiss
  him and summon him again.

The goal, in the owner's words: when swarmed, call Jarvis and have him help
clear the room without hurting the owner. He does not need to be strong before
level 10, but at level 10 he should be a formidable fighter. Moving reliably
and never hurting the owner apply at every level.

## What the code does today (audit)

Read on `main` at the 0.18.1 merge. Paths are relative to
`jarvis-core/src/main/java/com/gadgetman/jarvis/` unless they start with a module.

- **Standing and shooting.** `npc/combat/WeaponDoctrine.choose` picks the bow
  once he has `Capability.ARCHERY` (rank 8, Indispensable). Any target 8–28
  blocks away gives the LOOSE tactic, and `Defender.fight` cancels navigation
  and stands still to shoot. Targets are chosen within
  `defender.engage-radius` (12) of the anchor (the owner, for a bodyguard) and
  dropped at `leash-range + 6` (18). So he plinks at range instead of moving
  in, and never wades into a crowd around the owner.
- **Friendly fire.** `Defender.inLineOfFire` blocks a shot only when the owner's
  eyes are within 1.2 blocks of the straight line, and only *between* bow and
  target. An arrow that misses keeps going past the target, and arrow drop and
  spread are ignored. Nothing in `jarvis-paper` cancels damage from his arrows
  to the owner (`platform/PaperEvents.onDamage` only reports damage).
- **Fire.** Rank 10 (Without Equal) grants Flame (bow) and Fire Aspect II
  (sword). `CitizensButler.shootArrow` sets arrows alight, and
  `Defender.applyFireAspect` ignites what he hits. Burning zombies then set the
  owner alight on contact.
- **Lost for good.** `ButlerService.follow` has a stall watchdog: re-path after
  ~2 s stuck, teleport after ~4 s, teleport beyond 40 blocks. `Defender.tick`
  (guard, attack, bodyguard) has none. It re-paths only when
  `!butler.isNavigating()`, and teleports only beyond 30 blocks *and* when not
  navigating. If the Citizens navigator thinks it is still navigating but
  makes no progress, he stays stuck forever. The Citizens `stuckAction` is
  `NO_TELEPORT`.
- **Follow and guard are separate jobs.** `follow` never fights. Defending
  requires switching to `guard` or `attack`.
- **Aggro.** `ButlerService` summons him with `setProtected(true)`
  (invulnerable), so mobs ignore him and keep attacking the owner.
- **Creepers.** `selectTarget` puts creepers first (correct), but melee is the
  usual answer, often beside the owner.
- **Water.** The lifeguard in `ButlerService.startLifeguard` pushes him up
  whenever his head is underwater, and teleports him to land after 8 seconds
  submerged. Following underwater is impossible as built. `npc/Lamplighter`
  still places sea lanterns in water up to 4 deep (`lighting.underwater`).
- **Status.** `/jarvis status` already means the briefing (`report`). There is
  no way to see what he is doing or why he is stuck.
- **Movement on Paper** is the Citizens navigator (`CitizensButler.navigateTo`,
  A* with the `SwimmingExaminer`). The Fabric and NeoForge mods walk with
  `jarvis-nav` instead.

## Goals

1. Called for help, he comes to the owner, attacks every hostile near the
   owner, and keeps going until the area is clear.
2. He never damages the owner, and the owner never catches fire because of him.
3. He never stays lost. Any move that is not getting closer ends in a fresh
   path, a sprint, or a teleport, in that order, with one line saying so.
4. While following, he also guards, unless told to hold fire.
5. At level 10 he is clearly stronger than at level 7: faster, hits several
   mobs at once, reaches further around the owner, and draws mobs onto himself.
6. He follows the owner underwater and back out.
7. The owner can see what he is doing and why, from one command.
8. Combat behaviour is covered by unit tests that run without a server.

## Non-goals

- Replacing Citizens or its pathfinder. That is 0.19.0.
- Smooth 3D swimming. Under Citizens he will be serviceable underwater, not
  graceful.
- Path-preview particles and fire that is smart about the owner's position.
  Both are 0.19.0.
- Fabric and NeoForge behaviour. Core changes reach them, and they must still
  compile, but nobody claims they are tested.
- Changing ranks, service thresholds or what earns combat credit.

## Anti-goals (a failure even if it works)

- Any way for Jarvis's arrows, sweep or fire to hurt the owner with
  `defender.friendly-fire: false` (the default).
- Teleporting so eagerly that he never visibly walks. Teleport is the last
  step of the watchdog, never the first.
- Making him strong below level 8. The power curve is the owner's call: normal
  until level 8, formidable at 10.
- Mobs that are no threat to the owner pulled across the map into a fight.
- A model call in the combat loop. Fighting stays deterministic Java
  (brain/body split in `CLAUDE.md`).

## Approaches considered

**A. Keep Citizens and supervise it (chosen for 0.18.2).** One shared
watchdog wraps every move. Combat logic changes in core. It fixes the root
causes in the code (no watchdog in guard mode, bow-range-driven fighting, no
damage guard) without rebuilding how he walks. Cost: Citizens will still
sometimes choose a poor route before the watchdog steps in.

**B. Replace Citizens with a Mannequin body driven by `jarvis-nav`.** Chosen
by the owner as the direction, mainly to drop a plugin often sold as a paid
product. It is a minor release (0.19.0), not a patch. Citizens provides his
whole body (entity, skin, equipment, inventory, saving across restarts,
right-click), not only pathfinding, and support for servers older than 1.21.9
ends. Deferred to 0.19.0.

**C. Teleport whenever he falls behind.** Cheap and never lost, but he would
look as if he never walks, and it does nothing for chasing mobs across a room.
Kept only as the last step of A's watchdog.

The owner picked: 0.18.2 = A with C as its last resort; 0.19.0 = B.

## The design

### 1. Never hurts the owner

- **Who is protected (owner's decision):** every player, not just his owner,
  so a friend standing beside the owner is safe too. With
  `defender.friendly-fire: true` a server gets vanilla behaviour back (for
  example for player-versus-player fights). Below, "the owner" means any
  player.
- A Paper listener cancels damage to the owner when the damager is Jarvis or
  a projectile Jarvis shot, and cancels the owner catching fire from those.
  Paper events: `EntityDamageByEntityEvent` and `EntityCombustByEntityEvent`,
  checked against Jarvis's entity or the arrow's shooter.
- Mobs Jarvis has set alight (Flame arrow hit or Fire Aspect) are remembered
  for as long as they burn. When one of them sets the owner alight, it is
  cancelled. The fire damage tick on the owner from that cause is cancelled
  too, if Paper exposes it. If Paper cannot attribute it, extinguish the owner
  the moment the combust is cancelled.
- The sword sweep (new, see 5) hits hostile mobs only: never players, tamed
  animals, villagers or other passive mobs (designer's call).
- `defender.friendly-fire: false` (default). `true` restores vanilla behaviour
  for anyone who wants it.
- The `inLineOfFire` check stays, as manners. It now also covers the line
  *beyond* the target, out to bow range.
- Core owns the decision (is this damage from Jarvis to his owner?). Paper
  supplies the events through `core/platform/`. The mods get a no-op stub.

### 2. One movement watchdog

- A core class (name is the builder's call, for example `MoveWatchdog`)
  measures progress towards a goal (a point or a moving entity) once a second.
  "Progress" means the distance to the goal shrinking, not "the navigator says
  it is navigating".
- When he is not closing in: second 2, fresh path; second 4, sprint (a
  temporary speed boost through the existing navigator speed modifier); second
  6, teleport beside the owner with one quiet line ("Couldn't find a way round,
  sir. Here now."). Thresholds are config keys with these defaults.
- It covers these moves only: follow, come here (`returnToPlayer`), guard and
  bodyguard anchor-keeping, chasing a target, and the rescue call (4). The
  existing follow watchdog is folded into it, not duplicated. Mining, farming,
  lighting and deposit trips are out of scope for 0.18.2 (designer's call, to
  keep FB-22 sized; they can adopt it later).
- The last step depends on the goal (designer's call): following, come here,
  bodyguard and rescue teleport beside the owner; sentry and patrol teleport
  to their post or waypoint; chasing a mob drops that target instead of
  teleporting, and he goes back to his anchor.
- Each step it takes is logged at INFO with the reason and the distance
  (`[move] follow: no progress 4s at 18.2m, sprinting`). It keeps per-butler
  counts for the diagnostics command (7).
- Teleport stays forbidden while the owner is mid-air or in the void (use the
  existing `findSafeSpawn`).

### 3. Fights around the owner

- **Owner-centred.** For a bodyguard the danger zone is a radius around the
  owner (`defender.engage-radius`, default raised from 12 to 16). Targets are
  chosen by threat to the owner: creeper near the owner first, then mobs
  targeting the owner, then the nearest to the owner.
- **Moves in.** Default tactic is to close on the target and use the sword.
  The bow is for targets he cannot reach (no path, across water or a gap), or
  that are coming at the owner from beyond sword reach while another mob holds
  him. He no longer stands still at 8–28 blocks because the bow allows it.
  `WeaponDoctrine.Situation` gains what this needs (reachable, distance from
  owner, is it targeting the owner). It stays a pure function.
- **Follow includes guarding.** `follow` runs the bodyguard with the defensive
  stance by default. A new "hold fire" order (chat and `/jarvis holdfire`,
  passive stance) keeps him peaceful while following. `guard` and `attack`
  keep their meaning (defensive and aggressive).
- **Creepers at range.** A creeper within `defender.creeper-safe-distance`
  (default 5) of the owner is never meleed. He shoots it if he has a bow.
  Otherwise he steps between it and the owner and knocks it back (a swing with
  extra knockback, no kill) until it is beyond the safe distance, then fights
  it. A creeper that is not near the owner is fought as before.

### 4. Calling for help

- Triggers: chat "help" or "help me" **only after his name** ("Jarvis, help",
  "Jarvis help me"; owner's decision, because `chat.require-prefix` is off by
  default and a bare "help me" to a friend must not summon him), through the
  fast path with no model call;
  `/jarvis rescue` (alias `/jarvis sos`; `/jarvis help` is already the command
  list); and a **Help me!** button on the bell's main page.
- Effect: if he is not out, summon. If he is more than
  `defender.rescue.teleport-distance` (default 24) away or the watchdog cannot
  get him there, teleport beside the owner. Then aggressive stance centred on
  the owner, radius `defender.rescue.radius` (default 16), until no hostile is
  left in that radius for 3 seconds. Then "All clear, sir." and back to follow
  (which now also guards).
- Works at any rank. What changes with rank is how well he fights (5).
- Respects reduced mode: it is a combat order like `attack`, so it follows
  whatever `RESTRICTED_IN_REDUCED_MODE` does for `attack` today. Do not widen
  that set.

### 5. Level-10 power, and drawing the mobs off

- Combat strength scales with rank. Ranks 1–7 are unchanged from today.
  Ranks 8, 9 and 10 step up the values below. The numbers live in one table
  (config keys under `defender.ranks`, or a core table with config overrides;
  builder's call) so they can be tuned without code.

  | | Ranks 1–7 | Rank 8 | Rank 9 | Rank 10 |
  |---|---|---|---|---|
  | Swing cooldown (ticks) | 12 | 10 | 9 | 7 |
  | Sweep (hits mobs within 2.5 of the target) | no | no | yes, 50% damage | yes, 100% damage |
  | Engage radius around owner | 16 | 18 | 20 | 24 |
  | Taunt (mobs near owner switch to him) | no | no | no | yes |

- **Chase leash grows with reach** (designer's call). Today a target is
  dropped beyond `leash-range + 6` from the anchor (18). The leash becomes
  engage radius + 6 for his rank (22, 24, 26, 30), and the rescue radius + 6
  during a rescue, so he never picks a target he would drop at once.
- **Taunt (rank 10).** Every second during a fight, hostiles within the engage
  radius that are targeting the owner switch target to Jarvis. This needs a
  new platform capability (make a mob target an entity), implemented in Paper
  and stubbed in the mods.
- **Targetable only while taunting** (designer's call, to keep him ordinary
  below rank 10). Citizens' protected flag makes him untargetable, and mob AI
  drops invulnerable targets. So at rank 10, during a fight, he is made
  targetable (Citizens' protected flag off), and our own damage listener
  cancels all damage to him. "Invulnerable" in this design means "never takes
  damage and never dies", not the Citizens flag. Outside a rank-10 fight he is
  protected exactly as today.
- Weapon damage keeps following his real weapon and enchantments
  (`Defender.weaponDamage`). The table adds speed and reach, not raw damage.

### 6. Water

- While summoned he has water breathing (an effect refreshed by the existing
  once-a-second monitor, or the Citizens equivalent).
- The lifeguard becomes owner-aware. If the owner's head is underwater and
  they are within 24 blocks, he is not pushed up and not rescued to land. He
  follows (watchdog included) and Citizens swims him. If the owner is not
  underwater, today's lifeguard behaviour stands.
- Swimming movement is whatever Citizens gives with `SWIM` metadata and the
  `SwimmingExaminer` already set. The watchdog's teleport covers the cases
  where it gives up.
- Sea lanterns are not changed. The in-game test checks they still work.

### 7. Diagnostics

- `/jarvis diag` (alias `/jarvis why`): one short block showing his current
  job, stance, target (type, distance, distance to owner), the watchdog's
  state (last step and when), counts of re-paths, sprints and teleports this
  session, and whether he is underwater and breathing. Owner only (or ops for
  any player's butler).
- Watchdog log lines as in 2. `jarvis.debug` is not required to see them; they
  are INFO but rate-limited to one per step per butler.

### 8. Combat tests without a server

- Extend `jarvis-core/src/test/java/com/gadgetman/jarvis/core/testing/`
  (`FakeWorld`, `FakeButlers`, `FakeOwner`) with what fights need: hostile
  entities that target an owner, creepers, positions, line of sight, a fake
  navigator that can be told to stall.
- Scenario tests, at least:
  - five zombies around the owner, rank 3: he engages the nearest-to-owner and
    moves towards it;
  - a skeleton behind the owner, rank 8: he does not shoot through the owner
    or past them;
  - a creeper 3 blocks from the owner: no melee; shoot or knock back;
  - navigator reports navigating but makes no progress: re-path, sprint,
    teleport in that order at the configured seconds;
  - owner underwater: no lifeguard push, no rescue to land;
  - rescue call with Jarvis 40 blocks away: teleport, aggressive, "All clear"
    after the area is empty;
  - rank 10: sweep hits the neighbours but never the owner; taunt retargets.
- Damage-guard logic gets core unit tests. The Paper event wiring is checked
  in game.

## Config keys (new or changed)

All under `defender:` in `jarvis-paper/src/main/resources/config.yml`, each
with a comment, as `CLAUDE.md` requires:

- `friendly-fire: false`
- `engage-radius: 16` (was 12)
- `creeper-safe-distance: 5`
- `watchdog.repath-seconds: 2`, `watchdog.sprint-seconds: 4`,
  `watchdog.teleport-seconds: 6`
- `rescue.teleport-distance: 24`, `rescue.radius: 16`
- `ranks:` table from section 5 (if kept in config); `leash-range` becomes
  engage radius + 6 per rank (an explicit `leash-range` still overrides)
- `follow-guards: true` (follow also defends; `false` restores 0.18.1)

## How the work is cut (feature blocks)

FB-17 to FB-19 are already used by other 0.18.2 fixes on `main` (voice chat
optional on Paper, offline-player and full-inventory fixes, build and undo
safety). New blocks FB-20 to FB-27 in `docs/dev/feature-blocks/`, one spec file each
in the existing format (Audit first, Files, Unit tests, Config, In-game test):

| Block | What | Depends on |
|---|---|---|
| FB-20 | Combat test harness (section 8 fakes and the scenarios that pass today) | — |
| FB-21 | Never hurts the owner (1) | FB-20 |
| FB-22 | Movement watchdog (2) | FB-20 |
| FB-23 | Fights around the owner, follow guards, creepers (3) | FB-22 |
| FB-24 | Calling for help (4) | FB-23 |
| FB-25 | Level-10 power and taunt (5) | FB-23 |
| FB-26 | Water (6) | FB-22 |
| FB-27 | Diagnostics (7) | FB-22 |

Each block adds its own scenarios to FB-20's harness.

## How it gets built (owner's workflow)

- The owner runs Claude Code in a terminal on their own build machine, which
  can reach the Purpur, Citizens, EngineHub and maxhenkel Maven repositories
  and the live server. This cloud container cannot, so it writes the plans and
  specs but does not build the Paper jar.
- Runs need minimal interaction. My call: one integration branch
  `release/0.18.2` off `main`. Blocks run in order on it, each committed with
  its id first (`FB-22: movement watchdog`). This replaces "one block, one
  branch" for this release, because blocks FB-23 to FB-27 depend on earlier
  ones and the owner tests the batch in game, not each block. Commits stay
  local until the owner says push.
- A project permissions file (`.claude/settings.json`, committed, no secrets)
  allows the commands a block needs (Maven offline test and package, git add
  by path, git commit, git status/diff/log, gradle build) so the run does not
  stop for prompts. It denies `git push` and anything outside the repo.
- A driver prompt (in `docs/dev/feature-blocks/RUN-0.18.2.md`) tells a fresh
  session to run the blocks in order with the existing `/feature-block` loop.
  It stops and writes a short report if tests go red twice in a row on one
  block or a block's audit finds the feature already exists.
- The `/feature-block` skill's branching step and its "never 0.19.0" text are
  updated for this release line.
- At the end the owner builds once, deploys, and runs one combined in-game
  script covering every block.

## In-game acceptance (owner runs on the live server)

1. `/jarvis summon`, walk off fast through a forest and over a river. He keeps
   up; if he falls behind, the log shows re-path, then sprint, then teleport.
2. Trap him behind a fence corner and walk 20 blocks away. Within ~6 s he
   reaches you or teleports, with one line.
3. At night, rank 3: let zombies surround you while he follows. He fights
   without being told.
4. Rank 8 or above (`/jarvis rank` or admin setup): skeleton behind you. No
   arrow hits you; he moves in rather than standing back.
5. Rank 10: stand in a crowd of zombies. Mobs switch to him; sweeps clear
   groups; you never catch fire, even beside burning zombies.
6. Creeper approaching you: he shoots it or knocks it away; it never explodes
   on you because of his melee.
7. Be 40 blocks away, say "Jarvis, help!" in a swarm. He arrives, clears the
   area, says "All clear, sir," and follows again.
8. Dive into deep water. He follows you down and back out; he is not yanked to
   land while you are under.
9. `/jarvis light` near a shallow pond. Sea lanterns still go in.
10. `/jarvis diag` during a fight and while stuck. It shows job, target and
    watchdog state.
11. `/jarvis holdfire` while following: he stops fighting; `/jarvis follow`
    resumes guarding.

## Left to the builder

- Class names, where the rank table lives (config vs core table with
  overrides), how the sprint is applied through Citizens.
- Exact text of his lines, in his existing voice.
- How the fake navigator models stalls.

## 0.19.0 outline (to be designed after 0.18.2 ships)

- Drop Citizens. His body becomes the vanilla Mannequin entity through the
  Paper API, driven by `jarvis-nav`, with real 3D swimming added to
  `jarvis-nav`. Rebuild what Citizens provided: saving across restarts,
  inventory, item pickup, block breaking at tool speed, right-click.
  Minimum server version becomes 1.21.9.
- Path-preview particles while debugging.
- Smarter fire: at rank 10, Flame and Fire Aspect only on mobs not near the
  owner.
- Fabric and NeoForge in-game test pass.
