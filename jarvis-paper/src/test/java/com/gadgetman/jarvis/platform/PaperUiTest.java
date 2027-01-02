package com.gadgetman.jarvis.platform;

import com.gadgetman.jarvis.core.ui.Menu;
import com.gadgetman.jarvis.core.ui.MenuClick;
import com.gadgetman.jarvis.core.ui.MenuItem;
import com.gadgetman.jarvis.core.world.Item;
import com.gadgetman.jarvis.testing.PaperTest;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.simulate.entity.PlayerSimulation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Core's menus, drawn in a chest and clicked. */
class PaperUiTest extends PaperTest {

    private final List<MenuClick> clicks = new ArrayList<>();

    private Menu menu() {
        return new Menu("§6Test", 1, Map.of(
                2, new MenuItem(Item.of("minecraft:diamond"), clicks::add),
                4, MenuItem.label(Item.of("minecraft:paper"))), Item.of("minecraft:gray_stained_glass_pane"));
    }

    private Inventory open() {
        jarvis.getPlatform().ui().open(owner(player), menu());
        return player.getOpenInventory().getTopInventory();
    }

    @Test
    void itemsAndFillerAreDrawnInTheirSlots() {
        Inventory top = open();
        assertEquals(9, top.getSize());
        assertEquals(Material.DIAMOND, top.getItem(2).getType());
        assertEquals(Material.PAPER, top.getItem(4).getType());
        assertEquals(Material.GRAY_STAINED_GLASS_PANE, top.getItem(0).getType());
    }

    @Test
    void clickingAButtonRunsItAndTakesNothing() {
        open();
        assertTrue(new PlayerSimulation(player).simulateInventoryClick(2).isCancelled());
        assertEquals(1, clicks.size());
        assertEquals(player.getUniqueId(), clicks.get(0).viewer().id());
        assertTrue(clicks.get(0).left());
    }

    @Test
    void labelsFillerAndThePlayersOwnRowsAreInertButLocked() {
        open();
        for (int slot : new int[] {4, 0, 20}) {
            assertTrue(new PlayerSimulation(player).simulateInventoryClick(slot).isCancelled(), "slot " + slot);
        }
        assertTrue(clicks.isEmpty());
    }

    @Test
    void anotherPluginsChestIsLeftAlone() {
        player.openInventory(Bukkit.createInventory(null, 9));
        assertFalse(new PlayerSimulation(player).simulateInventoryClick(2).isCancelled());
        assertTrue(clicks.isEmpty());
    }

    /** ChestSort Plus sorts any chest as it opens; the icons must go back where their clicks are. */
    @Test
    void aSortingPluginCannotMoveTheIcons() {
        server.getPluginManager().registerEvents(new Sorter(), jarvis);
        Inventory top = open();
        assertEquals(Material.DIAMOND, top.getItem(2).getType());
        assertEquals(Material.GRAY_STAINED_GLASS_PANE, top.getItem(0).getType());
    }

    public static final class Sorter implements Listener {
        @EventHandler(priority = EventPriority.HIGHEST)
        public void onOpen(InventoryOpenEvent e) {
            var swap = e.getInventory().getItem(0);
            e.getInventory().setItem(0, e.getInventory().getItem(2));
            e.getInventory().setItem(2, swap);
        }
    }
}
