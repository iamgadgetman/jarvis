package com.gadgetman.jarvis.ui;

import com.gadgetman.jarvis.core.platform.events.ItemUseEvent;
import com.gadgetman.jarvis.platform.PaperItems;
import com.gadgetman.jarvis.testing.PaperTest;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The controller bell after it is put down as a block. */
class PaperBellTest extends PaperTest {

    private final List<ItemUseEvent> rings = new ArrayList<>();

    @BeforeEach
    void listen() {
        // onEnable registers this only when Citizens is present.
        server.getPluginManager().registerEvents(new PaperBell(jarvis.getPlatform().paperEvents()), jarvis);
        jarvis.getPlatform().events().on(ItemUseEvent.class, rings::add);
    }

    @Test
    void aPlacedControllerStillWorks() {
        ring(place(PaperItems.toStack(ControllerBell.create())));
        assertEquals(1, rings.size());
        assertTrue(ControllerBell.isController(rings.get(0).item()));
        assertEquals(player.getUniqueId(), rings.get(0).who().id());
    }

    @Test
    void anOrdinaryPlacedBellIsJustABell() {
        ring(place(new ItemStack(Material.BELL)));
        assertTrue(rings.isEmpty());
    }

    private Block place(ItemStack held) {
        Block block = world.getBlockAt(5, 70, 5);
        block.setType(Material.BELL);
        server.getPluginManager().callEvent(new BlockPlaceEvent(
                block, block.getState(), block.getRelative(BlockFace.DOWN), held, player, true, EquipmentSlot.HAND));
        return block;
    }

    private void ring(Block block) {
        server.getPluginManager().callEvent(new PlayerInteractEvent(
                player, Action.RIGHT_CLICK_BLOCK, null, block, BlockFace.NORTH, EquipmentSlot.HAND));
    }
}
