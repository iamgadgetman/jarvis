# Jarvis Changelog

## v0.18.2 (unreleased)

### Fixed

- **Jarvis starts without Simple Voice Chat (Paper).** In 0.18.1, a server
  without that plugin failed to start Jarvis at all, with a
  `NoClassDefFoundError` in the log. Voice is optional again.
- **An action for a player who isn't online does nothing.** It used to
  land on whoever asked: "set Bob to creative" with Bob offline or misspelled
  put the asker in creative. Jarvis now answers "Bob isn't online."
- **Given items no longer vanish when the inventory is full (Paper).** What
  doesn't fit drops at the player's feet and the reply says how many. One
  request gives at most 100 stacks, the same as `/give`.
- **Builds no longer destroy what a block holds.** A full chest, a written sign
  or anything else with contents undo can't bring back is left where it is, and
  Jarvis says how many he went around. Undo and redo leave such blocks alone
  too, so a chest you filled after he placed it stays. This covers AI builds,
  simple shapes and his own schematic pastes, not WorldEdit's.
- **Undo keeps a block you turned or changed.** It compared only the kind of
  block, so stairs you had turned round were undone anyway. Undo history from
  earlier versions still loads, and is compared the old way.
- **One build at a time for each player.** A simple shape could start during
  another build, after which cancel and progress followed the wrong one.
- **No building during an undo.** A build or paste started while an undo was
  still going could count blocks as in place just before the undo took them
  away. Jarvis now asks you to wait until the undo is done.
- **No undo during a build.** `/jarvis undo` while he was still building or
  pasting took away the job before it, and left holes where the two overlapped.
  Undo and redo now wait until he is done, or until you cancel the build.
- **A simple shape no longer costs you an AI plan.** With `preview-seconds: 0`,
  starting one while a plan was being drawn up could throw the plan away.
- **One plan at a time for each player.** Two AI requests in quick succession
  could leave an outline drawing forever, or build the wrong plan on "yes".
  `/jarvis build cancel` now also drops a plan still being drawn up.
- **Stopping the server mid-build keeps its undo.** What had gone up by then can
  be undone after the restart, and the last history writes finish before the
  database closes.

### Development

- **The Paper adapter has unit tests.** MockBukkit, a test-only dependency, runs
  items, events, menus, the controller bell and admin actions without a server.

## v0.18.1 (2026-12-14) — Jarvis does two things at once

### Changed

- **Actions arrive as tool calls.** On OpenAI, Claude and Gemini, Jarvis's
  actions are declared as typed tools and read back structurally, so parameters
  come through correct and several actions can ride one reply. Ollama keeps the
  text format. `ai.tools` in config.

### Fixed

- **Clearing mobs and drops, and summoning, work on a default world.** These
  actions sent the world's folder name where Minecraft wants a dimension id and
  failed with "Unknown dimension". A radius now counts from the player, not 0,0,0.
- **"Kill all creepers" uses the clear-mobs action on Ollama.** The text prompt's
  example taught the model to write its own console command, and small models
  got the selector wrong. Its fill example no longer uses a broken world name.
- **A provider sitting out a cooldown says so.** The first skip is logged at
  INFO with the reason, and `/jarvis reload` clears every cooldown.
- **Ollama replies report token counts** when `ai.log-usage` is on.

## v0.18.0 (2026-11-15) — Jarvis settles in

### Security

- **AI actions need the player's permission** (also shipped as 0.17.1). Before,
  any player could have Jarvis run console commands, give items, change game
  rules, time or weather, or announce to everyone just by asking in chat: the
  model picked the action and a player can always confirm their own request.
  Now an action the AI picks runs only if the player has `jarvis.admin` or
  `jarvis.admin.actions.<action>` (for example `jarvis.admin.actions.heal`);
  `request_item` stays open, and summoning Jarvis himself is unchanged.
  `/jarvis confirm` checks again. On Fabric and NeoForge, which have no
  permission nodes, both mean op.
  With streaming replies on, an admin action's reply is held for anyone
  without `jarvis.admin` until the check is done, so a refused player no
  longer hears "Here you go, sir" before the refusal (seen live).

### Added

- **Jarvis Cloud activation: AI without your own API key.** `/jarvis cloud
  activate [name]` puts a clickable link in chat. Open it, press **Activate**
  (an email is optional), and within a few seconds Jarvis writes the key and
  endpoint into config.yml himself and puts Claude-via-Jarvis-Cloud first in
  the provider list. Nothing to copy or paste. `/jarvis cloud status` shows the
  credits used and left this month (about how many chats or builds that is)
  and when a trial ends; against a Jarvis Cloud without credits it shows
  requests, as before.
  - Works from the console, for anyone with `jarvis.admin`, and for the player
    in a single-player game even with cheats off. The link lasts 15 minutes.
  - Each install now has a random ID in `install-id` beside config.yml. Jarvis
    Cloud binds a key to it and Jarvis sends it as `x-jarvis-server`, only to
    Jarvis Cloud (`gc_` keys), never to other providers. It identifies nothing
    about the owner or the machine.
  - Chat lines can now carry links that open a web page (`RichLine.url`), on
    Paper, Fabric and NeoForge.
  - `cloud.url` in config.yml points at a different Jarvis Cloud, for testing.
  - **Plans and billing.** `/jarvis cloud upgrade` (or `plans`) gives an admin
    a link to the plans page, good for 30 minutes, where they can buy a plan or
    manage the one they have. Before activating, anyone gets a link to the
    public plans page instead.
  - **Accounts.** `/jarvis cloud attach <code>` adds another server to this
    server's GadgetCraft account, so they share one plan: the other server
    shows the code on its account page (`/jarvis cloud upgrade`, Your
    account, Add to an existing account). Admins only.
  - **A Jarvis Cloud page in the bell menu**, from Steward and from Admin → AI
    setup: status, Activate, Activate with a name, See the plans / Plans &
    upgrade, Plan & usage, and Test Claude.

- **One undo for everything he builds.** `/jarvis undo` takes down the last
  job, whatever it was: an AI build, a simple shape, or a schematic paste,
  WorldEdit's included. `/jarvis undo <n>` takes the last n, `/jarvis undo
  list` shows the history with labels and ages, and `/jarvis redo` puts the
  last undo back (one level). `/jarvis build undo` still works. "Jarvis, undo
  that" or "put it back" in chat or voice does the same, and the bell menu's
  Building page has **Undo last build**. Before, only AI builds could be undone,
  and pastes told you to use WorldEdit's `//undo`, which the mods do not have.
  - Undo moved out of the building assistant into `UndoService`, which every
    placement path records into. A job is one batch: each block's position,
    its full original state (so stairs and facing come back right) and the
    block placed there, plus the world, a label and a timestamp.
  - History is per player, newest first, `build.undo-history` deep (default
    10), and saved to Jarvis's database, so it survives a restart. A row is
    deleted only once its undo finishes, so a restart in the middle of one
    loses nothing.
  - Undo restores a few blocks per tick, as building does, and reports
    "Restored 1,240 blocks". A block a player changed since is left alone and
    counted as skipped.
  - WorldEdit pastes now run on the server thread rather than off it, so the
    region can be read before and after and the difference recorded. Regions
    over a million blocks are pasted but not recorded, and say so.
  - Not undone: mining, the blocks the mining jobs set down while they work
    (undoing a lava plug would reopen the lava), and container contents.
- **Jobs work without a summons.** `/jarvis mine`, `attack`, `guard`, `farm`,
  `chop`, `fish`, `build`, a schematic paste, escorting you home, the death-drop
  run, the lamplighter, or the same said in chat or by voice, now bring him if
  he is not out: he appears beside you, says "On my way, sir." and starts. Bell
  menu buttons do the same, and the status row reads "Pick a task and he'll
  come". If he is out in another world he is moved to you first, and
  `/jarvis summon` now does that too rather than answering "I'm already
  here". `butler.auto-summon: false` restores "Summon me first".
  - One `ButlerService.ensurePresent` replaces the "summon first" checks in
    `ButlerService`, `BuildingAssistant`, `SchematicLibrary`, `EscortService`
    and `RecoveryService`; spawning moved into the one helper `summon` uses.
  - An adapter record with no body (Citizens keeps one while his chunk is
    unloaded) still counts as present, as before: re-summoning would destroy
    that NPC and its inventory.
  - Depositing still needs him out; a butler fetched only to empty bags he
    does not have would be no use.
- **config.yml:** `build.undo-history` replaces `build.undo-timeout` and
  `build.max-undo-size`, which were never read.

- **NeoForge for Minecraft 26.1.2 and 26.2.** The same mod, built for the
  older games: NeoForge 26.1.2.x and 26.2.0.x. 26.3 renamed four things the
  butler uses (`hurtMarked`, `setInvulnerable`, `SwingSource.SERVER`, and
  `swing` without a `SwingAnimation`), and those four calls now go through
  `McCompat`, which has one copy per API in `jarvis-vanilla/src/mc26.1` and
  `src/mc26.3`. Nothing else differs. A build picks the copy with
  `-Pmc_compat`; see `jarvis-neoforge/gradle.properties`. The NeoForge CI
  job builds and boots a server for all three versions.

- **A proper welcome.** New players get the controller bell and an offer of a
  short interactive tutorial that walks them through the bell, summoning,
  talking to Jarvis, chests, mining, deposits and undo, reacting to what they
  actually do (one reminder per step, and it survives a restart). Admins who
  join a server with no AI set up get three clickable ways to fix that: free
  local Ollama, a free Gemini key, or Jarvis Cloud (also on the bell's AI setup
  page, and as `/jarvis setup ollama|gemini`). Tracked per player in the
  database, so wiping player data doesn't welcome everyone again.
  `onboarding:` in config; `/jarvis tutorial`.

- **Five-minute free start.** On boot Jarvis reports which AI providers are
  usable and, if none are, prints the three fastest ways to get one (Ollama, a
  free Gemini key, the Jarvis Cloud trial); an op who joins gets the same in
  chat. `/jarvis setup` re-checks. Free providers now lead the default priority
  list. API keys can be `env:NAME` to read an environment variable, and a blank
  key reads the provider's usual variable (`GEMINI_API_KEY`, …) unless
  `ai.env-keys` is off.
- **Jarvis remembers.** Conversations and notable events (deaths, portal
  trips) are kept per player in the database, condensed by the light model as
  they grow, and brought into every reply, so "where did I say my base was?"
  works after a restart. `/jarvis memory` shows what he knows; `/jarvis memory
  forget` wipes it. Settings under `memory.conversation`.
- **Build guardrails.** AI builds show a particle preview and wait for yes
  (say yes/no, or click [Build it]/[Cancel]); dangerous blocks are refused,
  size and distance are capped, and each permission group gets a cooldown and
  daily budget that only finished builds spend. Ops (`jarvis.build.bypass`)
  skip the limits but still get the preview. `build.guardrails` and
  `build.limits`; `preview-seconds: 0` turns the preview off.
- **Reward bundles.** Define named command bundles in config (`bundles:`);
  Jarvis can trigger them by name when what a player says fits, with
  once-per-player, cooldown, admin-only and permission rules kept in the
  database, and the model can't compose raw commands. `/jarvis bundle list`
  and `/jarvis bundle run <name> [player]` to test.

- **Fast path for simple commands.** "follow me", "stop", "mine 10 iron" and
  the like run instantly without an AI call; only sentences the local parser
  can't place go to the model. `intent.fast-path` in config; add your own
  aliases under `extra-phrases`.
- **Jarvis shows he's thinking.** While a sentence is with the AI he turns to
  you, swings an arm now and then, and an action-bar line reads "Jarvis is
  thinking…". Off with `intent.thinking-feedback.enabled: false`; `animate`
  and `action-bar` switch each half off.
- **Jarvis knows where you are.** Chat requests now carry your health, food,
  held item, time, weather, light, biome and nearby hostile mobs and players,
  plus what Jarvis himself is doing and carrying, so "what should I do?" gets
  a real answer. A new `knowledge.yml` holds server facts and named locations
  he treats as true ("where is the market?"). `ai.context.level` (0–3) sets
  how much is sent; `/jarvis reload` re-reads the file.

### Changed
- **Voice models are installed only when you ask.** Jarvis no longer fetches
  the speech models (about 210 MB from huggingface.co) on his own when voice
  is turned on. `/jarvis voice download` lists the three files, their size,
  where they come from and where they go, with a **[Download them]** link;
  `/jarvis voice download confirm` fetches them, with progress in the log and
  in `/jarvis voice`. Or download them yourself and drop them in the models
  folder. The bell's Voice setup page has a **Speech models** button for the
  same. Store rules (Modrinth) don't allow content to be downloaded after
  install without being asked.

- **Replies stream.** Jarvis's sentences appear as the model writes them
  instead of all at once; actions still wait for the full reply. Replies the
  safety checks may rewrite (an unasked announcement, a teleport for a "where
  is" question) are still shown whole. `ai.streaming` to tune or disable; Jarvis
  Cloud and voice replies stay buffered.

### Fixed

- **Jokes get told, and "come here" works through the AI.** A summon with no
  creature is Jarvis himself, but the guard against mobs nobody asked for
  treated it as a mob: "tell me a joke about creepers" came back as "I could
  summon something, sir", and "could you come over here" got the same offer
  instead of bringing him. Now an unasked summon of Jarvis is answered in the
  model's own words, and one that asks for him (come, here, summon, where are
  you) brings him.
- **No stray quote lines while streaming.** A closing quote or bracket after
  `.`, `!` or `?` stays with its sentence, and a piece with no words in it is
  never a chat line of its own (a lone `'` was).
- **The night skips with Jarvis summoned.** On Fabric and NeoForge the butler
  is a fake player that joins through the real player list, so the game
  waited for him to go to bed too: the owner alone in bed was "1/2 players
  sleeping" and the night never passed. A mixin on `SleepStatus` now leaves
  fake players out of both counts, which also fixes that message. The
  `playersSleepingPercentage` rule is unchanged.
- **He is not listed as a player on the mods.** For the same reason he was in
  the tab list, in `/list`, and in the player count and name sample the
  multiplayer server list shows. He is out of all three now. His tab-list
  entry is still sent, unlisted, because a client needs it to draw him in
  his skin.
- **Paper: the same guarantee, made explicit.** A Citizens player NPC is in
  the level's player list, which is what the night-skip check reads, so
  rather than rely on Citizens' internals the butler is now marked
  sleep-ignored every time Citizens spawns his entity (first spawn, world
  change, chunk reload). The game counts a sleep-ignored player as asleep.
  Citizens already keeps him out of the tab list and `/list`.

- **No more spare Jarvises.** Citizens keeps NPCs in `saves.yml`, so after a
  crash or hard stop the old butler came back on the next start while Jarvis
  spawned a new one, and extras piled up. Every butler is now tagged with its
  owner, and tagged leftovers are removed when Citizens finishes loading.
  Untagged NPCs named "Jarvis" (from older versions) are listed in the log
  with their ids for `/npc remove`.

- **No world changes nobody asked for.** Time, weather, game mode, difficulty,
  game rules, summons and mob/item clears now need the player's words to ask
  for them ("make it day", "stop the rain", "spawn a cow"); otherwise Jarvis
  offers instead of changing the world. `/jarvis stop the rain` and the like
  are now read as sentences instead of running `/jarvis stop`.

- **No free gifts nobody asked for.** Asked "what should I do next?", a small
  model would hand over a diamond sword or heal you to full. Items, heals,
  food, enchantments and potion effects now need the player to ask ("give
  me…", "I'm hungry", "heal me"); otherwise Jarvis offers instead.

- **No more silent or blank replies.** When the model answers with an empty
  chat reply, Jarvis now says "Ask me again?" instead of nothing; when it picks
  an announcement with no message, he uses the text from your request
  ("announce that the market opens at noon"), and asks what to announce only
  when there is none, instead of offering to post a blank line to everyone.

- **One order, one answer.** A chat order such as "follow me" or "stop" got
  two replies: Jarvis's answer and then the action's own "Right behind you,
  sir." line. Chat orders now get one reply; slash commands and bell buttons
  keep theirs.
- **Answers stay private.** Asking Jarvis a question could post his answer to
  every player as `[Server] …` ("Said it."): the model used `server_say` to
  talk. He now has a plain `chat` action, and `server_say`, `broadcast`,
  `announce_all`, `schedule_broadcast` and `discord_broadcast` only run when
  the player asks for an announcement ("announce", "tell everyone", …).
- **Questions get answers, not briefings.** "What should I do next?" made the
  model run the status report and attach the whole estate briefing. The
  report now runs only when asked for (report, status, briefing, TPS, lag);
  anything else is answered as plain chat.
- **"Where is…" no longer teleports you.** Asking where a place is could make
  the model pick `teleport` and move you on the spot. Teleport and warp now run
  only when you ask to be moved ("take me to", "tp me", "send me"); otherwise
  Jarvis tells you the coordinates. Teleport and warp also ask Confirm/Cancel
  first now, so nobody is moved without saying yes.
- **Builds: real windows, no stray cobwebs, sensible chairs.** Every window
  opening now gets glass (shutters go beside it, not in it), cobwebs appear only
  when you ask for something abandoned or haunted, and a stair used as a chair
  stands alone by the table instead of stacking into stairs to nowhere.
- **Ladders reach the loft.** A ladder the model ran up into a floor or ceiling
  beam was shifted aside and buried, leaving the loft with no way up. The rung
  now replaces that block, and a ladder that stops just under a floor it can
  step out onto gets its hatch cut through.

### Developer tooling

- **MCP server for testing.** `tools/jarvis-mcp` lets Claude Code drive a
  running test server over RCON — status, `/jarvis` commands, chat-as-player,
  log tailing — so feature blocks can be exercised in-game from the terminal.
  New console-only `/jarvis say-as <player> <text>`, off unless
  `dev.allow-say-as: true`. Not part of the plugin jar.

## v0.17.0 (2026-09-20) — the same butler on Fabric and NeoForge

One release, three files: `jarvis-paper-0.17.0.jar` for Paper and Purpur,
`jarvis-fabric-0.17.0.jar` for Fabric, `jarvis-neoforge-0.17.0.jar` for
NeoForge. The plugin jar has a new name; everything a Paper server had
still works, and the config file is the same on all three.

### Added — Jarvis as a mod

- **Fabric and NeoForge adapters.** Minecraft 26.3; Fabric Loader 0.19.5 and
  Fabric API, or NeoForge 26.3.0.x. One jar each, with the libraries nested
  inside, and the config in `config/jarvis/` rather than `plugins/Jarvis/`.
- **A fake player for a body.** There is no Citizens on a mod, so the butler is
  a server-side player: a real entity that other mods and the game itself
  treat as a player, dressed in the skin of the Mojang account named Jarvis.
  He walks on Jarvis's own A* pathfinder (`jarvis-nav`), opens doors, swims,
  climbs ladders, and breaks blocks at tool speed through the game's own
  game-mode code, so protection mods see an ordinary player breaking a block.
- **Admin is operator** on the mods, where there are no permission nodes.
- **What the mods do not have:** WorldEdit, so the schematic library is
  Paper-only; the JavaScript build planner, so freeform builds use the JSON
  planner (see below), which turned out to be the better one anyway.
- **A NeoForge smoke test in CI** installs a real dedicated server, drops the
  built jar in `mods/` and waits for Jarvis to come up, because the nested jars,
  the mixins and the module graph only show their problems at runtime.

### Added — the core/adapter split

- Everything that is not a loader API now lives in `jarvis-core`, which the
  build refuses to let import Bukkit, Citizens, Fabric or Minecraft. The Paper
  plugin and the two mods are thin adapters over one interface (`Platform`,
  `Butler`, `World`, `Owner`, `Scheduler`, `Ui`, `Events`), documented in
  `docs/dev/platform-interface.md` with the reasoning for each seam.
- Core is tested on a fake platform: a world in a map, a butler that walks in
  straight lines, a scheduler that runs when told. 180-odd tests, each moved
  task class with its own, every build.

### Added — AI setup from the bell menu

- **Admin > AI setup**: a row of providers, right-click to switch one on or
  off, left-click for its page: the key or address (typed in chat, kept out
  of chat and the chat log), the model (picked from what the Ollama server
  offers, or typed) and a connection test that goes past the routing.
- `/jarvis ai enable|disable|key|endpoint|model|models|test` mirror it for
  the console, with tab completion.
- Config writes keep the file's comments: `YamlConfig` saves changed values
  into the existing text instead of dumping the whole document.

### Added — freeform builds that come out whole, and furnished

- **Shapes, not blocks.** The planner asks the model for a short list of
  shapes (fill, walls, hollow, clear, set, door, bed, roof) and expands them
  in core, so a wall is whole by construction, a door has both halves, a bed
  has its head, and a pitched roof of stairs steps in to a ridge with its
  gables closed. The old block-by-block plan is still read, because remembered
  plans use it.
- **Furnished by requirement.** A dwelling has a bed, a chest, a crafting
  table, light and something on the walls; a larger building has rooms
  furnished for their purpose. The first house built by the old prompt had no
  door and one wall short, which is why this is in the prompt rather than
  left to taste.
- **Doors and windows snap into the wall** when the model places them one
  block off its line, and the log says so.
- **Blocks that are not blocks are left out.** A painting or an item frame,
  which are entities, used to become dirt; now a spec the registry rejects is
  retried as its bare id, and anything still unknown is skipped and named in
  one warning line. `build.fallback-material` is retired.
- **Custom build** on the Building page of the bell menu asks for a
  description in chat and runs `/jarvis build` with it.

### Added — voice on every platform, inside the server

- **One Simple Voice Chat plugin for all three**, since its API is the same
  everywhere: Paper registers it through Bukkit's service, Fabric through an
  entrypoint, NeoForge through the annotation. He speaks from the butler's
  body when he is beside you and into your ear when he is away.
- **Speech inside the server.** whisper.cpp listens and Piper speaks, through
  JNI bindings whose native libraries ride in the jar (Linux x86_64 and arm64,
  Windows, macOS). The two model files, about 200 MB, are fetched the first
  time voice is turned on, with progress in the log and in `/jarvis voice`.
  No container, no second service. The HTTP client stays as
  `voice.engine: server` for anyone who wants the work off the game host.
- **Set up from the menu or the console.** Admin > Voice setup, and
  `/jarvis voice enable|disable|engine|endpoint|gate|speak|threads|bench|test`;
  every change takes effect at once, no restart.
- **`/jarvis voice` reports every link of the chain**: whether voice chat took
  the plugin and its voice server is up (a singleplayer world has none until
  opened to LAN), the gate, when the last packet came in, the last transcript,
  whether the engine is ready, and how long the last order took at each
  stage: hearing, understanding, speaking.
- **`/jarvis voice bench`** has Piper say a sentence and times whisper on it
  at several thread counts, then names the fastest; `voice.whisper-threads`
  keeps it.

### Changed

- **The Paper jar is `jarvis-paper-<version>.jar`**, so the three files of a
  release tell you which is which.
- **Recognition does less work.** whisper's audio context is cut to the clip
  instead of a thirty-second window, decoding is one greedy pass with no
  temperature fallbacks, and the models load on their own thread. Four
  threads by default; more is slower on a machine that is also running the
  game, because the workers spin while they wait for each other.
- **Issued gear stays his.** Kit items carry a marker; a dismissal hands over
  everything except them, and his inventory screen (Paper and the mods)
  refuses to let the owner take them.
- **He is summoned two blocks away, facing you**, rather than on your head.
- **The build planner's request uses the build-script token ceiling**, so a
  plan no longer stops mid-object at the default 2,000 tokens.

### Fixed

- "Failed to generate build plan" when the reply was cut short: the JSON is
  now unfenced, de-prosed and, if still broken, salvaged for the complete
  blocks so the build goes ahead with what arrived.
- Core failed to start on a server without GraalJS because the availability
  check itself linked a polyglot class. The probe is now a `Class.forName`
  and nothing else.
- The mods' first start failed on a missing `databases.yml`, which the
  repository ignores by name; the default is now written from code.
- Menu filler items on Fabric no longer show a blank tooltip.

### Deliberately not done

- **Not one jar for all three.** A Paper plugin and a mod cannot share a
  file, and a Fabric jar that is also a NeoForge jar is possible but fragile.
  Three files, one version, one changelog.
- **Not classic Forge.** NeoForge is where 26.x modding is; nothing here is
  Forge-specific enough to be worth a fourth build.

## v0.16.0 (2026-09-08) — he can find you a portal

Three separate abilities, deliberately kept apart, because only one of them
costs anything and only one of them works at any distance.

### Added — he notices portals

- **A sweep for portal blocks while he is out with you**, reusing the ore
  search's trick of snapshotting chunks on the main thread and reading them off
  it. Wide and shallow rather than the ore search's cube — a portal is a
  landmark you walk past, not a vein you dig down to.
- **Skipped entirely when you have not moved.** A sweep from a spot he has
  already swept finds what it found last time, so the loop's usual outcome is
  no work at all.
- **Walking into one counts as a sighting**, via `PlayerPortalEvent`. Nothing
  beats being told.
- He cannot see into unloaded chunks — no plugin can without forcing terrain to
  load, which would hitch the server — so a sweep reaches about as far as you
  can see. He says "none nearby", never "there are none".

### Added — he remembers them

- Sightings persist in `data.yml` beside your home, deposit chest and patrol
  routes.
- **A frame is one portal, not six.** Every block of the purple qualifies as a
  sighting, so anything within eight blocks of a known portal merges into it —
  and a merge keeps the original coordinates rather than letting a remembered
  portal wander a metre at a time.
- **The list is bounded** at twelve per player, oldest dropped, because this is
  a file that grows every time you walk past something and is read at every
  startup. Re-seeing a portal refreshes it, so the one you use daily outlives
  the one you glanced at once.
- `/jarvis portals` lists what he knows in this world, nearest first, with
  distance and bearing.

### Added — he does the arithmetic

- `/jarvis portal where` answers where a portal comes out on the other side.
  This needs no scan, no memory and no loaded chunks: the Overworld runs at
  eight times the Nether's scale, and the game links to any existing portal
  within 128 blocks of the scaled position before building a new one — which is
  why two portals close together in the Nether end up sharing an exit.
- Standing at a portal he knows, it describes that one; standing anywhere else,
  it answers "a portal here would come out at…", which is the same question
  asked before you have built it.
- **Negative coordinates are the whole difficulty.** Java's `/` truncates
  toward zero, so `-1227 / 8` is -153 where the game floors to -154 — eight
  blocks out, in the wrong chunk, for every base west or north of spawn.
  `Math.floorDiv` throughout, and a test that pins exactly that case.

### Added — he leads the way

- `/jarvis portal` escorts you to the nearest one he knows, on the same legs,
  waiting and torch-lighting as `/jarvis home`.
- He leads you **to** a portal and no further. Citizens NPCs do not change
  dimension with you, so he says as much and waits on this side.

### Changed

- `EscortService.takeHome` is now one caller of a general
  `escortTo(player, destination, departure, arrival, wrongWorld)`. The walk
  never cared where it was going.
- `DepositManager` gains a portal registry beside the home and patrol ones, and
  a `portals` section in `data.yml`. A sighting that merely refreshes a
  timestamp does not trigger a disk write; a new portal does.

## v0.15.1 (2026-09-08) — the escort actually escorts

`/jarvis home` walked Jarvis over to the player and left him standing there,
which is the one thing an escort must not do.

Two faults, one behind the other:

- **He never set off.** The escort aimed the navigator straight at home.
  Citizens plans with an iteration budget derived from the navigator's range
  (`mining.navigator-range`, 64 by default), so a home three hundred blocks
  away does not yield a long path — it yields no path, the navigation ends the
  tick it began, and he stands still. The walk is now planned in 40-block
  **legs**, re-aimed as each is reached, which keeps every request inside what
  A* will actually solve.
- **The stall watchdog then fetched him to you.** After eight stationary
  seconds it teleported him to `findSafeNear(playerLoc)` — the player. So the
  visible behaviour was a butler who trots to your side and waits. It now hops
  eight blocks *toward home*, the way `RecoveryService` has always done it. A
  hop can only happen while he is within `LEAD_DISTANCE` of you, because
  further ahead the navigation is paused and pausing does not count as
  stalling, so it can never leave you behind.

Nothing else changed; the wait-for-a-straggler, torch-lighting and arrival
behaviour are as they were.

## v0.15.0 (2026-09-08) — he notices things

He spoke when spoken to, when a task ended, and when something was about to
explode behind you. He never simply *noticed* anything. This is the first thing
he says because he felt like it.

### Added — idle remarks

- **A remark every few minutes while he is standing about.** What you are
  carrying, how deep you have got, that it has started to thunder. Off by
  default under `steward.remarks.enabled`, and gated by `steward.charm` like
  the rest of that family.
- **Nothing is logged and nothing is generated.** Every line comes off a plain
  getter — inventory, altitude, block light, weather, what is standing nearby.
  The instinct here is to reach for an action log and a model; both were
  refused. An action log is a dependency and a database for something a
  `Player` getter already answers, and a model call every ninety seconds per
  player, forever, is a standing bill for a cosmetic feature. The lines are
  written.
- **The filter is the feature.** Seventy-two iron ore is worth a sentence;
  forty-one cobblestone is not. `RemarkDoctrine` holds the thresholds — ore and
  gems at 32, copper and coal at 128, cobblestone and its cousins only once the
  quantity is absurd enough to be funny, and building blocks never — as a pure
  function that returns nothing far more often than it returns a line. That
  judgement is ordinary code, and it is what separates a butler from a status
  bar.
- **Cooldowns are keyed on the subject, not the wording.** "72 iron ore" and
  "68 iron ore" are the same observation twice; a cooldown on the sentence is
  no cooldown at all, and anything that generates phrasing will rephrase its
  way around one. Fifteen minutes per subject, three minutes between any two
  remarks.
- **He does not remark on what he cannot see.** Same judgement the charm
  monitor makes — summoned, same world, within ten metres — now a single
  `distanceToOwner` both call, so the two cannot drift apart on what counts as
  being present.
- **Only while he is idle.** A butler halfway down a mine shaft on your orders
  is working, not making conversation. `require-idle` reuses
  `describeCurrentTask`.
- **`/jarvis quiet`** mutes him for you, without a config edit and a reload.
  Nobody reports that the butler is tiresome; they turn him off, so turning him
  off had to be a sentence.

### Deliberately not done

- **Hunger and tool wear are never remarked on.** The valet already speaks to
  both and hands over food or a replacement while doing it. Two subsystems
  observing the same fact is exactly how a charming feature becomes a tiresome
  one.
- **Remarks are text, not speech.** What is charming to read every few minutes
  is grating to hear, and the spoken cadence would have to be far slower than
  the written one. Left for its own decision rather than inherited from
  `voice.speak-replies`.

### Changed

- `JarvisNPC.distanceToOwner(Player)` is new and public; the charm monitor's
  three lines of world-compare-and-measure now go through it.

## v0.14.0 (2026-09-07) — he learns to shoot, and to keep his distance

The service ladder ended at a trident, and every rank below it bought the same
thing: a bigger melee number. This is the first weapon that changes *where he
stands* rather than how hard he hits.

### Added — archery

- **A bow, unlocked at Indispensable.** Granted before the trident on purpose:
  it is the broader skill and useful everywhere, where the trident only earns
  its place in water. Power III at Indispensable, Power IV and Punch I at
  Peerless, Power V, Punch II and Flame I at Without Equal.
- **He holds at range instead of closing.** `Defender` used to know one shape
  of fight — walk at it until you can hit it. A bow needs the opposite: hold
  the band, keep line of sight, and give ground when something gets inside it.
- **Arrows are led, not pointed.** They take real time to arrive, so a target
  that is walking will not be where it was when he let go; and they fall, so a
  flat shot lands short. The aim point is the target's position advanced by its
  own velocity over the flight time, raised by the drop that flight will
  accrue. Flight time depends on the distance to a point that depends on flight
  time, so it is solved twice.
- **Ammunition is conjured, not carried.** Same reasoning as unbreakable tools:
  a butler who runs out mid-fight is a chore. Pickup is disallowed so his
  infinite arrows can never become finite loot on the floor — the trick the
  thrown trident already uses. Infinity is therefore deliberately absent from
  the bow's enchantments; there is nothing for it to save.
- **He will not shoot you in the back of the head.** If the player is within
  1.2 m of the shot line, between bow and target, he holds fire and waits.
- Without line of sight a bow is worse than useless — he would stand at range
  plinking a wall — so he falls back to the sword and closes.
- Cornered, he draws the sword rather than shooting from a bad position, with
  one exception: against a creeper, shooting badly still beats standing next to
  the blast.
- Not used underwater. Arrows are spent almost immediately in water, which is
  precisely what the trident is for.

### Changed

- **Weapon choice is a strategy object, not a branch.** `WeaponDoctrine.choose`
  is one pure function of the situation — distance, terrain, water, target
  type, and whether there is anywhere to give ground — returning a weapon and a
  tactic together. They have to be decided together: drawing a bow without
  backing off is how you get a butler shot at point-blank range, and backing
  off without drawing one is just running away. Being pure, it can be reasoned
  about without a server running.
- **Reach belongs to the weapon.** `Defender.ATTACK_REACH`, one constant shared
  by everything he could hold, is gone; each `Armament` carries its own reach
  and stand-off band. This was the stated prerequisite for spears, which are
  now a new enum value rather than another branch in the tick loop.
- `fight()` is now two steps — ask the doctrine, do what it says. Adding a
  weapon is a case in the doctrine, not an edit to the tick loop.
- He puts the bow away when the fight ends and walks back to his post with a
  sword.

### Fixed

- **Kills at range earned him nothing.** Combat standing was credited at the
  moment he landed a melee blow, so a kill by thrown trident already credited
  nothing — a narrow gap while the trident was a rare underwater tool, and one
  that would have swallowed his whole combat progression once archery became
  his main weapon. A target that dies while he is engaged is now credited
  whatever killed it.
- `syncWeaponToSurroundings` bailed out early for anyone without the trident.
  That was harmless while the sword was the only alternative and is not now
  that he can be holding a bow.

### Notes

- The bands (8–28 m for a bow) are chosen, not fitted. Nobody has measured
  whether that is the right window in practice.
- The doctrine has no notion of crowding or of being flanked by several things
  at once — see `ROADMAP.md`, where that is now what spears are for.

## v0.13.0 (2026-09-07) — he hears you, and he earns his kit

Most of what Jarvis could do was reachable only by typing, and his abilities did
not change from the first hour to the hundredth. This release gives him ears and
a voice, opens the rest of his repertoire to a menu, and makes his equipment
something earned rather than issued.

### Added — voice

- **He listens, and he answers.** Simple Voice Chat hands over Opus frames;
  `VoiceBridge` decodes them, treats a gap in packets as the end of a sentence,
  transcribes, and feeds the result to the same intent pipeline chat uses. He
  speaks back through the NPC when he is standing beside you and straight into
  your ear when he is away working and would be out of earshot.
- Measured on the reference deployment, from the moment you stop speaking:
  transcription ~1.1 s (`base.en`, int8, 8-thread CPU), intent parse ~0.4 s — so
  he starts moving in about a second and a half. `base.en` transcribed test
  orders verbatim where `small.en` took 3.0 s for identical text.
- Three ways to tell him an utterance is for him (`voice.gate`): `whisper` holds
  the voice-chat whisper key and never mistakes a conversation with another
  player for an order; `always` suits solo play; `wake-word` transcribes
  everything and acts only on sentences carrying a wake phrase.
- **The wake word is matched loosely on purpose.** Recognition mangles uncommon
  proper nouns — "Jarvis" came back from a real session as *"garibas"* and
  *"garbous"*, every time, so an exact match rejected every order given. Phrases
  may be several words, and the multi-word ones are the reliable ones; "hey
  jarvis" survives a degraded signal where a bare name does not. The phrase need
  not open the sentence, because recognition prepends filler — "hey jarvis build
  a shelter" arrived once as *"Again, a Jarvis build a shelter"*, with the name
  third. Longest phrase matches first; `wake-fuzz` applies only to words of five
  letters or more.
- Speech is queued per player, so a reply that arrives in two parts is not
  spoken over itself. Off by default (`voice.enabled: false`) until a speech
  endpoint is configured; the endpoint is any OpenAI-compatible
  `/v1/audio/transcriptions` server.
- Simple Voice Chat is a **soft dependency**, and the API is pinned to the
  version the servers actually run — built against a newer API than the
  installed jar, Jarvis would load fine and then fail at the first call.

### Added — progression

- **Work raises a service record, the record sets a rank, the rank sets his
  kit.** Iron through netherite over eight ranks, front-loaded so the early ones
  land while you are still learning what he can do.
- He cannot end up worse off: service only ever rises, and every tool he is
  issued is unbreakable, so his kit is never a maintenance chore.
- The last two ranks buy **capability rather than metal** — a 3x3 tunnel command
  at Peerless, and a trident.
- Combat damage now derives from the weapon rather than a flat constant.
  Without that, the entire Sharpness half of the ladder was cosmetic.
- Operators bypass the ladder (`progression.op-bypass`) and keep equipping him
  by hand. A tool an operator placed is never overwritten by one he issued
  himself.

### Added — the bell menu

- Fourteen of forty-odd capabilities were reachable from the menu; the rest were
  command-only. Adds groundskeeping, guard stances, patrol, a paginated
  schematic picker, the household services, the steward, and a
  permission-gated admin page.
- Menus are identified by a **holder** rather than by comparing title strings,
  so renaming one cannot silently stop its clicks working.
- Items reflect live state — a greyed-out "Deposit" saying no chest is
  registered beats a button that fails when pressed.
- `jarvis.menu.use` is now actually checked. It was declared and never enforced.

### Changed

- **One intent pipeline.** The chat listener owned the road from an utterance to
  an action, so chat was the only way in. That logic moves to `IntentPipeline`,
  carrying a `Source` and a pluggable `Responder` — the only seam between typing
  and speaking.
- It turned out there were **three** copies of that dispatch, not one.
  `JarvisCommands` had its own, drifted: a thinner world context, no
  conversation memory, no reduced-mode guard, and silently missing build,
  report, recover, home and dig_down. `/jarvis build me a house` did nothing
  while the same words in chat worked. All three paths now run the same code.
- **The trident is an underwater weapon, not a permanent upgrade.** It replaced
  the sword outright at the top rank, which made the best rank worse at ordinary
  fighting than the one below it — Impaling does nothing to anything that walks,
  and a trident is a poor melee weapon on dry land. He now draws it only when
  his head is underwater and carries the netherite sword everywhere else,
  swapping as he wades in and out. Throwing it is likewise underwater-only,
  where closing the distance by swimming is slowest.
- A boss bar above the hotbar reports what he is doing, how full his pockets
  are, and how many orders are queued; long jobs now report themselves without
  filling the chat box. Both it and the order queue are driven from live state,
  so no task class had to learn to report itself.
- `/jarvis queue <order>` lines orders up instead of issuing them one at a time.
- Tunnels take a cardinal direction and round an intercardinal onto the nearest
  axis — a 3x3 bore does not tile on a diagonal.

### Fixed

- **Building never counted toward the service record.** `CONSTRUCTION` was
  weighted in the service score and shown in the record UI, but nothing ever
  credited it — "blocks laid" read zero permanently and building contributed
  nothing to progression. Freeform builds now credit the blocks they place.
  Schematic pastes still do not; see `ROADMAP.md`.
- `natural-language.cooldown-ms` was ignored in favour of a hardcoded value.
- Model replies wrapped in a markdown fence failed to parse and fell back
  silently to keyword matching.
- The keyword fallback said nothing at all when it matched nothing.
- **"Return" could leave him standing still indefinitely.** It set a target once
  with no arrival check, no stall handling and a null stuck callback, so a
  blocked path stranded him.

### Notes

- Archery and spears are planned as further weaponry expertise — see
  `ROADMAP.md`, added this release, for the constraints that will shape them and
  for what is known-unverified (3x3 stuck recovery, two or more players at once,
  looting on projectile kills).

## v0.12.3 (2026-09-06) — checked against the model the servers actually run

0.12.2 was tuned on `llama3.2:3b`. The two live servers run **`qwen2.5:7b`**, so
both prompts were re-measured against that before deploying.

Self-explain carried over cleanly: **8/8 fully correct**, 2.5 s average — the
affirmative action rule and the required-fields declaration hold on the larger
model too.

The decomposition did not, quite. Both models read *"a place to keep my crops"*
as `storage`/`shed` rather than `farming`/`barn` — things do end up inside a
barn — and on qwen that scored 90, clearing the threshold and being taken as the
answer. A confident wrong answer is the worst shape a miss can take.

### Changed

- **The decomposition prompt covers more of its own vocabulary.** It offered ten
  purposes and gave examples of three. Now five, adding farming and defence, plus
  the rule that decides the crops case: *pick the purpose from what the player
  will DO there, not from the fact that things end up inside it.*

  Measured on both models, seven requests through the real scorer:

  | | before | after |
  |---|---|---|
  | `qwen2.5:7b` (deployed) | 6/7 | 6/7 |
  | `llama3.2:3b` | 5/7 | 6/7 |

  No answer was made worse than no decomposition at all, in any of the four
  combinations. Run-to-run variance on the same model is roughly one case, so
  these are close together — the change is neutral-to-better rather than a
  clear win, and it is being made for the defect it removes rather than the
  score.

- It also stopped the smaller model answering with a two-word purpose
  ("storing crops"), which survives cleaning as one run-together token and can
  match no schematic name at all.

## v0.12.2 (2026-09-06) — measured against a model that will actually run it

0.11.0 and 0.12.0 shipped two new prompts that had never met a model. A small
local Ollama box turned up, and both were wrong in ways that no amount of
reading them would have shown.

The box: `llama3.2:3b`, answering in **0.7–2.5 s warm** and 6.7 s cold, against
a five-second light-tier timeout. That is the size of model this tier is for,
and `ai.ollama.keep-alive` already covers the cold case.

### Fixed — self-explain never actually recovered anything

The action rule read *"Pick 'abort' unless one of the other moves genuinely
addresses the cause."* A 3B model answered **`abort` every single time**,
including where it had just described the way out in its own message to the
player:

> "It seems the deposit chest has reached its capacity. You'll have to carry
> those extra bags yourself, old chap. **Carry on.**" — action: `abort`

Every recovery move in 0.11.0 was dead on arrival. Three changes, each measured:

- **The rule is affirmative now** — *if one of them would let the job carry on,
  CHOOSE IT.* Correct picks went from 1/3 to 3/3 on the case that never fired.
- **The action rule comes LAST.** Moved into the middle of the prompt by the
  other fixes, correct picks fell back to 2/4 on the same case. Order is not
  cosmetic at this model size; it is worth more than the wording.
- **All three fields are declared required.** The diagnosis came back empty in
  half the answers, and the explain-only sites were the worst — because the
  prompt told them *"what matters is that the message tells the player why"*,
  which the model reasonably read as permission to skip the log line.

Final: **15/16 fully correct**, and the one miss returned an empty action, which
already reads as `abort` and was the right answer there anyway. The log line
also now falls back to the player-facing message rather than being lost, for
models that drop the diagnosis regardless.

### Fixed — feature tags made two answers worse than no tags at all

0.12.0 asked for a flat tag list and weighted every tag alike. Against a real
model that is actively harmful, because a *style* word lands on a schematic name
by coincidence:

| Request | Tags returned | Picked | Raw wording alone |
|---|---|---|---|
| "build me a cosy little cottage" | `workshop, house, small, medieval` | `small_warehouse` | `oak_cottage` — correct |
| "a spot by the lake for angling" | `decoration, bridge, medieval` | `medieval_tower` | nothing |

"small" matching `small_warehouse` outscored the purpose that actually answered
the request. The earlier 0.12.0 measurements did not catch this because the tags
in them were written by hand — that tested the scorer, not the system.

The decomposition is now **structured**: purpose, kind and style as named
fields, so the scorer can weigh them.

- **Kind outweighs purpose** — naming a structure is more specific than naming a
  use. Kind 75, purpose 70, both 90. A/B'd over 21 real decompositions:
  kind-weighted 18/21 against flat 16/21.
- **Style cannot carry a match**, only break a tie between two names that
  already matched (+4).
- **A stale flat-tag cache row** no longer parses into three fields, so it reads
  as a miss and is quietly re-decomposed rather than misread.

End to end — real model output through the real scorer — **7/7 correct, zero
answers worse than no decomposition**, against 2/7 on the raw wording alone.

### Changed

- `schematics.feature-tags.match-threshold` default **85 → 90**, following the
  rescale: 90 now means "both what it is for and what it is are in the
  schematic's own name". Of the seven measured requests only two clear it, so
  five still go to the AI pick — a deliberately conservative default off seven
  samples. All seven were correct at 75, and the config says so; drop it if you
  would rather the library answer for itself.

### Note

None of this has run on a server. The prompts are measured, the scorers are
tested against real model output, and no player has yet seen either.

## v0.12.1 (2026-09-06) — hand back what the server has taught him

Two tables have been quietly accumulating supervised training pairs this whole
time and there was no way to get them out. `chat_interactions` holds (what the
player said → the action actually taken), which is intent parsing with labels
that cost nothing to collect. `build_experiences` holds (request → the plan that
ran → whether it was kept).

### Added

- **`/jarvis export-dataset`** (admin; works from the console like `reload` and
  `debug`, since anyone dumping training data is more likely at a terminal than
  standing in the world). Writes two timestamped JSONL files to
  `plugins/Jarvis/datasets/` and reports the row counts.

  - `intents-<stamp>.jsonl` — request, action, response. Rows with no action are
    skipped: those are the parses that failed, and an unlabelled example teaches
    nothing.
  - `builds-<stamp>.jsonl` — task, request, plan, outcome, situation, provider.
    Failures are exported alongside successes and labelled. A fine-tune wants
    both; retrieval, which only ever reads positives, is the one that does not.

- **Player UUIDs are not written.** The pairs are what has value, and a dataset
  meant to leave the server should not carry who said what.

The query and the file write are off the main thread. This closes the stretch
goal on the v0.9.0 plan; with 0.11.0 and 0.12.0 before it, all four JARVIS-1
milestones and the stretch are now in.

## v0.12.0 (2026-09-05) — work out what was asked before searching for it

Ask for *"somewhere to store my loot"* with `storage_shed` sitting in the
library and Jarvis would not find it. Not rank it low — not see it. The matcher
scored the schematic name against the words in the sentence, and those two
share none: "store" is not a substring of "storage" in either direction, so the
score is **zero**. The request then fell through to freeform building, which
improvised a shed that already existed on disk.

Milestone 4 of the JARVIS-1 plan — reasoning before retrieval. The paper's
finding is that decomposing the request first and matching on what it *means*
beats matching what it *says*, and it does so measurably.

### Added

- **Feature-tag decomposition (`schematics/RequestDecomposer`).** One LIGHT-tier
  call turns a build request into 2–6 feature tags naming its purpose, kind and
  size — *"somewhere to store my loot"* becomes `storage, shed, small`. The
  library is then scored against those. That same schematic goes from 0 to 85.

- **A confident tag match answers without asking a model to pick.** Scoring is
  deterministic: one feature answered scores 70, two 85, three or more 99, and
  at or above `schematics.feature-tags.match-threshold` (default 85) the library
  answers on its own. Two of the request's features appearing in a schematic's
  own name is a match; one is a lead, and a lead still goes to the AI pick.

- **Decompositions are cached, in memory and in SQLite** (`request_features`).
  A request only ever decomposes one way, so asking twice costs one model call.
  This is what makes skipping the pick worth having: on a server whose players
  ask for the same half-dozen things, schematic matching converges on free.

- **A weak match still falls through to the AI pick**, which now goes with the
  tags in hand rather than the bare sentence — it is choosing between names, and
  knowing the request means "storage" helps it do that.

### Unchanged on purpose

- Naming a schematic outright still beats any tag score. An exact name is 100,
  and the tag ceiling is 99.
- With tags off, unavailable, or unparseable, matching is exactly the raw
  wording plus the AI pick that came before — an empty tag list is not an error
  path, it is the old behaviour.
- `schematics.feature-tags.enabled: false` turns the whole thing off.

### Measured

Against a seven-name library (`storage_shed`, `small_warehouse`, `oak_cottage`,
`medieval_tower`, `stone_keep`, `wheat_farm`, `fishing_hut`):

| Request | Raw wording | Decomposed |
|---|---|---|
| "somewhere to store my loot" | nothing (0) | `storage_shed` (85) |
| "a place to keep my crops" | nothing | `wheat_farm` |
| "somewhere to hide when it gets dark" | nothing | `fishing_hut` |
| "i need somewhere defensible" | nothing | `stone_keep` |

The fourth row is the one to keep an eye on: `stone_keep` is right, and it is
right because the model tagged the request `defence, keep, stone`. A worse
decomposition gives a worse answer, which is why a single-tag hit is not
allowed to settle it alone.

## v0.11.0 (2026-09-05) — the butler says why

A job that stopped early told you *that* it stopped. "The chest is full and so
are my bags, sir." "I seem to have lost the mine, sir. Stopping here." Both
true, neither much use: the first does not say the chest is full of cobblestone
you asked him to keep, and the second does not say the tunnel is still there,
eight blocks behind him, with 92 cells of plan left in it.

This is the third mechanism from the JARVIS-1 paper (arXiv:2311.05997) —
self-explain — after memory-augmented planning and plan self-checking. When a
job dies, the failure is packaged and sent to the LIGHT tier, which diagnoses
it and picks a way out.

### Added

- **Self-explain recovery (`com.gadgetman.jarvis.recovery`).** A dead job hands
  `TaskRecoveryHandler` what it was doing, where it got to, what broke, and the
  moves it can still make. The model answers with a diagnosis for the log, an
  action, and a follow-up line for the player. Config section `self-explain:`.

- **The job's own line is said first, always, before a model is asked
  anything.** The diagnosis is a follow-up, never a substitute. This is not
  politeness — it is what the measurements demanded. A reference Ollama box
  running a 70B on CPU took **over two minutes** to answer a trivial request,
  against a five-second light-tier timeout. Had the message waited on the
  diagnosis, every failure on that hardware would have been five seconds of
  silence followed by the same line it says today. Said first, the worst case
  is exactly the old behaviour and the best case is a second, better sentence.

- **The model chooses between ways out; it does not invent one.** Each failure
  site declares its own moves as `TaskFailure.Option`s, and only those are
  offered. An action that is not on the list — including one the model made up
  — is treated as `abort`, so nothing runs. This is the same allowlist
  reasoning the console-command path already uses, and it means a recovery move
  can only ever be code that was written for that exact site.

  The moves that exist in this release:

  | Job | Failure | Move offered |
  |---|---|---|
  | `branch_mine` | drifted past the 32-block limit, pathfinding lost the tunnel | `return_to_mine` — step back in at the cell he was walking to and carry on |
  | `branch_mine` | opening segment blocked before any of it was dug | `skip_first_segment` — start the mine from the second segment |
  | `branch_mine` | chest full and bags full | `mine_without_collecting` — keep excavating, leave the drops on the floor |
  | `chop` | chest full and bags full | `fell_without_collecting` |
  | `farm` / `tend` | chest full and bags full | `harvest_without_collecting` |
  | `dig_down` | too much adjacent lava; the block will not break | none — explained only |
  | `fish` | no water within the search radius | none — explained only |

- **Sites with no way out still get explained.** Half of these failures cannot
  be recovered from — the shaft is where the player sank it, the desert has no
  pond. Those offer nothing, and the model's only action is `abort`; what it
  contributes is a line that says why, with the surroundings in it instead of a
  stock string. That was the half that was missing.

- **The diagnosis is logged** at INFO alongside the chosen action
  (`self-explain.log-diagnosis`), for the same reason 0.10.4 logs the site
  note: without it there is no telling, afterwards, a diagnosis that was
  ignored from one that never arrived.

### Why this costs nothing

It runs on the LIGHT tier, which is Ollama-first, so a server with no cloud
keys at all gets the whole feature — and the servers most likely to be running
Ollama-only are the ones where a failure most needs explaining. It is capped at
two diagnoses per job. The budget resets when the player issues the command
again, deliberately not when a recovery move restarts the job's tick loop: a
job that cannot be saved would otherwise retry forever.

### Changed

- **`/jarvis dig` no longer says "Shaft complete, sir" after it has just
  explained why it stopped.** The two early stops now end the shaft quietly and
  fold the depth reached into the line they say. The bedrock stop is a genuine
  completion and still reports as one.

- `JarvisNPC.beginTask(player, type)` names a job at the point the player asks
  for it, which is what gives the recovery budget something to key on.
  `registerTask` no longer implies a fresh budget, because a recovery move
  re-registers the tick loop.

### Guards worth knowing about

- A diagnosis takes a second or two. If the player runs `/jarvis stop`, or asks
  for anything else, in that window, the recovery move is dropped — `stopTask`
  bumps a generation counter that the move checks before it acts. He still says
  his piece; he just does not take over the new job.
- One diagnosis per player at a time, and the attempt is counted before the
  call, so an Ollama box that is down cannot be retried into a loop.
- Every path that is not a successful diagnosis leaves the player with exactly
  what the job said before this release — which is also what a slow or absent
  Ollama box produces. `self-explain.enabled: false` skips the call entirely.

### A note on local model size

This wants a **small** local chat model, not a large one. The light tier gives
it five seconds (`ai.light-timeout-seconds`), and a 70B on CPU will not answer
in five seconds — or in five minutes. Nothing breaks if it cannot: the call
times out, the tier falls through or gives up, and the player keeps the line
he already had. But the feature only earns its keep on a box that answers
quickly.

### Not done

The paper's fourth mechanism — decomposing a build request into feature tags
before matching it against the schematic library — is still open, as is the
`/jarvis export-dataset` JSONL dump.

## v0.10.4 (2026-09-03) — say what was sent

0.10.3 told the model when a site was enclosed. A cave build then came back
with nothing carved, and the log could not say whether the constraint had been
sent and ignored, or never fired at all. Same blindness `/jarvis version` was
built to end.

### Changed

- **The site note is logged when it is sent**, and the measurement is logged at
  `fine` when it is not:

  ```
  Site note for "20 block tall trebuchet": Site constraint: this spot is
  underground or enclosed — roughly 68% of the surrounding space is solid rock...
  ```

- **Enclosed threshold 25% → 15%.** The ground underfoot is not sampled, so
  open sky reads near zero and a canopy barely moves it — leaves do not
  occlude. Any cave tight enough to matter clears 15 comfortably, and a build
  that did not need the clearing loses nothing by being told.

- **The system prompt now states the principle**, so the site note triggers a
  rule the model already holds rather than arriving as an isolated instruction:
  *you only ever place blocks; nothing is removed unless you place air, and the
  space you build into is not guaranteed empty.*

### Noted, not changed

`SituationSnapshot.isUnderground` tests only whether anything is overhead, so
it reports `underground: true` at y=119 under a jungle canopy — visible in the
build memory. It feeds retrieval ranking rather than any build decision, and
changing it would reinterpret every experience already stored, so it is left
alone. The build path uses its own survey, which requires occlusion as well.

## v0.10.3 (2026-09-03) — underground builds carve their own space

A build script only ever *places* blocks. It never assumes it has to remove
any, and above ground it never needs to — the space is already air. Build
inside a cave and the walls go up around an interior that is still solid
deepslate, so the rooms come out filled in.

The model cannot see where it is standing, so it now gets told. The origin is
surveyed on the main thread alongside the world bounds, and an enclosed site
adds to the prompt before a line of script is written:

> Site constraint: this spot is underground or enclosed — roughly 68% of the
> surrounding space is solid rock, not air. Nothing here is hollow by default.
> Carve the volume out with `fill(..., "air")` FIRST, including every room,
> doorway and stairwell, and then build into the space you have cleared.

Enclosed means both something overhead and at least a quarter of the
surrounding volume occluding. Both halves matter: overhead alone catches every
tree, and the occlusion test uses `isOccluding` rather than `isSolid` because
leaves are solid — a forest canopy would otherwise be told to carve rock that
is not there.

## v0.10.2 (2026-09-03) — the plugin can say what it is

Between them, three separate faults meant the plugin could not tell you which
version it was running, on either of two servers, for an entire evening.

### Added

- **`/jarvis version`** (also `ver`, `about`). There was no such command. It
  fell through to the natural-language handler, which sent the bare word
  "version" to a model and got back a confident, invented Minecraft version.
  It now reports the plugin version, the real server and API version, Java,
  which build planner is live and whether GraalJS actually loaded, the NPC
  backend, and the AI provider and model.

- **A typo guard on single-word subcommands.** Any unrecognised subcommand was
  treated as natural language, so one mistyped word became a paid model call
  returning something fluent and wrong. A sentence is natural language; a lone
  word is a typo. `/jarvis verison` now answers *"Did you mean /jarvis
  version?"* against the 92 commands the switch actually accepts, by edit
  distance so transpositions land. Phrases still go to the model untouched.

### Fixed

- `/jarvis help` had `v0.8.2` typed into a `sendMessage` and had claimed it
  since 0.8.3 — seven releases. Now reads `plugin.getVersion()`. (v0.10.1)

### Note on diagnosing this

`latest.log` rotates at midnight, so its first line is not the boot time.
Reading it as one gave two false "the server restarted" conclusions. Process
start time is the reliable check:

```
ps -o lstart= -p <pid>
```

## v0.10.1 (2026-09-02) — the help screen stops lying about the version

`/jarvis help` had the version typed into it:

```java
player.sendMessage(ChatColor.GOLD + "  Jarvis — AI Butler v0.8.2");
```

The plugin itself reads its version from `getPluginMeta()` and was correct
everywhere else, but this one line has claimed **v0.8.2** since 0.8.3 — through
seven releases, including a session spent checking which build was live on two
servers. Both were running 0.10.0 at the time and saying otherwise.

Now reads `plugin.getVersion()`. `config.yml`'s header comment said 0.8.2 too.

## v0.10.0 (2026-09-02) — dig down

"Dig down twenty blocks" had nowhere to go. Anything containing "mine" or
"dig" routed to ore-hunting or the branch miner, and the branch miner's whole
job is to reach `mining.branch.target-y` (default **-54**) and then tunnel
sideways. Asked from y=-54 it was already at target, so it skipped the
staircase and went straight to galleries — which reads exactly like being
ignored, but was the feature working as designed. There was simply no
vertical-shaft action to route to.

### Added

- **`/jarvis dig [depth]`**, and `dig_down` in chat — a vertical shaft from
  where he stands. Ladder-lined one wall the whole way and torch-lit every 6
  blocks, because a twenty-block hole you cannot climb out of is a trap rather
  than a feature.
- Stops 5 blocks clear of bedrock, the same margin the branch miner uses, and
  says so up front rather than silently digging less than asked:
  *"Bedrock will stop us at 9 rather than 20, sir. Proceeding regardless."*
- Fluids are sealed with cobblestone **before** the block beside them is
  opened — the same order the branch miner uses, because opening first is how
  you meet lava. More than four pockets against one block and it stops.
- Depth is parsed locally: `dig down 20`, `dig 30 blocks`, `dig a shaft 15`
  all resolve with no model call at all. Reading one number should not cost an
  API round trip.
- `mine_here` in the intent vocabulary now says what it actually does —
  descends to diamond level and tunnels *sideways* — so the model stops
  reaching for it when someone wants a hole.

### Config

```yaml
mining:
  shaft:
    default-depth: 20
    place-ladders: true
    place-torches: true
    torch-interval: 6
```

## v0.9.2 (2026-09-02) — builds stay inside the world

A bug 0.9.0 shipped. Every limit on a build script is measured from the
origin, which says nothing about whether the result fits in the world: a
tower asked for on a mountain at y=250 stays well inside `max-vertical` and
still runs off the top of the world, where the blocks simply never place.
Lamplighter, BranchMiner and JarvisNPC all consult the world's build height;
the build path was the one place that did not.

```
100-tall tower at y=64   -> 2525 blocks
100-tall tower at y=250  -> ERR world y=320, outside -64 to 319
30-deep cellar at y=64   -> 775 blocks
30-deep cellar at y=-50  -> ERR world y=-80, outside -64 to 319
```

The failure feeds the repair retry, so the model shortens the build itself
rather than the request dying.

Bounds travel with the request as a `WorldBounds` record rather than sitting
on the planner, because the planner is shared and two players can be planning
at once. They are read on the main thread alongside the origin, being a world
lookup.

Found in a parallel branch of work: its `PlanValidator` checked plans against
`worldMinY`/`worldMaxY`, which was the one check the script planner did not
already cover.

## v0.9.1 (2026-09-02) — the NPC backend goes behind an interface

No behaviour change. This is the `npc-provider-abstraction` branch finally
landing, seven months after it was written, so that a Citizens-free NPC
backend can be added later without touching every class that drives the NPC.

That branch could not be merged. It forked in January, carries 26 files under
`com/yourname` against main's 34 under `com/gadgetman` — so git would add a
second parallel class tree rather than conflict — and its `JarvisNPC` is 862
lines against main's 1,893. It predates Lamplighter, Farmer, Fisherman,
Lumberjack, EscortService, RecoveryService and Entertainer entirely. So the
interface and the Citizens implementation were ported and the callers rewired
by hand.

**Files naming a Citizens type: 13 before, 3 after.**

The three that remain are the right three. `CitizensNPCProvider` must — it is
the backend. `JarvisNPC` is the documented owner and still holds NPC objects
directly. `UIManager` listens for `NPCRightClickEvent`, a Bukkit event type
that cannot move behind the interface until the provider owns event
registration.

### What made it tractable

The navigator was 71 of 76 helper call sites, and it was only ever
`cancelNavigation`, `isNavigating` and `setTarget` — all three already on the
January interface. Only `setPaused`/`isPaused` and `stuckAction` had to be
added, and the Citizens `Inventory` trait mapped straight onto the provider's
inventory methods.

### Ownership

`JarvisNPC` and the provider each kept their own `Map<UUID, NPC>`. Two
registries for the same NPCs is the split that works until one of them misses
a despawn on chunk unload, so `JarvisNPC` now points at the provider's map —
the same object, one source of truth, and its sixteen call sites unchanged.

### Added to the interface

Expressed as behaviour rather than mechanism, so another backend can satisfy
them differently:

| | |
|---|---|
| `breakBlock` | vanilla-timed breaking with swing and crack overlay; the Citizens `BlockBreaker` logic moved out of `JarvisNPC` |
| `setSwimming` | the `SWIM` metadata from 0.8.2 |
| `applyNavigationDefaults` | pathfinder choice, repath rate, examiners — all backend policy |
| `setStuckHandler` | **null means never teleport out of being stuck.** Citizens' default is `TeleportStuckAction`, exactly the teleport-hopping 0.1.0 removed, so this had to be preserved deliberately rather than inherited |
| `setNavigationPaused` / `isNavigationPaused` | |

### Not ported

`CustomNPCProvider` and its `FakePlayer`, `PathfinderProxy`, `MovementController`
and `NPCEquipment` supporting cast stay on the branch. Making Citizens a
`softdepend` also needs a `BlockBreaker` equivalent for timed mining. That is
the next pass, and the point of this one.

## v0.9.0 (2026-09-01) — the builder writes code

Freeform building worked, in the sense that it ran. What it produced was a
flat oak footprint with a few wall stubs and glass scattered on the ground.
Three releases of prompt work had got the block-list planner to 168 blocks,
and that is the ceiling: asked for a list of every block, a model spends its
whole output budget enumerating coordinates and never reaches the walls.

So it no longer lists blocks. It writes a program.

### The change

The model implements `buildCreation(x, y, z)` against two functions:

```javascript
fill(x1, y1, z1, x2, y2, z2, block, mode)   // solid | walls | hollow | outline
setBlock(x, y, z, block)                     // "oak_stairs[facing=north]"
```

A wall is one call rather than four hundred coordinates, so the reasoning goes
into the shape instead of the arithmetic. The contract is adapted from
[MC-Bench](https://mcbench.ai/), the public LLM build-off, keeping the two
details that carry it: address the model as an architect, and make it describe
the design in prose before writing any code.

Live builds, all first-attempt:

| request | blocks | calls |
|---|---:|---:|
| a small oak cottage | 403 | 48 |
| a cherry wood cabin with a bed and full glass windows | 242 | 40 |
| a jungle tree house | 597 | 271 |
| a small village | 1,941 | 244 |
| a 50 block tall statue of a villager | 3,644 | 19 |
| a death star, at least 100 blocks tall | 38,159 | 38,161 |

The statue is the clearest case: 3,644 blocks from 19 calls. As an explicit
block list that is roughly 90,000 output tokens — not reachable at any prompt
quality. Note too that the model picks its own strategy: the statue is
fill-dominated for sculpted mass, the tree house inverts it for organic
detail, and the death star is pure `setBlock` because a sphere has no boxes in
it.

### Safety

The script never touches the world. `fill` and `setBlock` only append to a map,
so a plan stays a pure function from text to a block list, and placement
throttling, undo, material repair and experience memory are all unchanged. The
sandbox surface is two functions that put entries in a LinkedHashMap, not a
Bukkit handle.

Verified against GraalJS 25.3.4.1 Community on a stock JDK 25:

| Guard | Behaviour |
|---|---|
| `allowAllAccess(false)` | `Java.type` is undefined; no host class reachable |
| Block budget | Throwing from a binding unwinds the script |
| Watchdog `close(true)` | Cancels `while(true){}` from another thread |
| Bounds / fill volume | A fill cannot span the world |
| Last write wins | Fill a wall, then set air to carve a doorway |

GraalJS is fetched at start through Paper's `libraries:` loader — all 12
artifacts resolved on a live Purpur 26.2 server — which keeps the jar at ~1 MB
instead of ~60 MB. `mvn -Pshade-graaljs package` bundles it for a host with no
outbound access, and the plugin falls back to the JSON planner rather than
failing to load if it is missing.

### Repairing what the model gets wrong

A script that will not run goes back to the model with the error attached.
That recovers an invented block id or an over-budget design in one round.
Where the error alone was not enough it now suggests the nearest real ids —
`dark_oak_bed` failed twice in a row before the message learned to answer
*"did you mean red_bed, pink_bed…"*.

Five classes of mistake are repaired outright rather than described, because a
model that can get a detail wrong eventually will:

- **Invented block ids** are checked against the server registry. Previously
  they fell through to the fallback material in silence: one build came out
  186 of 347 blocks DIRT, walls and roof included, because `blackstone_bricks`
  is not a real block.
- **Glass panes, bars, fences and walls** are joined to their neighbours after
  placement. Placement runs with physics off so a build does not set off
  cascading updates, and a block never recomputes its own shape — it only tells
  neighbours to recompute theirs — so a pane walled in by solid blocks was
  never told anything and rendered as a floating shard.
- **Bed halves** are made to agree. A script asking for `facing=east` while
  offsetting the halves along z renders with one end turned the wrong way; the
  geometry it laid out is taken as the intent and both facings rewritten. A
  half with no partner is dropped, since alone it pops off as an item.
- **Torches, buttons, levers, signs and ladders** that would overwrite a block
  already in the plan are moved one block along their facing, which is exactly
  where their support ends up. Written at the wall's own coordinate they
  deleted the wall and left a hole through to the sky.
- **`fill(..., "walls")`** is new, because vanilla has no mode for what a
  building needs. Models reach for `hollow` to mean walls — one script
  commented a hollow fill as *"Walls (hollow box)"* — but hollow is a full
  shell, so its bottom face paved the floor the player stands on. That is what
  put every floor and door a block too high.

### Also

- **`ai.heavy-timeout-seconds` (default 240), new.** The first live build hit
  `Read timed out`: a cottage script is ~7,000 output tokens and
  `claude.timeout-seconds` is 30. Raising the per-provider timeout would leave
  a hung chat call blocking for four minutes, so this mirrors
  `light-timeout-seconds` on the other side of the tier split.
- **`max_tokens` is per-call**, was hardcoded 2000. Build scripts get 16000;
  2000 truncates one mid-function, which reaches the parser as a syntax error
  rather than as "ran out of room".
- **Block states survive** placement and undo, so `oak_stairs[facing=north]`
  and `oak_log[axis=y]` land oriented instead of collapsing to a default.

### Also ported

**`tryFastPath()`** from the `dev` branch, where it had been stranded since that
branch was deleted. Literal commands — `summon`, `follow me`, `stop`, `mine
diamond` — resolve locally and never reach a model. The saving is latency, not
money: the light tier goes to Ollama first, which is free but takes a second or
two, so these now answer instantly.

Adapted rather than copied. `dev`'s map emitted `quest_status`, an action from a
quests package this branch does not have, which would have produced a command
the dispatcher cannot route; and the original predated the farmer, fisherman,
lumberjack, lamplighter and steward, so it covered a fraction of what can be
asked for. It now carries 25 actions, every one checked against ChatListener's
dispatcher.

**`ai.log-usage`** also ported, off by default. It logs token counts per call
tagged with tier and provider, so build spend and chat spend are separable:

```
AI usage [HEAVY/claude] in=1834 out=7074 cache_write=0 cache_read=0
AI usage [LIGHT/ollama] in=291 out=48 cache_write=0 cache_read=0
```

`dev` logged this inline in the Claude parser; here the usage is stashed and
logged from `sendTiered`, because the tier is what makes the number worth
reading — a build is ~7,000 output tokens, a chat reply a couple of hundred.

`cache_control` was **not** ported, deliberately. Measured on this workload it is
not worth the change: a build is ~1,800 input tokens against ~7,000 output, so
input is about 5% of the cost and caching it saves roughly 4% of a build — some
30c across a hundred builds. `JARVIS_PERSONALITY` is 324 tokens, under Sonnet 5's
1,024-token minimum cacheable prefix, so it would not cache for chat at all.

### Requires

A cloud model. A local 7B does not write usable JavaScript — 0.8.6 already
measured `qwen2.5-coder:7b` as *worse* than `qwen2.5:7b` at spatial layout, so
there is no local fallback worth having. Ollama-only servers keep the JSON
planner, which stays as `build.planner: json` and as the automatic fallback.

## v0.8.6 (2026-09-01) — build plans that are actually buildings

The plumbing was right by 0.8.5; the output was not. A local 7B returned 13
blocks for "a small oak cottage". That turned out to be the prompt, not the
model.

### Changed

- **The build-planning prompt now describes what a structure is.** It was one
  line — *"Generate a Minecraft structure as JSON for: X"* — which produced flat,
  corner-only shapes: a 14x8x3 "cottage" against a declared 7x8x7, and a
  watchtower request that ran past 180s without finishing. It now specifies a
  minimum footprint, that **every** block must be listed rather than just
  corners, that a building needs walls/floor/roof/door/windows, that only real
  placeable block ids are acceptable (never item ids such as `minecraft:brick`),
  and that coordinates are relative with y upward.

  Measured on `qwen2.5:7b`, the same model already in use:

  | request | before | after |
  |---|---|---|
  | a small oak cottage | 14x8x3, declared 7x8x7 | 7x4x7, declared 8x4x8 |
  | a stone watchtower | timed out past 180s | 4x13x6 in 92s |
  | a storage shed | — | 8x5x5, 168 blocks |

  Declared dimensions and actual extents now agree, which they never did before.
  A request that genuinely asks for something small ("a tiny 3x3 pillar") is
  still allowed to be small.

- **`ai.ollama.timeout-seconds` default raised from 60 to 240.** Local build
  planning measured 47-163s depending on how much the model decides to build, so
  the old default was cutting plans off mid-generation. Build calls are async and
  the player is told to wait.

- **`ai.ollama.keep-alive` default raised from 5m to 30m.** Reloading a 7B costs
  ~13s, so a short window meant the first build after any idle period stalled.

### Not changed, deliberately

`qwen2.5-coder:7b` was evaluated as a possible upgrade and is **worse** for this
task — it produced flat single-plane walls in three of four runs (spans of
`3x8x1`, `10x7x1`, `9x12x1`) and in one run emitted 16 item-only materials. It is
a code model; spatial layout is not the same skill. Stay on `qwen2.5:7b`.

Note that a 7B still varies run to run, including the occasional item id. That is
what 0.8.5's `isBlock()` substitution is for.

## v0.8.5 (2026-09-01) — three fixes from the first real build

v0.8.4 made the AI builder reachable for the first time. The first live build on
a real server promptly found three things, all in the path that had never run.

### Fixed

- **A non-block material killed the build mid-placement.** `parseBuildPlan`
  validated that a material *name* resolved, but not that the material can be
  placed. A model asking for `minecraft:brick` gets `Material.BRICK` — the clay
  brick **item**; the block is `BRICKS` — and `setType()` then threw
  *"Provided material must be a block"*, aborting the build part-way:

  ```
  java.lang.IllegalArgumentException: Provided material must be a block
    at BuildingAssistant.java:315   block.setType(placement.material)
  ```

  Non-block materials are now substituted with the configured fallback. The
  check runs in `executeBuild` rather than in the parse, deliberately:
  `Material#isBlock` resolves through Paper's registry, and the parse runs off
  the main thread.

  The old fallback only caught *unknown* names, which is why `minecraft:planks`
  and `minecraft:wood` — not real material names — degraded to dirt harmlessly
  while `brick` slipped through and crashed.

- **A build that crashed could still be recorded as a success.** The placement
  loop is now wrapped, and a build that throws goes to a new `failBuild` path
  that records the plan as `FAILED` instead of reaching `completeBuild`. A plan
  that crashes the placer is the clearest possible example of a plan that does
  not work; recording it as a success would teach the memory to produce more
  like it. Whatever was placed before the failure stays undoable.

- **Undo demoted the newest success, not the build actually reverted.**
  `markRecentBuildUndone` searched by player and recency, so undoing an older
  build out of order demoted the wrong row. Undo entries now carry the
  experience they produced — by reference, so the id filled in by the async
  insert is visible — and `markUndone(experience)` targets it directly. The
  by-player search remains as a fallback for entries with no id yet.

### Field notes

Verified on a live 26.2 server: situation capture works
(`{"dimension":"NORMAL","biome":"desert","y":67,"underground":false}`),
embeddings store 768 dimensions, hand-built shapes are correctly excluded from
memory, and undo demotes only AI builds.

Local-model build quality is another matter: `qwen2.5:7b` returned 13 blocks for
"a small oak cottage" and 4 for "a long wall". That is what
`memory.min-successes-for-reduced-mode-builds` (default 20) exists to gate —
lowering it trades build quality for getting the memory started.

## v0.8.4 (2026-08-31) — `/jarvis build` actually builds

Field report: *"I tried `/jarvis build oak cottage` and it built the same fan
each time, no matter what I asked for, even when I asked for a panic shelter."*

Four separate defects, and the AI builder was reachable from almost nowhere.

### Fixed

- **`/jarvis build` read only the first word.** It took `args[1]` and discarded
  the rest, so `/jarvis build a panic shelter` searched the library for a
  schematic called **`"a"`** — and `/jarvis build oak cottage` searched for
  `"oak"`.

- **Schematic matching returned the first arbitrary hit, not the best one.**
  `findSchematic` walked the map and returned the first entry whose name merely
  *contained* the query. A one-character query is a substring of nearly every
  name, so it returned whatever `HashMap` iteration yielded first — the same
  schematic every time, whatever was asked for. That is the fan.

  Matching is now scored: exact name wins outright, otherwise the score is the
  fraction of the *requested* words the name accounts for, with ties broken
  toward the shorter, more specific name. Keying on the request rather than the
  name stops a long schematic name matching everything.

- **`/jarvis build` never reached the AI builder.** It was a schematic-paste
  command; `BuildingAssistant.startBuild` was called from exactly one place,
  `ChatListener`, and only when the library returned no match at all. With a
  library of any size that branch effectively never fired, which made experience
  memory unreachable in practice. `/jarvis build <description>` now uses the
  library when it genuinely matches (score ≥ 50) and hands off to the AI builder
  when it does not.

- **`/jarvis build undo` did not exist**, even though a finished build prints
  "Use /jarvis build undo to revert". `undoLastBuild` and `buildSimpleStructure`
  had **no callers at all**. Now wired: `/jarvis build undo`, `/jarvis build
  cancel`, and `/jarvis build wall|floor|pillar|cube [size]`. Undo being
  unreachable also meant the memory's undo signal could never fire.

`/jarvis paste <name>` stays literal — name in, schematic out, no AI — so exact
schematic use is unchanged, as is `/jarvis paste <name> rotate <degrees>`.

### Added

- **`memory.embedding-endpoint`** — the embedding model no longer has to live on
  the same host as the chat model. Blank keeps the old behaviour of following
  `ai.ollama.endpoint`. A 274 MB embedder need not be pulled onto the box
  running a large chat model.

### Verified against a real library

Scored against the 68 schematics on a live server: `castle`, `mansion`,
`redstone door` and `fan` still resolve exactly as before; `a panic shelter` now
finds the `panic shelter` schematic it was always meant to (score 90, previously
unreachable); and `oak cottage` and `somewhere to store my loot` score 0 and go
to the AI builder.

## v0.8.3 (2026-08-31) — the Lamplighter merge

Merges a line of work that was built outside this repository on 2026-08-29 and
deployed to a live server as "0.8.2", but never pushed here. It had forked from
**v0.7.1**, so it predated the whole provider/cost line, and the two histories
had to be reconciled rather than one replacing the other.

Version numbering: that line used 0.8.0, 0.8.1 and 0.8.2 locally. None were ever
published, and 0.8.0 here already means Experience Memory, so the merged result
is 0.8.3. Its work is described below under the feature it added, not under the
numbers it used.

### Added — the Lamplighter

`/jarvis light [radius] [type] [spacing]`, and *"jarvis, light this place up"*
from chat.

- Grid-based area lighting built on the spawn rule: hostile mobs spawn at block
  light 0, so the placer targets that rather than guessing.
- Types: `torch` (default), `end_rod`, `lantern`, per command or via config.
- Ground placement by default; `lighting.placement: wall` puts torches on walls.
- Skips spots already bright enough (`lighting.skip-light-level`).
- **Underwater**: grid points in shallow water get sea lanterns, configurable
  via `lighting.underwater` (`sea_lantern` default, or `skip`). Placement works
  from the surface, and the placer hard-guards against setting a light into a
  cell that is not actually air or water.

### Added — he swims

Citizens' swim behaviour is enabled on the NPC, plus a lifeguard monitor that
checks once a second whether any Jarvis has his head underwater.

### Fixed — field and code-review fixes from that line

- **Item stacks no longer vanish** when picking up a stack larger than his bags
  could hold.
- **Full-chest infinite loop** when the deposit chest filled mid-job.
- **`/jarvis stop` actually stops a dig** — the block-breaker kept chewing.
- **Finished tasks unregister themselves**; a completed task used to linger.
- **Chat-parsing thread safety** — natural-language handling read world state
  off the main thread.
- **Summon after a failed spawn** no longer leaks a dead NPC registry entry.
- The sky-stare after a summon, follow-mode wedging with no stall detection,
  1-block stair squeeze in ore tunnels, the fishing wedge at a water's edge,
  death-recovery stalls on the junk filter, guard-post confusion, and the "kit
  tool" filter claiming the player's own tools.

### Not merged

That line's provider configuration was **left behind deliberately**. It still
had `claude-sonnet-4-20250514` as the Claude default with `claude` first in
`provider-priority` — the exact retired model ID that v0.7.2 was cut to remove,
and the opposite of the ollama-first posture restored in v0.7.4. Anything
running that build has been failing its first AI call on every request. The
merged tree keeps `claude-haiku-4-5` and `ollama` first.

Its hardcoded version constant was dropped too, in favour of the pom-derived
one from v0.8.0.

## v0.8.0.1 (2026-08-31)

Two defects in v0.8.0's experience memory, both found by running it against a
real Ollama box rather than a mock. Neither breaks anything outright — memory
records and retrieves either way — but the first made retrieval close to noise,
which is the whole point of the feature.

### Fixed

- **The relevance floor could never reject anything.** `nomic-embed-text` has a
  high similarity baseline: measured against *"build me a cozy oak cottage"*, a
  near-identical request scores 0.86, but completely unrelated text
  (*"kubernetes ingress controller config"*) still scores 0.34, and *"a nether
  portal out of obsidian"* scores 0.35. The floor was 0.25 applied to
  `0.7 x text + 0.3 x situation`, so for any same-situation match the minimum
  possible score was 0.54 — double the floor. Every stored build passed, and a
  strip-mine plan could be injected as a "similar example" for a cottage.

  The floor is now checked against the **request-similarity score alone, before
  the situation match is blended in**, because the situation term is a large
  constant offset that would otherwise rescue irrelevant matches. The two
  retrieval paths are on different scales and now have their own thresholds:
  `memory.min-text-relevance` (0.55, cosine) and `memory.min-keyword-relevance`
  (0.15, Jaccard fallback). `memory.min-relevance` is gone.

- **Cold-start stall on the first build after an idle period.** The embedding
  client never sent `keep_alive`, so Ollama unloaded the model on its default
  timer. Measured: **14.3 s cold, 16 ms warm** — the 20 s read timeout survived
  it only barely. It now sends `memory.embedding-keep-alive` (default `30m`;
  the model is 274 MB, so keeping it resident is cheap) and the default timeout
  is raised to 30 s for headroom.

### Setup

Unchanged from v0.8.0 — `ollama pull nomic-embed-text`. If you wrote a
`memory:` block by hand for v0.8.0, replace `min-relevance` with the two new
keys; the built-in defaults apply if you do nothing.

## v0.8.0 (2026-08-31) — Experience Memory

Jarvis now remembers how builds turned out and shows the AI the plans that
worked for similar requests. The labels are free: a build you let finish is a
success, one you cancel or undo inside the negative-signal window is not — no
rating prompt, no extra command.

### Added

- **`com.gadgetman.jarvis.memory`** — `BuildExperience`, `SituationSnapshot`,
  `EmbeddingClient`, `ExperienceMemory`, and a `build_experiences` table.
- **Two-stage retrieval.** Requests are matched on embedding similarity, then
  re-ranked on how much the world matched. "Build me a house" underground at
  y=12 and the same words on a plains surface retrieve different examples.
- **Embeddings are local-only.** `EmbeddingClient` talks to Ollama directly and
  deliberately does *not* route through `AIConnector`, so a call made on every
  build request can never fail over to a paid provider. If Ollama is down,
  retrieval degrades to keyword matching instead of failing. Requires
  `ollama pull nomic-embed-text`.
- **Reduced-mode unlock.** Ollama-only servers have freeform build planning
  disabled. Once `memory.min-successes-for-reduced-mode-builds` successes are
  stored (20 by default), the retrieved examples carry enough of the load and
  it turns on by itself.
- **`/jarvis debug`** now reports the stored success count, whether the
  reduced-mode unlock has fired, and embedding health.
- A `memory:` section in `config.yml`. As always, an existing
  `plugins/Jarvis/config.yml` is **not** overwritten — add the block by hand or
  the built-in defaults apply.

### Fixed

- **The plugin reported the wrong version.** `Jarvis.VERSION` was a hardcoded
  constant left at `0.7.0`, so every v0.7.x release announced itself as v0.7.0
  in the server log and in `/jarvis debug`. It now reads from plugin.yml, which
  already takes its value from the pom, so it cannot drift again.
- **`databases.yml` was never written to the data folder.** `onEnable` called
  only `saveDefaultConfig()`, which covers `config.yml` alone, so on a fresh
  install `DatabaseManager` loaded a file that did not exist, registered no data
  source, and every `getConnection()` threw *"No data source found with name:
  sqlite"*. Servers that have been running a while are unaffected — the file is
  already sitting in their data folder — so this bites new installs only, which
  is why it went unnoticed. It would have taken experience memory down with it.
  `onEnable` now calls `saveResource("databases.yml", false)`.

### Notes on what is *not* recorded

Two cases look like negative signals but are not, and recording them would
poison retrieval:

- A build aborted because the NPC despawned or the player logged out. That is
  infrastructure, not a bad plan, so it is dropped rather than stored.
- Undoing a hand-built shape. `/jarvis build wall|floor|pillar|cube` shares the
  undo stack with AI builds, so undo entries are tagged and only AI-planned
  builds can ever be recorded or demoted.

## v0.7.4 (2026-08-27)

### Changed

Restores the cost posture this project already decided on. v0.7.2 replaced a
retired Claude model ID but picked the most capable tier as the replacement,
which was the wrong default for a plugin that calls a model on every chat line.

- **Claude default is now `claude-haiku-4-5`** (was `claude-opus-5`).
  `config.yml` documents `claude-sonnet-5` and `claude-opus-5` for anyone who
  wants to trade cost for capability.
- **`ollama` moved to the front of `provider-priority`.** It is free and local,
  so a server running it pays nothing for routine parsing. If it is not
  installed the call fails fast and the provider goes on an exponential
  cooldown capped at 5 minutes, so servers without it are barely affected.

Both the shipped `config.yml` and the code defaults in `AIConnector` were
changed, so a fresh install and a config-less install agree.

### Known gap

The bigger cost work — a local fast path that resolves literal commands with no
model call, and `cache_control` on the system prompt — lives on a branch that is
not merged into `main` and is not in any release yet.

As always, an existing `plugins/Jarvis/config.yml` is **not** overwritten on
update; servers already running must edit their own file.

## v0.7.3 (2026-08-27)

### Fixed

Finishes what v0.7.2 started: every remaining provider default was checked
against its vendor's current model list. Two were broken, one was legacy.

- **Gemini was broken.** `gemini-1.5-flash` has been retired and no longer
  appears in Google's model list. Default is now `gemini-3.7-flash`, with
  `gemini-3.5-flash-lite` documented as the cheapest option.
- **Grok was broken.** `grok-4` is not a valid model ID — xAI ships versioned
  variants only. Default is now `grok-4.6`, which xAI recommends as its
  general-purpose model, with `grok-4.3` documented as cheaper.
- **OpenAI was legacy, not broken.** `gpt-4o-mini` still answers and is not on
  OpenAI's shutdown list, but it is no longer in the current lineup. Default is
  now `gpt-5.6-terra`, with `gpt-5.6-luna` (cost-optimised) and `gpt-5.6-sol`
  (flagship) documented.

Endpoints were verified unchanged and needed no edit: Chat Completions
(`/v1/chat/completions`) is not deprecated, and Gemini still serves
`v1beta/models/{model}:generateContent`. Only the model IDs were wrong.

As in v0.7.2, an existing `plugins/Jarvis/config.yml` is **not** overwritten on
update — servers already running must edit their own file.

## v0.7.2 (2026-08-27)

### Fixed

- **The Claude provider used a retired model ID.** Both the shipped
  `config.yml` and the code default in `AIConnector` asked for
  `claude-sonnet-4-20250514`, a dated snapshot that is no longer served. With
  `provider-priority` listing `claude` first, the default configuration failed
  its first call on every request and fell through to the next provider — or
  to none, if no other key was set. The default is now `claude-opus-5`, and
  `config.yml` documents `claude-sonnet-5` and `claude-haiku-4-5` as cheaper
  alternatives.

  The request itself was always well-formed (`x-api-key`,
  `anthropic-version: 2023-06-01`, `max_tokens`); only the model ID was wrong.

  Existing servers keep whatever is in their own `plugins/Jarvis/config.yml` —
  if that still names `claude-sonnet-4-20250514`, update it by hand.

### Changed

- **Docs consolidated into the README.** `FEATURES.md` and `INSTALLATION.md`
  both announced a "v3.0" that never existed and duplicated most of the README.
  What was genuinely useful — provider-by-provider API key setup, a
  troubleshooting section, update steps, performance characteristics and a
  first-run walkthrough — now lives in `README.md`, and both files are gone.
- The README's inline changelog was frozen at v0.0.9. It now points here.

## v0.7.1 (2026-08-27)

A housekeeping release. No new behaviour — v0.7.0 simply would not build.

### Fixed

- **The plugin compiles again.** The `com.yourname` → `com.gadgetman` package
  rename in v0.7.0 left the three `schematics` classes behind, while
  `Jarvis.java` still imported and constructed `SchematicManager`. Anyone
  building from the v0.7.0 tag hit `package com.gadgetman.jarvis.schematics
  does not exist`. `LitematicConverter`, `SchemReader` and `SchematicManager`
  are restored under the correct package, so schematic building works again.
- **Root cause: `.gitignore`.** The rule `schematics/` was meant to exclude
  bulky runtime schematic data, but unanchored it also matched the source
  package `src/main/java/**/schematics/`. The original files predated the
  rule so stayed tracked; the rename created new paths, which git silently
  skipped. The rule is now anchored to `/schematics/`.

- **`plugin.yml` no longer hardcodes the version.** It was pinned at `0.7.0`
  with no Maven resource filtering, so the jar reported a version that had
  to be remembered by hand on every release. It now reads
  `${project.version}` from the pom. Only `plugin.yml` is filtered —
  `config.yml` and the rest are copied verbatim.

### Removed

- Stale docs that no longer described the plugin: `DEPLOY_v0.0.5.md`,
  `CHANGES_SUMMARY.md` (both pinned to v0.0.5, seven releases back) and
  `IMPROVEMENT_PLAN.md` (internal debugging notes from January).

## v0.7.0 — "The Groundskeeper" (2026-08-27)

The estate expands: farming, forestry, fishing — and yes, the dance.

### 🌾 Farming — `/jarvis farm [crop]` and `/jarvis tend [crop]`

- **Sweep** (`farm`): hoe in hand, he walks the field, harvests every mature
  crop within 16 blocks (wheat, carrots, potatoes, beetroot, nether wart,
  melons, pumpkins — or one type: "jarvis, farm the carrots"), **replants
  from the seeds he just collected** (honest farming — no seed, no plant,
  and he says so), and reports the haul.
- **Tend** (`tend`): the standing farmhand — stays at the field, rescans as
  crops mature, delivers to your deposit chest when his bags fill, and comes
  back. Until `/jarvis stop`.

### 💃 The Dance — `/jarvis dance`

Piglin-victory-dance energy from butler primitives: spins on a beat, little
hops, alternating arm swings, note particles, and a note-block melody —
about six seconds, then composed again: *"I trust that was satisfactory,
sir."* Short **milestone celebrations** (two-second bop) also fire on big
moments: mine completed, recovery delivered, 10+ harvest, treasure catch.
(`steward.celebrations: false` to keep him dignified.)

### 🪓 Lumberjack — `/jarvis chop [n]`

Finds real trees (log columns on soil with leaves), walks to the base,
chops the trunk with the timed BlockBreaker — then the rest comes down in
a top-to-bottom timber cascade. Collects the logs, **replants the right
sapling species**, keeps going until the quota (default 5) or the woods
run out. Auto-deposits mid-job when his bags fill.

### 🎣 Fishing — `/jarvis fish`

He finds the water's edge, rod in hand, casts with the real bobber sound,
waits a realistic 10–25 seconds through idle ripples, then — splash — the
catch arcs out of the water to him. Vanilla-ish odds: 85% fish, 10% junk,
5% treasure (name tags, saddles, nautilus shells...). Treasure earns a
celebration; a full bag ends the session with a delivery.

### 🫡 Charm

Away for a couple of minutes? On your return he turns, waves, and greets
you ("Welcome back, sir. The estate stood ready."). Left idle nearby, he
occasionally glances at what you're doing. Pure personality, five-second
heartbeat, `steward.charm: false` to disable.

### 🚶 Patrol routes — `/jarvis patrol`

Night watch, extended: stand at each point and `/jarvis patrol add`
(persisted in data.yml), then `/jarvis patrol` — he walks the circuit as an
aggressive sentry, fights within the leash, and rejoins the route where he
left off. `/jarvis patrol clear` wipes it.

### Wiring

- His toolkit (pickaxe, sword, axe, hoe, rod) is now a protected set —
  never dropped, deposited, or handed over.
- New chat intents: farm/tend (with crop), chop, fish, dance, patrol.
- New config: `farming.field-radius`, `farming.replant-saplings`,
  `steward.charm`, `steward.celebrations`.

---

## v0.6.0 — "The Full Butler" (2026-08-26)

The polish wave: the three most-loved companion services, plus chat-event
housekeeping. This completes the original Butler Plan.

### ⚰️ Recovery service — `/jarvis recover`

The feature every companion mod lives or dies by. When you die with Jarvis
summoned, he remembers the spot and offers: *"My condolences, sir. Shall I
retrieve your effects?"* On command (or automatically, with
`steward.recovery.auto: true`) he travels to your death point, sweeps up
everything on the ground there, returns, and hands it all over — overflow
dropped neatly at your feet. Range-capped (`steward.recovery.max-distance`,
default 192), cross-world declined politely, and he hustles: death drops
despawn in five minutes and he knows it.

### 🏠 Escort home — `/jarvis home`

`/jarvis home set` saves your home point (persisted in data.yml).
`/jarvis home` (or "jarvis, take me home") has him lead the way — walking
ahead but never leaving you behind (he pauses and says "Do keep up, sir"),
**torch-lighting dark stretches of the road as he goes**. Arrival: "Home,
sir. No casualties — I do like a quiet walk."

### 🍞 Supply handoff (the valet service)

A quiet background watch on every summoned Jarvis's owner: hungry (≤4
drumsticks) and he's carrying food? He hands some over. Held tool above 90%
wear and he has a matching replacement in his bags? "Your pickaxe is on its
last legs, sir. A replacement." Strictly from his own inventory — no
conjuring — with a one-minute courtesy cooldown so he doesn't fuss.
(`steward.supply-handoff: false` to disable.)

### 🧹 Housekeeping

- ChatListener migrated from the deprecated `AsyncPlayerChatEvent` to
  Paper's `AsyncChatEvent` (Adventure-native, future-proof for 26.3+).
- New natural-language intents: "get my stuff back", "take me home",
  "remember this as home".

### Deferred (deliberately)

- Phase D dig-through pathing waits on field-test evidence that tunnel
  routes need it.
- 26.3 support waits on Mojang and Citizens shipping.

---

## v0.5.0 — "The House AI" (2026-08-26)

The Steward release: Jarvis runs the estate, not just the errands.

### 📋 The Briefing — `/jarvis report` (and on join)

"Good evening, sir. Day 142, clear skies." Server TPS and ms/tick with
health coloring (green ≥19, straining warning below 16 — proper SRE
instincts), players online, what Jarvis is carrying (with a deposit offer
if a chest is registered), pending item requests for admins, and standing
duties. A compact version greets you on join (`steward.report-on-join`);
chat works too: "jarvis, how are things?"

### ⏰ Standing duties — `/jarvis duties`

Persistent scheduled tasks that survive restarts (duties.yml):

- `/jarvis duty add <interval_minutes> <message...>` — repeating broadcast
- `/jarvis duty remove <id>` — strike it from the schedule
- Chat scheduling now persists: "jarvis, remind everyone about the restart
  every 30 minutes" creates a real duty instead of an in-memory timer that
  died with the server.

### 🏗️ Schematic-first building

"Jarvis, build me a house" now works the way the Butler Plan intended:
the AI **picks the best match from your schematic library** — a constrained
choice that even small local models handle reliably, so it works in
reduced mode — and pastes it. Freeform AI block-planning survives only as
the fallback when nothing in the library fits (and is off in Ollama-only
mode, with a polite suggestion to add schematics).

---

## v0.4.0 — "The Defender" (2026-08-26)

The bodyguard release. The old attack mode (wander at the nearest monster,
poke it) is replaced with a proper Defender built on Sentinel's proven
anchor-and-leash pattern: Jarvis stays with his anchor, engages by stance,
chases only so far, and always returns to his post.

### 🛡️ Bodyguard mode — `/jarvis guard [stance]`

Three stances, switchable live (also by chat: "protect me", "weapons free",
"stand down"):

- **passive** — never fights; stays with you, carries things, judges silently
- **defensive** (default) — engages only what attacks you or him, or is
  actively hunting you (retaliation memory: attackers stay marked for 30s)
- **aggressive** — clears any hostile inside the engage radius

Combat itself is rebuilt: he carries a **diamond sword** in guard mode
(swapped back to the pickaxe when mining), swings on a vanilla-ish cooldown
with real arm animations, **prioritises creepers** (they explode; everything
else can wait), breaks off pursuit at the leash range instead of chasing a
skeleton into the night, and catches up with a teleport only if you leave
him 30+ blocks behind.

### 👁️ Threat callouts

The famous butler move: hostiles approaching from outside your field of view
get announced — **"Creeper, behind you, sir!"** — with a soft note-block
ping, per-mob cooldown so he doesn't nag, and creepers always called
regardless of distance. (`defender.callouts: false` to disable.)

### 🏰 Night watch — `/jarvis watch`

Sentry mode: he holds his current position as a fixed post (aggressive by
default), clears spawns around it, and returns to the exact spot after every
fight. Park him at your base perimeter or mine entrance and sleep soundly.
Stays on duty until `/jarvis stop`.

### Wiring

- `/jarvis attack` still works — it's now an alias for aggressive guard
- New config section `defender:` (engage radius, leash, damage, cooldown,
  callouts)
- The sword, like the pickaxe, is never dropped or deposited

---

## v0.3.0 — "The Home Lab Release" (2026-08-25)

The AI layer gets the router you asked for: light work stays on your rack,
heavy work goes to the cloud, and Ollama-alone still works — with sacrifices.

### 🧠 Tiered AI routing (Ollama-first)

Every AI call now declares a workload tier, each with its own provider chain:

- **LIGHT** (chat intent parsing, butler banter, `/jarvis ask`) → **Ollama
  first** whenever an `ollama:` section exists in config, cloud fallback.
  Light calls get a strict timeout (`ai.light-timeout-seconds: 5`) — if the
  local box is slow, the call falls through instead of making chat laggy,
  and keyword matching remains the final fallback.
- **HEAVY** (freeform build planning) → **cloud first** (Claude/OpenAI/
  Grok/Gemini in your priority order), Ollama as last resort.
- Defaults are computed automatically; override explicitly with
  `ai.routing.light` / `ai.routing.heavy` lists in config.yml.
- Per-provider health tracking with exponential-backoff cooldowns carries
  over from auto mode and now spans both tiers.
- **Ollama JSON mode**: intent parsing and build planning sent to Ollama use
  its structured `format: json` output — small local models are far more
  reliable when constrained.

### 🔒 Reduced mode (Ollama-only)

When no cloud API key is configured and Ollama is, Jarvis enters reduced
mode and says so in the startup log:

- Freeform AI build planning is off (he suggests schematics instead —
  pick-from-a-list is exactly what small models are good at).
- High-risk steward actions parsed from chat (console commands, LuckPerms
  changes, gamerules) are politely declined —
  slash commands still work, and `ai.reduced-mode.allow-risky-actions: true`
  re-enables them if you trust your model.
- Butler memory context is shortened to fit small models.

### 📇 Butler memory

Jarvis now remembers the conversation: every chat exchange is stored in the
existing `chat_interactions` table, and the last few exchanges are folded
into the prompt. "Do that again", "same as before", and "no, the OTHER
chest" now have something to refer to. (5 turns of context normally, 2 in
reduced mode.)

### 📊 `/jarvis ai`

New status command, Grafana energy: current mode, light/heavy routes, which
provider answered the last request of each tier, and per-provider health
(available / cooldown / no key).

---

## v0.2.0 — "The Useful Butler" (2026-08-24)

The roadmap's second act: the branch mine, follow mode, and the pack-mule
chest service.

### ⛏️ The Branch Mine — `/jarvis mine here`

The headline feature. Instead of hunting exposed ores, Jarvis digs a proper
mine the way a player would — and the way MineColonies proved works for
NPCs: he only ever walks corridors he dug himself.

- **Staircase** down to Y=-54 (diamond level; `mining.branch.target-y`)
- **Main gallery** (32 blocks, configurable) with **branch pairs** every 3
  blocks — textbook branch mining, the grid statistically intersects veins
- **Torch-lit as he goes** (every 8 blocks) — the mine stays lit and
  walkable for you afterwards
- **Vein harvesting**: ores exposed in any tunnel wall are mined with
  vanilla timing, and he follows veins a short way from the tunnel
- **Lava/water sealing**: fluid pockets are walled off with cobblestone
  before he opens them; a truly flooded section is skipped, not fought
- **Bridges his own floor** over gaps, digs with full animations, and
  reports: "The mine is complete, sir. 412 blocks excavated, 37 ores
  recovered. Sealed 2 liquid pockets along the way."

### 🧳 Pack mule — chest deposits

- **`/jarvis chest`** — look at any chest or barrel and register it as
  your deposit chest (persisted across restarts in data.yml)
- **`/jarvis deposit`** — Jarvis walks his loot over and unloads it
  (nearest container works too if none is registered)
- **Auto-deposit**: when his bags fill during any mining, he runs the
  delivery himself and comes back to work (`mining.auto-deposit`)

### 🚶 Follow mode — `/jarvis follow`

Proper Alfred-in-the-field: trails a few blocks behind you, picks up
loot as you go, catches up if you elytra off or take a portal.
`/jarvis stop` or `/jarvis return` ends it.

### Natural language

New intents wired through the AI: "dig a mine here", "follow me",
"put your stuff in the chest", "use this chest".

### Known limitations

- A corridor blocked by heavy lava after sealing fails is skipped; in the
  worst case the mine completes partially (he says so).
- The mine plan lives in memory — a server restart mid-mine ends that
  mine (he keeps the loot; just start a new one).

---

## v0.1.1 — Field-test fixes (2026-08-24)

Fixes from the first 0.1.0 field test ("he mined with dirt and barely moved").

### Fixed

- **Dirt in hand instead of the pickaxe.** For player-type NPCs, Citizens
  inventory slot 0 IS the held item — the old "32 dirt for climbing" stack
  was overwriting the pickaxe. That made every block take ~7.5+ seconds
  (wrong-tool speed) and drop nothing (drops are calculated from the held
  item — which is why he "mined rocks" but nothing ever dropped). The
  pickaxe now lives in slot 0, nothing else is ever written there, and it's
  re-checked before/during every mining session.
- **Buried ores were unreachable, so he never went anywhere.** Pathfinding
  cannot path *into solid stone*, so navigation to any buried ore failed
  instantly and the old 2-block "dig what's in front" recovery went nowhere
  (that was the dig-two-blocks-then-freeze behavior). New **tunnel
  executor**: when walking fails, Jarvis digs a proper 1×2 tunnel toward
  the ore cell by cell — staircase descents and ascents included (no more
  digging straight down and getting stuck in his own hole), with lava/water
  and long-drop safety checks. Each cell: dig (vanilla timing, animations)
  → walk in → plan the next. Up to 64 cells per target before he politely
  gives up and picks another ore.
- **Break-speed modifier direction** was inverted (Citizens multiplies
  damage by it, so higher = faster). Was harmless at the default 1.0;
  `break-speed-modifier: 2.0` now correctly means twice as fast.
- Loot pickup, `clearloot`, and dismiss no longer touch hand slot 0.

---

## v0.1.0 — "The Butler Release" (2026-08-24)

The first release of the Butler Plan: mining that actually works, a leaner
feature set, and a new platform target.

### 🎯 Mining rework (the big one)

The old mining was teleport-based by design — v0.0.8 gave up on pathfinding
and warped the NPC around, and Citizens' own default "stuck action" teleports
NPCs to their goal on top of that. Both are gone.

- **Citizens A\* pathfinding, configured properly.** Targets are set once
  (no per-tick re-targeting churn), pathfinder range/repath rate/stationary
  detection are tuned, and the async pathfinder is used by default.
- **No more teleport-hopping.** Citizens' `TeleportStuckAction` is replaced
  with a custom stuck handler. When a path fails, Jarvis digs through the
  obstruction like a player would, or politely gives up on that ore and
  picks another. Teleporting only remains as a last resort for `return`
  across 40+ blocks.
- **Real block breaking.** Instant `breakNaturally()` is replaced with
  Citizens' `BlockBreaker`: vanilla per-tool break timing, arm swings, and
  the crack animation. Jarvis now visibly *mines*.
- **Async ore scanning.** The old code scanned ~15,000 blocks on the main
  thread every half-second. Scans now run once per target on chunk
  snapshots, off the main thread, with a bigger default radius (24).
- **Unreachable-ore memory.** Ores he can't reach get blacklisted for the
  session instead of being retried forever.
- Per-ore progress moved to the action bar; chat only gets milestones
  (every 10 ores) and the final tally. Less spam, same information.

### ✂️ Removed

- **Quest system** — Jarvis is a butler, not a quest board. All quest code,
  commands (`/jarvis quest`), config, and new-database quest tables removed.
  (Existing quest tables in your database file are left untouched; they're
  simply unused.)
- **PvP battle mode** (`/jarvis battle <player>`) — replaced by the proper
  Defender role planned for 0.4.0.

### 🖥️ Platform

- **New primary target: Minecraft 26.2** (Purpur/Paper), with support back
  to **1.21.11**. Built and compile-verified against both the 26.2 and
  1.21.8-era APIs.
- Requires **Citizens 2.0.43+**. Note Citizens only supports the latest
  patch of each Minecraft line (so "1.21" support means 1.21.11).
- 26.x servers require **Java 25** (the plugin itself still targets Java 17
  bytecode and runs on both).
- Maven: renamed package `com.yourname` → `com.gadgetman`, updated the
  Citizens repo URL (moved to maven.citizensnpcs.co), added a
  `legacy-check` build profile that compiles against the 1.21.8 API as a
  floor check.

### 🎩 Butler voice

- NPC messages rewritten in a proper butler voice and moved to Adventure
  Components ("Very good, sir. I shall see to the excavation.").
- New `mining` config section (`search-radius`, `navigator-range`,
  `use-async-pathfinder`, `timed-breaking`, `break-speed-modifier`, `debug`).

### Known notes

- `/jarvis mine` is still "hunt nearby exposed ores" — the deterministic
  branch mine (Jarvis digs his own torch-lit mine) is the headline feature
  of 0.2.0.
- Older files (schematics, building, UI) still use legacy ChatColor
  messages; they compile and run fine on 26.2 and will be migrated with
  their voice pass in a later release.

---

## v0.0.9 and earlier

See `CHANGES_SUMMARY.md` for the pre-butler history (admin actions,
player requests, schematics, quest system, natural language, etc.).
