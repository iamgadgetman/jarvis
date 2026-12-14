# FB-06 — Native tool calling for actions

**Lane B · Size M · Branch `fb/06-tool-calling` · Depends on:** FB-05 merged. **Idea from:**
AI_NPC (function calling: give items, sell, start quests, pay rewards).

## Goal

Where a provider supports it (OpenAI `tools`, Anthropic `tools`/`tool_use`, Gemini
`functionDeclarations`), Jarvis sends his action vocabulary as **typed tool
definitions** instead of a text list in the system prompt, and reads the action back
from the provider's structured tool-call field instead of parsing JSON out of prose.
Result: far fewer malformed actions, correct parameter types, multiple actions in one
reply, and a shorter prompt. Ollama and models without tool support keep the current
text-JSON path untouched.

## Audit first

1. `AIConnector.java`: the action list string and the per-provider request builders.
   Note how parameters are documented today (free text like `params: {type:
   clear|rain|thunder}`). Confirm Jarvis Cloud proxies Anthropic's API unchanged, so
   `tool_use` passes through.
2. `commands/ActionExecutor.java`: every action name and the parameters it reads. This
   is the source of truth for the tool schemas.
3. `IntentPipeline.RESTRICTED_IN_REDUCED_MODE` — those must not be offered as tools in
   reduced mode either.

## Implementation

- New `ai/ActionSchema.java`: one place that declares each action's name, description,
  and JSON-schema parameters (`enum` for weather types, `integer` with min/max for
  counts, etc.). Generate **both** the legacy text list and the provider tool arrays from
  it, so the two paths can't drift. Mark actions `risky: true` to exclude in reduced mode.
- `AIConnector`: per provider, if `ai.tools.enabled` and the provider is in
  `ai.tools.providers`, attach tool definitions and parse the structured response
  (OpenAI `tool_calls[]`, Anthropic `content[].type == "tool_use"`, Gemini
  `functionCall`). Map each to the existing action JSON so `ActionExecutor` is
  unchanged. Multiple tool calls → execute in order (cap at 3 per reply).
- Streaming (FB-05) interplay: spoken text still streams; tool calls are collected and
  executed at the end.
- Unknown tool name or schema-invalid args from the model → log at debug, tell the
  player Jarvis "didn't quite catch that", never throw.
- Config:
  ```yaml
  ai:
    tools:
      enabled: true
      providers: [openai, claude, gemini]   # Grok if its API proves compatible; Ollama stays on text JSON
      max-actions-per-reply: 3
  ```

## Files

`ai/ActionSchema.java` (new), `ai/ToolCallParser.java` (new, pure), `ai/AIConnector.java`,
`config.yml`, `CHANGELOG.md`, `docs/configuration.md`.

## Unit tests

`ai/ActionSchemaTest.java`:
- Every action name in `ActionExecutor` (reflect or a shared constant list) has a schema;
  no schema names an action that doesn't exist.
- Reduced mode excludes risky actions from the tool array; full mode includes them.
- Generated legacy text list contains every action name (keeps the Ollama path honest).
`ai/ToolCallParserTest.java`:
- OpenAI `tool_calls` with two calls → two actions in order, args typed (int stays int).
- Anthropic `tool_use` block + text block → action + speech both captured.
- Gemini `functionCall` → action.
- Four calls with cap 3 → three executed, one dropped with a log line.
- Bad args (string where int expected) → action rejected, speech preserved.

## In-game test (owner)

1. Claude provider: say `set the weather to clear and give me a bread`. Expect both
   happen, in that order, one reply. Console (`log-usage`) shows a smaller prompt than
   before the block.
2. OpenAI and Gemini: repeat step 1.
3. Ollama: repeat step 1 — still works via the text path; console shows no tool usage.
4. Reduced mode (only Ollama configured): say `run /op me` → refused as before.
5. Say something with no action: `how are you?` → plain speech, no tool call.
6. Jarvis Cloud provider: repeat step 1.

## CHANGELOG line

`### Changed` — **Actions arrive as tool calls.** On OpenAI, Claude and Gemini, Jarvis's
actions are declared as typed tools and read back structurally, so parameters come
through correct and several actions can ride one reply. Ollama keeps the text format.
`ai.tools` in config.

## As built

- **One source.** `ai/ActionSchema.java` declares all 58 actions (the 31 NPC verbs from the prompt,
  `chat` included; the 27 executor actions, `summon` shared with the NPC verb; `trigger_bundle`) with JSON-schema parameters. The
  Ollama/text prompt's action list is now generated from it (`legacyText`); the text is the
  same as before, except the three "Context lines" rules moved into their own `CONTEXT:`
  paragraph above the list. `trigger_bundle` is left out of the text list, as before (the
  REWARD BUNDLES section in server facts already explains it); it is offered as a tool only
  when the admin has bundles.
- **Tool path.** `AIConnector` offers the tools when `ai.tools.enabled` and the provider is in
  `ai.tools.providers` (default openai, claude, gemini; grok allowed if listed, as OpenAI
  wire). The tool path uses a short system prompt with no action list or JSON format.
  `ToolCallParser` reads the reply, checks each call against the schema, and the result is
  turned into the existing `{"action","parameters","response"}` JSON plus `actions` (every
  accepted call, in order) and `rejected`. `ActionExecutor` is unchanged.
- **Several actions.** `IntentPipeline` runs the first action as before, then the others in
  order, each through the same guards (unasked announcement/summon skipped, permissions,
  reduced mode, confirmation). Only the first is written to conversation memory.
  - Before anything is said, every action in the reply is checked against the player's
    permissions. If any one is refused, the model's reply is not spoken at all: the allowed
    actions run with their own lines and each refused one shows the refusal. (The reply speaks
    for all of them, so "Following, sir, and here are your diamonds" must not reach a player
    who can't have the diamonds.)
  - `ConfirmationManager` holds one pending action per player, so one reply queues at most one
    [Confirm]. A second confirm-gated action is skipped with "One thing at a time, sir:
    confirm or cancel that first, then ask me for ... again."
- **Rejections.** Unknown tool, non-JSON or schema-invalid arguments: logged at debug
  (`fine`), the rest of the reply still runs, and Jarvis says "I didn't quite catch that, sir"
  (or "...all of that" when something did run). Calls past `max-actions-per-reply` are
  dropped and logged at debug.
- **Jarvis Cloud stays on text JSON.** The Worker's `clampRequest` deletes `tools` from every
  request ("keep the surface small for now"), so a `gc_` key never takes the tool path.
  Turning it on needs a Worker change first (stop deleting `tools`; the build-path
  `collectStream` also only keeps text blocks).
- **Streaming.** Spoken text still streams; tool calls are collected from the stream (OpenAI
  `tool_calls` deltas, Anthropic `input_json_delta`, Gemini `functionCall` parts) and parsed
  once the reply is complete. Claude usually speaks *before* it calls a tool, so the action
  isn't known while the words arrive, and more calls may follow. For a full admin (no action
  can be refused) the words stream at once. For anyone else they are held until the reply is
  complete, then released only if every tool called may be streamed (`Sink.acceptsAll`);
  otherwise, or with no tool call, the pipeline says the reply whole after its checks. So a
  refused player still never hears "Here you go, sir" first. A non-admin's replies on a
  tool-path provider are therefore never shown sentence by sentence while the model writes.
- **Prompt size.** The system prompt text is far shorter, but tool definitions count as input
  tokens: the 57 tools (no bundles) are ~13-16k characters of JSON against ~10.5k for the old action list
  and examples. Expect `log-usage` `in=` to be similar or higher, not lower.

## Results

First live run 2026-12-13 on GadgetCraft (build 6c22eb7), driven headless as an admin bot
account. Claude steps used a direct Anthropic key, endpoint blank and `ai.routing.light: [claude,
ollama]` for the run only; the config was restored afterwards. Owner marked the block `tested` on 2026-12-13 on these results and waived
the steps not run (2, 4, 6, 7).

| Step | Result |
|---|---|
| 1 Claude: weather + bread in one reply | **pass**: `AI tools [claude] 2 call(s) [set_weather, give_item]`, both ran in order. No spoken line, only the action results. `in=6110 out=92`: prompt not smaller (as expected, tools count as input) |
| 2 OpenAI and Gemini: repeat step 1 | not run: no keys on the server |
| 3 Ollama: text path, no tool usage in console | **pass**: weather cleared via text JSON, no `AI tools` line, one action only |
| 4 Reduced mode: `run /op me` refused | not run: needs an Ollama-only config (unchanged code path) |
| 5 `how are you?` → plain speech, no tool call | **pass**: plain reply, `AI tools [claude] 0 call(s)` |
| 6 Jarvis Cloud: repeat step 1 (expect text path: see As built) | not run: default routing sends chat to Ollama first; covered by `jarvisCloud_noTools` |
| 7 Non-admin: follow + 5 diamonds → no model speech, refusal shown | not run: the bot account is an admin |
| 8 Admin: two console commands → one [Confirm] | partial: Claude batched both into one `console_commands` call, one [Confirm] listing both (left to expire). The "one thing at a time" line wasn't reached. **Owner re-run (22:48) pass in the log**: "kill all creepers and also teleport me to 0 64 0" gave `AI tools [claude] 2 call(s) [clear_mobs, teleport]`, one [Confirm], and the teleport did not run alongside it. The confirmed `clear_mobs` then failed with `Unknown dimension 'minecraft:world'` (old bug, see below). What chat showed for the teleport is still for the owner to confirm |

Found on the way (not FB-06 bugs; follow-ups):
Fixed for 0.18.1 (see CHANGELOG): the cooldown skip and reload, Ollama usage, and the world-name bug.
The prompt's 'kill all creepers' example now points at `clear_mobs`. The rain→potion slip is left alone:
it's a small-model mistake, not a code bug.
- A provider in cooldown is skipped with a FINE log only, so a request silently falls through to
  Ollama. `/jarvis reload` does not clear the cooldown. A visible "served by …" or "skipping …" line
  would have saved an hour here.
- Ollama replies never set usage, so `ai.log-usage` prints nothing for them.
- On the text path a small model sent "rain" as a `potion_effect` (the "give me speed" example), giving
  `Unknown effect: RAIN`.
- `clear_mobs` and `clear_drops` (and `summon`) build `execute in <world name>`, using the Bukkit
  folder name (`world`) where a dimension key (`minecraft:overworld`) is needed, so on a default
  server they fail with `Unknown dimension 'minecraft:world'`. Dates from v0.0.9; not FB-06.
