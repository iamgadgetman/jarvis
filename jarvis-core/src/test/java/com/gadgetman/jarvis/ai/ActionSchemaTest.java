package com.gadgetman.jarvis.ai;

import com.gadgetman.jarvis.intent.IntentPipeline;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FB-06: {@link ActionSchema} is the one place the action vocabulary is declared.
 * The legacy text list (Ollama) and the provider tool arrays are both generated
 * from it, so they can't drift from each other or from the executors.
 *
 * <p>The admin/world actions are implemented in the Paper adapter, which core
 * can't load, so the source of truth is read from {@code JarvisActionExecutor.java}
 * on disk (surefire runs with the module directory as the working directory).
 * The NPC actions are the canonical verbs documented in today's prompt, each
 * checked against {@code IntentPipeline.dispatchNpc}'s case labels.
 */
class ActionSchemaTest {

    private static final Path PAPER_EXECUTOR = Path.of("..", "jarvis-paper", "src", "main", "java",
            "com", "gadgetman", "jarvis", "JarvisActionExecutor.java");
    private static final Path PIPELINE = Path.of("src", "main", "java",
            "com", "gadgetman", "jarvis", "intent", "IntentPipeline.java");

    /** Canonical NPC verbs (aliases like come/fight/defend are not schemas). */
    private static final List<String> NPC_ACTIONS = List.of(
            "chat", "summon", "dismiss", "return", "follow", "guard", "watch", "attack",
            "stand_down", "mine", "mine_here", "tunnel", "dig_down", "deposit", "set_chest",
            "stop", "report", "recover", "take_home", "set_home", "farm", "tend", "chop",
            "fish", "dance", "patrol", "light", "clearloot", "build", "undo", "redo");

    /** Added to the prompt only when bundles exist; allowed in the schema, not required. */
    private static final Set<String> OPTIONAL_ACTIONS = Set.of("trigger_bundle");

    private static final Pattern QUOTED = Pattern.compile("\"([a-z_]+)\"");

    private static String read(Path p) throws IOException {
        assertTrue(Files.exists(p), "expected source file at " + p.toAbsolutePath());
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /** Every name in JarvisActionExecutor.handles(). */
    private static Set<String> executorActions() throws IOException {
        String src = read(PAPER_EXECUTOR);
        int start = src.indexOf("boolean handles(String actionType)");
        assertTrue(start >= 0, "handles() not found in JarvisActionExecutor");
        int end = src.indexOf("default -> false", start);
        assertTrue(end > start, "handles() switch not found in JarvisActionExecutor");
        Set<String> out = new TreeSet<>();
        Matcher m = QUOTED.matcher(src.substring(start, end));
        while (m.find()) out.add(m.group(1));
        assertTrue(out.size() > 20, "parsed too few executor actions: " + out);
        return out;
    }

    /** Every case label (aliases included) in IntentPipeline.dispatchNpc. */
    private static Set<String> npcDispatchLabels() throws IOException {
        String src = read(PIPELINE);
        int start = src.indexOf("void dispatchNpc(");
        assertTrue(start >= 0, "dispatchNpc not found in IntentPipeline");
        int end = src.indexOf("default ->", start);
        assertTrue(end > start, "dispatchNpc default branch not found");
        Set<String> out = new TreeSet<>();
        Matcher caseLine = Pattern.compile("(?m)^\\s*case\\s+(.*?)->").matcher(src.substring(start, end));
        while (caseLine.find()) {
            Matcher q = QUOTED.matcher(caseLine.group(1));
            while (q.find()) out.add(q.group(1));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> restricted() throws Exception {
        Field f = IntentPipeline.class.getDeclaredField("RESTRICTED_IN_REDUCED_MODE");
        f.setAccessible(true);
        Set<String> s = (Set<String>) f.get(null);
        assertFalse(s.isEmpty());
        return s;
    }

    /** Tool names out of a provider tool array, in that provider's wire shape. */
    private static List<String> toolNames(ActionSchema.Wire wire, JSONArray tools) {
        List<String> out = new ArrayList<>();
        switch (wire) {
            case OPENAI -> {
                // [{type:"function", function:{name, description, parameters}}]
                for (int i = 0; i < tools.length(); i++) {
                    JSONObject t = tools.getJSONObject(i);
                    assertEquals("function", t.getString("type"));
                    JSONObject fn = t.getJSONObject("function");
                    assertTrue(fn.has("parameters"), "OpenAI tool without parameters: " + fn);
                    out.add(fn.getString("name"));
                }
            }
            case ANTHROPIC -> {
                // [{name, description, input_schema}]
                for (int i = 0; i < tools.length(); i++) {
                    JSONObject t = tools.getJSONObject(i);
                    assertTrue(t.has("input_schema"), "Anthropic tool without input_schema: " + t);
                    out.add(t.getString("name"));
                }
            }
            case GEMINI -> {
                // [{functionDeclarations:[{name, description, parameters}]}]
                for (int i = 0; i < tools.length(); i++) {
                    JSONArray decls = tools.getJSONObject(i).getJSONArray("functionDeclarations");
                    for (int j = 0; j < decls.length(); j++) out.add(decls.getJSONObject(j).getString("name"));
                }
            }
        }
        return out;
    }

    @Test
    @DisplayName("every executor and NPC action has a schema; no schema names an action that doesn't exist")
    void everyAction_hasSchema_andNoPhantoms() throws Exception {
        Set<String> executor = executorActions();
        Set<String> dispatch = npcDispatchLabels();
        for (String npc : NPC_ACTIONS) {
            assertTrue(dispatch.contains(npc), "test's NPC list is stale: " + npc + " not in dispatchNpc");
        }

        Set<String> schema = ActionSchema.names();
        Set<String> required = new TreeSet<>(executor);
        required.addAll(NPC_ACTIONS);
        Set<String> missing = new TreeSet<>(required);
        missing.removeAll(schema);
        assertTrue(missing.isEmpty(), "actions with no schema: " + missing);

        Set<String> exists = new TreeSet<>(executor);
        exists.addAll(dispatch);
        exists.addAll(OPTIONAL_ACTIONS);
        Set<String> phantom = new TreeSet<>(schema);
        phantom.removeAll(exists);
        assertTrue(phantom.isEmpty(), "schemas for actions nothing executes: " + phantom);

        // all() and names() agree, names are unique, every entry is complete
        Set<String> fromAll = new LinkedHashSet<>();
        for (ActionSchema.Action a : ActionSchema.all()) {
            assertTrue(fromAll.add(a.name()), "duplicate schema: " + a.name());
            assertFalse(a.description() == null || a.description().isBlank(), a.name() + " has no description");
            assertNotNull(a.parameters(), a.name() + " has no parameter schema");
            assertEquals("object", a.parameters().getString("type"), a.name() + " parameters must be an object schema");
            assertTrue(ActionSchema.find(a.name()).isPresent());
        }
        assertEquals(schema, fromAll);
        assertTrue(ActionSchema.find("launch_nukes").isEmpty());
    }

    @Test
    @DisplayName("reduced mode leaves risky actions out of every tool array; full mode includes them")
    void reducedMode_excludesRiskyTools_fullModeIncludesThem() throws Exception {
        Set<String> restricted = restricted();
        for (String r : restricted) {
            assertTrue(ActionSchema.find(r).isPresent(), "restricted action has no schema: " + r);
            assertTrue(ActionSchema.find(r).get().risky(), r + " is restricted in reduced mode but not risky");
        }

        for (ActionSchema.Wire wire : ActionSchema.Wire.values()) {
            List<String> full = toolNames(wire, ActionSchema.tools(wire, false));
            List<String> reduced = toolNames(wire, ActionSchema.tools(wire, true));

            assertEquals(full.size(), new TreeSet<>(full).size(), wire + ": duplicate tool in full mode");
            assertEquals(new TreeSet<>(ActionSchema.names()), new TreeSet<>(full),
                    wire + ": full mode should offer every action");
            for (String r : restricted) {
                assertTrue(full.contains(r), wire + ": full mode missing " + r);
                assertFalse(reduced.contains(r), wire + ": reduced mode offers risky " + r);
            }
            for (ActionSchema.Action a : ActionSchema.all()) {
                assertEquals(!a.risky(), reduced.contains(a.name()),
                        wire + ": reduced mode should offer exactly the non-risky actions; wrong for " + a.name());
            }
            assertTrue(reduced.contains("set_weather"), wire + ": reduced mode lost a safe action");
            assertTrue(reduced.contains("follow"), wire + ": reduced mode lost a safe action");
        }
    }

    @Test
    @DisplayName("the generated legacy text list names every action (keeps the Ollama path honest)")
    void legacyText_containsEveryActionName() {
        String text = ActionSchema.legacyText();
        assertFalse(text == null || text.isBlank());
        for (String name : ActionSchema.names()) {
            assertTrue(Pattern.compile("(?<![\\w])" + Pattern.quote(name) + "(?![\\w])").matcher(text).find(),
                    "legacy text list is missing " + name);
        }
    }

    @Test
    @DisplayName("parameters are typed: weather is an enum, item amount is an integer")
    void parameters_areTyped() {
        JSONObject weather = ActionSchema.find("set_weather").orElseThrow()
                .parameters().getJSONObject("properties").getJSONObject("type");
        JSONArray values = weather.getJSONArray("enum");
        Set<String> got = new TreeSet<>();
        for (int i = 0; i < values.length(); i++) got.add(values.getString(i));
        assertEquals(new TreeSet<>(List.of("clear", "rain", "thunder")), got);

        JSONObject amount = ActionSchema.find("give_item").orElseThrow()
                .parameters().getJSONObject("properties").getJSONObject("amount");
        assertEquals("integer", amount.getString("type"));
    }
}
