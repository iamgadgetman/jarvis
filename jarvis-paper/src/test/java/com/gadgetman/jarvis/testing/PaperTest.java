package com.gadgetman.jarvis.testing;

import com.gadgetman.jarvis.Jarvis;
import com.gadgetman.jarvis.core.platform.Owner;
import com.gadgetman.jarvis.platform.PaperOwner;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/**
 * An in-memory server with Jarvis loaded and one player online.
 *
 * <p>Citizens is absent, so the plugin stops after building its platform:
 * {@code jarvis.core()} is null. That is the part these tests are about.
 */
@ExtendWith(FailOnUnimplemented.class)
public abstract class PaperTest {

    protected ServerMock server;
    protected WorldMock world;
    protected Jarvis jarvis;
    protected PlayerMock player;

    @BeforeEach
    void startServer() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        jarvis = MockBukkit.load(Jarvis.class);
        player = server.addPlayer("Asker");
    }

    @AfterEach
    void stopServer() {
        MockBukkit.unmock();
    }

    protected static Owner owner(Player p) {
        return new PaperOwner(p.getUniqueId());
    }

    /** How many of a material a player carries, everywhere in the inventory. */
    protected static int carried(Player p, Material type) {
        int n = 0;
        for (ItemStack s : p.getInventory().getContents()) {
            if (s != null && s.getType() == type) n += s.getAmount();
        }
        return n;
    }

    /** How many of a material lie on the ground. */
    protected int dropped(Material type) {
        return world.getEntitiesByClass(org.bukkit.entity.Item.class).stream()
                .map(org.bukkit.entity.Item::getItemStack)
                .filter(s -> s.getType() == type)
                .mapToInt(ItemStack::getAmount).sum();
    }
}
