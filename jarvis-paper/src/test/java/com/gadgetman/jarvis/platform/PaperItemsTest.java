package com.gadgetman.jarvis.platform;

import com.gadgetman.jarvis.core.world.Item;
import com.gadgetman.jarvis.testing.PaperTest;
import com.gadgetman.jarvis.ui.ControllerBell;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperItemsTest extends PaperTest {

    @Test
    void everythingAboutAnItemSurvivesTheRoundTrip() {
        Item item = new Item("minecraft:diamond_sword", 1, Map.of("minecraft:sharpness", 5),
                "§6Blade", List.of("§7One", "§7Two"), "kit", true);
        assertEquals(item, PaperItems.toItem(PaperItems.toStack(item)));
    }

    @Test
    void nothingAndAirReadAsEmpty() {
        assertEquals(Item.EMPTY, PaperItems.toItem(null));
        assertEquals(Item.EMPTY, PaperItems.toItem(new ItemStack(Material.AIR)));
        assertEquals(Material.AIR, PaperItems.toStack(Item.EMPTY).getType());
    }

    @Test
    void aBellFromTheOldPluginIsStillAController() {
        ItemStack bell = new ItemStack(Material.BELL);
        bell.editMeta(m -> m.getPersistentDataContainer().set(
                new NamespacedKey("jarvis", "jarvis-controller"), PersistentDataType.BYTE, (byte) 1));
        assertTrue(ControllerBell.isController(PaperItems.toItem(bell)));
    }

    @Test
    void anOrdinaryBellHasNoMarker() {
        assertNull(PaperItems.toItem(new ItemStack(Material.BELL)).marker());
    }

    @Test
    void anUnknownMaterialIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> PaperItems.material("minecraft:not_a_thing"));
    }
}
