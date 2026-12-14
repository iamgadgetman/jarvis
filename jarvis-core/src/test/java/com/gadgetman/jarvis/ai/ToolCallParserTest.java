package com.gadgetman.jarvis.ai;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FB-06: {@link ToolCallParser} turns a provider's raw (non-streamed or fully
 * assembled) response body into speech plus the existing action JSON
 * ({@code {"action": name, "parameters": {...}}}) so ActionExecutor is unchanged.
 * Pure: no network, never throws.
 */
class ToolCallParserTest {

    // ---- raw response builders, one per provider wire shape ----

    private static JSONObject openAiCall(String id, String name, JSONObject args) {
        // OpenAI sends arguments as a JSON *string*
        return new JSONObject().put("id", id).put("type", "function")
                .put("function", new JSONObject().put("name", name).put("arguments", args.toString()));
    }

    private static String openAi(Object content, JSONObject... calls) {
        JSONArray tc = new JSONArray();
        for (JSONObject c : calls) tc.put(c);
        JSONObject message = new JSONObject().put("role", "assistant")
                .put("content", content == null ? JSONObject.NULL : content)
                .put("tool_calls", tc);
        return new JSONObject().put("choices", new JSONArray()
                .put(new JSONObject().put("index", 0).put("message", message).put("finish_reason", "tool_calls")))
                .toString();
    }

    private static JSONObject anthropicText(String text) {
        return new JSONObject().put("type", "text").put("text", text);
    }

    private static JSONObject anthropicToolUse(String id, String name, JSONObject input) {
        return new JSONObject().put("type", "tool_use").put("id", id).put("name", name).put("input", input);
    }

    private static String anthropic(JSONObject... blocks) {
        JSONArray content = new JSONArray();
        for (JSONObject b : blocks) content.put(b);
        return new JSONObject().put("id", "msg_1").put("type", "message").put("role", "assistant")
                .put("content", content).put("stop_reason", "tool_use").toString();
    }

    private static String gemini(JSONObject... parts) {
        JSONArray p = new JSONArray();
        for (JSONObject part : parts) p.put(part);
        return new JSONObject().put("candidates", new JSONArray().put(new JSONObject()
                .put("content", new JSONObject().put("role", "model").put("parts", p))
                .put("finishReason", "STOP"))).toString();
    }

    private static JSONObject args(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    private static void assertAction(JSONObject action, String name) {
        assertEquals(name, action.getString("action"));
        assertNotNull(action.optJSONObject("parameters"), name + " should carry a parameters object");
    }

    // ---- spec bullets ----

    @Test
    @DisplayName("OpenAI tool_calls with two calls -> two actions in order, int stays int")
    void openAi_twoCalls_twoActionsInOrder_intStaysInt() {
        String raw = openAi(null,
                openAiCall("call_1", "set_weather", args("type", "clear")),
                openAiCall("call_2", "give_item", args("item", "minecraft:bread", "amount", 2)));

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.OPENAI, raw, 3);

        assertEquals(2, r.actions().size());
        assertAction(r.actions().get(0), "set_weather");
        assertEquals("clear", r.actions().get(0).getJSONObject("parameters").getString("type"));
        assertAction(r.actions().get(1), "give_item");
        JSONObject p = r.actions().get(1).getJSONObject("parameters");
        assertEquals("minecraft:bread", p.getString("item"));
        assertInstanceOf(Integer.class, p.get("amount"), "amount must arrive as an int, not " + p.get("amount").getClass());
        assertEquals(2, p.getInt("amount"));

        assertEquals("", r.speech(), "null content means no speech, not \"null\"");
        assertTrue(r.rejected().isEmpty());
        assertTrue(r.dropped().isEmpty());
    }

    @Test
    @DisplayName("Anthropic tool_use block + text block -> action and speech both captured")
    void anthropic_toolUsePlusText_actionAndSpeechCaptured() {
        String raw = anthropic(
                anthropicText("Clearing the skies, sir."),
                anthropicToolUse("toolu_1", "set_weather", args("type", "clear")));

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.ANTHROPIC, raw, 3);

        assertEquals("Clearing the skies, sir.", r.speech());
        assertEquals(1, r.actions().size());
        assertAction(r.actions().get(0), "set_weather");
        assertEquals("clear", r.actions().get(0).getJSONObject("parameters").getString("type"));
        assertTrue(r.rejected().isEmpty());
    }

    @Test
    @DisplayName("Gemini functionCall -> action")
    void gemini_functionCall_action() {
        String raw = gemini(new JSONObject().put("functionCall",
                new JSONObject().put("name", "set_weather").put("args", args("type", "rain"))));

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.GEMINI, raw, 3);

        assertEquals(1, r.actions().size());
        assertAction(r.actions().get(0), "set_weather");
        assertEquals("rain", r.actions().get(0).getJSONObject("parameters").getString("type"));
        assertTrue(r.rejected().isEmpty());
    }

    @Test
    @DisplayName("four calls with cap 3 -> first three kept in order, the fourth dropped with a note")
    void fourCalls_cap3_threeKept_oneDroppedWithNote() {
        String raw = openAi("On it.",
                openAiCall("c1", "set_weather", args("type", "clear")),
                openAiCall("c2", "set_time", args("value", "day")),
                openAiCall("c3", "dance", new JSONObject()),
                openAiCall("c4", "follow", new JSONObject()));

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.OPENAI, raw, 3);

        assertEquals(List.of("set_weather", "set_time", "dance"),
                r.actions().stream().map(a -> a.getString("action")).toList());
        assertEquals(1, r.dropped().size(), "the over-cap call must be reported for the log");
        assertTrue(r.dropped().get(0).contains("follow"), "drop note should name the tool: " + r.dropped());
        assertTrue(r.rejected().isEmpty());
        assertEquals("On it.", r.speech());
    }

    @Test
    @DisplayName("bad args (string where int expected) -> that action rejected, speech preserved")
    void badArgs_actionRejected_speechPreserved() {
        String raw = anthropic(
                anthropicText("Bread, coming up."),
                anthropicToolUse("toolu_1", "give_item", args("item", "minecraft:bread", "amount", "lots")),
                anthropicToolUse("toolu_2", "set_weather", args("type", "clear")));

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.ANTHROPIC, raw, 3);

        assertEquals("Bread, coming up.", r.speech());
        assertEquals(List.of("set_weather"), r.actions().stream().map(a -> a.getString("action")).toList(),
                "only the invalid call is rejected; the valid one still runs");
        assertEquals(1, r.rejected().size());
        assertTrue(r.rejected().get(0).contains("give_item"), "reject note should name the tool: " + r.rejected());
    }

    // ---- from the spec's Implementation section ("never throw") ----

    @Test
    @DisplayName("unknown tool name -> rejected with a note, never thrown")
    void unknownToolName_rejectedNotThrown() {
        String raw = openAi("Hmm.", openAiCall("c1", "launch_nukes", args("target", "spawn")));

        ToolCallParser.Result r = assertDoesNotThrow(() -> ToolCallParser.parse(ActionSchema.Wire.OPENAI, raw, 3));

        assertTrue(r.actions().isEmpty());
        assertEquals(1, r.rejected().size());
        assertTrue(r.rejected().get(0).contains("launch_nukes"));
        assertEquals("Hmm.", r.speech());
    }

    @Test
    @DisplayName("malformed bodies and unparseable arguments never throw")
    void malformedInput_neverThrows() {
        for (ActionSchema.Wire wire : ActionSchema.Wire.values()) {
            for (String raw : new String[]{null, "", "not json", "{}", "[]", "{\"choices\":[]}"}) {
                ToolCallParser.Result r = assertDoesNotThrow(() -> ToolCallParser.parse(wire, raw, 3),
                        wire + " threw on " + raw);
                assertNotNull(r);
                assertNotNull(r.speech());
                assertTrue(r.actions().isEmpty(), wire + " invented an action from " + raw);
            }
        }

        // OpenAI arguments string that isn't JSON -> that call rejected
        JSONObject broken = new JSONObject().put("id", "c1").put("type", "function")
                .put("function", new JSONObject().put("name", "give_item").put("arguments", "{\"amount\":"));
        ToolCallParser.Result r = assertDoesNotThrow(
                () -> ToolCallParser.parse(ActionSchema.Wire.OPENAI, openAi(null, broken), 3));
        assertTrue(r.actions().isEmpty());
        assertEquals(1, r.rejected().size());
    }

    // ---- in-game step 5: no action -> plain speech ----

    @Test
    @DisplayName("a reply with no tool call is plain speech and no actions")
    void plainSpeech_noToolCall() {
        String rawOpenAi = new JSONObject().put("choices", new JSONArray().put(new JSONObject()
                .put("message", new JSONObject().put("role", "assistant").put("content", "Splendid, sir."))
                .put("finish_reason", "stop"))).toString();
        String rawClaude = anthropic(anthropicText("Splendid, sir."));
        String rawGemini = gemini(new JSONObject().put("text", "Splendid, sir."));

        for (var c : List.of(
                new Object[]{ActionSchema.Wire.OPENAI, rawOpenAi},
                new Object[]{ActionSchema.Wire.ANTHROPIC, rawClaude},
                new Object[]{ActionSchema.Wire.GEMINI, rawGemini})) {
            ToolCallParser.Result r = ToolCallParser.parse((ActionSchema.Wire) c[0], (String) c[1], 3);
            assertEquals("Splendid, sir.", r.speech(), c[0] + " lost the speech");
            assertTrue(r.actions().isEmpty(), c[0] + " invented an action");
            assertTrue(r.rejected().isEmpty());
            assertTrue(r.dropped().isEmpty());
        }
    }
}
