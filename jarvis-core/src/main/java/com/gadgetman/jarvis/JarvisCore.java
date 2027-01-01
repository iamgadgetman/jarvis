package com.gadgetman.jarvis;

import com.gadgetman.jarvis.ai.AIConnector;
import com.gadgetman.jarvis.ai.ServerKnowledge;
import com.gadgetman.jarvis.ai.WorldContext;
import com.gadgetman.jarvis.ai.AiSettings;
import com.gadgetman.jarvis.ai.CloudActivation;
import com.gadgetman.jarvis.ai.InstallId;
import com.gadgetman.jarvis.ai.ProviderProbe;
import com.gadgetman.jarvis.building.BuildingAssistant;
import com.gadgetman.jarvis.building.UndoService;
import com.gadgetman.jarvis.commands.ActionExecutor;
import com.gadgetman.jarvis.commands.CommandService;
import com.gadgetman.jarvis.commands.CommandSink;
import com.gadgetman.jarvis.core.platform.Audience;
import com.gadgetman.jarvis.core.platform.Butlers;
import com.gadgetman.jarvis.core.platform.Config;
import com.gadgetman.jarvis.core.platform.Log;
import com.gadgetman.jarvis.core.platform.Owner;
import com.gadgetman.jarvis.core.platform.Platform;
import com.gadgetman.jarvis.core.platform.Subscription;
import com.gadgetman.jarvis.core.platform.Task;
import com.gadgetman.jarvis.core.platform.events.DeathEvent;
import com.gadgetman.jarvis.core.platform.events.PortalEvent;
import com.gadgetman.jarvis.core.platform.events.QuitEvent;
import com.gadgetman.jarvis.core.text.Colors;
import com.gadgetman.jarvis.intent.ChatTrigger;
import com.gadgetman.jarvis.intent.IntentPipeline;
import com.gadgetman.jarvis.memory.ConversationMemory;
import com.gadgetman.jarvis.memory.ExperienceMemory;
import com.gadgetman.jarvis.npc.ButlerService;
import com.gadgetman.jarvis.onboarding.Milestones;
import com.gadgetman.jarvis.onboarding.OnboardingStore;
import com.gadgetman.jarvis.onboarding.Tutorial;
import com.gadgetman.jarvis.onboarding.Welcome;
import com.gadgetman.jarvis.npc.portal.PortalScout;
import com.gadgetman.jarvis.progression.ProgressionManager;
import com.gadgetman.jarvis.recovery.TaskRecoveryHandler;
import com.gadgetman.jarvis.schematics.RequestDecomposer;
import com.gadgetman.jarvis.schematics.SchematicExtras;
import com.gadgetman.jarvis.schematics.SchematicLibrary;
import com.gadgetman.jarvis.steward.Courtesies;
import com.gadgetman.jarvis.steward.DutyScheduler;
import com.gadgetman.jarvis.steward.MorningReport;
import com.gadgetman.jarvis.steward.remarks.Remarks;
import com.gadgetman.jarvis.ui.Menus;
import com.gadgetman.jarvis.ui.Prompts;
import com.gadgetman.jarvis.ui.TaskMonitor;
import com.gadgetman.jarvis.voice.VoiceConfig;
import com.gadgetman.jarvis.voice.VoiceStatus;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Jarvis, assembled.
 *
 * <p>Everything the butler is, built on a {@link Platform} and a
 * {@link Butlers}. The adapter constructs one of these in its own start-up,
 * hands it the two things only it can supply (the NPC backend and the
 * server-administration {@link ActionExecutor}), and calls {@link #start}.
 * From then on the adapter's job is registration: its command, its listeners,
 * its optional integrations.
 */
public final class JarvisCore {

    private final Platform platform;
    private final String version;
    private final Butlers butlerBackend;
    private final ActionExecutor actions;
    private final Log log;

    private AIConnector ai;
    /** Server facts from knowledge.yml; swapped whole on reload, read from the async AI call. */
    private volatile ServerKnowledge knowledge = ServerKnowledge.EMPTY;
    private DatabaseManager database;
    private ExperienceMemory memory;
    private ConversationMemory conversation;
    private com.gadgetman.jarvis.commands.BundleRegistry bundles;
    private TaskRecoveryHandler recovery;
    private ButlerService butlers;
    private ProgressionManager progression;
    private BuildingAssistant building;
    private UndoService undo;
    private SchematicLibrary schematics;
    private SchematicExtras schematicExtras = SchematicExtras.NONE;
    private VoiceStatus voiceStatus = VoiceStatus.NONE;
    private final VoiceConfig voiceConfig;
    private RequestDecomposer requestDecomposer;
    private ConfirmationManager confirmations;
    private PlayerRequestManager requests;
    private DutyScheduler duties;
    private MorningReport morningReport;
    private Remarks remarks;
    private PortalScout portalScout;
    private IntentPipeline intents;
    private Prompts prompts;
    private AiSettings aiSettings;
    private String installId;
    private CloudActivation cloud;
    private ChatTrigger chatTrigger;
    private Courtesies courtesies;
    private TaskMonitor taskMonitor;
    private Menus menus;
    private CommandService commands;
    private final Milestones milestones = new Milestones();
    private Tutorial tutorial;
    private Welcome welcome;
    /** Whether an AI can answer, for onboarding: TRUE, FALSE, or null before the first probe. */
    private java.util.function.Supplier<Boolean> aiCheck = this::aiUsableFromProbe;

    private final List<Subscription> subscriptions = new ArrayList<>();
    private final List<Task> tasks = new ArrayList<>();

    public JarvisCore(Platform platform, String version, Butlers butlerBackend, ActionExecutor actions) {
        this.platform = platform;
        this.voiceConfig = new VoiceConfig(platform.config(), () -> voiceStatus.settingsChanged());
        this.version = version;
        this.butlerBackend = butlerBackend;
        this.actions = actions;
        this.log = platform.log();
    }

    // ==================== LIFECYCLE ====================

    /** Build every subsystem, in dependency order, and start the ones that tick. */
    public void start() {
        Config config = platform.config();

        ai = new AIConnector(config, log);
        loadKnowledge();
        installId = InstallId.load(platform.dataDir(), log);
        ai.setInstallId(installId);

        database = new DatabaseManager(config, log, platform.dataDir());
        database.initializeDatabaseConnections();

        memory = new ExperienceMemory(config, log, platform.scheduler(), database);

        // What he remembers of each player (FB-04): condensed conversation and
        // notable events. All database work is off the server thread.
        conversation = new ConversationMemory(platform, database, ai::summarizeConversation);
        subscriptions.add(platform.events().on(DeathEvent.class, e -> {
            if (!conversation.recordsEvents()) return;
            String line = ConversationMemory.deathLine(e.message(), e.where());
            platform.scheduler().async(() -> conversation.recordEvent(e.who().id(), line));
        }));
        subscriptions.add(platform.events().on(PortalEvent.class, e -> {
            if (!conversation.recordsEvents()) return;
            String line = ConversationMemory.portalLine(e.from(), e.to());
            platform.scheduler().async(() -> conversation.recordEvent(e.who().id(), line));
        }));
        platform.scheduler().async(() -> conversation.prune(System.currentTimeMillis()));
        tasks.add(platform.scheduler().every(1_728_000L, 1_728_000L,   // daily
                self -> platform.scheduler().async(() -> conversation.prune(System.currentTimeMillis()))));
        // Reward bundles (FB-08): admin-written command lists, triggered by name.
        bundles = new com.gadgetman.jarvis.commands.BundleRegistry(platform, database, System::currentTimeMillis);
        recovery = new TaskRecoveryHandler(config, log, platform.scheduler(), ai);

        butlers = new ButlerService(platform, butlerBackend, recovery);
        butlers.setMilestones(milestones);   // FB-11: the tutorial watches what he's asked to do
        log.info("NPC system initialized on " + butlerBackend.name() + ".");

        // Service record — created before anything can issue him a tool.
        progression = new ProgressionManager(platform, database);
        progression.attach(butlers);
        butlers.setProgression(progression);

        // One undo for everything he builds; the builders all record into it.
        undo = new UndoService(platform, database, memory);
        undo.setMilestones(milestones);
        building = new BuildingAssistant(platform, butlers, ai, memory, database, progression, undo);
        schematics = new SchematicLibrary(platform, butlers, undo);
        requestDecomposer = new RequestDecomposer(config, log, ai, database);
        confirmations = new ConfirmationManager(config.getLong("confirmation-timeout-seconds", 30));
        building.setConfirmations(confirmations);   // FB-07: build previews wait on Confirm/Cancel
        requests = new PlayerRequestManager();
        duties = new DutyScheduler(platform);
        morningReport = new MorningReport(platform, butlers, requests, duties);

        // Idle commentary. Off unless steward.remarks.enabled; start() is a
        // no-op otherwise, so nothing ticks for a server that has not asked.
        remarks = new Remarks(platform, butlers);
        remarks.start();

        // Portals: he notes the ones we pass, and can do the 1:8 arithmetic
        // whether or not he has ever seen one.
        portalScout = new PortalScout(platform, butlers);
        portalScout.start();

        // The one road from an utterance to an action; chat, voice and the
        // command's fallback all use it.
        intents = new IntentPipeline(this);
        prompts = new Prompts(platform);
        aiSettings = new AiSettings(platform, ai);
        cloud = new CloudActivation(platform, aiSettings, installId, new CloudActivation.HttpApi());

        // FB-09: say on boot which AI providers can answer; if none, how to get one.
        probeProviders(statuses -> {
            log.info(ProviderProbe.statusLine(statuses));
            if (ProviderProbe.usable(statuses).isEmpty()) {
                for (String line : ProviderProbe.noProviderBox(platform.config().getString("ai.ollama.model", "mistral"))) log.warn(line);
            }
        });
        // FB-11: first-join welcome, the tutorial, and the admin's "no AI yet" buttons
        // (which replace FB-09's one-line join notice).
        OnboardingStore onboardingStore = new OnboardingStore(database, log);
        java.util.function.BiConsumer<Owner, String> speak = (who, line) -> voiceStatus.speak(who, line);
        tutorial = new Tutorial(platform, onboardingStore, milestones,
                () -> !Boolean.FALSE.equals(aiCheck.get()),
                () -> config.getBoolean("build.enable-undo", true),
                who -> butlers.isSpawned(who), speak, System::currentTimeMillis);
        tutorial.start();
        welcome = new Welcome(platform, onboardingStore, tutorial, () -> aiCheck.get(), speak, System::currentTimeMillis);
        welcome.start();
        chatTrigger = new ChatTrigger(platform, intents, prompts);
        chatTrigger.start();
        courtesies = new Courtesies(platform, ai);
        courtesies.start();

        // Progress bar for long jobs, plus the order queue.
        taskMonitor = new TaskMonitor(this);
        taskMonitor.start();

        menus = new Menus(this);
        menus.start();
        commands = new CommandService(this);

        // Per-session state that goes when the player does
        subscriptions.add(platform.events().on(QuitEvent.class, e -> {
            Owner player = e.who();
            // Idle-remark cooldowns are per-session state; the mute is not, and stays.
            remarks.forget(player);
            portalScout.forget(player);
            log.fine("Cleaned up Jarvis state for disconnected player: " + player.name());
        }));

        // Periodic cleanup of old requests (every 5 minutes)
        tasks.add(platform.scheduler().every(6000L, 6000L, self -> requests.cleanOld()));

        // TPS monitor — warn admins if TPS drops below the threshold
        double tpsThreshold = config.getDouble("butler.tps-warn-threshold", 18.0);
        tasks.add(platform.scheduler().every(1200L, 1200L, self -> {   // every 60 seconds
            double tps = platform.tps();
            if (tps < tpsThreshold) {
                String msg = Colors.RED + "[Jarvis] Warning: Server TPS is "
                        + String.format("%.1f", tps) + " (threshold: " + tpsThreshold + ")";
                for (Owner p : platform.players().online()) {
                    if (p.hasPermission("jarvis.admin")) p.message(msg);
                }
            }
        }));
    }

    /** The last provider probe (FB-09), or null before the first one finishes. */
    private volatile List<ProviderProbe.Status> providerStatus;

    /**
     * Check which AI providers can answer, off the server thread; the result
     * comes back on it, and is kept for the op's join line.
     */
    public void probeProviders(java.util.function.Consumer<List<ProviderProbe.Status>> then) {
        ProviderProbe probe = ProviderProbe.of(platform.config(), ai, aiSettings.enabled());
        platform.scheduler().async(probe::run, statuses -> {
            providerStatus = statuses;
            if (then != null) then.accept(statuses);
        });
    }

    public List<ProviderProbe.Status> providerStatus() { return providerStatus; }

    private Boolean aiUsableFromProbe() {
        List<ProviderProbe.Status> last = providerStatus;
        return last == null ? null : !ProviderProbe.usable(last).isEmpty();
    }

    /**
     * Replace how onboarding decides whether an AI can answer (TRUE, FALSE,
     * or null for "not known yet"). Tests use it; the default reads the last
     * provider probe.
     */
    public void setAiCheck(java.util.function.Supplier<Boolean> check) {
        this.aiCheck = check == null ? this::aiUsableFromProbe : check;
    }

    /** Stop everything, in the reverse of the order it started. */
    public void shutdown() {
        if (cloud != null) cloud.stop();
        tasks.forEach(Task::cancel);
        tasks.clear();
        subscriptions.forEach(Subscription::cancel);
        subscriptions.clear();
        if (progression != null) progression.saveAll();
        if (menus != null) menus.shutdown();
        if (welcome != null) welcome.shutdown();
        if (tutorial != null) tutorial.shutdown();
        if (taskMonitor != null) taskMonitor.shutdown();
        if (courtesies != null) courtesies.shutdown();
        if (chatTrigger != null) chatTrigger.shutdown();
        if (duties != null) duties.shutdown();
        if (remarks != null) remarks.shutdown();
        if (portalScout != null) portalScout.shutdown();
        if (butlers != null) {
            butlers.shutdown();
            butlers.dismissAll();
        }
        if (building != null) building.shutdown();
        if (undo != null) undo.flush();   // its queued writes, before the database goes
        if (database != null) database.closeDatabases();
        log.info("Jarvis AI Companion v" + version + " disabled.");
    }

    /** Re-read config.yml, then tell every subsystem that watches it. */
    public void reload() {
        platform.config().reload();
        if (ai != null) ai.reloadConfig();
        loadKnowledge();
        if (memory != null) memory.reload();
        if (conversation != null) conversation.reload();
        if (bundles != null) bundles.reload(platform.config());
        if (recovery != null) recovery.reload();
        if (requestDecomposer != null) requestDecomposer.reload();
        if (remarks != null) remarks.reload();
        if (portalScout != null) portalScout.reload();
        voiceStatus.settingsChanged();
        if (aiSettings != null) probeProviders(statuses -> log.info(ProviderProbe.statusLine(statuses)));
        log.info("Jarvis v" + version + " reloaded!");
    }

    /** Give the library an editor for saving clipboards and rotated pastes. */
    public void setSchematicExtras(SchematicExtras extras) {
        this.schematicExtras = extras == null ? SchematicExtras.NONE : extras;
    }

    /** The voice plugin, once registered, answers {@code /jarvis voice}. */
    public void setVoiceStatus(VoiceStatus status) {
        this.voiceStatus = status == null ? VoiceStatus.NONE : status;
    }

    public VoiceStatus voiceStatus() { return voiceStatus; }

    /** The writable voice settings, for the menu and the console. */
    public VoiceConfig voiceConfig() { return voiceConfig; }

    // ==================== ACCESSORS ====================

    public Platform platform() { return platform; }
    public String version() { return version; }
    public AIConnector ai() { return ai; }

    /** Admin-written server facts from knowledge.yml (FB-03); empty when there is none. */
    public ServerKnowledge knowledge() { return knowledge; }

    /** (Re)read knowledge.yml from the data folder; called at start and on /jarvis reload. */
    private void loadKnowledge() {
        String name = WorldContext.Settings.from(platform.config()).knowledgeFile();
        Path dir = platform.dataDir();
        Path file = dir.resolve(name).normalize();
        if (!file.startsWith(dir.normalize())) {
            log.warn("ai.context.knowledge-file must stay inside the Jarvis folder; ignoring " + name);
            knowledge = ServerKnowledge.EMPTY;
            return;
        }
        knowledge = ServerKnowledge.load(file, log);
        if (!knowledge.isEmpty()) {
            log.info("Server knowledge: " + knowledge.facts().size() + " facts, "
                    + knowledge.locations().size() + " locations from " + name);
        }
    }
    public DatabaseManager database() { return database; }
    public ExperienceMemory memory() { return memory; }
    public TaskRecoveryHandler recovery() { return recovery; }
    public ButlerService butlers() { return butlers; }
    public ProgressionManager progression() { return progression; }
    public BuildingAssistant building() { return building; }
    public UndoService undo() { return undo; }
    public SchematicLibrary schematics() { return schematics; }
    public RequestDecomposer requestDecomposer() { return requestDecomposer; }
    public ActionExecutor actions() { return actions; }
    public ConfirmationManager confirmations() { return confirmations; }
    public ConversationMemory conversation() { return conversation; }
    public com.gadgetman.jarvis.commands.BundleRegistry bundles() { return bundles; }
    public PlayerRequestManager requests() { return requests; }
    public DutyScheduler duties() { return duties; }
    public MorningReport morningReport() { return morningReport; }
    public Remarks remarks() { return remarks; }
    public PortalScout portalScout() { return portalScout; }
    public IntentPipeline intents() { return intents; }
    /** Questions answered in chat, for menus that need a typed value. */
    public Prompts prompts() { return prompts; }
    /** The AI providers as an operator sets them up. */
    public AiSettings aiSettings() { return aiSettings; }
    /** Jarvis Cloud activation and status ({@code /jarvis cloud}). */
    public CloudActivation cloud() { return cloud; }
    /** This install's random ID (see {@link InstallId}). */
    public String installId() { return installId; }
    public TaskMonitor taskMonitor() { return taskMonitor; }
    public Menus menus() { return menus; }
    public Milestones milestones() { return milestones; }
    public Tutorial tutorial() { return tutorial; }
    public CommandSink commands() { return commands; }

    public void saveClipboard(Owner player, String name) {
        schematicExtras.saveClipboard(player, name);
    }

    public void rotatedPaste(Owner player, String name, int degrees) {
        if (undo().refuseWhileRunning(player)) return;
        schematicExtras.rotateAndPaste(player, name, degrees);
    }

    // ==================== DEBUG ====================

    public void printDebug(Audience requester) {
        log.info("==== Jarvis Debug Info v" + version + " ====");
        requester.message("==== Jarvis Debug Info v" + version + " ====");

        if (ai == null) {
            log.warn("AI connector not initialized");
            requester.message(Colors.RED + "AI connector not initialized");
        } else {
            String info = "AI Provider: " + ai.getProvider() + ", model: " + ai.getModel();
            if (ai.isAutoMode()) {
                info += Colors.GRAY + " (auto mode)";
            }
            log.info(Colors.strip(info));
            requester.message(Colors.YELLOW + info);

            // Show provider status in auto mode
            if (ai.isAutoMode()) {
                requester.message(Colors.GRAY + "--- AI Provider Status ---");
                for (var entry : ai.getProviderStatus().entrySet()) {
                    String status = entry.getValue();
                    String color = status.contains("active") ? Colors.GREEN :
                                   status.contains("available") ? Colors.YELLOW :
                                   status.contains("cooldown") ? Colors.RED : Colors.GRAY;
                    requester.message(Colors.GRAY + "  " + entry.getKey() + ": " + color + status);
                }
            }
        }

        if (butlers == null) {
            log.warn("NPC system not initialized");
            requester.message(Colors.RED + "NPC system not initialized");
        } else {
            String npcInfo = "Active NPCs: " + butlers.getActiveNpcCount();
            String taskInfo = "Active tasks: " + butlers.getActiveTaskCount();
            log.info(npcInfo);
            log.info(taskInfo);
            requester.message(Colors.GREEN + npcInfo);
            requester.message(Colors.GREEN + taskInfo);
        }

        if (database == null) {
            log.warn("Database manager not initialized");
            requester.message(Colors.RED + "Database manager not initialized");
        } else {
            log.info("Database connections initialized");
            requester.message(Colors.GREEN + "Database connections initialized");
        }

        if (memory == null || !memory.isEnabled()) {
            requester.message(Colors.GRAY + "Experience memory: disabled");
        } else {
            int successes = memory.getSuccessCount();
            boolean unlocked = memory.isReducedModeBuildUnlocked();
            requester.message(Colors.GREEN + "Experience memory: " + Colors.WHITE + successes + " successful builds"
                    + (unlocked ? Colors.DARK_GREEN + " (reduced-mode freeform builds unlocked)"
                                : Colors.GRAY + " (reduced-mode freeform builds still locked)"));
            var embedder = memory.getEmbeddingClient();
            requester.message(Colors.GRAY + "  embeddings: " + embedder.getModel() + " — "
                    + (embedder.isAvailable() ? Colors.GREEN + "ok"
                                              : Colors.RED + "cooling down: " + embedder.getLastError()));
        }

        if (recovery == null || !recovery.isEnabled()) {
            requester.message(Colors.GRAY + "Self-explain recovery: disabled");
        } else {
            requester.message(Colors.GREEN + "Self-explain recovery: " + Colors.WHITE + "enabled");
        }

        if (requestDecomposer == null || !requestDecomposer.isEnabled()) {
            requester.message(Colors.GRAY + "Schematic feature tags: disabled");
        } else {
            requester.message(Colors.GREEN + "Schematic feature tags: " + Colors.WHITE + "enabled " + Colors.GRAY + "("
                    + requestDecomposer.getCachedCount() + " requests decomposed this session)");
        }

        // Show systems status
        requester.message(Colors.GRAY + "--- Systems Status ---");
        requester.message(Colors.GREEN + "Core NPC & Mining: " + Colors.DARK_GREEN + "on " + butlerBackend.name()
                + " (native pathfinding + timed block breaking)");
        requester.message(Colors.GREEN + "Building System: " + Colors.DARK_GREEN + "Functional");
        requester.message(Colors.GREEN + "Schematic System: " + Colors.DARK_GREEN + "Functional");

        requester.message(Colors.GRAY + "==========================");
    }
}
