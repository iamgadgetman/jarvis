package com.gadgetman.jarvis.platform;

import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.platform.Task;
import com.gadgetman.jarvis.core.world.Item;
import com.gadgetman.jarvis.testing.PaperTest;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loading, config, scheduler, block names and the owner handle. */
class PaperPlatformTest extends PaperTest {

    @Test
    void withoutCitizensThePluginLoadsButHasNoButler() {
        assertTrue(jarvis.isEnabled());
        assertEquals("Jarvis", jarvis.getName());
        assertNull(jarvis.core());
    }

    @Test
    void aConfigSectionReadsAndWritesUnderItsOwnPath() {
        Config ai = jarvis.getCoreConfig().section("ai");
        assertFalse(ai.keys().isEmpty());
        ai.set("test-key", "hello");
        assertEquals("hello", jarvis.getConfig().getString("ai.test-key"));
    }

    @Test
    void aSectionHeldAcrossAReloadSeesTheReloadedFile() {
        Config ai = jarvis.getCoreConfig().section("ai");
        ai.set("test-key", "unsaved");
        jarvis.getCoreConfig().reload();
        assertFalse(ai.contains("test-key"));
    }

    @Test
    void aRepeatingTaskStopsWhenItCancelsItself() {
        AtomicInteger runs = new AtomicInteger();
        Task task = jarvis.getScheduler().every(1, 1, t -> {
            if (runs.incrementAndGet() == 3) t.cancel();
        });
        server.getScheduler().performTicks(10);
        assertEquals(3, runs.get());
        assertTrue(task.isCancelled());
    }

    @Test
    void aDelayedTaskWaitsItsTicks() {
        AtomicInteger runs = new AtomicInteger();
        jarvis.getScheduler().later(5, runs::incrementAndGet);
        server.getScheduler().performTicks(4);
        assertEquals(0, runs.get());
        server.getScheduler().performTicks(1);
        assertEquals(1, runs.get());
    }

    @Test
    void blockNamesParseWithOrWithoutTheNamespace() {
        assertTrue(jarvis.getPlatform().blockTypes().parse("oak_stairs[facing=east]").isPresent());
        assertTrue(jarvis.getPlatform().blockTypes().parse("minecraft:stone").isPresent());
        assertTrue(jarvis.getPlatform().blockTypes().parse("not_a_block").isEmpty());
        assertTrue(jarvis.getPlatform().blockTypes().parse(" ").isEmpty());
    }

    @Test
    void givingPastAFullInventoryDropsTheRest() {
        for (int i = 0; i < player.getInventory().getSize(); i++) {
            player.getInventory().setItem(i, new ItemStack(Material.DIRT, 64));
        }
        owner(player).give(Item.of("minecraft:diamond", 3));
        assertEquals(0, carried(player, Material.DIAMOND));
        assertEquals(3, dropped(Material.DIAMOND));
    }

    @Test
    void anOwnerWhoLeftReadsAsOfflineAndIsSafeToTalkTo() {
        var gone = owner(player);
        player.disconnect();
        assertFalse(gone.isOnline());
        gone.message("still there?");
        gone.give(Item.of("minecraft:diamond"));
        assertEquals(Item.EMPTY, gone.heldItem());
    }
}
