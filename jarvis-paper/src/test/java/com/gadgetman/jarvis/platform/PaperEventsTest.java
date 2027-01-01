package com.gadgetman.jarvis.platform;

import com.gadgetman.jarvis.core.platform.Events;
import com.gadgetman.jarvis.core.platform.Subscription;
import com.gadgetman.jarvis.core.platform.events.ButlerDamagedEvent;
import com.gadgetman.jarvis.core.platform.events.ItemUseEvent;
import com.gadgetman.jarvis.core.platform.events.JoinEvent;
import com.gadgetman.jarvis.core.platform.events.QuitEvent;
import com.gadgetman.jarvis.testing.PaperTest;
import com.gadgetman.jarvis.ui.ControllerBell;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the server does, as core hears about it. */
class PaperEventsTest extends PaperTest {

    private Events events;

    @BeforeEach
    void bridge() {
        events = jarvis.getPlatform().events();
    }

    @Test
    void joinsAndQuitsReachCore() {
        List<JoinEvent> joins = new ArrayList<>();
        List<QuitEvent> quits = new ArrayList<>();
        events.on(JoinEvent.class, joins::add);
        events.on(QuitEvent.class, quits::add);

        var other = server.addPlayer("Other");
        other.disconnect();

        assertEquals(List.of(other.getUniqueId()), joins.stream().map(e -> e.who().id()).toList());
        assertEquals(List.of(other.getUniqueId()), quits.stream().map(e -> e.who().id()).toList());
    }

    @Test
    void aClosedSubscriptionHearsNothing() {
        List<JoinEvent> joins = new ArrayList<>();
        Subscription sub = events.on(JoinEvent.class, joins::add);
        sub.cancel();
        server.addPlayer();
        assertTrue(joins.isEmpty());
    }

    @Test
    void oneBrokenHandlerDoesNotSilenceTheNext() {
        List<JoinEvent> joins = new ArrayList<>();
        events.on(JoinEvent.class, e -> { throw new IllegalStateException("broken on purpose"); });
        events.on(JoinEvent.class, joins::add);
        server.addPlayer();
        assertEquals(1, joins.size());
    }

    @Test
    void onlyMarkedItemsAreReportedWhenUsed() {
        List<ItemUseEvent> uses = new ArrayList<>();
        events.on(ItemUseEvent.class, uses::add);

        rightClick(new ItemStack(Material.BELL));
        assertTrue(uses.isEmpty());

        rightClick(PaperItems.toStack(ControllerBell.create()));
        assertEquals(1, uses.size());
        assertTrue(ControllerBell.isController(uses.get(0).item()));
    }

    @Test
    void aHitOnAButlerNamesHisOwner() {
        List<ButlerDamagedEvent> hits = new ArrayList<>();
        events.on(ButlerDamagedEvent.class, hits::add);
        Entity butler = world.spawnEntity(world.getSpawnLocation(), EntityType.VILLAGER);
        Entity bystander = world.spawnEntity(world.getSpawnLocation(), EntityType.VILLAGER);
        jarvis.getPlatform().paperEvents().butlerResolver(
                e -> e.equals(butler) ? Optional.of(player.getUniqueId()) : Optional.empty());

        hit(bystander);
        assertTrue(hits.isEmpty());
        hit(butler);
        assertEquals(1, hits.size());
        assertEquals(player.getUniqueId(), hits.get(0).ownerId());
    }

    private void rightClick(ItemStack held) {
        server.getPluginManager().callEvent(new PlayerInteractEvent(
                player, Action.RIGHT_CLICK_AIR, held, null, BlockFace.SELF, EquipmentSlot.HAND));
    }

    private void hit(Entity victim) {
        Entity zombie = world.spawnEntity(world.getSpawnLocation(), EntityType.ZOMBIE);
        DamageSource source = DamageSource.builder(DamageType.MOB_ATTACK)
                .withCausingEntity(zombie).withDirectEntity(zombie).build();
        server.getPluginManager().callEvent(
                new EntityDamageByEntityEvent(zombie, victim, DamageCause.ENTITY_ATTACK, source, 4.0));
    }
}
