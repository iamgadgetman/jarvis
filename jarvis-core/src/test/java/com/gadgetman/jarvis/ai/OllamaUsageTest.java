package com.gadgetman.jarvis.ai;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OllamaUsageTest {

    @Test
    void countsFromAFinishedReply() {
        JSONObject r = new JSONObject().put("done", true).put("prompt_eval_count", 812).put("eval_count", 44);
        assertEquals("in=812 out=44", AIConnector.ollamaUsage(r));
    }

    @Test
    void missingCountsGiveNull() {
        assertNull(AIConnector.ollamaUsage(new JSONObject().put("done", true)));
    }

    @Test
    void oneCountMissingIsMarked() {
        assertEquals("in=? out=7", AIConnector.ollamaUsage(new JSONObject().put("eval_count", 7)));
    }
}
