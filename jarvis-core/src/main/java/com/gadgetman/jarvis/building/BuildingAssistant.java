package com.gadgetman.jarvis.building;

import com.gadgetman.jarvis.DatabaseManager;
import com.gadgetman.jarvis.ai.AIConnector;
import com.gadgetman.jarvis.ai.ModelJson;
import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.platform.Log;
import com.gadgetman.jarvis.core.platform.Owner;
import com.gadgetman.jarvis.core.platform.Platform;
import com.gadgetman.jarvis.core.platform.Task;
import com.gadgetman.jarvis.core.platform.World;
import com.gadgetman.jarvis.core.text.Colors;
import com.gadgetman.jarvis.core.world.BlockPos;
import com.gadgetman.jarvis.core.world.Vec3;
import com.gadgetman.jarvis.core.world.BlockState;
import com.gadgetman.jarvis.core.world.Facing;
import com.gadgetman.jarvis.core.world.Ids;
import com.gadgetman.jarvis.memory.BuildExperience;
import com.gadgetman.jarvis.memory.ExperienceMemory;
import com.gadgetman.jarvis.memory.SituationSnapshot;
import com.gadgetman.jarvis.npc.ButlerService;
import com.gadgetman.jarvis.progression.ProgressionManager;
import com.gadgetman.jarvis.progression.ServiceRecord;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI-powered building.
 *
 * <p>Accepts natural language build requests, asks the AI for a plan (a
 * script or a block list), and lays the blocks a few per tick through the
 * world, with undo. Plans are validated through the platform's block
 * registry on the server thread, and placed with physics off so a build does
 * not set off cascades while it goes up; shapes that depend on their
 * neighbours (panes, bars, fences, walls, beds) are resolved here.
 */
public class BuildingAssistant {

    private final Platform platform;
    private final Log log;
    private final ButlerService butlers;
    private final AIConnector ai;
    private final ExperienceMemory memory;
    private final DatabaseManager database;
    private final ProgressionManager progression;
    private final UndoService undo;

    private final Map<UUID, BuildState> activeBuilds = new ConcurrentHashMap<>();

    // ---- FB-07 guardrails ----
    private BuildPolicy.Limits policy;
    private int previewSeconds = 20;
    private BuildQuota quota;
    private com.gadgetman.jarvis.ConfirmationManager confirmations;
    /** Plans waiting for the player's yes, with their particle outline. Server thread only. */
    private final Map<UUID, PendingBuild> pending = new ConcurrentHashMap<>();
    /**
     * The request each player has with the planner. Planning runs off the
     * server thread, so the answer can arrive after the request was cancelled;
     * an answer whose token is no longer here is dropped.
     */
    private final Map<UUID, Object> planning = new ConcurrentHashMap<>();
    private java.util.function.LongSupplier clock = System::currentTimeMillis;
    /** The pending-confirmation action name for a previewed build. */
    public static final String CONFIRM_ACTION = "build_confirm";

    private static final class PendingBuild {
        final World world;
        final List<BlockPlacement> placements;
        final Runnable build;
        final long expiresAt;
        Task outline;

        PendingBuild(World world, List<BlockPlacement> placements, Runnable build, long expiresAt) {
            this.world = world;
            this.placements = placements;
            this.build = build;
            this.expiresAt = expiresAt;
        }
    }

    // Configuration
    private int blocksPerTick = 50;
    private int progressUpdateInterval = 100;
    private int maxAiBlocks = 5000;

    // Script planner
    private String planner = "script";
    private int scriptRepairAttempts = 1;

    /** Null when GraalJS is not on the classpath, which forces the JSON planner. */
    private ScriptBuildPlanner scriptPlanner;

    /**
     * @param progression may be null when the service ladder is off
     * @param undo where every build is recorded, so one undo covers it
     */
    public BuildingAssistant(Platform platform, ButlerService butlers, AIConnector ai,
                             ExperienceMemory memory, DatabaseManager database,
                             ProgressionManager progression, UndoService undo) {
        this.platform = platform;
        this.log = platform.log();
        this.butlers = butlers;
        this.ai = ai;
        this.memory = memory;
        this.database = database;
        this.progression = progression;
        this.undo = undo;
        undo.refuseWhen(this::refuseUndo);
        loadConfig();
        this.quota = database == null ? null
                : new BuildQuota(platform, database, System::currentTimeMillis, java.time.ZoneId.systemDefault());
        log.info("Building assistant initialized");
    }

    private void loadConfig() {
        Config cfg = platform.config();
        blocksPerTick = cfg.getInt("build.blocks-per-tick", 50);
        progressUpdateInterval = cfg.getInt("build.progress-update-interval", 100);
        maxAiBlocks = cfg.getInt("build.max-ai-blocks", 5000);
        policy = BuildPolicy.from(cfg);
        previewSeconds = cfg.getInt("build.guardrails.preview-seconds", 20);
        if (quota != null) quota.reload(cfg);

        planner = cfg.getString("build.planner", "script").toLowerCase(Locale.ROOT);
        int scriptMaxBlocks = cfg.getInt("build.script.max-blocks", 50000);
        int scriptTimeoutMs = cfg.getInt("build.script.timeout-ms", 5000);
        int scriptMaxHorizontal = cfg.getInt("build.script.max-horizontal", 128);
        int scriptMaxVertical = cfg.getInt("build.script.max-vertical", 128);
        int scriptMaxFillVolume = cfg.getInt("build.script.max-fill-volume", 200000);
        scriptRepairAttempts = cfg.getInt("build.script.repair-attempts", 1);

        if ("script".equals(planner)) {
            // GraalJS comes from the server's library loader, so it can genuinely
            // be absent -- an offline first start, or a resolver failure. That
            // must not stop the plugin loading, so probe and fall back rather
            // than letting a NoClassDefFoundError escape on first build.
            if (ScriptEngineProbe.isAvailable()) {
                // Snapshot the registry here, on the server thread, so the planner
                // can reject a bad block id while running async.
                Set<String> validBlockNames = new HashSet<>(platform.blockTypes().placeableIds());
                try {
                    scriptPlanner = new ScriptBuildPlanner(log, scriptMaxBlocks,
                            scriptTimeoutMs, scriptMaxHorizontal, scriptMaxVertical, scriptMaxFillVolume,
                            validBlockNames, new HashSet<>(platform.blockTypes().itemOnlyIds()));
                } catch (NoClassDefFoundError e) {
                    log.warn("GraalJS is only partly present (" + e.getMessage() + "); using the JSON planner.");
                    scriptPlanner = null;
                    planner = "json";
                }
            } else {
                log.warn("build.planner is 'script' but GraalJS is not on the "
                        + "classpath -- falling back to the JSON planner. Check that the server "
                        + "could download the libraries listed in plugin.yml.");
                planner = "json";
            }
        }
    }

    /** Which planner is live: "script" or "json". */
    public String getPlanner() {
        return planner;
    }

    /**
     * Stop everything under way and release the script engine. Called from
     * plugin shutdown, before the undo history is flushed and the database
     * closes: a half-finished build goes into the history like any other.
     * Safe to call again.
     */
    public void shutdown() {
        planning.clear();
        for (UUID id : List.copyOf(pending.keySet())) dropPending(id);
        for (BuildState state : List.copyOf(activeBuilds.values())) {
            if (!stop(state)) continue;
            undo.commit(state.undo);
            log.info("Build stopped by shutdown after " + state.placedBlocks + "/" + state.totalBlocks
                    + " blocks; it can still be undone.");
        }
        if (scriptPlanner != null) scriptPlanner.shutdown();
    }

    // ==================== DATA STRUCTURES ====================

    private static class BuildState {
        final UUID playerId;
        final String description;
        final World world;
        final Queue<BlockPlacement> queue = new LinkedList<>();
        int totalBlocks;
        int placedBlocks;
        /** Blocks left alone because they hold items, writing and so on. */
        int keptBlocks;
        Task task;
        final long startTime = System.currentTimeMillis();
        /** What this build has replaced, for undo. Set when the build starts. */
        UndoService.Recorder undo;

        /**
         * Blocks whose look depends on their neighbours -- glass panes, iron
         * bars, fences, walls. Filled during placement and resolved afterwards,
         * because a pane placed before the wall beside it cannot know it will
         * be enclosed.
         */
        final Queue<BlockPos> connectQueue = new LinkedList<>();

        // Experience memory. Only AI-planned builds are remembered — a hand-built
        // wall says nothing about plan quality, so it must never be recorded or
        // demoted alongside one.
        boolean aiGenerated;
        String situationJson;
        String planJson;
        String provider;

        BuildState(UUID playerId, String description, World world) {
            this.playerId = playerId;
            this.description = description;
            this.world = world;
        }
    }

    private static class BlockPlacement {
        final BlockPos pos;
        /**
         * The block spec as the plan gave it, e.g. {@code oak_stairs[facing=north]}
         * or a bare id. Kept as a string because resolving one goes through the
         * registry, and plans are built off the server thread. It is resolved in
         * executeBuild, for exactly that reason.
         */
        final String spec;
        /** Resolved from {@link #spec} on the server thread. */
        BlockState state;

        BlockPlacement(BlockPos pos, String spec) {
            this.pos = pos;
            this.spec = spec;
        }
    }

    // ==================== BUILD COMMANDS ====================

    /** Start an AI-powered build. */
    public void startBuild(Owner player, String description) {
        if (refuseSecondBuild(player)) return;

        PendingBuild waiting = pending.get(player.id());
        if (waiting != null && expired(waiting)) {
            expirePreview(player, waiting);
        } else if (waiting != null) {
            player.message(Colors.YELLOW + "Jarvis: There's a build waiting for your yes or no, sir.");
            return;
        }
        if (planning.containsKey(player.id())) {
            tellStillPlanning(player);
            return;
        }
        // FB-07: the cooldown and daily budget, before the model is asked anything.
        if (quota != null) {
            String refused = quota.checkStart(player);
            if (refused != null) {
                player.message(Colors.YELLOW + "Jarvis: " + Colors.WHITE + refused);
                return;
            }
        }

        // Bring him if he is not out (butler.auto-summon)
        if (!butlers.ensurePresent(player)) return;

        World world = platform.world(player.world()).orElse(null);
        if (world == null) return;

        final Object request = new Object();
        if (planning.putIfAbsent(player.id(), request) != null) {
            tellStillPlanning(player);
            return;
        }

        player.message(Colors.YELLOW + "Jarvis is planning your build: " + Colors.WHITE + description);
        player.message(Colors.GRAY + "Please wait while the AI generates the structure...");

        // Capture the world state before going async — every world read is
        // server-thread only.
        final BlockPos origin = player.pos().block();
        final String situationJson = SituationSnapshot.capture(world, origin);
        // Build height is a world lookup, so it is read here with everything
        // else the async planner needs, and travels with the request.
        final ScriptBuildPlanner.WorldBounds worldBounds = new ScriptBuildPlanner.WorldBounds(
                origin.y(), world.minY(), world.maxY() + 1);
        final SiteSurvey site = SiteSurvey.around(world, origin);

        // Generate build asynchronously
        platform.scheduler().async(() -> {
            boolean answered = false;
            try {
                String examples = "";
                boolean unlocksReducedMode = false;
                if (memory != null && memory.isEnabled()) {
                    examples = memory.retrieveExamples(description, situationJson);
                    unlocksReducedMode = memory.isReducedModeBuildUnlocked();
                }

                // The plan text is kept whichever planner ran, because it is
                // what gets stored as the experience. For a script build that
                // text is the script itself, which makes a far better few-shot
                // example than a list of coordinates ever did.
                String response;
                List<BlockPlacement> placements;
                if (scriptPlanner != null) {
                    // Logged because there was no way to tell, after the
                    // fact, whether a constraint had been sent or the model
                    // had ignored one. A cave build came back uncarved and
                    // the log could not say which.
                    String note = siteNote(worldBounds, site);
                    if (!note.isBlank()) {
                        log.info("Site note for \"" + description + "\": " + note.replace("\n", " | "));
                    } else {
                        log.fine("No site constraints for \"" + description
                                + "\" (enclosed=" + site.enclosed()
                                + ", solid=" + site.solidPercent() + "%)");
                    }
                    ScriptPlan plan = planWithScript(description, examples, origin, worldBounds, site);
                    response = plan.script;
                    placements = plan.placements;
                } else {
                    response = ai.queryBuildPlan(description, examples, unlocksReducedMode);
                    placements = parseBuildPlan(response, origin);
                }
                final String provider = ai.getProvider();

                if (placements == null || placements.isEmpty()) {
                    // A plan that produced no blocks is a bad plan, not a bad
                    // connection — worth remembering as such.
                    if (memory != null) {
                        memory.record(BuildExperience.now(player.id(),
                                ExperienceMemory.TASK_BUILD_FREEFORM, description,
                                situationJson, response,
                                BuildExperience.Outcome.FAILED, provider));
                    }
                    platform.scheduler().sync(() -> {
                        if (!planning.remove(player.id(), request)) return;
                        player.message(Colors.RED + "Failed to generate build plan. Try a different description.");
                    });
                    answered = true;
                    return;
                }

                // Enforce size limit. JSON plans only: a script plan already
                // ran inside the script planner's own budget (build.script
                // max-blocks), and cutting a sorted-bottom-up list here left
                // big builds with only their lower half.
                if (scriptPlanner == null && placements.size() > maxAiBlocks) {
                    placements = placements.subList(0, maxAiBlocks);
                }

                final List<BlockPlacement> finalPlacements = placements;
                final String finalResponse = response;
                platform.scheduler().sync(() -> {
                    if (!planning.remove(player.id(), request)) return;   // cancelled while it was being planned
                    Runnable build = () -> {
                        BuildState state = executeBuild(player, world, description, finalPlacements, true);
                        if (state != null) {
                            state.situationJson = situationJson;
                            state.planJson = finalResponse;
                            state.provider = provider;
                        }
                    };
                    // FB-07: the plan is final here (the cleaners have run). Refuse what
                    // the guardrails forbid, then show it and wait for a yes.
                    if (!guard(player, world, origin, finalPlacements)) return;
                    if (previewSeconds > 0) preview(player, world, finalPlacements, build);
                    else build.run();
                });
                answered = true;

            } catch (Exception e) {
                log.warn("Build generation failed: " + e.getMessage());
                platform.scheduler().sync(() -> {
                    if (!planning.remove(player.id(), request)) return;
                    player.message(Colors.RED + "AI build generation failed: " + e.getMessage());
                });
                answered = true;
            } finally {
                // Nothing else will clear it, and it would block every later build.
                if (!answered) planning.remove(player.id(), request);
            }
        });
    }

    /** One job at a time for each player; true (and said) when a build or an undo is still going. */
    private boolean refuseSecondBuild(Owner player) {
        if (undo.refuseWhileRunning(player)) return true;
        if (!activeBuilds.containsKey(player.id())) return false;
        player.message(Colors.RED + "You already have an active build!");
        player.message(Colors.GRAY + "Use /jarvis build cancel to stop it first.");
        return true;
    }

    /** No undo or redo under a build; true (and said) when there is one. */
    private boolean refuseUndo(Owner player) {
        if (activeBuilds.containsKey(player.id())) {
            player.message(Colors.YELLOW + "Jarvis: One moment, sir — I'm still building. Undo will work once it's done.");
            player.message(Colors.GRAY + "Use /jarvis build cancel to stop it first.");
            return true;
        }
        // Without a preview the plan builds the moment it arrives, and would be
        // refused, and so lost, if an undo were still going then.
        if (previewSeconds <= 0 && planning.containsKey(player.id())) {
            tellStillPlanning(player);
            return true;
        }
        return false;
    }

    private void tellStillPlanning(Owner player) {
        player.message(Colors.YELLOW + "Jarvis: I'm still drawing up your last one, sir.");
        player.message(Colors.GRAY + "Use /jarvis build cancel to drop it.");
    }

    /**
     * What this particular spot allows, told to the model before it writes.
     *
     * <p>Only mentioned when the ground is genuinely tight. Saying it on every
     * build would be noise, and a cottage on a plain has hundreds of blocks of
     * headroom in both directions.
     */
    private String siteNote(ScriptBuildPlanner.WorldBounds b, SiteSurvey site) {
        StringBuilder sb = new StringBuilder();
        if (b.isTight()) {
            sb.append("Site constraint: from this origin you may only use y between ")
              .append(b.relativeMinY()).append(" and ").append(b.relativeMaxY())
              .append(". The build must fit inside that.");
        }
        if (site.enclosed()) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("Site constraint: this spot is underground or enclosed — roughly ")
              .append(site.solidPercent())
              .append("% of the surrounding space is solid rock, not air. Nothing here is ")
              .append("hollow by default. Carve the volume out with fill(..., \"air\") FIRST, ")
              .append("including every room, doorway and stairwell, and then build into the ")
              .append("space you have cleared. A wall raised through untouched stone leaves ")
              .append("the interior filled in.");
        }
        return sb.toString();
    }

    /**
     * What the ground around the origin is actually like.
     *
     * <p>A script only ever *places* blocks; it never assumes it must remove
     * any. Above ground that is fine, because the space is already air. Build
     * inside a cave and the walls go up around an interior that is still solid
     * deepslate -- the rooms come out filled in. The model cannot see this, so
     * it has to be told.
     *
     * <p>Sampled on the server thread with everything else the async planner needs.
     */
    private record SiteSurvey(boolean enclosed, int solidPercent) {

        /** Reads the world. Server thread only. */
        static SiteSurvey around(World world, BlockPos origin) {
            int ox = origin.x(), oy = origin.y(), oz = origin.z();
            // Anything overhead means this is not open sky, cave or building alike.
            boolean roofed = world.highestY(ox, oz) > oy + 2;

            // Sample the space a modest build would occupy rather than the single
            // block underfoot: standing in a small clearing inside a cave still
            // means the walls will land in rock.
            int solid = 0, total = 0;
            for (int dx = -6; dx <= 6; dx += 3) {
                for (int dz = -6; dz <= 6; dz += 3) {
                    for (int dy = 0; dy <= 6; dy += 2) {
                        // isOccluding, not isSolid: leaves are solid, so a dense
                        // canopy would otherwise read as a cave and every forest
                        // build would be told to carve rock that is not there.
                        if (world.isOccluding(new BlockPos(ox + dx, oy + dy, oz + dz))) solid++;
                        total++;
                    }
                }
            }
            int pct = total == 0 ? 0 : (solid * 100) / total;
            // 15, not 25. The feet-level ring and everything above it is
            // sampled but the ground underfoot is not, so open sky reads near
            // zero and a canopy barely moves it -- leaves do not occlude. A
            // cave tight enough to matter clears 15 easily, and a build that
            // does not need the clearing loses nothing by being told.
            return new SiteSurvey(roofed && pct >= 15, pct);
        }
    }

    /** A script and the blocks it produced. Null placements mean the script never ran. */
    private record ScriptPlan(String script, List<BlockPlacement> placements) { }

    /**
     * Ask the AI for a build script, run it, and turn what it drew into blocks.
     *
     * <p>A script that will not run is retried with the error attached rather
     * than abandoned. Almost every failure here is mechanical -- a typo, a block
     * id that does not exist, a fill that overran the budget -- and the design
     * reasoning in the failed attempt is usually fine. Regenerating from scratch
     * would throw that away and cost a second full-price call for a worse
     * result.
     *
     * <p>Runs off the server thread.
     */
    private ScriptPlan planWithScript(String description, String examples, BlockPos origin,
                                      ScriptBuildPlanner.WorldBounds worldBounds, SiteSurvey site)
            throws Exception {
        String script = null;
        String error = null;

        for (int attempt = 0; attempt <= scriptRepairAttempts; attempt++) {
            String response = ai.queryBuildScript(description, examples, script, error, siteNote(worldBounds, site));
            script = AIConnector.extractScript(response);

            if (script == null || script.isBlank()) {
                error = "No JavaScript was found in your reply. "
                        + "Return the script in a ```javascript block.";
                script = null;
                continue;
            }

            try {
                ScriptBuildPlanner.Result result = scriptPlanner.run(script, worldBounds);
                log.info("Script plan for \"" + description + "\": "
                        + result.blocks.size() + " blocks from " + result.fillCalls
                        + " fill and " + result.setBlockCalls + " setBlock calls"
                        + (attempt > 0 ? " (after " + attempt + " repair)" : ""));
                if (!result.substitutions.isEmpty()) {
                    log.warn("Build script used block ids that do not exist; corrected without a repair call: "
                            + result.substitutions);
                }
                if (!result.doorwayClears.isEmpty()) {
                    log.info("Cleared " + result.doorwayClears.size() + " block(s) out of doorways: "
                            + String.join(", ", result.doorwayClears));
                }
                if (!result.droppedItems.isEmpty()) {
                    log.warn("Build script asked for items that are not blocks; left them out without a repair call: "
                            + result.droppedItems);
                }
                if (!result.ladderKeeps.isEmpty()) {
                    log.info("Kept " + result.ladderKeeps.size() + " ladder rung(s) the script overwrote: "
                            + String.join(", ", result.ladderKeeps));
                }
                if (!result.ladderHatches.isEmpty()) {
                    log.info("Cut " + result.ladderHatches.size() + " hatch(es) above ladders that stopped under a floor: "
                            + String.join(", ", result.ladderHatches));
                }
                if (!result.hangingTrims.isEmpty()) {
                    log.info("Trimmed " + result.hangingTrims.size() + " hanging block(s) below head height: "
                            + String.join(", ", result.hangingTrims));
                }
                if (!result.walkwayClears.isEmpty()) {
                    log.info("Opened a walking path into closed-off rooms by removing "
                            + result.walkwayClears.size() + " block(s): "
                            + String.join(", ", result.walkwayClears));
                }

                List<BlockPlacement> placements = new ArrayList<>(result.blocks.size());
                for (ScriptBuildPlanner.PlannedBlock b : result.blocks) {
                    placements.add(new BlockPlacement(origin.offset(b.dx, b.dy, b.dz), b.spec));
                }
                // Bottom-up, so a half-finished build still reads as a building.
                placements.sort(Comparator.comparingInt(pl -> pl.pos.y()));
                return new ScriptPlan(script, placements);

            } catch (ScriptBuildPlanner.ScriptException e) {
                error = e.getMessage();
                log.warn("Build script attempt " + (attempt + 1) + " failed: " + error);
            }
        }

        log.warn("Build script failed after " + (scriptRepairAttempts + 1) + " attempts: " + error);
        return new ScriptPlan(script, null);
    }

    /**
     * Parse an AI JSON response into block placements.
     *
     * <p>Two dialects. The current one is a list of shapes under {@code ops},
     * expanded by {@link ShapePlan}; the original one, still accepted because
     * remembered plans are in it, lists every block under {@code blocks}.
     * Tolerant of what models actually send back: a ```json fence, a line of
     * prose, and a reply cut off by the provider's output cap. In the last
     * case the entries that arrived whole are built and the log says so,
     * rather than the whole plan being thrown away.
     */
    private List<BlockPlacement> parseBuildPlan(String jsonResponse, BlockPos origin) {
        String text = ModelJson.extractObject(jsonResponse);
        List<JSONObject> ops = new ArrayList<>();
        List<JSONObject> blocks = new ArrayList<>();
        try {
            JSONObject json = new JSONObject(text);
            ops = elements(json.optJSONArray("ops"));
            blocks = elements(json.optJSONArray("blocks"));
        } catch (JSONException e) {
            ops = ModelJson.salvageArray(text, "ops");
            if (ops.isEmpty()) blocks = ModelJson.salvageArray(text, "blocks");
            if (ops.isEmpty() && blocks.isEmpty()) {
                log.warn("Failed to parse build plan: " + e.getMessage());
                return null;
            }
            log.warn("Build plan was cut off or malformed (" + e.getMessage()
                    + "); building the " + (ops.isEmpty() ? blocks.size() + " blocks" : ops.size() + " shapes")
                    + " that arrived whole");
        }

        List<BlockPlacement> placements = new ArrayList<>();
        if (!ops.isEmpty()) {
            ShapePlan.Result result = ShapePlan.expand(new JSONArray(ops), maxAiBlocks);
            for (String w : result.warnings()) log.warn("Build plan: " + w);
            for (ShapePlan.Block b : result.blocks()) {
                placements.add(new BlockPlacement(origin.offset(b.x(), b.y(), b.z()), b.spec()));
            }
        } else {
            for (JSONObject block : blocks) {
                int x = block.optInt("x", 0);
                int y = block.optInt("y", 0);
                int z = block.optInt("z", 0);
                // Only the shape of the id is normalised here. Whether it is a
                // placeable block is checked in executeBuild, through the
                // registry, on the server thread.
                String id = Ids.of(block.optString("material", "minecraft:stone").trim().toLowerCase(Locale.ROOT));
                placements.add(new BlockPlacement(origin.offset(x, y, z), id));
            }
        }
        if (placements.isEmpty()) {
            log.warn("Build plan has no blocks");
            return null;
        }

        // Sort by Y to build from bottom up
        placements.sort(Comparator.comparingInt(p -> p.pos.y()));
        return placements;
    }

    private static List<JSONObject> elements(JSONArray array) {
        List<JSONObject> out = new ArrayList<>();
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o != null) out.add(o);
        }
        return out;
    }

    /**
     * Execute the build with the NPC.
     *
     * @param aiGenerated whether an AI planned this — only those are remembered
     * @return the live build state, so the caller can attach memory context;
     *         null when nothing was started
     */
    private BuildState executeBuild(Owner player, World world, String description,
                                    List<BlockPlacement> placements, boolean aiGenerated) {
        // Every build comes through here, so this is where "one each" is kept.
        if (refuseSecondBuild(player)) return null;

        // Resolve every spec through the registry, on the server thread.
        //
        // A name that exists is not proof of a block: a model asking for
        // "minecraft:brick" names the ITEM (the block is BRICKS), and placing
        // it would throw part-way through and kill the build. This used to
        // substitute dirt, which put a dirt block in the middle of a furnished
        // room wherever the model had asked for a painting or an item frame
        // (entities, not blocks). A spec with a bad state is retried as its
        // bare id, and anything still unknown is left out and named in the log.
        Map<String, Integer> unknown = new LinkedHashMap<>();
        int bareRetries = 0;
        for (Iterator<BlockPlacement> it = placements.iterator(); it.hasNext(); ) {
            BlockPlacement bp = it.next();
            bp.state = platform.blockTypes().parse(bp.spec).orElse(null);
            if (bp.state == null && bp.spec.indexOf('[') > 0) {
                bp.state = platform.blockTypes().parse(bp.spec.substring(0, bp.spec.indexOf('['))).orElse(null);
                if (bp.state != null) bareRetries++;
            }
            if (bp.state == null) {
                unknown.merge(bp.spec, 1, Integer::sum);
                it.remove();
            }
        }
        if (bareRetries > 0) {
            log.info("Build plan: " + bareRetries + " block(s) had a state the server rejected; placed without it.");
        }
        if (!unknown.isEmpty()) {
            StringBuilder sb = new StringBuilder("Build plan asked for things that are not blocks; left out: ");
            unknown.forEach((spec, n) -> sb.append(spec).append(n > 1 ? " x" + n : "").append(", "));
            log.warn(sb.substring(0, sb.length() - 2));
        }
        if (placements.isEmpty()) {
            player.message(Colors.RED + "Nothing in that plan was a block the server knows.");
            return null;
        }

        // Beds are two blocks that have to agree with each other, so this runs
        // once the specs are resolved and before anything is queued.
        normaliseBeds(placements);

        BuildState state = new BuildState(player.id(), description, world);
        state.queue.addAll(placements);
        state.totalBlocks = placements.size();
        state.aiGenerated = aiGenerated;
        state.undo = undo.begin(player, world, (aiGenerated ? "AI build: " : "build: ") + description, aiGenerated);

        activeBuilds.put(player.id(), state);

        player.message(Colors.GREEN + "Starting build: " + Colors.YELLOW + description);
        player.message(Colors.GRAY + "Placing " + state.totalBlocks + " blocks...");

        // Start build task
        state.task = platform.scheduler().every(1L, 1L, self -> {
            if (!butlers.isSpawned(player) || !player.isOnline()) {
                cancelBuildInternal(player, state, "NPC or player unavailable", false);
                self.cancel();
                return;
            }

            // Place blocks this tick
            int placed = 0;
            try {
                while (!state.queue.isEmpty() && placed < blocksPerTick) {
                    BlockPlacement placement = state.queue.poll();
                    if (placement == null) break;

                    BlockState original = world.block(placement.pos);

                    // Skip only when the block is already exactly right. An
                    // id-only comparison would skip re-orienting stairs that
                    // happen to share a material with what is there.
                    if (original.matches(placement.state)) {
                        continue;
                    }

                    // A full chest or a written sign holds more than undo can
                    // bring back, so it stays and the build goes around it.
                    if (world.holdsData(placement.pos)) {
                        state.keptBlocks++;
                        continue;
                    }

                    // Place the block, keeping states when the plan supplied
                    // them, and record it for undo as it actually came out.
                    world.setBlock(placement.pos, placement.state, false);
                    state.undo.record(placement.pos, original, world.block(placement.pos));
                    if (connects(placement.state.id())) {
                        state.connectQueue.add(placement.pos);
                    }
                    state.placedBlocks++;
                    placed++;
                }

            } catch (Exception e) {
                // Never let a bad plan be remembered as a plan that worked.
                failBuild(player, state, e.getMessage());
                self.cancel();
                return;
            }

            // Progress update
            if (state.placedBlocks % progressUpdateInterval == 0 && state.placedBlocks > 0) {
                int percent = (state.placedBlocks * 100) / state.totalBlocks;
                player.message(Colors.YELLOW + "Build progress: " + percent + "% (" +
                    state.placedBlocks + "/" + state.totalBlocks + ")");
            }

            // Check completion
            if (state.queue.isEmpty()) {
                // Resolve connections in the same throttled loop rather than
                // all at once -- a village build can carry hundreds of panes.
                int connected = 0;
                while (!state.connectQueue.isEmpty() && connected < blocksPerTick) {
                    connectToNeighbours(world, state.connectQueue.poll());
                    connected++;
                }
                if (state.connectQueue.isEmpty()) {
                    completeBuild(player, state);
                    self.cancel();
                }
            }
        });

        return state;
    }

    /**
     * Make each bed's two halves agree, and drop any half left on its own.
     *
     * <p>A bed is a foot and a head, and the head must sit one block from the
     * foot in the direction of {@code facing}. Models get the axis wrong: one
     * live script asked for {@code facing=east} while offsetting the halves
     * along z, which renders as a bed with one end turned the wrong way.
     *
     * <p>Rather than trust the stated facing, this takes the geometry the
     * script actually laid out as the intent -- foot here, head there -- and
     * rewrites both facings to the direction between them. A half with no
     * partner is dropped: placing one alone leaves an invalid block that pops
     * off as an item the moment anything updates it.
     */
    private void normaliseBeds(List<BlockPlacement> placements) {
        Map<Long, BlockPlacement> beds = new HashMap<>();
        for (BlockPlacement p : placements) {
            if (isBed(p.state)) beds.put(p.pos.packed(), p);
        }
        if (beds.isEmpty()) return;

        Set<BlockPlacement> paired = new HashSet<>();
        for (BlockPlacement foot : beds.values()) {
            if (!"foot".equals(foot.state.prop("part"))) continue;
            for (Facing side : SIDES) {
                BlockPlacement head = beds.get(foot.pos.side(side).packed());
                if (head == null || !"head".equals(head.state.prop("part"))) continue;

                if (!side.key().equals(foot.state.prop("facing"))) {
                    foot.state = foot.state.with("facing", side.key());
                    head.state = head.state.with("facing", side.key());
                    log.fine("Bed facing corrected to " + side.key() + " to match where the halves were placed.");
                }
                paired.add(foot);
                paired.add(head);
                break;
            }
        }

        int orphans = 0;
        for (BlockPlacement p : beds.values()) {
            if (!paired.contains(p)) {
                placements.remove(p);
                orphans++;
            }
        }
        if (orphans > 0) {
            log.info("Dropped " + orphans + " bed half/halves with no matching partner.");
        }
    }

    private static boolean isBed(BlockState state) {
        return state != null && state.id().endsWith("_bed") && state.prop("part") != null;
    }

    /** The four horizontal faces a pane, bar, fence or wall can connect along. */
    private static final Facing[] SIDES = { Facing.NORTH, Facing.EAST, Facing.SOUTH, Facing.WEST };

    /** A pane, bar or fence: its four side properties are true or false. */
    static boolean isMultipleFacing(String id) {
        return id.endsWith("_pane") || id.equals(Ids.IRON_BARS) || id.endsWith("_fence");
    }

    /** A wall: its four side properties are none, low or tall. */
    static boolean isWall(String id) {
        return id.endsWith("_wall");
    }

    static boolean connects(String id) {
        return isMultipleFacing(id) || isWall(id);
    }

    /**
     * Point a pane, bar, fence or wall at whatever ended up beside it.
     *
     * <p>Without this a window reads as a floating shard. Placement runs with
     * physics off -- deliberately, so a build does not set off cascading
     * updates, falling gravel and popping torches while it goes up -- but that
     * also means a glass pane keeps the disconnected shape it was placed with.
     * Re-placing it with physics on does not help either: a block does not
     * recompute its own shape, it only tells its neighbours to recompute
     * theirs, so a pane walled in by solid blocks is never told anything.
     *
     * <p>So the connections are worked out directly. A face connects when the
     * neighbour is a solid block, or is another pane, bar, fence or wall.
     */
    private void connectToNeighbours(World world, BlockPos pos) {
        BlockState data = world.block(pos);
        String id = data.id();

        if (isMultipleFacing(id)) {
            boolean changed = false;
            for (Facing side : SIDES) {
                boolean connect = connectsTo(world, pos.side(side));
                String have = data.prop(side.key());
                if (have == null) continue;                      // this shape has no such face
                if (Boolean.parseBoolean(have) != connect) {
                    data = data.with(side.key(), connect);
                    changed = true;
                }
            }
            if (changed) world.setBlock(pos, data, false);

        } else if (isWall(id)) {
            boolean changed = false;
            for (Facing side : SIDES) {
                String want = connectsTo(world, pos.side(side)) ? "low" : "none";
                if (!want.equals(data.prop(side.key()))) {
                    data = data.with(side.key(), want);
                    changed = true;
                }
            }
            // A wall with no side connections shows its centre post, which is
            // the right look for a free-standing post and wrong for a run.
            if (changed) world.setBlock(pos, data, false);
        }
    }

    /** True when a neighbour is something a pane or wall should attach to. */
    private boolean connectsTo(World world, BlockPos neighbour) {
        if (connects(world.block(neighbour).id())) return true;
        return world.isSolid(neighbour) && world.isOccluding(neighbour);
    }

    /** Take a build off its player's slot and stop its task. False when it had already ended. */
    private boolean stop(BuildState state) {
        if (!activeBuilds.remove(state.playerId, state)) return false;
        if (state.task != null) state.task.cancel();
        return true;
    }

    private static void reportKept(Owner player, BuildState state) {
        if (state.keptBlocks > 0) player.message(UndoService.keptNotice(state.keptBlocks));
    }

    /**
     * Abort a build that threw part-way through.
     *
     * Deliberately records FAILED rather than letting the plan reach
     * completeBuild: a plan that crashes the placer is the clearest possible
     * example of a plan that does not work, and recording it as a success would
     * teach the memory to produce more like it.
     */
    private void failBuild(Owner player, BuildState state, String reason) {
        if (!stop(state)) return;

        log.warn("Build failed after " + state.placedBlocks + "/" + state.totalBlocks + " blocks: " + reason);
        player.message(Colors.RED + "Jarvis: The design proved unbuildable, sir — "
                + "I stopped after " + state.placedBlocks + " blocks.");
        if (reason != null) player.message(Colors.GRAY + "  (" + reason + ")");
        reportKept(player, state);

        // Whatever did get placed still needs to be revertible.
        undo.commit(state.undo);

        if (state.aiGenerated && memory != null) {
            memory.record(BuildExperience.now(
                player.id(),
                ExperienceMemory.TASK_BUILD_FREEFORM,
                state.description,
                state.situationJson,
                state.planJson,
                BuildExperience.Outcome.FAILED,
                state.provider));
        }
    }

    // ==================== GUARDRAILS (FB-07) ====================

    /** Called by JarvisCore once the confirmation manager exists. */
    public void setConfirmations(com.gadgetman.jarvis.ConfirmationManager confirmations) {
        this.confirmations = confirmations;
    }

    /** Tests: a quota with a fake clock. */
    void useQuota(BuildQuota quota) {
        this.quota = quota;
    }

    /** Tests: the clock previews expire by. */
    void useClock(java.util.function.LongSupplier clock) {
        this.clock = clock;
    }

    /** The policy and the day's block budget; false (with the reasons said) when the plan may not be built. */
    private boolean guard(Owner player, World world, BlockPos origin, List<BlockPlacement> placements) {
        List<BlockPos> positions = new ArrayList<>(placements.size());
        List<String> specs = new ArrayList<>(placements.size());
        for (BlockPlacement p : placements) {
            positions.add(p.pos);
            specs.add(p.spec);
        }
        List<String> violations = player.hasPermission(BuildQuota.BYPASS) ? List.of()
                : BuildPolicy.check(policy, positions, specs, player.pos().block(), world.minY(), world.maxY());
        if (!violations.isEmpty()) {
            player.message(Colors.RED + "Jarvis: I can't build that, sir: " + String.join("; ", violations) + ".");
            log.info("Build refused for " + player.name() + ": " + String.join("; ", violations));
            return false;
        }
        if (quota != null) {
            String refused = quota.checkBlocks(player, placements.size());
            if (refused != null) {
                player.message(Colors.YELLOW + "Jarvis: " + Colors.WHITE + refused);
                return false;
            }
        }
        return true;
    }

    /** Outline the plan with particles and ask; nothing is placed until {@link #confirmPending}. */
    private void preview(Owner player, World world, List<BlockPlacement> placements, Runnable build) {
        List<BlockPos> positions = new ArrayList<>(placements.size());
        for (BlockPlacement p : placements) positions.add(p.pos);
        BlockPos[] box = BuildPolicy.bounds(positions);
        List<Vec3> outline = outlinePoints(box[0], box[1], positions);

        PendingBuild pb = new PendingBuild(world, placements, build,
                clock.getAsLong() + previewSeconds * 1000L);
        dropPending(player.id());
        pending.put(player.id(), pb);
        pb.outline = platform.scheduler().every(0L, 10L, t -> {
            if (pending.get(player.id()) != pb) {   // answered or replaced: never outlive the plan
                t.cancel();
                return;
            }
            if (expired(pb)) {
                expirePreview(player, pb);
                return;
            }
            for (Vec3 v : outline) world.particle(v, "end_rod", 1, 0.0);
        });
        awaitConfirmation(player, pb);
        int w = box[1].x() - box[0].x() + 1, h = box[1].y() - box[0].y() + 1, d = box[1].z() - box[0].z() + 1;
        // Plans also clear their insides with air; say how many real blocks go in.
        int solid = 0;
        for (BlockPlacement p : placements) if (!BuildPolicy.isAir(p.spec)) solid++;
        player.message(Colors.GOLD + "Jarvis: " + Colors.WHITE + solid + " blocks, " + w + "x" + h + "x" + d
                + ". Say " + Colors.GREEN + "yes" + Colors.WHITE + " to build or " + Colors.RED + "no" + Colors.WHITE
                + " to cancel.");
        player.rich(new com.gadgetman.jarvis.core.text.RichLine()
                .link(Colors.GREEN + "[Build it]", "/jarvis confirm", "Place the " + solid + " blocks")
                .link(Colors.RED + " [Cancel]", "/jarvis cancel", "Drop this plan"));
        player.message(Colors.GRAY + "The outline shows for " + previewSeconds + "s.");
    }

    /** The box's twelve edges, one point per block, plus a sparse sample of the blocks themselves. */
    static List<Vec3> outlinePoints(BlockPos min, BlockPos max, List<BlockPos> blocks) {
        List<Vec3> out = new ArrayList<>();
        double x0 = min.x(), y0 = min.y(), z0 = min.z(), x1 = max.x() + 1, y1 = max.y() + 1, z1 = max.z() + 1;
        for (double x = x0; x <= x1; x++) {
            for (double[] yz : new double[][]{{y0, z0}, {y0, z1}, {y1, z0}, {y1, z1}}) out.add(new Vec3(x, yz[0], yz[1]));
        }
        for (double y = y0 + 1; y < y1; y++) {
            for (double[] xz : new double[][]{{x0, z0}, {x0, z1}, {x1, z0}, {x1, z1}}) out.add(new Vec3(xz[0], y, xz[1]));
        }
        for (double z = z0 + 1; z < z1; z++) {
            for (double[] xy : new double[][]{{x0, y0}, {x0, y1}, {x1, y0}, {x1, y1}}) out.add(new Vec3(xy[0], xy[1], z));
        }
        int step = Math.max(1, blocks.size() / 60);
        for (int i = 0; i < blocks.size(); i += step) {
            BlockPos b = blocks.get(i);
            out.add(new Vec3(b.x() + 0.5, b.y() + 0.5, b.z() + 0.5));
        }
        return out;
    }

    public boolean hasPending(Owner player) {
        return pending.containsKey(player.id());
    }

    /** The player said yes: stop the outline and build. False when nothing was waiting. */
    public boolean confirmPending(Owner player) {
        PendingBuild pb = pending.get(player.id());
        if (pb == null) return false;
        if (expired(pb)) {   // the outline task only looks twice a second
            expirePreview(player, pb);
            return true;
        }
        if (refuseSecondBuild(player)) {
            awaitConfirmation(player, pb);   // the plan keeps waiting, and so must its Confirm
            return true;
        }
        dropPending(player.id());
        pb.build.run();
        return true;
    }

    /** The player said no: stop the outline and drop the plan. False when nothing was waiting. */
    public boolean cancelPending(Owner player) {
        if (!dropPending(player.id())) return false;
        player.message(Colors.GRAY + "Jarvis: Plan dropped, sir. Nothing was built.");
        return true;
    }

    private boolean expired(PendingBuild pb) {
        return clock.getAsLong() > pb.expiresAt;
    }

    private void expirePreview(Owner player, PendingBuild pb) {
        if (pending.get(player.id()) != pb) return;
        dropPending(player.id());
        player.message(Colors.GRAY + "Jarvis: The preview ran out; nothing was built.");
    }

    /** Forget a waiting plan, its outline and its confirmation together. False when none waited. */
    private boolean dropPending(UUID playerId) {
        PendingBuild pb = pending.remove(playerId);
        if (pb == null) return false;
        if (pb.outline != null) pb.outline.cancel();
        if (confirmations != null && CONFIRM_ACTION.equals(confirmations.getPendingAction(playerId))) {
            confirmations.clearPending(playerId);
        }
        return true;
    }

    private void awaitConfirmation(Owner player, PendingBuild pb) {
        if (confirmations != null) {
            confirmations.setPending(player.id(), CONFIRM_ACTION, new org.json.JSONObject(),
                    "build " + pb.placements.size() + " blocks");
        }
    }

    /** Complete a build. */
    private void completeBuild(Owner player, BuildState state) {
        if (!stop(state)) return;
        // FB-07: only a finished AI build spends the day's budget.
        if (state.aiGenerated && quota != null) {
            int placed = state.placedBlocks;
            platform.scheduler().async(() -> quota.spend(player.id(), placed));
        }

        // Remember the plan that worked. The label is free: a build that ran to
        // completion and was left alone is a success by definition.
        BuildExperience experience = null;
        if (state.aiGenerated && memory != null) {
            experience = BuildExperience.now(
                player.id(),
                ExperienceMemory.TASK_BUILD_FREEFORM,
                state.description,
                state.situationJson,
                state.planJson,
                BuildExperience.Outcome.SUCCESS,
                state.provider);
            memory.record(experience);
        }

        // Save to undo history, carrying the experience so a later undo demotes
        // this build rather than whichever success happens to be newest.
        state.undo.setExperience(experience);
        undo.commit(state.undo);

        // Building is a discipline like any other — credit it, or the service
        // record shows a permanent zero for blocks laid while the score that
        // uses it silently never moves.
        if (progression != null && state.placedBlocks > 0) {
            progression.record(player, ServiceRecord.Discipline.CONSTRUCTION, state.placedBlocks);
        }

        // Log to database
        try {
            BlockPos at = player.pos().block();
            database.saveBuildHistory(
                player.id().toString(),
                state.description,
                state.placedBlocks,
                state.world.name(),
                at.x(), at.y(), at.z());
        } catch (Exception e) {
            log.warn("Failed to log build history: " + e.getMessage());
        }

        long duration = (System.currentTimeMillis() - state.startTime) / 1000;
        player.message("");
        player.message(Colors.GREEN + "========================================");
        player.message(Colors.GOLD + "  Build Complete: " + Colors.YELLOW + state.description);
        player.message(Colors.GREEN + "========================================");
        player.message(Colors.WHITE + "  Blocks placed: " + state.placedBlocks);
        player.message(Colors.WHITE + "  Time: " + duration + " seconds");
        reportKept(player, state);
        if (undo.isEnabled()) {
            player.message(Colors.GRAY + "  Use /jarvis undo to revert");
        }
        player.message(Colors.GREEN + "========================================");

        player.sound(Ids.SOUND_ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
    }

    /** Cancel an active build. */
    public void cancelBuild(Owner player) {
        if (cancelPending(player)) return;   // FB-07: a preview waiting for yes
        BuildState state = activeBuilds.get(player.id());
        if (state != null) {
            cancelBuildInternal(player, state, "Cancelled by player", true);
        } else if (planning.remove(player.id()) != null) {
            player.message(Colors.GRAY + "Jarvis: Plan dropped, sir. Nothing was built.");
        } else {
            player.message(Colors.GRAY + "No active build to cancel.");
        }
    }

    /**
     * @param playerInitiated true only when the player chose to stop the build.
     *        A build aborted because the NPC despawned or the player logged out
     *        says nothing about the quality of the plan, so it must not be
     *        recorded as a negative signal.
     */
    private void cancelBuildInternal(Owner player, BuildState state, String reason, boolean playerInitiated) {
        if (!stop(state)) return;

        player.message(Colors.YELLOW + "Build cancelled: " + reason);
        player.message(Colors.GRAY + "Placed " + state.placedBlocks + " of " + state.totalBlocks + " blocks.");
        reportKept(player, state);

        // Still allow undo of partial build
        undo.commit(state.undo);

        if (playerInitiated && state.aiGenerated && memory != null) {
            memory.record(BuildExperience.now(
                player.id(),
                ExperienceMemory.TASK_BUILD_FREEFORM,
                state.description,
                state.situationJson,
                state.planJson,
                BuildExperience.Outcome.CANCELLED,
                state.provider));
        }
    }

    /** Undo the last thing Jarvis built. The same as {@code /jarvis undo}. */
    public void undoLastBuild(Owner player) {
        undo.undo(player, 1);
    }

    /** Build a simple shape without AI. */
    public void buildSimpleStructure(Owner player, String type, int size) {
        if (refuseSecondBuild(player)) return;   // before he is summoned for nothing
        if (planning.containsKey(player.id())) {   // its plan would arrive to find this in its place
            tellStillPlanning(player);
            return;
        }
        if (!butlers.ensurePresent(player)) return;
        World world = platform.world(player.world()).orElse(null);
        if (world == null) return;

        BlockPos origin = player.pos().block().offset(2, 0, 0); // Offset from player
        List<BlockPlacement> placements = new ArrayList<>();

        switch (type.toLowerCase(Locale.ROOT)) {
            case "wall":
                for (int x = 0; x < size; x++) {
                    for (int y = 0; y < size; y++) {
                        placements.add(new BlockPlacement(origin.offset(x, y, 0), Ids.STONE_BRICKS));
                    }
                }
                break;

            case "floor":
                for (int x = 0; x < size; x++) {
                    for (int z = 0; z < size; z++) {
                        placements.add(new BlockPlacement(origin.offset(x, 0, z), Ids.OAK_PLANKS));
                    }
                }
                break;

            case "pillar":
                for (int y = 0; y < size; y++) {
                    placements.add(new BlockPlacement(origin.offset(0, y, 0), Ids.STONE_BRICKS));
                }
                break;

            case "cube":
                for (int x = 0; x < size; x++) {
                    for (int y = 0; y < size; y++) {
                        for (int z = 0; z < size; z++) {
                            // Only edges (hollow cube)
                            boolean edge = (x == 0 || x == size - 1) ||
                                          (y == 0 || y == size - 1) ||
                                          (z == 0 || z == size - 1);
                            if (edge) {
                                placements.add(new BlockPlacement(origin.offset(x, y, z), Ids.STONE_BRICKS));
                            }
                        }
                    }
                }
                break;

            default:
                player.message(Colors.RED + "Unknown structure type: " + type);
                player.message(Colors.GRAY + "Available: wall, floor, pillar, cube");
                return;
        }

        if (!placements.isEmpty()) {
            executeBuild(player, world, type + " (" + size + "x)", placements, false);
        }
    }

    // ==================== GETTERS ====================

    public boolean isBuilding(Owner player) {
        return activeBuilds.containsKey(player.id());
    }

    public int getBuildProgress(Owner player) {
        BuildState state = activeBuilds.get(player.id());
        if (state == null) return 0;
        return state.totalBlocks > 0 ? (state.placedBlocks * 100) / state.totalBlocks : 0;
    }
}
