package com.gadgetman.jarvis.building;

import com.gadgetman.jarvis.JarvisCore;
import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.FakeWorld;
import com.gadgetman.jarvis.core.testing.Fixture;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Ids;
import com.gadgetman.jarvis.core.world.Item;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** One build at a time, what it may replace, and how it ends. */
class BuildLifecycleTest {

    private Fixture f;
    private FakeOwner p;

    @BeforeEach
    void boot() throws IOException {
        f = new Fixture(Fixture.DEFAULT_CONFIG + "build:\n  blocks-per-tick: 1\n");
        p = f.summoned("alice");
    }

    @AfterEach
    void stop() {
        f.close();
    }

    private String told() {
        return String.join("\n", p.plainMessages());
    }

    @Test
    @DisplayName("a full chest and a written sign in the way are left alone, and the player is told")
    void buildsAroundContents() {
        BlockPos chestAt = new BlockPos(2, 64, 0), signAt = new BlockPos(3, 64, 0);
        FakeWorld.FakeContainer chest = new FakeWorld.FakeContainer(27);
        chest.add(List.of(Item.of("minecraft:diamond")));
        f.world.container(chestAt, chest).sign(signAt, "keep out");

        f.core.building().buildSimpleStructure(p, "wall", 2);
        f.tick(10);

        assertEquals(1, chest.count("minecraft:diamond"));
        assertSame(chest, f.world.container(chestAt).orElse(null));
        assertEquals("keep out", f.world.signText(signAt));
        assertEquals(2, f.world.count(Ids.STONE_BRICKS), "the rest of the wall went up");
        assertTrue(p.wasTold("I left 2 blocks in the way alone"), told());

        f.core.undo().undo(p, 1);
        f.tick(10);
        assertEquals(0, f.world.count(Ids.STONE_BRICKS));
        assertEquals("keep out", f.world.signText(signAt));
        assertEquals(1, chest.count("minecraft:diamond"));
    }

    @Test
    @DisplayName("an empty chest is replaced, and undo brings it back")
    void replacesAnEmptyChest() {
        BlockPos at = new BlockPos(2, 64, 0);
        f.world.container(at, new FakeWorld.FakeContainer(27));
        f.core.building().buildSimpleStructure(p, "pillar", 1);
        f.tick(3);
        assertEquals(Ids.STONE_BRICKS, f.world.block(at).id());
        f.core.undo().undo(p, 1);
        f.tick(3);
        assertEquals(Ids.CHEST, f.world.block(at).id());
    }

    @Test
    @DisplayName("a second build is refused while one is going up, and the first finishes")
    void oneBuildAtATime() {
        f.core.building().buildSimpleStructure(p, "pillar", 4);
        f.tick(2);
        f.core.building().buildSimpleStructure(p, "floor", 2);
        assertTrue(p.wasTold("already have an active build"), told());
        f.tick(10);

        assertEquals(4, f.world.count(Ids.STONE_BRICKS));
        assertEquals(0, f.world.count(Ids.OAK_PLANKS));
        assertEquals(1, f.core.undo().historySize(p));
        assertFalse(f.core.building().isBuilding(p));

        f.core.building().buildSimpleStructure(p, "floor", 2);   // and the slot is free again
        f.tick(10);
        assertEquals(4, f.world.count(Ids.OAK_PLANKS));
    }

    @Test
    @DisplayName("a build is refused while an undo is still taking blocks away, and allowed after it")
    void noBuildDuringAnUndo() {
        f.core.building().buildSimpleStructure(p, "pillar", 4);
        f.tick(10);
        f.core.undo().undo(p, 1);
        f.tick(1);
        assertTrue(f.core.undo().isRunning(p), "the undo is part-way");

        // The same pillar: what is left of it would count as already built.
        f.core.building().buildSimpleStructure(p, "pillar", 4);
        assertFalse(f.core.building().isBuilding(p));
        assertTrue(p.wasTold("still putting the last lot back"), told());
        f.tick(10);
        assertEquals(0, f.world.count(Ids.STONE_BRICKS), "the undo finished");

        f.core.building().buildSimpleStructure(p, "pillar", 4);
        f.tick(10);
        assertEquals(4, f.world.count(Ids.STONE_BRICKS));
    }

    @Test
    @DisplayName("undo and redo are refused while a build is going up, so it finishes whole")
    void noUndoDuringABuild() {
        f.core.building().buildSimpleStructure(p, "pillar", 3);
        f.tick(10);

        // A taller one on the same spot counts the first three as in place.
        f.core.building().buildSimpleStructure(p, "pillar", 6);
        f.tick(1);
        assertTrue(f.core.building().isBuilding(p), "part-way");
        f.core.undo().undo(p, 1);
        assertFalse(f.core.undo().isRunning(p));
        assertTrue(p.wasTold("I'm still building"), told());
        f.tick(10);
        assertEquals(6, f.world.count(Ids.STONE_BRICKS), "no holes");

        f.core.undo().undo(p, 1);   // and it works again once the build is done
        f.tick(10);
        assertEquals(3, f.world.count(Ids.STONE_BRICKS));

        p.pos = p.pos.add(0, 0, 10);
        f.core.building().buildSimpleStructure(p, "floor", 2);
        f.tick(1);
        f.core.undo().redo(p);
        assertFalse(f.core.undo().isRunning(p), "nor redo");

        f.core.building().cancelBuild(p);   // cancelling frees it too
        f.core.undo().undo(p, 1);
        f.tick(10);
        assertEquals(0, f.world.count(Ids.OAK_PLANKS));
        assertEquals(3, f.world.count(Ids.STONE_BRICKS));
    }

    @Test
    @DisplayName("one player's build doesn't hold up another's undo")
    void undoDuringSomeoneElsesBuild() {
        FakeOwner bob = f.summoned("bob");
        bob.pos = bob.pos.add(0, 0, 10);
        f.core.building().buildSimpleStructure(bob, "floor", 2);
        f.tick(10);
        f.core.building().buildSimpleStructure(p, "pillar", 6);
        f.core.undo().undo(bob, 1);
        f.tick(10);
        assertEquals(0, f.world.count(Ids.OAK_PLANKS));
        assertEquals(6, f.world.count(Ids.STONE_BRICKS));
    }

    @Test
    @DisplayName("cancel stops the build, keeps what went up undoable, and frees the slot for the next")
    void cancelThenBuildAgain() {
        f.core.building().buildSimpleStructure(p, "pillar", 6);
        f.tick(2);
        f.core.building().cancelBuild(p);
        int up = f.world.count(Ids.STONE_BRICKS);
        assertTrue(up > 0 && up < 6, "stopped part-way: " + up);
        assertEquals(1, f.core.undo().historySize(p));

        p.pos = p.pos.add(0, 0, 10);   // clear of the pillar
        f.core.building().buildSimpleStructure(p, "floor", 2);
        f.tick(1);
        assertTrue(f.core.building().isBuilding(p), "the cancelled build did not clear the new one's slot");
        f.tick(10);
        assertEquals(4, f.world.count(Ids.OAK_PLANKS));
        assertEquals(up, f.world.count(Ids.STONE_BRICKS), "the cancelled build placed nothing more");
        assertEquals(2, f.core.undo().historySize(p));
    }

    @Test
    @DisplayName("two players build at once without touching each other's build")
    void playersAreIndependent() {
        FakeOwner bob = f.summoned("bob");
        bob.pos = bob.pos.add(0, 0, 10);
        f.core.building().buildSimpleStructure(p, "pillar", 6);
        f.core.building().buildSimpleStructure(bob, "floor", 2);
        f.tick(2);
        f.core.building().cancelBuild(p);
        assertTrue(f.core.building().isBuilding(bob));
        f.tick(10);
        assertEquals(4, f.world.count(Ids.OAK_PLANKS));
    }

    @Test
    @DisplayName("shutdown keeps a half-finished build undoable, even when the server takes no more tasks")
    void shutdownCommitsThePartialBuild() {
        f.core.building().buildSimpleStructure(p, "pillar", 6);
        f.tick(2);
        int up = f.world.count(Ids.STONE_BRICKS);
        assertTrue(up > 0 && up < 6, "part-way: " + up);

        // What Paper does once a plugin is being disabled.
        f.platform.scheduler().asyncRunner = r -> { throw new IllegalStateException("plugin is disabled"); };
        f.core.building().shutdown();
        f.core.building().shutdown();
        f.core.shutdown();
        f.platform.scheduler().asyncRunner = Runnable::run;
        f.tick(10);
        assertEquals(up, f.world.count(Ids.STONE_BRICKS), "the build stopped");

        JarvisCore again = new JarvisCore(f.platform, "test", f.platform.butlers(), f.actions);
        again.start();
        try {
            assertEquals(1, again.undo().historySize(p));
            again.commands().jarvis(p, Optional.of(p), List.of("undo"), false);
            f.tick(10);
            assertEquals(0, f.world.count(Ids.STONE_BRICKS));
        } finally {
            again.shutdown();
        }
    }

    @Test
    @DisplayName("shutdown with nothing going on does nothing, twice")
    void shutdownWhenIdle() {
        f.core.building().shutdown();
        f.core.building().shutdown();
        assertEquals(0, f.core.undo().historySize(p));
    }
}
