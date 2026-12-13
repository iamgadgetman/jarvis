package com.gadgetman.jarvis.ai;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** FB-06: streamed tool-calling replies. Speech streams; tool calls are collected for the end. */
class StreamAssemblerToolModeTest {

    private static final class Rec implements StreamAssembler.Sink {
        final List<String> said = new ArrayList<>();
        final Set<String> ok;
        final boolean early;
        Rec(boolean early, String... ok) { this.early = early; this.ok = Set.of(ok); }
        @Override public boolean accepts(String actionType) { return ok.contains(actionType); }
        @Override public boolean acceptsBeforeAction() { return early; }
        @Override public void sentence(String text) { said.add(text); }
    }

    private static StreamAssembler asm(StreamAssembler.Wire wire, Rec rec) {
        return new StreamAssembler(wire, rec, 0, () -> 0L, true);
    }

    private static String sse(JSONObject o) { return "data: " + o; }

    // ---- Anthropic ----

    private static List<String> anthropicTextThenTool() {
        List<String> l = new ArrayList<>();
        l.add(sse(new JSONObject().put("type", "message_start").put("message",
                new JSONObject().put("usage", new JSONObject().put("input_tokens", 10)))));
        l.add(sse(new JSONObject().put("type", "content_block_start").put("index", 0)
                .put("content_block", new JSONObject().put("type", "text").put("text", ""))));
        for (String piece : List.of("Bread, ", "coming up. ", "Do enjoy it.")) {
            l.add(sse(new JSONObject().put("type", "content_block_delta").put("index", 0)
                    .put("delta", new JSONObject().put("type", "text_delta").put("text", piece))));
        }
        l.add(sse(new JSONObject().put("type", "content_block_stop").put("index", 0)));
        l.add(sse(new JSONObject().put("type", "content_block_start").put("index", 1)
                .put("content_block", new JSONObject().put("type", "tool_use").put("id", "t1")
                        .put("name", "give_item").put("input", new JSONObject()))));
        for (String piece : List.of("{\"item\":\"minecraft:", "bread\",\"amo", "unt\":2}")) {
            l.add(sse(new JSONObject().put("type", "content_block_delta").put("index", 1)
                    .put("delta", new JSONObject().put("type", "input_json_delta").put("partial_json", piece))));
        }
        l.add(sse(new JSONObject().put("type", "content_block_stop").put("index", 1)));
        l.add(sse(new JSONObject().put("type", "message_stop")));
        return l;
    }

    @Test
    @DisplayName("Anthropic: text streams as sentences, the tool_use input is assembled and typed")
    void anthropic_textStreams_toolCollected() {
        Rec rec = new Rec(true, "chat", "give_item");
        StreamAssembler a = asm(StreamAssembler.Wire.ANTHROPIC_SSE, rec);
        for (String line : anthropicTextThenTool()) a.line(line);
        assertTrue(a.done());
        a.finish();
        assertEquals(List.of("Bread, coming up.", "Do enjoy it."), rec.said);
        assertTrue(a.responseComplete());

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.ANTHROPIC, a.assembledBody(), 3);
        assertEquals("Bread, coming up. Do enjoy it.", r.speech());
        assertEquals(1, r.actions().size());
        assertEquals("give_item", r.actions().get(0).getString("action"));
        assertEquals(2, r.actions().get(0).getJSONObject("parameters").get("amount"));
    }

    @Test
    @DisplayName("speech before the call is held for a player who may be refused, and dropped if the call is refused")
    void heldSpeech_droppedWhenToolRefused() {
        Rec rec = new Rec(false, "chat"); // give_item not accepted
        StreamAssembler a = asm(StreamAssembler.Wire.ANTHROPIC_SSE, rec);
        for (String line : anthropicTextThenTool()) a.line(line);
        a.finish();
        assertTrue(rec.said.isEmpty(), "nothing said before the refusal: " + rec.said);
        assertEquals(1, ToolCallParser.parse(ActionSchema.Wire.ANTHROPIC, a.assembledBody(), 3).actions().size());
    }

    @Test
    @DisplayName("held speech is released when the call it belongs to may be streamed")
    void heldSpeech_releasedWhenToolAccepted() {
        Rec rec = new Rec(false, "give_item");
        StreamAssembler a = asm(StreamAssembler.Wire.ANTHROPIC_SSE, rec);
        for (String line : anthropicTextThenTool()) a.line(line);
        a.finish();
        assertEquals(List.of("Bread, coming up.", "Do enjoy it."), rec.said);
    }

    @Test
    @DisplayName("held speech with no tool call is left for the pipeline to say whole")
    void heldSpeech_noTool_notStreamed() {
        Rec rec = new Rec(false, "chat");
        StreamAssembler a = asm(StreamAssembler.Wire.ANTHROPIC_SSE, rec);
        a.line(sse(new JSONObject().put("type", "content_block_delta").put("index", 0)
                .put("delta", new JSONObject().put("type", "text_delta").put("text", "Splendid, sir. Truly."))));
        a.line(sse(new JSONObject().put("type", "message_stop")));
        assertEquals("Splendid, sir. Truly.", a.finish());
        assertTrue(rec.said.isEmpty());
        assertEquals("Splendid, sir. Truly.",
                ToolCallParser.parse(ActionSchema.Wire.ANTHROPIC, a.assembledBody(), 3).speech());
    }

    @Test
    @DisplayName("held speech: first tool open, second refused -> nothing said, both calls collected")
    void heldSpeech_secondToolRefused_nothingSaid() {
        Rec rec = new Rec(false, "follow"); // give_item not accepted
        StreamAssembler a = asm(StreamAssembler.Wire.OPENAI_SSE, rec);
        a.line(openAiDelta(new JSONObject().put("content", "Following, sir. Here are your diamonds. ")));
        a.line(openAiDelta(toolDelta(0, "follow", "{}")));
        a.line(openAiDelta(toolDelta(1, "give_item", "{\"item\":\"minecraft:diamond\",\"amount\":5}")));
        a.line("data: [DONE]");
        a.finish();
        assertTrue(rec.said.isEmpty(), "nothing said for a reply with a refused action: " + rec.said);
        assertEquals(2, ToolCallParser.parse(ActionSchema.Wire.OPENAI, a.assembledBody(), 3).actions().size());
    }

    @Test
    @DisplayName("held speech: a tool before the text doesn't release it; a later refused tool still blocks it")
    void heldSpeech_toolFirst_stillHeld() {
        Rec rec = new Rec(false, "follow");
        StreamAssembler a = asm(StreamAssembler.Wire.OPENAI_SSE, rec);
        a.line(openAiDelta(toolDelta(0, "follow", "{}")));
        a.line(openAiDelta(new JSONObject().put("content", "Following. And diamonds. ")));
        a.line(openAiDelta(toolDelta(1, "give_item", "{\"item\":\"minecraft:diamond\"}")));
        a.line("data: [DONE]");
        a.finish();
        assertTrue(rec.said.isEmpty(), rec.said.toString());
    }

    @Test
    @DisplayName("held speech is not released from a stream that broke before its end marker")
    void heldSpeech_brokenStream_notReleased() {
        Rec rec = new Rec(false, "follow", "give_item");
        StreamAssembler a = asm(StreamAssembler.Wire.OPENAI_SSE, rec);
        a.line(openAiDelta(new JSONObject().put("content", "Following, sir. ")));
        a.line(openAiDelta(toolDelta(0, "follow", "{}")));
        assertFalse(a.done());
        a.finish();
        assertTrue(rec.said.isEmpty(), rec.said.toString());
    }

    @Test
    @DisplayName("held speech with an unknown tool name is not released early: the pipeline says it misheard")
    void heldSpeech_unknownTool_notReleased() {
        Rec rec = new Rec(false, "follow", "launch_nukes"); // the sink would even accept the bogus name
        StreamAssembler a = asm(StreamAssembler.Wire.OPENAI_SSE, rec);
        a.line(openAiDelta(new JSONObject().put("content", "Following, sir. Nukes away. ")));
        a.line(openAiDelta(toolDelta(0, "follow", "{}")));
        a.line(openAiDelta(toolDelta(1, "launch_nukes", "{}")));
        a.line("data: [DONE]");
        a.finish();
        assertTrue(rec.said.isEmpty(), rec.said.toString());
    }

    @Test
    @DisplayName("held speech with schema-invalid arguments is not released early either")
    void heldSpeech_badArgs_notReleased() {
        Rec rec = new Rec(false, "give_item");
        StreamAssembler a = asm(StreamAssembler.Wire.OPENAI_SSE, rec);
        a.line(openAiDelta(new JSONObject().put("content", "Bread, sir. ")));
        a.line(openAiDelta(toolDelta(0, "give_item", "{\"item\":\"minecraft:bread\",\"amount\":\"lots\"}")));
        a.line("data: [DONE]");
        a.finish();
        assertTrue(rec.said.isEmpty(), rec.said.toString());
    }

    // ---- OpenAI ----

    private static String openAiDelta(JSONObject delta) {
        return sse(new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("index", 0).put("delta", delta))));
    }

    private static JSONObject toolDelta(int index, String name, String args) {
        JSONObject fn = new JSONObject().put("arguments", args);
        if (name != null) fn.put("name", name);
        JSONObject tc = new JSONObject().put("index", index).put("function", fn);
        if (name != null) tc.put("id", "call_" + index).put("type", "function");
        return new JSONObject().put("tool_calls", new JSONArray().put(tc));
    }

    @Test
    @DisplayName("OpenAI: two tool calls with arguments split across chunks, no text -> two actions in order")
    void openAi_twoCallsSplitArgs() {
        Rec rec = new Rec(true, "chat", "set_weather");
        StreamAssembler a = asm(StreamAssembler.Wire.OPENAI_SSE, rec);
        a.line(openAiDelta(new JSONObject().put("role", "assistant").put("content", JSONObject.NULL)));
        a.line(openAiDelta(toolDelta(0, "set_weather", "")));
        a.line(openAiDelta(toolDelta(0, null, "{\"type\":")));
        a.line(openAiDelta(toolDelta(0, null, "\"clear\"}")));
        a.line(openAiDelta(toolDelta(1, "give_item", "{\"item\":\"minecraft:bread\",")));
        a.line(openAiDelta(toolDelta(1, null, "\"amount\":1}")));
        a.line("data: [DONE]");
        assertTrue(a.done());
        assertEquals("", a.finish());
        assertTrue(a.hasContent(), "a tools-only reply is not empty");
        assertTrue(rec.said.isEmpty());

        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.OPENAI, a.assembledBody(), 3);
        assertEquals(List.of("set_weather", "give_item"), r.actions().stream().map(x -> x.getString("action")).toList());
        assertEquals("", r.speech());
        assertTrue(r.rejected().isEmpty(), r.rejected().toString());
    }

    // ---- Gemini ----

    @Test
    @DisplayName("Gemini: a functionCall part is collected; the text part streams")
    void gemini_functionCall() {
        Rec rec = new Rec(true, "chat", "set_weather");
        StreamAssembler a = asm(StreamAssembler.Wire.GEMINI_SSE, rec);
        a.line(sse(new JSONObject().put("candidates", new JSONArray().put(new JSONObject().put("content",
                new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", "Rain it is. "))))))));
        JSONObject call = new JSONObject().put("functionCall",
                new JSONObject().put("name", "set_weather").put("args", new JSONObject().put("type", "rain")));
        JSONObject cand = new JSONObject()
                .put("content", new JSONObject().put("parts", new JSONArray().put(call)))
                .put("finishReason", "STOP");
        a.line(sse(new JSONObject().put("candidates", new JSONArray().put(cand))));
        assertTrue(a.done());
        a.finish();
        assertEquals(List.of("Rain it is."), rec.said);
        ToolCallParser.Result r = ToolCallParser.parse(ActionSchema.Wire.GEMINI, a.assembledBody(), 3);
        assertEquals(1, r.actions().size());
        assertEquals("rain", r.actions().get(0).getJSONObject("parameters").getString("type"));
    }

    @Test
    @DisplayName("JSON mode is unchanged: without the tool flag, tool deltas are ignored and the reply JSON is read")
    void jsonModeUnchanged() {
        Rec rec = new Rec(true, "chat");
        StreamAssembler a = new StreamAssembler(StreamAssembler.Wire.OPENAI_SSE, rec, 0, () -> 0L);
        a.line(openAiDelta(new JSONObject().put("content", "{\"action\":\"chat\",\"response\":\"Hello there. Yes.\"}")));
        a.line("data: [DONE]");
        a.finish();
        assertEquals(List.of("Hello there.", "Yes."), rec.said);
        assertFalse(a.toolMode());
    }
}
