package com.gadgetman.jarvis.ai;

import com.gadgetman.jarvis.core.testing.Fixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class ProviderCooldownTest {

    private Fixture f;

    @BeforeEach
    void boot() throws IOException {
        f = new Fixture();
    }

    @AfterEach
    void stop() {
        f.close();
    }

    @Test
    @DisplayName("/jarvis reload clears a provider's cooldown")
    void reloadClearsCooldown() {
        f.core.aiSettings().setKey("claude", "sk-ant-test");
        AIConnector ai = f.core.ai();
        ai.health("claude").recordFailure("401 invalid x-api-key");
        assertTrue(ai.describe("claude").startsWith("cooldown"), ai.describe("claude"));

        ai.reloadConfig();
        assertEquals("available", ai.describe("claude"));
    }

    @Test
    @DisplayName("a cooldown's first skip is reported once, and again after the next failure")
    void firstSkipOncePerCooldown() {
        AIConnector.ProviderHealth h = new AIConnector.ProviderHealth();
        h.recordFailure("timeout");
        assertTrue(h.firstSkip());
        assertFalse(h.firstSkip());
        assertFalse(h.firstSkip());

        h.recordFailure("timeout again");
        assertTrue(h.firstSkip(), "a new cooldown is reported again");
    }
}
