package com.gadgetman.jarvis.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reads a provider's tool-calling reply (FB-06): the spoken text plus each
 * tool call, mapped to the action JSON the executors already take,
 * {@code {"action": name, "parameters": {...}}}, in call order.
 *
 * <p>Every call is checked against {@link ActionSchema}: an unknown tool, or
 * arguments that aren't JSON or don't fit the schema (a string where an integer
 * belongs, a weather type that isn't one), is rejected with a note naming the
 * tool, and the rest of the reply still goes through. Calls past the cap are
 * dropped with a note. Pure, and never throws: a body it can't read is simply
 * no speech and no actions.
 */
public final class ToolCallParser {

    /**
     * @param speech   what the model said in plain text; "" when nothing (never null)
     * @param actions  accepted calls as {@code {"action","parameters"}}, in order
     * @param rejected one note per call refused (unknown tool, bad arguments)
     * @param dropped  one note per valid call past the cap
     */
    public record Result(String speech, List<JSONObject> actions, List<String> rejected, List<String> dropped) {
        static final Result EMPTY = new Result("", List.of(), List.of(), List.of());

        public boolean isEmpty() {
            return speech.isEmpty() && actions.isEmpty() && rejected.isEmpty() && dropped.isEmpty();
        }
    }

    /** One call as the provider sent it: arguments may be an object, a JSON string or junk. */
    private record Call(String name, Object args) {}

    private ToolCallParser() { }

    public static Result parse(ActionSchema.Wire wire, String rawResponseBody, int maxActions) {
        if (wire == null || rawResponseBody == null || rawResponseBody.isBlank()) return Result.EMPTY;
        try {
            JSONObject body = new JSONObject(rawResponseBody.trim());
            StringBuilder speech = new StringBuilder();
            List<Call> calls = new ArrayList<>();
            switch (wire) {
                case OPENAI -> readOpenAi(body, speech, calls);
                case ANTHROPIC -> readAnthropic(body, speech, calls);
                case GEMINI -> readGemini(body, speech, calls);
            }
            return check(speech.toString().trim(), calls, Math.max(1, maxActions));
        } catch (Exception e) {
            return Result.EMPTY;
        }
    }

    // ==================== wire shapes ====================

    private static void readOpenAi(JSONObject body, StringBuilder speech, List<Call> calls) {
        JSONArray choices = body.optJSONArray("choices");
        JSONObject choice = choices == null ? null : choices.optJSONObject(0);
        JSONObject message = choice == null ? null : choice.optJSONObject("message");
        if (message == null) return;
        Object content = message.opt("content");
        if (content instanceof String s) {
            append(speech, s);
        } else if (content instanceof JSONArray parts) {
            // Some OpenAI-compatible servers send content as [{type:"text", text}]
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.optJSONObject(i);
                if (p != null && "text".equals(p.optString("type"))) append(speech, p.optString("text", ""));
            }
        }
        JSONArray toolCalls = message.optJSONArray("tool_calls");
        if (toolCalls == null) return;
        for (int i = 0; i < toolCalls.length(); i++) {
            JSONObject tc = toolCalls.optJSONObject(i);
            JSONObject fn = tc == null ? null : tc.optJSONObject("function");
            if (fn == null) continue;
            calls.add(new Call(fn.optString("name", ""), fn.opt("arguments")));
        }
    }

    private static void readAnthropic(JSONObject body, StringBuilder speech, List<Call> calls) {
        JSONArray content = body.optJSONArray("content");
        if (content == null) return;
        for (int i = 0; i < content.length(); i++) {
            JSONObject block = content.optJSONObject(i);
            if (block == null) continue;
            switch (block.optString("type")) {
                case "text" -> append(speech, block.optString("text", ""));
                case "tool_use" -> calls.add(new Call(block.optString("name", ""), block.opt("input")));
                default -> { }
            }
        }
    }

    private static void readGemini(JSONObject body, StringBuilder speech, List<Call> calls) {
        JSONArray candidates = body.optJSONArray("candidates");
        JSONObject cand = candidates == null ? null : candidates.optJSONObject(0);
        JSONObject content = cand == null ? null : cand.optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) return;
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            if (part == null || part.optBoolean("thought", false)) continue; // thinking summary, not speech
            if (part.has("text")) append(speech, part.optString("text", ""));
            JSONObject fc = part.optJSONObject("functionCall");
            if (fc != null) calls.add(new Call(fc.optString("name", ""), fc.opt("args")));
        }
    }

    private static void append(StringBuilder speech, String text) {
        if (text == null) return;
        String t = text.trim();
        if (t.isEmpty()) return;
        if (speech.length() > 0) speech.append(' ');
        speech.append(t);
    }

    // ==================== checking ====================

    private static Result check(String speech, List<Call> calls, int cap) {
        List<JSONObject> actions = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (Call c : calls) {
            String name = c.name() == null ? "" : c.name().trim();
            var action = ActionSchema.find(name);
            if (action.isEmpty()) {
                rejected.add("unknown tool '" + name + "'");
                continue;
            }
            JSONObject args = arguments(c.args());
            if (args == null) {
                rejected.add(name + ": arguments are not a JSON object");
                continue;
            }
            String problem = validate(args, action.get().parameters());
            if (problem != null) {
                rejected.add(name + ": " + problem);
                continue;
            }
            if (actions.size() >= cap) {
                dropped.add(name + ": over the limit of " + cap + " action" + (cap == 1 ? "" : "s") + " per reply");
                continue;
            }
            actions.add(new JSONObject().put("action", name).put("parameters", args));
        }
        return new Result(speech, Collections.unmodifiableList(actions),
                Collections.unmodifiableList(rejected), Collections.unmodifiableList(dropped));
    }

    /** The call's arguments as an object; null when they are neither an object nor a JSON-object string. */
    private static JSONObject arguments(Object raw) {
        if (raw == null || raw == JSONObject.NULL) return new JSONObject();
        if (raw instanceof JSONObject o) return new JSONObject(o.toString());
        if (raw instanceof String s) {
            if (s.isBlank()) return new JSONObject();
            try {
                return new JSONObject(s);
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    /**
     * Check {@code args} against an object schema, normalising in place (enum
     * case, whole-number doubles to int). Returns what is wrong, or null.
     * Covers the subset ActionSchema uses: type, enum, minimum/maximum,
     * required, string arrays. Unknown properties are left alone.
     */
    private static String validate(JSONObject args, JSONObject schema) {
        JSONObject props = schema.optJSONObject("properties");
        JSONArray required = schema.optJSONArray("required");
        if (required != null) {
            for (int i = 0; i < required.length(); i++) {
                String r = required.optString(i);
                if (!args.has(r) || args.isNull(r)) return "missing " + r;
            }
        }
        if (props == null) return null;
        for (String key : new ArrayList<>(args.keySet())) {
            JSONObject ps = props.optJSONObject(key);
            if (ps == null) continue;
            Object v = args.opt(key);
            if (v == null || v == JSONObject.NULL) {
                args.remove(key); // an explicit null is the same as leaving it out
                continue;
            }
            String type = ps.optString("type", "");
            switch (type) {
                case "string" -> {
                    if (!(v instanceof String s)) return key + " must be text";
                    JSONArray allowed = ps.optJSONArray("enum");
                    if (allowed != null) {
                        String match = null;
                        for (int i = 0; i < allowed.length(); i++) {
                            if (allowed.optString(i).equalsIgnoreCase(s.trim())) match = allowed.optString(i);
                        }
                        if (match == null) return key + " must be one of " + allowed.join("|").replace("\"", "");
                        args.put(key, match);
                    }
                }
                case "integer" -> {
                    Integer n = asInt(v);
                    if (n == null) return key + " must be a whole number";
                    if (ps.has("minimum") && n < ps.optLong("minimum")) return key + " must be at least " + ps.optLong("minimum");
                    if (ps.has("maximum") && n > ps.optLong("maximum")) return key + " must be at most " + ps.optLong("maximum");
                    args.put(key, n);
                }
                case "number" -> {
                    if (!(v instanceof Number)) return key + " must be a number";
                }
                case "boolean" -> {
                    if (!(v instanceof Boolean)) return key + " must be true or false";
                }
                case "array" -> {
                    if (!(v instanceof JSONArray arr)) return key + " must be a list";
                    if (ps.has("minItems") && arr.length() < ps.optInt("minItems")) return key + " is empty";
                    JSONObject items = ps.optJSONObject("items");
                    if (items != null && "string".equals(items.optString("type"))) {
                        for (int i = 0; i < arr.length(); i++) {
                            if (!(arr.opt(i) instanceof String)) return key + " must be a list of text";
                        }
                    }
                }
                case "object" -> {
                    if (!(v instanceof JSONObject)) return key + " must be an object";
                }
                default -> { }
            }
        }
        return null;
    }

    /** A JSON number with no fractional part that fits an int; null otherwise (strings included). */
    private static Integer asInt(Object v) {
        if (v instanceof Integer i) return i;
        if (v instanceof Long l) return l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE ? (int) (long) l : null;
        if (v instanceof BigInteger b) return b.bitLength() < 32 ? b.intValue() : null;
        if (v instanceof Double || v instanceof Float || v instanceof BigDecimal) {
            double d = ((Number) v).doubleValue();
            if (Double.isFinite(d) && d == Math.rint(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) return (int) d;
        }
        return null;
    }
}
