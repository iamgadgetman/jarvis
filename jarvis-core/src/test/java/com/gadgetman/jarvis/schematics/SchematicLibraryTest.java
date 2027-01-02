package com.gadgetman.jarvis.schematics;

import com.gadgetman.jarvis.core.testing.FakeOwner;
import com.gadgetman.jarvis.core.testing.Fixture;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.BlockState;
import com.gadgetman.jarvis.core.world.Ids;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchematicLibraryTest {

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

    /** A 2x2x1 Sponge schematic: stone bricks on the bottom, planks on top. */
    private void writeHut(String name) throws IOException {
        Map<String, Object> palette = new LinkedHashMap<>();
        palette.put(Ids.STONE_BRICKS, 0);
        palette.put(Ids.OAK_PLANKS, 1);
        ByteArrayOutputStream blocks = new ByteArrayOutputStream();
        // Y-Z-X order: y=0 row (2 blocks) then y=1 row
        for (int i = 0; i < 2; i++) Nbt.writeVarInt(blocks, 0);
        for (int i = 0; i < 2; i++) Nbt.writeVarInt(blocks, 1);

        Map<String, Object> nbt = new LinkedHashMap<>();
        nbt.put("Version", 2);
        nbt.put("Width", (short) 2);
        nbt.put("Height", (short) 2);
        nbt.put("Length", (short) 1);
        nbt.put("Palette", palette);
        nbt.put("PaletteMax", 2);
        nbt.put("BlockData", blocks.toByteArray());

        Path file = f.dataDir.resolve("schematics").resolve(name + ".schem");
        Files.createDirectories(file.getParent());
        try (GZIPOutputStream gz = new GZIPOutputStream(Files.newOutputStream(file));
             DataOutputStream out = new DataOutputStream(gz)) {
            Nbt.write(out, "Schematic", nbt);
        }
    }

    @Test
    @DisplayName("the folder scan finds a .schem and a request matches it by name")
    void scansAndMatches() throws IOException {
        writeHut("storage_shed");
        f.core.schematics().scanFolder();

        assertEquals(1, f.core.schematics().getSchematicCount());
        assertEquals("storage_shed", f.core.schematics().bestMatchName("a shed for storage"));
        assertTrue(f.core.schematics().bestMatchScore("a shed for storage") >= 50);
        assertNull(f.core.schematics().bestMatchName("a diamond sword"));
    }

    @Test
    @DisplayName("/jarvis undo after a paste puts back exactly what was there, flowers and stair facing included")
    void undoesAPaste() throws IOException {
        writeHut("barn");
        f.core.schematics().scanFolder();
        BlockPos at = p.pos.block();
        BlockState poppy = BlockState.of("minecraft:poppy");
        BlockState grass = BlockState.of("minecraft:short_grass");
        BlockState stairs = BlockState.of("minecraft:oak_stairs").with("facing", "east").with("half", "top");
        f.world.set(at, poppy);
        f.world.set(at.offset(1, 0, 0), grass);
        f.world.set(at.offset(0, 1, 0), stairs);

        f.core.schematics().pasteSchematic(p, "barn");
        f.tick(5);
        assertEquals(Ids.STONE_BRICKS, f.world.block(at).id());
        assertTrue(p.wasTold("/jarvis undo"), "the paste points at Jarvis's undo, not WorldEdit's");
        assertTrue(f.core.undo().historyOf(p).get(0).label().equals("schematic: barn"));

        f.core.commands().jarvis(p, java.util.Optional.of(p), java.util.List.of("undo"), false);
        f.tick(5);

        assertEquals(poppy, f.world.block(at));
        assertEquals(grass, f.world.block(at.offset(1, 0, 0)));
        assertEquals(stairs, f.world.block(at.offset(0, 1, 0)));
        assertTrue(f.world.block(at.offset(1, 1, 0)).isAir());
        assertTrue(p.wasTold("Restored 4 blocks."), String.join("\n", p.plainMessages()));
    }

    @Test
    @DisplayName("a paste is refused while an undo is still taking blocks away")
    void noPasteDuringAnUndo() throws IOException {
        writeHut("barn");
        f.core.schematics().scanFolder();
        f.core.schematics().pasteSchematic(p, "barn");
        f.tick(5);
        f.core.undo().undo(p, 1);
        assertTrue(f.core.undo().isRunning(p));

        f.core.schematics().pasteSchematic(p, "barn");
        assertTrue(p.wasTold("still putting the last lot back"), String.join("\n", p.plainMessages()));
        f.tick(5);
        assertTrue(f.world.block(p.pos.block()).isAir(), "only the undo ran");

        f.core.schematics().pasteSchematic(p, "barn");
        f.tick(5);
        assertEquals(Ids.STONE_BRICKS, f.world.block(p.pos.block()).id());
    }

    @Test
    @DisplayName("undo is refused while a paste is still going down, and works after it, even one cut short")
    void noUndoDuringAPaste() throws IOException {
        f.platform.config().set("build.blocks-per-tick", 1);
        writeHut("barn");
        f.core.schematics().scanFolder();
        f.core.schematics().pasteSchematic(p, "barn");
        f.tick(5);
        f.core.schematics().pasteSchematic(p, "barn");
        f.tick(1);
        f.core.undo().undo(p, 1);
        assertFalse(f.core.undo().isRunning(p));
        assertTrue(p.wasTold("I'm still pasting"), String.join("\n", p.plainMessages()));
        f.tick(10);
        assertEquals(Ids.STONE_BRICKS, f.world.block(p.pos.block()).id());

        f.core.schematics().pasteSchematic(p, "barn");
        f.tick(1);
        p.online = false;
        f.tick(1);
        p.online = true;
        f.core.undo().undo(p, 1);
        f.tick(10);
        assertTrue(f.world.block(p.pos.block()).isAir(), "the undo ran");
    }

    @Test
    @DisplayName("the native reader reads the file and pastes it where you stand")
    void pastesNatively() throws IOException {
        writeHut("hut");
        f.core.schematics().scanFolder();

        f.core.schematics().pasteSchematic(p, "hut");
        f.tick(5);

        BlockPos at = p.pos.block();
        assertEquals(Ids.STONE_BRICKS, f.world.block(at).id());
        assertEquals(Ids.STONE_BRICKS, f.world.block(at.offset(1, 0, 0)).id());
        assertEquals(Ids.OAK_PLANKS, f.world.block(at.offset(0, 1, 0)).id());
        assertEquals(Ids.OAK_PLANKS, f.world.block(at.offset(1, 1, 0)).id());
        assertTrue(p.wasTold("Schematic Complete"), String.join("\n", p.plainMessages()));
    }

    @Test
    @DisplayName("an unknown name gets suggestions from the library")
    void suggestsOnMiss() throws IOException {
        writeHut("castle_keep");
        f.core.schematics().scanFolder();

        f.core.schematics().pasteSchematic(p, "casserole");

        assertTrue(p.wasTold("Schematic not found"));
        assertTrue(p.wasTold("Did you mean: castle_keep"), String.join("\n", p.plainMessages()));
    }

    @Test
    @DisplayName("feature tags out-score raw wording when the words differ")
    void featureTagsScore() {
        int raw = SchematicLibrary.scoreMatch("storage_shed", "somewhere to store my loot");
        int tagged = SchematicLibrary.scoreWithFeatures("storage_shed", "somewhere to store my loot",
                new RequestFeatures("storage", "shed", ""));
        assertEquals(0, raw);
        assertEquals(90, tagged);
    }
}
