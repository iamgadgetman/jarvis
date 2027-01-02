package com.gadgetman.jarvis;

import com.gadgetman.jarvis.testing.PaperTest;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The admin actions that act on a player directly, without a vanilla command. */
class JarvisActionExecutorTest extends PaperTest {

    private JarvisActionExecutor executor;

    @BeforeEach
    void executor() {
        executor = new JarvisActionExecutor(jarvis);
    }

    private String run(String action, JSONObject params) {
        return executor.execute(action, params, owner(player));
    }

    // ---- who it happens to ----

    @Test
    void noNameMeansTheAsker() {
        player.setHealth(4);
        assertEquals("Healed Asker to full health.", run("heal", new JSONObject()));
        assertEquals(20, player.getHealth());
    }

    @ParameterizedTest
    @ValueSource(strings = {"me", "Me", " myself ", "you", "@s", "@p", "asker"})
    void wordsForTheAskerMeanTheAsker(String name) {
        run("set_gamemode", new JSONObject().put("mode", "creative").put("player", name));
        assertEquals(GameMode.CREATIVE, player.getGameMode());
    }

    @Test
    void aNamedPlayerIsTheOneAffected() {
        PlayerMock bob = server.addPlayer("Bob");
        run("set_gamemode", new JSONObject().put("mode", "creative").put("player", "Bob"));
        assertEquals(GameMode.CREATIVE, bob.getGameMode());
        assertEquals(GameMode.SURVIVAL, player.getGameMode());
    }

    /** It used to fall back to whoever asked. */
    @Test
    void aPlayerWhoIsNotOnlineIsNotSwappedForTheAsker() {
        String reply = run("set_gamemode", new JSONObject().put("mode", "creative").put("player", "Bob"));
        assertEquals(GameMode.SURVIVAL, player.getGameMode());
        assertEquals("Bob isn't online.", reply);
    }

    @Test
    void itemsForSomeoneOfflineGoToNobody() {
        String reply = run("give_item", new JSONObject().put("item", "diamond").put("player", "Bob"));
        assertEquals(0, carried(player, Material.DIAMOND));
        assertEquals("Bob isn't online.", reply);
    }

    // ---- give_item ----

    @Test
    void givesWhatWasAsked() {
        assertEquals("Gave 5x diamond to Asker.",
                run("give_item", new JSONObject().put("item", "minecraft:diamond").put("amount", 5)));
        assertEquals(5, carried(player, Material.DIAMOND));
        assertEquals(0, dropped(Material.DIAMOND));
    }

    /** What didn't fit used to vanish while the reply claimed all of it. */
    @Test
    void whatDoesNotFitIsDroppedInNormalStacks() {
        String reply = run("give_item", new JSONObject().put("item", "stone").put("amount", 5000));
        assertEquals(5000, carried(player, Material.STONE) + dropped(Material.STONE));
        assertTrue(dropped(Material.STONE) > 0);
        assertTrue(world.getEntitiesByClass(Item.class).stream().allMatch(i -> i.getItemStack().getAmount() <= 64));
        assertTrue(reply.startsWith("Gave 5000x stone to Asker."), reply);
        assertTrue(reply.contains("on the ground"), reply);
    }

    /** Same ceiling as vanilla's /give, so one request can't bury the server in item entities. */
    @Test
    void aHugeRequestStopsAtAHundredStacks() {
        String reply = run("give_item", new JSONObject().put("item", "stone").put("amount", 1_000_000));
        assertEquals(6400, carried(player, Material.STONE) + dropped(Material.STONE));
        assertTrue(reply.startsWith("Gave 6400x stone to Asker."), reply);
    }

    @Test
    void anUnknownItemIsNamedInTheReply() {
        assertEquals("Unknown item: unobtainium", run("give_item", new JSONObject().put("item", "unobtainium")));
    }
}
