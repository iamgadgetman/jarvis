package com.gadgetman.jarvis.intent;

import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.Fixture;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FB-06 end to end: a fake OpenAI-style endpoint answers with tool calls; the
 * pipeline runs every accepted call in order through the unchanged executor.
 */
class ToolCallingPipelineTest {

    private Fixture f;
    private HttpServer server;
    private final List<JSONObject> requests = new ArrayList<>();

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
        if (f != null) f.close();
    }

    private static final String OLLAMA_AI = """
            ai:
              provider: ollama
              ollama:
                endpoint: http://127.0.0.1:1
                model: test
              light-timeout-seconds: 1
            """;

    private Fixture withOpenAi(String body, String extraAiConfig) throws IOException {
        return withOpenAi(body, extraAiConfig, "  streaming:\n    enabled: false\n");
    }

    /** A fake chat-completions endpoint that always answers {@code body}. */
    private Fixture withOpenAi(String body, String extraAiConfig, String streamingConfig) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", ex -> {
            requests.add(new JSONObject(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = ex.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions";
        String cfg = Fixture.DEFAULT_CONFIG.replace(OLLAMA_AI, """
                ai:
                  provider: openai
                  openai:
                    api-key: test-key
                    endpoint: %s
                    model: test
                  light-timeout-seconds: 5
                %s%s""".formatted(endpoint, streamingConfig, extraAiConfig));
        assertTrue(cfg.contains("provider: openai"), "fixture config layout changed");
        return new Fixture(cfg);
    }

    private static JSONObject call(String name, JSONObject args) {
        return new JSONObject().put("id", "c-" + name).put("type", "function")
                .put("function", new JSONObject().put("name", name).put("arguments", args.toString()));
    }

    private static String reply(Object content, JSONObject... calls) {
        JSONObject message = new JSONObject().put("role", "assistant")
                .put("content", content == null ? JSONObject.NULL : content);
        if (calls.length > 0) message.put("tool_calls", new JSONArray(List.of(calls)));
        return new JSONObject().put("choices", new JSONArray()
                .put(new JSONObject().put("index", 0).put("message", message))).toString();
    }

    private static List<String> jarvisLines(FakeOwner p) {
        List<String> out = new ArrayList<>();
        for (String m : p.messages) {
            String plain = m.replaceAll("§.", "");
            if (plain.startsWith("Jarvis: ")) out.add(plain.substring(8));
        }
        return out;
    }

    @Test
    @DisplayName("two tool calls in one reply: both run, in order, after one spoken reply")
    void twoCalls_runInOrder() throws IOException {
        f = withOpenAi(reply("Clear skies and bread, sir.",
                call("set_weather", new JSONObject().put("type", "clear")),
                call("give_item", new JSONObject().put("item", "minecraft:bread").put("amount", 1))), "");
        f.actions.alsoHandles.add("set_weather");
        f.actions.alsoHandles.add("give_item");
        FakeOwner p = f.player("alice");
        p.permissions.add("jarvis.admin");

        f.core.intents().submit(p, "set the weather to clear and give me a bread", IntentPipeline.Source.CONSOLE);

        assertEquals(List.of("set_weather", "give_item"), f.actions.executed, p.messages.toString());
        assertEquals(1, f.actions.executedParams.get(1).get("amount"));
        assertEquals(List.of("Clear skies and bread, sir."), jarvisLines(p));

        JSONObject req = requests.get(0);
        assertTrue(req.has("tools"), "tools attached for openai");
        String system = req.getJSONArray("messages").getJSONObject(0).getString("content");
        assertFalse(system.contains("NPC ACTIONS"), "the text action list is left out on the tool path");
    }

    @Test
    @DisplayName("an unknown tool alone: Jarvis says he didn't quite catch that, nothing runs")
    void unknownTool_misheard() throws IOException {
        f = withOpenAi(reply(null, call("launch_nukes", new JSONObject())), "");
        FakeOwner p = f.player("alice");
        p.permissions.add("jarvis.admin");

        f.core.intents().submit(p, "do the thing", IntentPipeline.Source.CONSOLE);

        assertTrue(f.actions.executed.isEmpty());
        assertEquals(List.of(IntentPipeline.MISHEARD.substring("Jarvis: ".length())), jarvisLines(p));
    }

    @Test
    @DisplayName("first tool open, second refused: the model's reply is not said, the refusal is")
    void followUp_refused_noModelSpeech() throws IOException {
        f = withOpenAi(reply("Following, sir, and here are your diamonds.",
                call("follow", new JSONObject()),
                call("give_item", new JSONObject().put("item", "minecraft:diamond").put("amount", 5))), "");
        f.actions.alsoHandles.add("give_item");
        FakeOwner p = f.summoned("alice"); // not an admin

        f.core.intents().submit(p, "follow me and give me 5 diamonds", IntentPipeline.Source.CONSOLE);

        assertTrue(f.actions.executed.isEmpty(), "give_item must not run for a non-admin");
        List<String> lines = jarvisLines(p);
        assertTrue(lines.stream().noneMatch(l -> l.contains("here are your diamonds")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("needs an administrator")), p.messages.toString());
        assertEquals(1, f.core.butlers().getActiveTaskCount(), "the open action still runs");
    }

    @Test
    @DisplayName("first tool open, second refused, streamed: no model speech reaches the player either")
    void followUp_refused_streamed_noModelSpeech() throws IOException {
        // Same reply, sent as an OpenAI SSE stream: text first, then both tool calls.
        StringBuilder sse = new StringBuilder();
        for (String piece : List.of("Following, sir. ", "Here are your diamonds.")) {
            sse.append("data: ").append(new JSONObject().put("choices", new JSONArray().put(new JSONObject()
                    .put("delta", new JSONObject().put("content", piece))))).append("\n\n");
        }
        String[][] calls = {{"follow", "{}"}, {"give_item", "{\"item\":\"minecraft:diamond\",\"amount\":5}"}};
        for (int i = 0; i < calls.length; i++) {
            JSONObject tc = new JSONObject().put("index", i).put("id", "c" + i).put("type", "function")
                    .put("function", new JSONObject().put("name", calls[i][0]).put("arguments", calls[i][1]));
            sse.append("data: ").append(new JSONObject().put("choices", new JSONArray().put(new JSONObject()
                    .put("delta", new JSONObject().put("tool_calls", new JSONArray().put(tc)))))).append("\n\n");
        }
        sse.append("data: [DONE]\n\n");
        f = withOpenAi(sse.toString(), "", "  streaming:\n    min-interval-ms: 0\n");
        f.actions.alsoHandles.add("give_item");
        FakeOwner p = f.summoned("alice");

        f.core.intents().submit(p, "follow me and give me 5 diamonds", IntentPipeline.Source.CHAT);

        assertTrue(requests.get(0).optBoolean("stream", false), "the request was streamed");
        assertTrue(f.actions.executed.isEmpty());
        List<String> lines = jarvisLines(p);
        assertTrue(lines.stream().noneMatch(l -> l.contains("Following, sir") || l.contains("diamonds.")),
                lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.contains("needs an administrator")), p.messages.toString());
    }

    @Test
    @DisplayName("two confirm-gated actions in one reply: only the first is queued, the second is asked for again")
    void twoDangerous_onlyFirstQueued() throws IOException {
        f = withOpenAi(reply("Both at once, sir.",
                call("console_command", new JSONObject().put("command", "time set day")),
                call("console_command", new JSONObject().put("command", "weather clear"))), "");
        f.actions.alsoHandles.add("console_command");
        f.actions.alsoDangerous.add("console_command");
        FakeOwner p = f.player("alice");
        p.permissions.add("jarvis.admin");

        f.core.intents().submit(p, "make it day and clear the weather with commands", IntentPipeline.Source.CONSOLE);

        assertEquals("console_command", f.core.confirmations().getPendingAction(p.id()));
        assertEquals("time set day", f.core.confirmations().getPendingParameters(p.id()).getString("command"),
                "the pending action is the first one, the one the first [Confirm] describes");
        assertEquals(1, p.messages.stream().filter(m -> m.contains("[Confirm]")).count(), p.messages.toString());
        assertTrue(jarvisLines(p).stream().anyMatch(l -> l.contains("One thing at a time")), p.messages.toString());
        assertTrue(f.actions.executed.isEmpty(), "nothing runs before confirmation");
    }

    @Test
    @DisplayName("a skipped confirm-gated follow-up doesn't use up the [Confirm] slot: a later one is queued")
    void skippedDangerousFollowUp_doesNotTakeSlot() throws IOException {
        f = withOpenAi(reply("Very good, sir.",
                call("dance", new JSONObject()),
                // unasked announcement (nothing in the request asks to announce): skipped
                call("broadcast", new JSONObject().put("message", "Day is here")),
                call("console_command", new JSONObject().put("command", "time set day"))), "");
        f.actions.alsoHandles.add("broadcast");
        f.actions.alsoDangerous.add("broadcast");
        f.actions.alsoHandles.add("console_command");
        f.actions.alsoDangerous.add("console_command");
        FakeOwner p = f.summoned("alice");
        p.permissions.add("jarvis.admin");

        f.core.intents().submit(p, "dance and make it day with a command", IntentPipeline.Source.CONSOLE);

        assertEquals("console_command", f.core.confirmations().getPendingAction(p.id()), p.messages.toString());
        assertEquals("time set day", f.core.confirmations().getPendingParameters(p.id()).getString("command"));
        assertEquals(1, p.messages.stream().filter(m -> m.contains("[Confirm]")).count(), p.messages.toString());
        assertTrue(jarvisLines(p).stream().noneMatch(l -> l.contains("One thing at a time")), p.messages.toString());
        assertTrue(f.actions.executed.isEmpty());
    }

    @Test
    @DisplayName("a Jarvis Cloud (gc_) key on the claude provider sends no tools: the Worker would strip them")
    void jarvisCloud_noTools() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String text = "{\"action\":\"chat\",\"parameters\":{},\"response\":\"Splendid, sir.\"}";
        String body = new JSONObject().put("type", "message").put("role", "assistant")
                .put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", text)))
                .put("usage", new JSONObject().put("input_tokens", 1).put("output_tokens", 1)).toString();
        server.createContext("/v1/messages", ex -> {
            requests.add(new JSONObject(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = ex.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/messages";
        f = new Fixture(Fixture.DEFAULT_CONFIG.replace(OLLAMA_AI, """
                ai:
                  provider: claude
                  claude:
                    api-key: gc_test
                    endpoint: %s
                    model: test
                  light-timeout-seconds: 5
                """.formatted(endpoint)));
        FakeOwner p = f.player("alice");

        f.core.intents().submit(p, "how are you?", IntentPipeline.Source.CONSOLE);

        assertEquals(1, requests.size());
        assertFalse(requests.get(0).has("tools"), "no tools for a gc_ key");
        assertTrue(requests.get(0).getString("system").contains("NPC ACTIONS"), "text action list instead");
        assertEquals(List.of("Splendid, sir."), jarvisLines(p));
    }

    @Test
    @DisplayName("ai.tools.enabled false: no tools sent, the text action list is in the prompt")
    void disabled_usesTextPath() throws IOException {
        f = withOpenAi(reply("{\"action\":\"chat\",\"parameters\":{},\"response\":\"Splendid, sir.\"}"),
                "  tools:\n    enabled: false\n");
        FakeOwner p = f.player("alice");

        f.core.intents().submit(p, "how are you?", IntentPipeline.Source.CONSOLE);

        JSONObject req = requests.get(0);
        assertFalse(req.has("tools"));
        assertTrue(req.getJSONArray("messages").getJSONObject(0).getString("content").contains("NPC ACTIONS"));
        assertEquals(List.of("Splendid, sir."), jarvisLines(p));
    }

    @Test
    @DisplayName("a provider left out of ai.tools.providers stays on the text path")
    void providerNotListed_usesTextPath() throws IOException {
        f = withOpenAi(reply("{\"action\":\"chat\",\"parameters\":{},\"response\":\"Splendid, sir.\"}"),
                "  tools:\n    providers: [claude, gemini]\n");
        FakeOwner p = f.player("alice");

        f.core.intents().submit(p, "how are you?", IntentPipeline.Source.CONSOLE);

        assertFalse(requests.get(0).has("tools"));
        assertEquals(List.of("Splendid, sir."), jarvisLines(p));
    }

    @Test
    @DisplayName("plain speech, no tool call: Jarvis just answers")
    void plainSpeech() throws IOException {
        f = withOpenAi(reply("Splendid, sir."), "");
        FakeOwner p = f.player("alice");

        f.core.intents().submit(p, "how are you?", IntentPipeline.Source.CONSOLE);

        assertEquals(List.of("Splendid, sir."), jarvisLines(p));
        assertTrue(f.actions.executed.isEmpty());
    }
}
