package com.gadgetman.jarvis.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Jarvis's action vocabulary, declared once (FB-06).
 *
 * <p>Each action has a name, a description and a JSON-schema parameter object.
 * Two things are generated from this one list so they can't drift apart:
 * <ul>
 *   <li>{@link #legacyText()}: the text action list in the system prompt, for
 *       Ollama and any provider not on the tool path (the model answers with
 *       {@code {"action","parameters","response"}} JSON);</li>
 *   <li>{@link #tools}: the typed tool definitions sent to OpenAI, Claude and
 *       Gemini, whose replies {@link ToolCallParser} reads back.</li>
 * </ul>
 *
 * <p>The admin/world actions are executed by the adapter's {@code ActionExecutor}
 * ({@code JarvisActionExecutor} on Paper); the NPC verbs by
 * {@code IntentPipeline.dispatchNpc}. {@code ActionSchemaTest} checks both
 * against this list. {@code risky} actions are the ones
 * {@code IntentPipeline.RESTRICTED_IN_REDUCED_MODE} refuses in reduced mode, so
 * they are not offered as tools there either.
 */
public final class ActionSchema {

    /** The tool-definition shape each provider family expects. */
    public enum Wire { OPENAI, ANTHROPIC, GEMINI }

    /** One action: {@code parameters} is a JSON schema {@code {type:"object", properties:{...}}}. */
    public record Action(String name, String description, JSONObject parameters, boolean risky) {
        @Override public JSONObject parameters() {
            // JSONObject is mutable; hand out a copy so nobody edits the master list.
            return new JSONObject(parameters.toString());
        }
    }

    /** Prompt sections of the legacy text list, in prompt order. */
    private enum Section {
        CONVERSATION("CONVERSATION:"),
        NPC("NPC ACTIONS (control the physical Jarvis NPC):"),
        WORLD("WORLD ACTIONS (directly affect the game world):"),
        ADMIN("ADMIN / CONSOLE ACTIONS (always require confirmation):"),
        PLAYER("PLAYER REQUESTS (for non-admin players):"),
        REWARDS("REWARDS (only the admin's bundles, listed under REWARD BUNDLES):");

        final String header;
        Section(String header) { this.header = header; }
    }

    /** A legacy prompt line: "  name - text", under a section. */
    private record Line(String name, Section section, String text) {}

    private static final Map<String, Action> DEFS = new LinkedHashMap<>();
    /** Legacy prompt lines in prompt order (an action may be listed under two sections). */
    private static final List<Line> LINES = new ArrayList<>();

    // ==================== the vocabulary ====================

    static {
        // ---- conversation ----
        def("chat", Section.CONVERSATION,
                "just answer; no action. Use for questions, small talk and opinions.\n"
                        + "         The response field is the answer, seen only by this player.",
                "Just talk, no action. You rarely need this tool: replying with plain text and no tool call "
                        + "is the same thing. Use only if you must put your answer in a tool call.",
                obj(str("message", "What to say to the player, if you have not said it as plain text.")),
                false);

        // ---- NPC ----
        def("summon", Section.NPC, "bring Jarvis to the player",
                "Bring Jarvis to the player (\"come here\"). Only if the player asks for a mob or entity to be "
                        + "spawned, set entity (minecraft:xxx) and optionally x, y, z: then that entity is summoned instead.",
                obj(str("entity", "Only to spawn a mob/entity instead of bringing Jarvis, e.g. minecraft:zombie."),
                        num("x", "Spawn x (optional)."), num("y", "Spawn y (optional)."), num("z", "Spawn z (optional).")),
                false);
        def("dismiss", Section.NPC, "send Jarvis away", "Send Jarvis away.", obj(), false);
        def("return", Section.NPC, "come back to the player once", "Jarvis comes back to the player once.", obj(), false);
        def("follow", Section.NPC, "follow the player continuously, carrying their loot",
                "Follow the player continuously, carrying their loot.", obj(), false);
        def("guard", Section.NPC,
                "bodyguard mode, params: {stance: passive|defensive|aggressive} (default defensive)",
                "Bodyguard mode: stay with the player and fight what threatens them.",
                obj(strEnum("stance", "How eagerly to fight (default defensive).", "passive", "defensive", "aggressive")),
                false);
        def("watch", Section.NPC,
                "night watch: hold current position as a sentry, params: {stance (optional)}",
                "Night watch: hold the current position as a sentry.",
                obj(strEnum("stance", "How eagerly to fight (optional).", "passive", "defensive", "aggressive")),
                false);
        def("attack", Section.NPC, "weapons free (aggressive guard)", "Weapons free: aggressive guard.", obj(), false);
        def("stand_down", Section.NPC, "stop fighting, observe only", "Stop fighting; observe only.", obj(), false);
        def("mine", Section.NPC, "hunt nearby exposed ores", "Hunt nearby exposed ores.",
                obj(str("ore", "One ore to look for, e.g. iron or diamond (optional; default any).")), false);
        def("mine_here", Section.NPC,
                "dig a full torch-lit branch mine at the current spot: it descends to\n"
                        + "              diamond level and then tunnels SIDEWAYS. Below that depth it has\n"
                        + "              nothing to descend to.",
                "Dig a full torch-lit branch mine at the current spot: it descends to diamond level and then "
                        + "tunnels sideways.",
                obj(), false);
        def("tunnel", Section.NPC,
                "drive a straight 3x3 passage in the direction he faces, lit as it goes.\n"
                        + "           Use for \"dig a tunnel\", \"tunnel that way\", \"cut me a passage\".\n"
                        + "           params: {length (optional): blocks, default 32,\n"
                        + "                    direction (optional): north|south|east|west -- only the four\n"
                        + "                    cardinals are dug; anything else is rounded onto one}",
                "Drive a straight 3x3 lit passage (\"dig a tunnel\", \"tunnel that way\", \"cut me a passage\"). "
                        + "Leave direction out to dig the way the player faces.",
                obj(integer("length", "Blocks to dig (default 32).", 1, 256),
                        strEnum("direction", "Compass direction (optional).", "north", "south", "east", "west")),
                false);
        def("dig_down", Section.NPC,
                "sink a vertical shaft straight down from where he stands, ladder-lined\n"
                        + "             and lit. params: {depth (optional): blocks, default 20}\n"
                        + "             Use for \"dig down\", \"dig a shaft\", \"dig down 20 blocks\".",
                "Sink a ladder-lined, lit vertical shaft straight down (\"dig down\", \"dig a shaft\").",
                obj(integer("depth", "Blocks to dig down (default 20).", 1, 384)), false);
        def("deposit", Section.NPC, "carry collected loot to the player's registered chest",
                "Carry collected loot to the player's registered chest.", obj(), false);
        def("set_chest", Section.NPC, "register the chest the player is looking at for deposits",
                "Register the chest the player is looking at for deposits.", obj(), false);
        def("stop", Section.NPC, "stop current task", "Stop Jarvis's current task.", obj(), false);
        def("report", Section.NPC,
                "deliver the server status briefing (TPS, players, weather); only when asked for a report or status",
                "Deliver the server status briefing (TPS, players, weather). Only when asked for a report or status.",
                obj(), false);
        def("recover", Section.NPC, "retrieve the player's death drops from where they died",
                "Retrieve the player's death drops from where they died.", obj(), false);
        def("take_home", Section.NPC, "escort the player back to their saved home point",
                "Escort the player back to their saved home point.", obj(), false);
        def("set_home", Section.NPC, "save the player's current spot as home",
                "Save the player's current spot as home.", obj(), false);
        def("farm", Section.NPC,
                "harvest & replant the field once, params: {crop (optional): wheat|carrots|potatoes|beetroot|nether wart|melon|pumpkin}",
                "Harvest and replant the field once.",
                obj(str("crop", "wheat, carrots, potatoes, beetroot, nether wart, melon or pumpkin (optional).")), false);
        def("tend", Section.NPC,
                "stay on as a farmhand, harvesting as crops mature, params: {crop (optional)}",
                "Stay on as a farmhand, harvesting as crops mature.",
                obj(str("crop", "Which crop to tend (optional).")), false);
        def("chop", Section.NPC, "fell trees and replant saplings, params: {count (optional, default 5)}",
                "Fell trees and replant saplings.",
                obj(integer("count", "Trees to fell (default 5).", 1, 64)), false);
        def("fish", Section.NPC, "fish at the nearest water", "Fish at the nearest water.", obj(), false);
        def("dance", Section.NPC, "perform the dance", "Perform the dance.", obj(), false);
        def("patrol", Section.NPC, "walk the saved patrol circuit as a guard",
                "Walk the saved patrol circuit as a guard.", obj(), false);
        def("light", Section.NPC,
                "place lights on a grid to spawn-proof the area, params: {radius (optional, blocks), type (optional): torch|end_rod|lantern, spacing (optional, blocks)}",
                "Place lights on a grid to spawn-proof the area.",
                obj(integer("radius", "Area radius in blocks (optional).", 1, 128),
                        strEnum("type", "Light to place (optional).", "torch", "end_rod", "lantern"),
                        integer("spacing", "Blocks between lights (optional).", 1, 32)),
                false);
        def("clearloot", Section.NPC, "drop all collected items", "Drop all items Jarvis has collected.", obj(), false);
        def("build", Section.NPC, "build a structure, params: {description: string}",
                "Build a structure.",
                obj(req(str("description", "What to build, in the player's words."))), false);
        def("undo", Section.NPC,
                "take down the last thing Jarvis built or pasted and put back what was there.\n"
                        + "         Use for \"undo that\", \"put it back\", \"wrong place, take it down\".",
                "Take down the last thing Jarvis built or pasted and put back what was there "
                        + "(\"undo that\", \"put it back\", \"wrong place, take it down\").",
                obj(), false);
        def("redo", Section.NPC, "put back up what the last undo took down",
                "Put back up what the last undo took down.", obj(), false);

        // ---- world ----
        def("give_item", Section.WORLD, "give items to player, params: {player, item (minecraft:xxx), amount}",
                "Give items to a player.",
                obj(player(), req(str("item", "Item id, minecraft:xxx.")),
                        integer("amount", "How many (default 1).", 1, 2304)),
                false);
        def("enchant", Section.WORLD, "enchant held item, params: {player, enchantment, level}",
                "Enchant the item the player is holding.",
                obj(player(), req(str("enchantment", "Enchantment id, e.g. sharpness.")),
                        integer("level", "Level (default 1).", 1, 255)),
                false);
        def("potion_effect", Section.WORLD, "apply effect, params: {player, effect, duration_seconds, amplifier}",
                "Apply a potion effect to a player.",
                obj(player(), req(str("effect", "Effect name, e.g. speed.")),
                        integer("duration_seconds", "Seconds (default 30).", 1, 86400),
                        integer("amplifier", "0 = level I (default 0).", 0, 255)),
                false);
        def("heal", Section.WORLD, "restore health, params: {player}", "Restore a player's health.",
                obj(player()), false);
        def("feed", Section.WORLD, "restore hunger, params: {player}", "Restore a player's hunger.",
                obj(player()), false);
        def("set_gamemode", Section.WORLD,
                "change gamemode, params: {player, mode: survival|creative|adventure|spectator}",
                "Change a player's game mode.",
                obj(player(), req(strEnum("mode", "Game mode.", "survival", "creative", "adventure", "spectator"))),
                false);
        def("teleport", Section.WORLD,
                "move the player; ONLY when asked to be moved (\"take me to\", \"tp me\"), never for \"where is\", params: {player, x, y, z, world (optional)}",
                "Move the player to coordinates. ONLY when asked to be moved (\"take me to\", \"tp me\"), "
                        + "never to answer \"where is\".",
                obj(player(), req(num("x", "X.")), req(num("y", "Y.")), req(num("z", "Z.")),
                        str("world", "World name (optional).")),
                false);
        def("set_time", Section.WORLD, "set world time, params: {value: day|night|noon|midnight}",
                "Set the world time.",
                obj(req(strEnum("value", "Time of day.", "day", "night", "noon", "midnight"))), false);
        def("set_weather", Section.WORLD, "set weather, params: {type: clear|rain|thunder}",
                "Set the weather.",
                obj(req(strEnum("type", "Weather.", "clear", "rain", "thunder"))), false);
        def("set_gamerule", Section.WORLD, "change a rule, params: {rule, value}",
                "Change a game rule.",
                obj(req(str("rule", "Game rule name, e.g. keepInventory.")),
                        req(str("value", "New value as text, e.g. \"true\" or \"3\"."))),
                true);
        // summon is one action (IntentPipeline tells Jarvis from a mob by the entity
        // parameter) but the text prompt has always listed both meanings.
        LINES.add(new Line("summon", Section.WORLD,
                "summon a mob/entity, params: {entity: minecraft:xxx, x (optional), y (optional), z (optional)}"));
        def("broadcast", Section.WORLD,
                "announce to EVERY player; only when asked to announce something, params: {message}",
                "Announce a message to EVERY player. Only when asked to announce something.",
                obj(req(str("message", "The announcement."))), false);
        def("server_say", Section.WORLD,
                "post a [Server] line EVERY player sees; only when asked to, never to answer, params: {message}",
                "Post a [Server] line EVERY player sees. Only when asked to; never to answer the player.",
                obj(req(str("message", "The line to post."))), false);
        def("lp_group_add", Section.WORLD, "add to permission group, params: {player, group}",
                "Add a player to a permission group.",
                obj(req(str("player", "Player name.")), req(str("group", "Group name."))), true);
        def("lp_group_remove", Section.WORLD, "remove from permission group, params: {player, group}",
                "Remove a player from a permission group.",
                obj(req(str("player", "Player name.")), req(str("group", "Group name."))), true);
        def("warp", Section.WORLD, "warp to a location; only when asked to be moved, params: {player, warp}",
                "Warp a player to a named warp. Only when asked to be moved.",
                obj(player(), req(str("warp", "Warp name.")))
                , false);
        def("discord_broadcast", Section.WORLD, "send to Discord, params: {message}",
                "Send a message to Discord.",
                obj(req(str("message", "The message."))), false);
        def("paste_schematic", Section.WORLD, "paste a saved schematic at player location, params: {schematic}",
                "Paste a saved schematic at the player's location.",
                obj(req(str("schematic", "Schematic name."))), false);

        // ---- admin / console ----
        def("console_command", Section.ADMIN,
                "run ANY Minecraft console command, only when no other action does the job, params: {command: \"the full command string\"}",
                "Run one Minecraft console command (always asks the player to confirm). Use only when no other "
                        + "action does the job: clear_mobs, set_weather, give_item and the rest come first.",
                obj(req(str("command", "The full command string, without a leading slash."))), true);
        def("console_commands", Section.ADMIN,
                "run MULTIPLE commands in sequence, params: {commands: [\"cmd1\", \"cmd2\", ...]}",
                "Run several console commands in sequence (always asks the player to confirm).",
                obj(req(strArray("commands", "The commands, in order."))), true);
        def("clear_mobs", Section.ADMIN,
                "remove mobs from world, params: {type (optional, e.g. creeper), radius (optional, blocks)}",
                "Remove mobs from the world.",
                obj(str("type", "Mob type, e.g. creeper (optional; default all non-players)."),
                        integer("radius", "Radius in blocks (optional).", 1, 1000)),
                false);
        def("clear_drops", Section.ADMIN, "remove all ground items, params: {radius (optional)}",
                "Remove items lying on the ground.",
                obj(integer("radius", "Radius in blocks (optional).", 1, 1000)), false);
        def("save_world", Section.ADMIN, "save the world, params: {}", "Save the world.", obj(), false);
        def("set_difficulty", Section.ADMIN, "change difficulty, params: {difficulty: peaceful|easy|normal|hard}",
                "Change the difficulty.",
                obj(req(strEnum("difficulty", "Difficulty.", "peaceful", "easy", "normal", "hard"))), false);
        def("announce_all", Section.ADMIN,
                "title screen message to ALL players; only when asked to, params: {message, subtitle (optional)}",
                "Show a title-screen message to ALL players. Only when asked to.",
                obj(req(str("message", "Title text.")), str("subtitle", "Subtitle (optional)."))
                , false);
        def("schedule_broadcast", Section.ADMIN,
                "scheduled/repeating chat message, params: {message, delay_seconds, interval_seconds (optional), count (optional)}",
                "Schedule a chat message, once or repeating.",
                obj(req(str("message", "The message.")),
                        integer("delay_seconds", "Seconds before the first one (default 30).", 0, 604800),
                        integer("interval_seconds", "Seconds between repeats (optional).", 0, 604800),
                        integer("count", "How many times (optional).", 1, 1000)),
                false);

        // ---- player requests ----
        def("request_item", Section.PLAYER,
                "submit an item request to admins, params: {item (minecraft:xxx), amount, reason (optional)}",
                "Submit an item request to the admins (for players who can't be given items directly).",
                obj(req(str("item", "Item id, minecraft:xxx.")), integer("amount", "How many (default 1).", 1, 2304),
                        str("reason", "Why (optional).")),
                false);

        // ---- rewards (FB-08) ----
        def("trigger_bundle", Section.REWARDS,
                "give the player one of the admin's reward bundles, params: {name}",
                "Give the player one of the admin's reward bundles listed under REWARD BUNDLES. Use only "
                        + "those names.",
                obj(req(str("name", "The bundle's name, exactly as listed."))), false);
    }

    private ActionSchema() { }

    // ==================== queries ====================

    /** Every action, in prompt order. */
    public static List<Action> all() {
        return Collections.unmodifiableList(new ArrayList<>(DEFS.values()));
    }

    /** Every action name, in prompt order. */
    public static Set<String> names() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(DEFS.keySet()));
    }

    public static Optional<Action> find(String name) {
        if (name == null) return Optional.empty();
        return Optional.ofNullable(DEFS.get(name));
    }

    /** The text action list for the JSON prompt, every action included (risky ones are refused later). */
    public static String legacyText() {
        return legacyText(a -> true);
    }

    /** As {@link #legacyText()}, with only the actions {@code include} accepts. */
    public static String legacyText(Predicate<Action> include) {
        Map<Section, StringBuilder> bySection = new LinkedHashMap<>();
        for (Section s : Section.values()) bySection.put(s, new StringBuilder());
        for (Line l : LINES) {
            if (!include.test(DEFS.get(l.name()))) continue;
            bySection.get(l.section()).append("  ").append(l.name()).append(" - ").append(l.text()).append('\n');
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Section, StringBuilder> e : bySection.entrySet()) {
            if (e.getValue().length() == 0) continue;
            if (out.length() > 0) out.append('\n');
            out.append(e.getKey().header).append('\n').append(e.getValue());
        }
        return out.toString();
    }

    /** Tool definitions in {@code wire}'s shape; reduced mode leaves out risky actions. */
    public static JSONArray tools(Wire wire, boolean reducedMode) {
        return tools(wire, reducedMode, a -> true);
    }

    /** As {@link #tools(Wire, boolean)}, with only the actions {@code include} accepts. */
    public static JSONArray tools(Wire wire, boolean reducedMode, Predicate<Action> include) {
        List<Action> offered = new ArrayList<>();
        for (Action a : DEFS.values()) {
            if (reducedMode && a.risky()) continue;
            if (!include.test(a)) continue;
            offered.add(a);
        }
        JSONArray out = new JSONArray();
        switch (wire) {
            case OPENAI -> {
                for (Action a : offered) {
                    out.put(new JSONObject().put("type", "function").put("function", new JSONObject()
                            .put("name", a.name()).put("description", a.description())
                            .put("parameters", a.parameters())));
                }
            }
            case ANTHROPIC -> {
                for (Action a : offered) {
                    out.put(new JSONObject().put("name", a.name()).put("description", a.description())
                            .put("input_schema", a.parameters()));
                }
            }
            case GEMINI -> {
                JSONArray decls = new JSONArray();
                for (Action a : offered) {
                    JSONObject decl = new JSONObject().put("name", a.name()).put("description", a.description());
                    // Gemini refuses an OBJECT schema with no properties; a no-argument
                    // function simply has no parameters field.
                    JSONObject params = a.parameters();
                    JSONObject props = params.optJSONObject("properties");
                    if (props != null && !props.isEmpty()) decl.put("parameters", params);
                    decls.put(decl);
                }
                out.put(new JSONObject().put("functionDeclarations", decls));
            }
        }
        return out;
    }

    // ==================== schema building ====================

    private record Prop(String name, JSONObject schema, boolean required) {}

    private static void def(String name, Section section, String legacy, String description,
                            JSONObject parameters, boolean risky) {
        if (DEFS.containsKey(name)) throw new IllegalStateException("duplicate action " + name);
        DEFS.put(name, new Action(name, description, parameters, risky));
        LINES.add(new Line(name, section, legacy));
    }

    private static JSONObject obj(Prop... props) {
        JSONObject properties = new JSONObject();
        JSONArray required = new JSONArray();
        for (Prop p : props) {
            properties.put(p.name(), p.schema());
            if (p.required()) required.put(p.name());
        }
        JSONObject o = new JSONObject().put("type", "object").put("properties", properties);
        if (!required.isEmpty()) o.put("required", required);
        return o;
    }

    private static Prop req(Prop p) {
        return new Prop(p.name(), p.schema(), true);
    }

    private static Prop str(String name, String description) {
        return new Prop(name, new JSONObject().put("type", "string").put("description", description), false);
    }

    private static Prop strEnum(String name, String description, String... values) {
        return new Prop(name, new JSONObject().put("type", "string").put("description", description)
                .put("enum", new JSONArray(values)), false);
    }

    private static Prop integer(String name, String description, int min, int max) {
        return new Prop(name, new JSONObject().put("type", "integer").put("description", description)
                .put("minimum", min).put("maximum", max), false);
    }

    private static Prop num(String name, String description) {
        return new Prop(name, new JSONObject().put("type", "number").put("description", description), false);
    }

    private static Prop strArray(String name, String description) {
        return new Prop(name, new JSONObject().put("type", "array").put("description", description)
                .put("items", new JSONObject().put("type", "string")).put("minItems", 1), false);
    }

    private static Prop player() {
        return str("player", "Player name (optional; default the player speaking).");
    }
}
