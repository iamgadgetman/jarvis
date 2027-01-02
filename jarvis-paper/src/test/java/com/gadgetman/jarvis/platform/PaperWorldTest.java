package com.gadgetman.jarvis.platform;

import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.testing.PaperTest;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Furnace;
import org.bukkit.block.Sign;
import org.bukkit.block.TileState;
import org.bukkit.block.sign.Side;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which blocks a build must go around: {@link PaperWorld#holdsData}. */
class PaperWorldTest extends PaperTest {

    private static final BlockPos AT = new BlockPos(1, 70, 1);
    private World bukkit;
    private PaperWorld world;

    @BeforeEach
    void world() {
        bukkit = server.addSimpleWorld("build");
        world = new PaperWorld(bukkit);
    }

    private org.bukkit.block.Block put(Material m) {
        org.bukkit.block.Block b = bukkit.getBlockAt(AT.x(), AT.y(), AT.z());
        b.setType(m);
        return b;
    }

    @Test
    void plainBlocksHoldNothing() {
        put(Material.STONE);
        assertFalse(world.holdsData(AT));
        put(Material.AIR);
        assertFalse(world.holdsData(AT));
    }

    /** A furnace, because MockBukkit has no loot tables and a chest is asked for its one first. */
    @Test
    void aContainerHoldsDataOnceSomethingIsInIt() {
        Furnace furnace = (Furnace) put(Material.FURNACE).getState();
        assertFalse(world.holdsData(AT));
        furnace.getSnapshotInventory().setSmelting(new ItemStack(Material.IRON_ORE));
        furnace.update();
        assertTrue(world.holdsData(AT));
    }

    @Test
    void aSignHoldsDataOnceEitherSideIsWritten() {
        Sign sign = (Sign) put(Material.OAK_SIGN).getState();
        assertFalse(world.holdsData(AT));
        sign.getSide(Side.BACK).line(2, Component.text("keep out"));
        sign.update();
        assertTrue(world.holdsData(AT));
    }

    @Test
    void anotherPluginsDataCounts() {
        TileState chest = (TileState) put(Material.CHEST).getState();
        chest.getPersistentDataContainer().set(new NamespacedKey("shop", "owner"), PersistentDataType.STRING, "bob");
        chest.update();
        assertTrue(world.holdsData(AT));
    }

    @Test
    void aSpawnerAlwaysCounts() {
        put(Material.SPAWNER);
        assertTrue(world.holdsData(AT));
    }
}
