package com.gadgetman.jarvis.core.platform;

import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.BlockState;
import com.gadgetman.jarvis.core.world.Environment;
import com.gadgetman.jarvis.core.world.Item;
import com.gadgetman.jarvis.core.world.Tag;
import com.gadgetman.jarvis.core.world.Vec3;
import com.gadgetman.jarvis.core.world.WorldId;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A loaded world. Everything here is server-thread only unless it says
 * otherwise; {@link #snapshot} is how core reads blocks off it.
 */
public interface World {

    WorldId id();

    /** The name the server calls it, which is what older records store. */
    String name();

    Environment environment();

    /** Ticks into the current day, 0 to 23999. */
    long time();

    /** Ticks since the world began. */
    long fullTime();

    boolean isRaining();

    boolean isThundering();

    int minY();

    int maxY();

    boolean isChunkLoaded(int chunkX, int chunkZ);

    Vec3 spawn();

    BlockState block(BlockPos pos);

    /** Place a block with physics, as a player would. */
    default void setBlock(BlockPos pos, BlockState state) {
        setBlock(pos, state, true);
    }

    /**
     * Place a block. With {@code physics} off nothing around it updates: no
     * falling gravel, no popped torches, no water flowing into a build in
     * progress. Shapes that depend on neighbours are then the caller's to fix.
     */
    void setBlock(BlockPos pos, BlockState state, boolean physics);

    boolean isSolid(BlockPos pos);

    boolean isPassable(BlockPos pos);

    boolean isLiquid(BlockPos pos);

    /** A full, light-blocking cube: something a torch can sit on or against. */
    boolean isOccluding(BlockPos pos);

    boolean is(BlockPos pos, Tag tag);

    /** The highest non-air block's y at this column. */
    int highestY(int x, int z);

    int blockLight(BlockPos pos);

    int skyLight(BlockPos pos);

    /** The biome key without namespace, for prompts and similarity scores. */
    String biome(BlockPos pos);

    /**
     * Break as a tool would: drops per loot table, no animation. For cascades
     * and cleanup, not for the butler's own dig.
     */
    void breakNaturally(BlockPos pos, Item tool);

    Entity dropItem(Vec3 at, Item item);

    Optional<Container> container(BlockPos pos);

    /**
     * True when the block here carries something a {@link BlockState} cannot
     * describe and replacing it would destroy: items in a chest, text on a
     * sign, a banner's pattern, a spawner. False for plain blocks, and for a
     * chest or sign that is still as blank as when it was placed. When an
     * adapter cannot tell, it answers true.
     */
    boolean holdsData(BlockPos pos);

    List<Entity> nearby(Vec3 center, double radius);

    /** Entities inside a box of these half-extents, the way the game's own query works. */
    List<Entity> nearby(Vec3 center, double dx, double dy, double dz);

    List<Entity> nearby(Vec3 center, double radius, EntityKind kind);

    Optional<Entity> entity(UUID id);

    void sound(Vec3 at, String soundId, float volume, float pitch);

    void particle(Vec3 at, String particleId, int count, double spread);

    /** An immutable copy of the loaded part of a region, safe to read from any thread. */
    BlockScan snapshot(BlockPos min, BlockPos max);
}
