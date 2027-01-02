package com.gadgetman.jarvis.building;

import com.gadgetman.jarvis.JarvisCore;
import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.FakeWorld;
import com.gadgetman.jarvis.core.testing.Fixture;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.BlockState;
import com.gadgetman.jarvis.core.world.Ids;
import com.gadgetman.jarvis.core.world.Item;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UndoServiceTest {

    private Fixture f;
    private FakeOwner p;

    @BeforeEach
    void boot() throws IOException {
        f = new Fixture();
        p = f.summoned("alice");
    }

    @AfterEach
    void stop() {
        f.close();
    }

    private void run(String... args) {
        f.core.commands().jarvis(p, Optional.of(p), List.of(args), false);
    }

    @Test
    @DisplayName("a block the player placed on the build is left alone and counted as skipped")
    void skipsWhatThePlayerChanged() {
        f.core.building().buildSimpleStructure(p, "wall", 2);   // 4 stone bricks
        f.tick(5);
        BlockPos theirs = new BlockPos(2, 65, 0);
        f.world.set(theirs, BlockState.of(Ids.DIRT));

        run("undo");
        f.tick(5);

        assertEquals(0, f.world.count(Ids.STONE_BRICKS));
        assertEquals(Ids.DIRT, f.world.block(theirs).id());
        assertTrue(p.wasTold("Restored 3 blocks. Skipped 1 changed since."), String.join("\n", p.plainMessages()));
    }

    @Test
    @DisplayName("undo n takes down the last n jobs, newest first, and list shows what is left")
    void undoesSeveralAndLists() {
        f.core.building().buildSimpleStructure(p, "pillar", 3);
        f.tick(5);
        f.core.building().buildSimpleStructure(p, "floor", 2);
        f.tick(5);
        p.pos = p.pos.add(0, 0, 10);   // somewhere clear for the third
        f.core.building().buildSimpleStructure(p, "wall", 2);
        f.tick(5);
        assertEquals(3, f.core.undo().historySize(p));

        p.clearMessages();
        run("undo", "list");
        List<String> said = p.plainMessages();
        assertTrue(said.get(1).contains("1. build: wall"), String.join("\n", said));
        assertTrue(said.get(2).contains("2. build: floor"), String.join("\n", said));
        assertTrue(said.get(3).contains("3. build: pillar"), String.join("\n", said));

        run("undo", "2");
        f.tick(10);
        assertEquals(1, f.core.undo().historySize(p));
        assertEquals(0, f.world.count(Ids.OAK_PLANKS), "the floor is gone");
        assertEquals(3, f.world.count(Ids.STONE_BRICKS), "the wall is gone and the pillar is still up");
    }

    @Test
    @DisplayName("redo puts back what undo took down, and it can be undone again")
    void redoesOneLevel() {
        f.core.building().buildSimpleStructure(p, "wall", 2);
        f.tick(5);
        run("undo");
        f.tick(5);
        assertEquals(0, f.world.count(Ids.STONE_BRICKS));

        run("redo");
        f.tick(5);
        assertEquals(4, f.world.count(Ids.STONE_BRICKS));
        assertTrue(p.wasTold("Replaced 4 blocks."), String.join("\n", p.plainMessages()));
        assertEquals(1, f.core.undo().historySize(p));

        run("undo");
        f.tick(5);
        assertEquals(0, f.world.count(Ids.STONE_BRICKS));
    }

    @Test
    @DisplayName("/jarvis build undo still works as an alias")
    void buildUndoAlias() {
        f.core.building().buildSimpleStructure(p, "pillar", 2);
        f.tick(5);
        run("build", "undo");
        f.tick(5);
        assertEquals(0, f.world.count(Ids.STONE_BRICKS));
    }

    @Test
    @DisplayName("history survives a restart and can still be undone")
    void survivesARestart() {
        f.core.building().buildSimpleStructure(p, "pillar", 3);
        f.tick(5);
        f.core.shutdown();

        JarvisCore again = new JarvisCore(f.platform, "test", f.platform.butlers(), f.actions);
        again.start();
        try {
            assertEquals(1, again.undo().historySize(p));
            p.clearMessages();
            again.commands().jarvis(p, Optional.of(p), List.of("undo", "list"), false);
            assertTrue(p.wasTold("build: pillar"), String.join("\n", p.plainMessages()));

            again.commands().jarvis(p, Optional.of(p), List.of("undo"), false);
            f.tick(5);
            assertEquals(0, f.world.count(Ids.STONE_BRICKS));
        } finally {
            again.shutdown();
        }
    }

    @Test
    @DisplayName("history keeps only build.undo-history jobs")
    void trimsToTheLimit() throws IOException {
        f.close();
        f = new Fixture(Fixture.DEFAULT_CONFIG + """
                build:
                  undo-history: 2
                """);
        p = f.summoned("alice");
        for (int i = 0; i < 4; i++) {
            f.core.building().buildSimpleStructure(p, "pillar", 1);
            f.tick(3);
            f.world.set(new BlockPos(2, 64, 0), BlockState.AIR);   // clear it so the next one places
        }
        assertEquals(2, f.core.undo().historySize(p));
    }

    @Test
    @DisplayName("block states survive the trip through storage")
    void encodesStates() {
        BlockState stairs = BlockState.of("minecraft:oak_stairs").with("facing", "north").with("waterlogged", true);
        List<UndoService.BuildAction> in = List.of(
                new UndoService.BuildAction(new BlockPos(1, -60, 3), stairs, BlockState.of(Ids.STONE)),
                new UndoService.BuildAction(new BlockPos(-5, 70, 0), BlockState.AIR, stairs.with("facing", "east")));
        assertEquals(in, UndoService.decode(UndoService.encode(in)));
    }

    @Test
    @DisplayName("'put it back' and 'undo that' are undo, not a recall")
    void naturalLanguage() {
        assertTrue(com.gadgetman.jarvis.intent.IntentPipeline.isUndo("jarvis, put it back"));
        assertTrue(com.gadgetman.jarvis.intent.IntentPipeline.isUndo("undo that"));
        f.core.building().buildSimpleStructure(p, "pillar", 2);
        f.tick(5);
        f.core.intents().executeFallbackAction(p, "jarvis put it back");
        f.tick(5);
        assertEquals(0, f.world.count(Ids.STONE_BRICKS));
    }

    private JarvisCore restart() {
        f.core.shutdown();
        JarvisCore again = new JarvisCore(f.platform, "test", f.platform.butlers(), f.actions);
        again.start();
        return again;
    }

    /** An oak stair facing north, put up by Jarvis as a one-block job. */
    private BlockPos stairBuiltByJarvis() {
        BlockPos at = new BlockPos(4, 64, 4);
        BlockState stairs = BlockState.of("minecraft:oak_stairs").with("facing", "north").with("shape", "straight");
        UndoService.Recorder r = f.core.undo().begin(p, f.world, "a stair", false);
        f.world.setBlock(at, stairs, false);
        r.record(at, BlockState.AIR, f.world.block(at));
        f.core.undo().commit(r);
        return at;
    }

    @Test
    @DisplayName("a block the player turned round is left alone, though it is still the same kind of block")
    void keepsAPropertyEdit() {
        BlockPos at = stairBuiltByJarvis();
        f.world.set(at, f.world.block(at).with("facing", "south"));

        run("undo");
        f.tick(5);

        assertEquals("south", f.world.block(at).prop("facing"));
        assertTrue(p.wasTold("Restored 0 blocks. Skipped 1 changed since."), String.join("\n", p.plainMessages()));
    }

    @Test
    @DisplayName("the same holds after a restart")
    void keepsAPropertyEditAfterARestart() {
        BlockPos at = stairBuiltByJarvis();
        JarvisCore again = restart();
        try {
            f.world.set(at, f.world.block(at).with("facing", "south"));
            again.undo().undo(p, 1);
            f.tick(5);
            assertEquals("south", f.world.block(at).prop("facing"));
        } finally {
            again.shutdown();
        }
    }

    @Test
    @DisplayName("an unedited block with properties is still undone after a restart")
    void undoesStatesAfterARestart() {
        BlockPos at = stairBuiltByJarvis();
        JarvisCore again = restart();
        try {
            again.undo().undo(p, 1);
            f.tick(5);
            assertTrue(f.world.block(at).isAir());
        } finally {
            again.shutdown();
        }
    }

    @Test
    @DisplayName("redo leaves a block alone when the player edited what undo restored")
    void redoKeepsAPropertyEdit() {
        BlockPos at = new BlockPos(2, 64, 0);
        BlockState log = BlockState.of("minecraft:oak_log").with("axis", "y");
        f.world.set(at, log);
        f.core.building().buildSimpleStructure(p, "pillar", 1);
        f.tick(5);
        run("undo");
        f.tick(5);
        assertEquals(log, f.world.block(at));

        f.world.set(at, log.with("axis", "x"));
        run("redo");
        f.tick(5);
        assertEquals("x", f.world.block(at).prop("axis"));
    }

    @Test
    @DisplayName("a fence or a stair corner reshaped by its neighbour does not count as an edit")
    void neighbourShapesAreNotEdits() {
        BlockState fence = BlockState.of("minecraft:oak_fence").with("east", false).with("waterlogged", false);
        assertTrue(UndoService.sameBlock(fence, fence.with("east", true)));
        assertFalse(UndoService.sameBlock(fence, fence.with("waterlogged", true)));
        BlockPos at = stairBuiltByJarvis();
        f.world.set(at, f.world.block(at).with("shape", "inner_left"));
        run("undo");
        f.tick(5);
        assertTrue(f.world.block(at).isAir());
    }

    @Test
    @DisplayName("records from before 0.18.2 still load, and compare by id as they did")
    void readsOldRecords() throws Exception {
        BlockPos at = stairBuiltByJarvis();
        f.core.shutdown();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + f.dataDir.resolve("test.db"));
             PreparedStatement ps = c.prepareStatement("UPDATE undo_batches SET actions = ?")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
                gz.write("4 64 4\tminecraft:air\tminecraft:oak_stairs\n".getBytes(StandardCharsets.UTF_8));
            }
            ps.setBytes(1, out.toByteArray());
            assertEquals(1, ps.executeUpdate());
        }
        JarvisCore again = restart();
        try {
            again.undo().undo(p, 1);
            f.tick(5);
            assertTrue(f.world.block(at).isAir());
        } finally {
            again.shutdown();
        }
    }

    @Test
    @DisplayName("an old record keeps its meaning when it is written out again")
    void oldRecordsRoundTrip() {
        List<UndoService.BuildAction> in = List.of(
                new UndoService.BuildAction(new BlockPos(1, 2, 3), BlockState.AIR, BlockState.of(Ids.STONE), true),
                new UndoService.BuildAction(new BlockPos(1, 2, 4), BlockState.AIR, BlockState.of(Ids.STONE), false));
        assertEquals(in, UndoService.decode(UndoService.encode(in)));
    }

    @Test
    @DisplayName("undo does not take down a chest someone has since filled")
    void keepsAFilledChest() {
        BlockPos at = new BlockPos(4, 64, 4);
        UndoService.Recorder r = f.core.undo().begin(p, f.world, "a chest", false);
        FakeWorld.FakeContainer chest = new FakeWorld.FakeContainer(27);
        f.world.container(at, chest);
        r.record(at, BlockState.AIR, f.world.block(at));
        f.core.undo().commit(r);
        chest.add(List.of(Item.of("minecraft:diamond")));

        run("undo");
        f.tick(5);

        assertEquals(Ids.CHEST, f.world.block(at).id());
        assertTrue(f.world.container(at).isPresent());
        assertTrue(p.wasTold("Left 1 holding items"), String.join("\n", p.plainMessages()));
    }

    @Test
    @Timeout(20)
    @DisplayName("flush waits for a write already running on another thread, then runs the rest")
    void flushWaitsForTheActiveDrain() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        List<Integer> ran = Collections.synchronizedList(new ArrayList<>());
        f.platform.scheduler().asyncRunner = r -> new Thread(r).start();
        f.core.undo().write(() -> {
            started.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            ran.add(1);
        });
        started.await();
        f.platform.scheduler().asyncRunner = r -> { };   // the second write has no drain of its own
        f.core.undo().write(() -> ran.add(2));

        Thread flusher = new Thread(() -> f.core.undo().flush());
        flusher.start();
        while (flusher.getState() != Thread.State.WAITING && flusher.getState() != Thread.State.TERMINATED) {
            Thread.onSpinWait();
        }
        Thread.State whileBusy = flusher.getState();
        release.countDown();
        flusher.join();

        assertEquals(Thread.State.WAITING, whileBusy, "flush came back with a write still running");
        assertEquals(List.of(1, 2), ran);
    }
}
