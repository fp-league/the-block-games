package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Runs one Block Games match at a time.
 *
 * Phases: IDLE -> COUNTDOWN (frozen on pedestals) -> GRACE (no PvP) -> BATTLE
 *         -> DEATHMATCH_COUNTDOWN -> DEATHMATCH -> ENDING -> IDLE
 *
 * Every block the mod places (pedestals, chests, cornucopia) is recorded and restored when the
 * match ends, and the world border is put back how it was.
 */
public class GameManager {
    public enum Phase { IDLE, VOTING, REAPING, COUNTDOWN, GRACE, BATTLE, DEATHMATCH_COUNTDOWN, DEATHMATCH, ENDING }

    private HGConfig config;
    private final Random rnd = new Random();
    private final Sidebar sidebar = new Sidebar();
    private final Sponsors sponsors = new Sponsors();

    private Phase phase = Phase.IDLE;
    private MinecraftServer server;
    private ServerLevel level;
    private double centerX, centerZ;
    private int centerY;
    private int radius;          // arena radius for this match
    private int pedestalRadius;  // pedestal ring radius for this match

    // Built arena
    private ArenaBuilder builder;
    private CapitolBuilder capitolBuilder;
    private ArenaLayout arena; // non-null while a match runs in the built arena
    private final ArenaHazards hazards = new ArenaHazards();
    private final Sabotage sabotage = new Sabotage();

    // Extras
    private final Districts districts = new Districts();
    private final FallenDisplay fallen = new FallenDisplay();
    private final Parachutes parachutes = new Parachutes();
    private boolean quell;           // this match is a Quarter Quell
    private boolean wasPeaceful;     // we switched the world off Peaceful for the match

    // Before the match: the vote and the reaping
    private final Stats stats = new Stats();
    private final Training training = new Training();
    private final Map<UUID, String> votes = new HashMap<>();
    private ArenaLayout pendingArena;
    private ServerLevel pendingLevel;
    private Vec3 pendingPos;
    private final List<UUID> reapIds = new ArrayList<>();
    private final Map<UUID, Integer> toSpectate = new HashMap<>(); // eliminated, switching to spectator next tick
    private int startedDistricts;

    // Players
    private final Set<UUID> lobby = new LinkedHashSet<>();
    private final Map<UUID, String> kitChoice = new HashMap<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Set<UUID> participants = new HashSet<>();   // everyone we changed (tributes + spectators)
    private final Set<UUID> needsReset = new HashSet<>();     // were offline when the match ended
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Vec3> frozenAt = new HashMap<>();
    private final Set<BlockPos> traps = new HashSet<>();   // the Dome's hidden pressure plates still armed this match
    private int startedWith;
    private final List<UUID> winners = new ArrayList<>();

    // World changes
    private final Map<BlockPos, BlockState> changedBlocks = new LinkedHashMap<>();
    private final List<BlockPos> chests = new ArrayList<>();
    private double savedBorderSize, savedBorderX, savedBorderZ;

    // Timing
    private int phaseTicks;

    /** A tribute riding the launch lift up from under the arena onto their pedestal. */
    private static final class Ride {
        final UUID id; final int x, z, groundY, bottomY; final float yaw;
        final List<BlockPos> shaft = new ArrayList<>(); // blocks put back as soon as the ride is over
        final List<BlockPos> doorway = new ArrayList<>(); // the way from the launch room into the tube, sealed at launch
        boolean room;                                      // this tribute starts in an underground launch room
        Ride(UUID id, int x, int z, int groundY, int bottomY, float yaw) {
            this.id = id; this.x = x; this.z = z; this.groundY = groundY; this.bottomY = bottomY; this.yaw = yaw;
        }
    }
    private final List<Ride> rides = new ArrayList<>();
    private int liftTicks;      // how long the current lift ride has been going (0 = no ride)
    private static final int LIFT_DEPTH = 12;
    private int gameTicks;
    private int gameSeconds;
    private boolean refilled, feastWarned, feastSpawned, borderStarted;

    // Border interpolation (done by hand so it works across border API changes)
    private boolean shrinking;
    private double borderFrom, borderTo;
    private int borderStartTick, borderDurationTicks;

    public GameManager(HGConfig config) {
        this.config = config;
        stats.load();
        LootTables.load();
    }

    // ------------------------------------------------------------------ lobby

    public Phase phase() { return phase; }
    public HGConfig config() { return config; }

    private final CapitolNpcs npcs = new CapitolNpcs(this);
    public CapitolNpcs npcs() { return npcs; }
    public Sponsors sponsors() { return sponsors; }
    public boolean isRunning() { return phase != Phase.IDLE; }
    public boolean isAlive(UUID id) { return alive.contains(id); }
    public int aliveCount() { return alive.size(); }
    public Set<UUID> lobby() { return lobby; }

    public boolean join(ServerPlayer player) {
        return lobby.add(player.getUUID());
    }

    public boolean leave(ServerPlayer player) {
        return lobby.remove(player.getUUID());
    }

    public void chooseKit(ServerPlayer player, String kit) {
        kitChoice.put(player.getUUID(), kit);
    }

    public String kitOf(UUID id) {
        return kitChoice.get(id);
    }

    public void reload() {
        this.config = HGConfig.load();
        LootTables.load();
    }

    public void setCenter(double x, double z) {
        config.hasCenter = true;
        config.centerX = x;
        config.centerZ = z;
        config.save();
    }

    public void setRadius(int radius) {
        config.arenaRadius = radius;
        config.save();
    }

    // ------------------------------------------------------------------ start

    /** /hg start: runs the arena vote (if 2+ arenas), then the reaping, then the match. Returns an error or null. */
    public String start(CommandSourceStack source) {
        if (phase != Phase.IDLE) return "A game is already running. Use /hg stop first.";
        if (builder != null || capitolBuilder != null) return "Something is still being built. Hang on!";
        server = source.getServer();
        pendingLevel = source.getLevel();
        pendingPos = source.getPosition();
        List<ServerPlayer> tributes = pickTributes();
        if (tributes.size() < config.minPlayers) {
            return "Need at least " + config.minPlayers + " tributes (have " + tributes.size()
                    + "). Players can /hg join, or test alone with /hg set minplayers 1.";
        }
        List<ArenaLayout> arenas = config.layouts();
        if (arenas.size() > 1 && config.arenaVoting) {
            votes.clear();
            setPhase(Phase.VOTING);
            List<String> names = new ArrayList<>();
            for (ArenaLayout a : arenas) names.add(a.style + " (" + a.displayName() + ")");
            broadcast(Msg.with(Component.literal("Vote for the arena! ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                    .append(Component.literal("Type /hg vote <arena> within " + config.voteSeconds + "s: " + String.join(", ", names))
                            .withStyle(ChatFormatting.YELLOW))));
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                Msg.title(p, Component.literal("VOTE").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                        Component.literal("/hg vote <arena>").withStyle(ChatFormatting.GRAY), 5, 50, 10);
            }
            return null;
        }
        afterVote(config.activeLayout());
        return null;
    }

    private List<ServerPlayer> pickTributes() {
        List<ServerPlayer> tributes = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (lobby.contains(p.getUUID())) tributes.add(p);
        }
        if (tributes.isEmpty()) {
            // Nobody used /hg join: everyone who isn't spectating plays.
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!p.isSpectator()) tributes.add(p);
            }
        }
        return tributes;
    }

    /** A vote for an arena style. Returns an error or null. */
    public String vote(ServerPlayer player, String style) {
        if (phase != Phase.VOTING) return "There's no vote right now.";
        if (config.layout(style) == null) return "No " + style + " arena is built. Options: " + String.join(", ", config.arenas.keySet());
        votes.put(player.getUUID(), style);
        broadcast(Msg.info(player.getScoreboardName() + " voted for " + config.layout(style).displayName() + "."));
        return null;
    }

    private void tickVoting() {
        int total = config.voteSeconds * 20;
        if (phaseTicks % 100 == 0 && phaseTicks < total) {
            broadcast(Msg.info(((total - phaseTicks) / 20) + "s left to vote. " + voteTally()));
        }
        if (phaseTicks < total) return;
        Map<String, Integer> count = new HashMap<>();
        for (String v : votes.values()) count.merge(v, 1, Integer::sum);
        List<String> best = new ArrayList<>();
        int top = 0;
        for (ArenaLayout a : config.layouts()) {
            int c = count.getOrDefault(a.style, 0);
            if (c > top) { top = c; best.clear(); }
            if (c == top) best.add(a.style);
        }
        ArenaLayout chosen = config.layout(best.get(rnd.nextInt(best.size())));
        broadcast(Msg.with(Component.literal("The arena will be " + chosen.displayName() + "!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal(top == 0 ? " (nobody voted, so the Gamemakers chose)" : " (" + top + " votes)").withStyle(ChatFormatting.GRAY))));
        afterVote(chosen);
    }

    private String voteTally() {
        Map<String, Integer> count = new HashMap<>();
        for (String v : votes.values()) count.merge(v, 1, Integer::sum);
        List<String> parts = new ArrayList<>();
        for (ArenaLayout a : config.layouts()) parts.add(a.style + ": " + count.getOrDefault(a.style, 0));
        return String.join(", ", parts);
    }

    /** After the vote (or with no vote): the reaping, or straight into the match. */
    private void afterVote(ArenaLayout chosen) {
        pendingArena = chosen;
        if (!config.reaping) {
            begin();
            return;
        }
        reapIds.clear();
        List<ServerPlayer> tributes = pickTributes();
        java.util.Collections.shuffle(tributes, rnd);
        for (ServerPlayer p : tributes) reapIds.add(p.getUUID());
        setPhase(Phase.REAPING);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("THE REAPING").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD),
                    Component.literal("Ladies first...").withStyle(ChatFormatting.GRAY), 10, 50, 10);
        }
        soundAll(SoundEvents.BELL_BLOCK, 1f, 0.8f);
    }

    private static final int REAP_INTRO = 70, REAP_PER = 45, REAP_SHOWN = 12;

    private void tickReaping() {
        int shown = Math.min(reapIds.size(), REAP_SHOWN);
        int t = phaseTicks - REAP_INTRO;
        if (t >= 0 && t % REAP_PER == 0) {
            int i = t / REAP_PER;
            if (i < shown) {
                UUID id = reapIds.get(i);
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                String name = p != null ? p.getScoreboardName() : "?";
                int score = training.scoreOrAssign(id);
                Component title = Component.literal(name).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
                Component sub = Component.literal("Training score: " + score + (training.didTrain(id) ? "" : " (untrained)"))
                        .withStyle(score >= 9 ? ChatFormatting.YELLOW : ChatFormatting.GRAY);
                for (ServerPlayer pl : server.getPlayerList().getPlayers()) Msg.title(pl, title, sub, 3, 35, 7);
                broadcast(Msg.with(Component.literal("Tribute " + (i + 1) + ": ").withStyle(ChatFormatting.GRAY).append(title.copy())
                        .append(Component.literal(" (score " + score + ")").withStyle(ChatFormatting.GRAY))));
                soundAll(SoundEvents.BELL_BLOCK, 0.8f, 1.2f);
            } else if (i == shown) {
                if (reapIds.size() > shown) {
                    for (int k = shown; k < reapIds.size(); k++) training.scoreOrAssign(reapIds.get(k));
                    broadcast(Msg.info("...and " + (reapIds.size() - shown) + " more tributes."));
                }
                begin();
            }
        }
    }

    /** Sets the match up and puts the tributes on their pedestals. */
    private void begin() {
        level = pendingLevel;
        List<ServerPlayer> tributes = pickTributes();
        if (tributes.size() < config.minPlayers) {
            broadcast(Msg.bad("Not enough tributes any more (need " + config.minPlayers + "). The match is off."));
            setPhase(Phase.IDLE);
            return;
        }
        String error = beginMatch(tributes);
        if (error != null) {
            broadcast(Msg.bad(error));
            setPhase(Phase.IDLE);
        }
    }

    private String beginMatch(List<ServerPlayer> tributes) {
        arena = pendingArena;
        if (arena != null) {
            // The built arena always hosts the match.
            centerX = arena.cx + 0.5;
            centerZ = arena.cz + 0.5;
            radius = arena.radius;
            pedestalRadius = Math.max(config.pedestalRadius, arena.pedestalRadius()); // clear of the cornucopia
        } else {
            if (config.hasCenter) {
                centerX = config.centerX;
                centerZ = config.centerZ;
            } else {
                centerX = pendingPos.x;
                centerZ = pendingPos.z;
            }
            radius = config.arenaRadius;
            pedestalRadius = config.pedestalRadius;
        }
        centerY = arena != null ? arena.cornucopiaFloorY()
                : surface((int) Math.floor(centerX), (int) Math.floor(centerZ)).getY();

        resetState();
        hazards.reset(config);

        // Hostile mobs (the mutts) vanish instantly on Peaceful, so the match runs on Easy.
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            wasPeaceful = true;
            server.setDifficulty(Difficulty.EASY, true);
            broadcast(Msg.info("Difficulty set to Easy for the match so the mutts can appear. It goes back to Peaceful afterwards."));
        }
        sabotage.reset();
        fallen.clear();
        parachutes.clear();

        // Quarter Quell: pair tributes into districts (partners get neighbouring pedestals)
        quell = config.quarterQuell && tributes.size() > config.districtSize; // needs at least 2 districts
        if (config.quarterQuell && !quell) {
            broadcast(Msg.info("Not enough tributes for a Quarter Quell (need " + (config.districtSize + 1)
                    + "+), so it's every tribute for themselves this time."));
        }
        if (quell) {
            districts.assign(tributes, config.districtSize, rnd);
            startedDistricts = districts.count();
        }

        // World border (in the built arena it sits right at the cliff edge: the force field)
        WorldBorder border = level.getWorldBorder();
        savedBorderSize = border.getSize();
        savedBorderX = border.getCenterX();
        savedBorderZ = border.getCenterZ();
        border.setCenter(centerX, centerZ);
        border.setSize(radius * 2.0);

        broadcast(Msg.info("Preparing the arena..."));
        buildCornucopia();
        scatterChests();
        if (arena != null) {
            for (int[] spot : arena.tunnelChestSpots()) {
                placeChest(new BlockPos(spot[0], spot[1], spot[2]), LootTables.Tier.COMMON); // supplies hidden in the tunnels
            }
            for (int[] spot : arena.domeChestSpots()) { // the Dome's landmarks and bunkers: the best loot is worth the trip
                placeChest(new BlockPos(spot[0], spot[1], spot[2]), spot[3] == 1 ? LootTables.Tier.CORNUCOPIA : LootTables.Tier.COMMON);
            }
            traps.clear();
            for (int[] t : arena.domeTrapSpots()) traps.add(new BlockPos(t[0], t[1], t[2]));
        }

        // Tributes onto pedestals
        startedWith = tributes.size();
        // launch rooms need a little space between neighbouring tubes
        boolean rooms = config.lifts && config.launchRooms
                && 2 * Math.PI * pedestalRadius / Math.max(1, tributes.size()) >= 5.5;
        for (int i = 0; i < tributes.size(); i++) {
            ServerPlayer p = tributes.get(i);
            double angle = (Math.PI * 2 * i) / tributes.size();
            int px = (int) Math.floor(centerX + Math.cos(angle) * pedestalRadius);
            int pz = (int) Math.floor(centerZ + Math.sin(angle) * pedestalRadius);
            BlockPos ground = surface(px, pz);
            place(ground, Blocks.POLISHED_ANDESITE.defaultBlockState());

            double x = ground.getX() + 0.5, y = ground.getY() + 1, z = ground.getZ() + 0.5;
            float yaw = (float) (Math.toDegrees(Math.atan2(centerZ - z, centerX - x)) - 90.0);
            prepare(p, GameType.SURVIVAL);
            if (config.lifts && ground.getY() - LIFT_DEPTH > level.getMinY() + 2) {
                Ride ride = buildLift(p, ground, yaw); // starts underground and rides up
                if (rooms) buildLaunchRoom(ride, p, i);
                rides.add(ride);
            } else {
                teleport(p, x, y, z, yaw, 0f);
                frozenAt.put(p.getUUID(), new Vec3(x, y, z));
            }

            UUID id = p.getUUID();
            alive.add(id);
            participants.add(id);
            names.put(id, p.getScoreboardName());
            kills.put(id, 0);
            Kits.give(p, kitChoice.get(id));
            if (rooms && config.lifts) giveJacket(p, i);
            stats.played(id, p.getScoreboardName());
            training.scoreOrAssign(id);
        }
        if (quell) districts.createTeams(server, names);

        // Everyone else watches and sponsors
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (alive.contains(p.getUUID())) continue;
            sponsors.grant(p.getUUID(), config.sponsorStartPoints);
            if (config.nonParticipantsSpectate) makeSpectator(p);
        }

        sidebar.create(server);
        for (UUID id : alive) sidebar.setKills(server, sidebarName(id), 0);

        setPhase(Phase.COUNTDOWN);
        if (quell) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                int d = districts.of(p.getUUID());
                Msg.title(p, Component.literal("QUARTER QUELL").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                        Component.literal(d > 0 ? "You fight for District " + d + ". Protect your partner." : "Twice the tributes")
                                .withStyle(d > 0 ? Districts.colour(d) : ChatFormatting.GRAY), 5, 60, 10);
            }
        }
        if (arena != null && arena.isParadise()) {
            broadcast(Msg.with(Component.literal("Rumour has it the arena's water supply is hidden somewhere beneath the woods...")
                    .withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.ITALIC)));
        }
        if (arena != null && arena.isClock()) {
            broadcast(Msg.with(Component.literal("Tick, tock. This arena is a clock. Each hour, something terrible happens in one wedge of it...")
                    .withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.ITALIC)));
        }
        broadcast(Msg.with(Component.literal(startedWith + " tributes have entered the arena. ")
                .withStyle(ChatFormatting.GOLD)
                .append(Component.literal("May the odds be ever in your favour.").withStyle(ChatFormatting.ITALIC, ChatFormatting.GRAY))));
        return null;
    }

    private void resetState() {
        alive.clear();
        participants.clear();
        names.clear();
        kills.clear();
        frozenAt.clear();
        traps.clear();
        rides.clear();
        roomKeep.clear();
        liftTicks = 0;
        changedBlocks.clear();
        chests.clear();
        sponsors.clear();
        winners.clear();
        gameTicks = 0;
        gameSeconds = 0;
        refilled = feastWarned = feastSpawned = borderStarted = shrinking = false;
    }

    private void buildCornucopia() {
        BlockPos centre = surface((int) Math.floor(centerX), (int) Math.floor(centerZ));
        // A gold marker in the ground with a ring of high-tier chests around it
        // (the built arena already has its golden horn).
        if (arena == null) place(centre.below(), Blocks.GOLD_BLOCK.defaultBlockState());
        int n = Math.max(0, config.cornucopiaChests);
        for (int i = 0; i < n; i++) {
            double angle = (Math.PI * 2 * i) / n;
            double ring = cornucopiaRing(n);
            int x = (int) Math.round(centerX - 0.5 + Math.cos(angle) * ring);
            int z = (int) Math.round(centerZ - 0.5 + Math.sin(angle) * ring);
            placeChest(centreSpot(x, z), LootTables.Tier.CORNUCOPIA, angle);
        }
    }

    /**
     * Where a chest at the cornucopia goes. In a built arena that's the cornucopia's floor (the old
     * code used the height map, which put chests on top of the dome), anywhere else the ground.
     */
    /** How far from the middle the cornucopia chests sit: wider when there are lots of them, so they don't overlap. */
    private double cornucopiaRing(int n) {
        double r = Math.max(3, n * 0.55);
        if (arena != null && arena.isDome()) r = Math.min(r, arena.domeCornucopiaRadius() - 4);
        else r = Math.min(r, 5);
        return Math.max(3, r);
    }

    private BlockPos centreSpot(int x, int z) {
        return arena != null ? new BlockPos(x, arena.cornucopiaFloorY(), z) : surface(x, z);
    }

    private void scatterChests() {
        int min = pedestalRadius + 6;
        int span = Math.max(1, radius - (arena != null ? 12 : 6) - min);
        for (int i = 0; i < config.lootChests; i++) {
            for (int attempt = 0; attempt < 12; attempt++) {
                double angle = rnd.nextDouble() * Math.PI * 2;
                double dist = min + rnd.nextDouble() * span;
                int x = (int) Math.floor(centerX + Math.cos(angle) * dist);
                int z = (int) Math.floor(centerZ + Math.sin(angle) * dist);
                BlockPos pos = surface(x, z);
                if (goodChestSpot(pos)) {
                    placeChest(pos, LootTables.Tier.COMMON);
                    break;
                }
            }
        }
    }

    private boolean goodChestSpot(BlockPos pos) {
        return level.getBlockState(pos).canBeReplaced()
                && level.getFluidState(pos).isEmpty()
                && level.getFluidState(pos.below()).isEmpty()
                && !level.getBlockState(pos.below()).isAir();
    }

    // ------------------------------------------------------------------ ticking

    /** Milliseconds per tick the builders may use: less in low-lag mode so the server keeps up. */
    static volatile int buildMillis = 25;
    static volatile boolean lite = false;

    public void tick(MinecraftServer server) {
        if (server.getTickCount() % 100 == 0 || Ground.domes.isEmpty()) {
            List<ArenaLayout> d = new ArrayList<>();
            for (ArenaLayout a : config.layouts()) if (a.isDome()) d.add(a);
            Ground.domes = List.copyOf(d);
        }
        lite = config.lowLag;
        buildMillis = config.lowLag ? 8 : 25;
        tickBuildSaving(server);
        if (builder != null && builder.tick()) builder = null;
        if (capitolBuilder != null && capitolBuilder.tick()) capitolBuilder = null;
        training.tick(server, config.trainingSeconds);
        npcs.tick(server);
        if (!toSpectate.isEmpty()) switchToSpectators(server);
        if (phase == Phase.IDLE) return;
        this.server = server;
        phaseTicks++;

        switch (phase) {
            case VOTING -> tickVoting();
            case REAPING -> tickReaping();
            case COUNTDOWN -> tickCountdown();
            case GRACE, BATTLE, DEATHMATCH -> tickMatch();
            case DEATHMATCH_COUNTDOWN -> tickDeathmatchCountdown();
            case ENDING -> {
                if (phaseTicks % 12 == 0 && phaseTicks <= 120) victoryFireworks();
                if (phaseTicks >= config.endDelaySeconds * 20) finish();
            }
            default -> {}
        }
    }

    private void tickCountdown() {
        if (!rides.isEmpty()) { // the launch lifts are still rising: the countdown waits
            tickLifts();
            phaseTicks = 0;
            return;
        }
        if (config.pedestalMines && phaseTicks > 10) checkMines(); // short delay so teleport lag can't set them off
        else enforceFreeze();
        int total = config.countdownSeconds * 20;
        if (phaseTicks % 20 == 0 && phaseTicks < total) {
            int left = (total - phaseTicks) / 20;
            if (left <= 5 || left % 5 == 0) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    Msg.title(p, Component.literal(String.valueOf(left)).withStyle(left <= 3 ? ChatFormatting.RED : ChatFormatting.GOLD),
                            Component.literal(config.pedestalMines ? "Step off early and you'll be blown up" : "Stay on your pedestal")
                                    .withStyle(ChatFormatting.GRAY), 0, 25, 5);
                }
                soundAll(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, left <= 3 ? 1.6f : 1f);
            }
        }
        if (phaseTicks >= total) {
            frozenAt.clear();
            setPhase(Phase.GRACE);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                Msg.title(p, Component.literal("LET THE GAMES BEGIN").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                        Component.literal("Grace period: " + config.gracePeriodSeconds + "s, no PvP").withStyle(ChatFormatting.GREEN), 5, 50, 15);
            }
            soundAll(SoundEvents.ENDER_DRAGON_GROWL, 0.6f, 1f);
        }
    }

    private void tickMatch() {
        gameTicks++;
        if (!traps.isEmpty() && gameTicks % 2 == 0) checkTraps();
        boolean newSecond = gameTicks % 20 == 0;
        if (newSecond) gameSeconds++;
        tickBorder();
        if (arena != null) {
            if (sabotage.glitching()) sabotage.tick(this, arena);
            else hazards.tick(this, arena, gameTicks, newSecond);
        }
        fallen.tick(this);
        parachutes.tick(level);

        if (!newSecond) return;

        if (config.fallenIntervalSeconds > 0 && gameSeconds % config.fallenIntervalSeconds == 0
                && phase != Phase.DEATHMATCH && !sabotage.glitching()) {
            fallen.start(this);
        }

        if (phase != Phase.DEATHMATCH) runTimeline();

        if (gameSeconds % config.sponsorPointIntervalSeconds == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (!alive.contains(p.getUUID())) sponsors.grant(p.getUUID(), 1);
            }
        }

        updateActionBars();
        sweepAlive();
        checkWin();
    }

    private void runTimeline() {
        if (phase == Phase.GRACE && gameSeconds >= config.gracePeriodSeconds) {
            setPhase(Phase.BATTLE);
            broadcast(Msg.bad("The grace period is over. PvP is enabled!"));
            soundAll(SoundEvents.WITHER_SPAWN, 0.4f, 1.2f);
        }

        if (!refilled && gameSeconds >= config.chestRefillAtSeconds) {
            refilled = true;
            refillChests();
        }

        if (!feastWarned && gameSeconds >= config.feastAtSeconds - config.feastWarningSeconds) {
            feastWarned = true;
            broadcast(Msg.info("The feast begins in " + config.feastWarningSeconds + " seconds at the cornucopia ("
                    + (int) centerX + ", " + centerY + ", " + (int) centerZ + ")."));
        }

        if (!feastSpawned && gameSeconds >= config.feastAtSeconds) {
            feastSpawned = true;
            spawnFeast();
        }

        if (!borderStarted && gameSeconds >= config.borderShrinkAtSeconds) {
            borderStarted = true;
            startShrink(level.getWorldBorder().getSize(), config.borderFinalSize, config.borderShrinkDurationSeconds);
            broadcast(Msg.bad("The arena is shrinking! Head for the centre."));
        }

        boolean fewLeft = startedWith > config.deathmatchPlayers && alive.size() <= config.deathmatchPlayers;
        if (phase == Phase.BATTLE && (fewLeft || gameSeconds >= config.deathmatchAtSeconds) && alive.size() >= 2) {
            startDeathmatch();
        }
    }

    private void refillChests() {
        for (BlockPos pos : chests) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof Container container) {
                boolean centre = pos.distSqr(BlockPos.containing(centerX, pos.getY(), centerZ)) <= 25;
                LootTables.fill(container, centre ? LootTables.Tier.CORNUCOPIA : LootTables.Tier.COMMON, rnd);
            }
        }
        broadcast(Msg.info("The chests have been refilled."));
        soundAll(SoundEvents.CHEST_OPEN, 1f, 0.8f);
    }

    private void spawnFeast() {
        int n = Math.max(0, config.feastChests);
        for (int i = 0; i < n; i++) {
            double angle = (Math.PI * 2 * i) / n + Math.PI / n;
            double ring = cornucopiaRing(config.cornucopiaChests) + 2.5;
            int x = (int) Math.round(centerX - 0.5 + Math.cos(angle) * ring);
            int z = (int) Math.round(centerZ - 0.5 + Math.sin(angle) * ring);
            placeChest(centreSpot(x, z), LootTables.Tier.FEAST, angle);
        }
        broadcast(Msg.with(Component.literal("The feast has begun at the cornucopia!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("THE FEAST").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                    Component.literal("Something each of you needs desperately").withStyle(ChatFormatting.GRAY), 5, 50, 15);
        }
        soundAll(SoundEvents.PLAYER_LEVELUP, 1f, 0.7f);
    }

    // ------------------------------------------------------------------ deathmatch

    private void startDeathmatch() {
        shrinking = false;
        setPhase(Phase.DEATHMATCH_COUNTDOWN);
        WorldBorder border = level.getWorldBorder();
        border.setCenter(centerX, centerZ);
        border.setSize(config.deathmatchBorderSize);

        List<UUID> ids = new ArrayList<>(alive);
        for (int i = 0; i < ids.size(); i++) {
            ServerPlayer p = server.getPlayerList().getPlayer(ids.get(i));
            if (p == null) continue;
            double angle = (Math.PI * 2 * i) / ids.size();
            int px = (int) Math.floor(centerX + Math.cos(angle) * config.deathmatchRadius);
            int pz = (int) Math.floor(centerZ + Math.sin(angle) * config.deathmatchRadius);
            BlockPos ground = surface(px, pz);
            double x = ground.getX() + 0.5, y = ground.getY(), z = ground.getZ() + 0.5;
            float yaw = (float) (Math.toDegrees(Math.atan2(centerZ - z, centerX - x)) - 90.0);
            teleport(p, x, y, z, yaw, 0f);
            frozenAt.put(p.getUUID(), new Vec3(x, y, z));
            p.addEffect(new MobEffectInstance(MobEffects.GLOWING, 20 * 60 * 10, 0, false, false));
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("DEATHMATCH").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                    Component.literal(alive.size() + " tributes remain").withStyle(ChatFormatting.GRAY), 5, 50, 15);
        }
        soundAll(SoundEvents.ENDER_DRAGON_GROWL, 0.8f, 0.7f);
    }

    private void tickDeathmatchCountdown() {
        enforceFreeze();
        if (phaseTicks >= config.deathmatchCountdownSeconds * 20) {
            frozenAt.clear();
            setPhase(Phase.DEATHMATCH);
            startShrink(config.deathmatchBorderSize, config.deathmatchFinalBorderSize, config.deathmatchShrinkSeconds);
            broadcast(Msg.bad("FIGHT!"));
            if (arena != null) hazards.onDeathmatch(this, arena, gameTicks);
            soundAll(SoundEvents.WITHER_SPAWN, 0.5f, 1f);
        }
    }

    // ------------------------------------------------------------------ border

    private void startShrink(double from, double to, int seconds) {
        shrinking = true;
        borderFrom = from;
        borderTo = to;
        borderStartTick = gameTicks;
        borderDurationTicks = Math.max(1, seconds * 20);
    }

    private void tickBorder() {
        if (!shrinking) return;
        if (sabotage.glitching()) { // the border machinery is down: pause the shrink
            borderStartTick++;
            return;
        }
        if (gameTicks % 10 != 0) return;
        double t = Math.min(1.0, (gameTicks - borderStartTick) / (double) borderDurationTicks);
        level.getWorldBorder().setSize(borderFrom + (borderTo - borderFrom) * t);
        if (t >= 1.0) shrinking = false;
    }

    // ------------------------------------------------------------------ damage & death

    public boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        if (training.onDamage(entity, source)) return false; // training dummies count the hit and take no damage
        if (entity instanceof ServerPlayer sp && toSpectate.containsKey(sp.getUUID())) return false; // just eliminated
        if (phase == Phase.IDLE || !(entity instanceof ServerPlayer player) || !alive.contains(player.getUUID())) return true;
        if (phase == Phase.COUNTDOWN || phase == Phase.DEATHMATCH_COUNTDOWN || phase == Phase.ENDING) return false;
        if (phase == Phase.GRACE && source.getEntity() instanceof ServerPlayer) return false;
        if (quell && source.getEntity() instanceof ServerPlayer attacker && attacker != player
                && districts.same(attacker.getUUID(), player.getUUID())) return false; // no hurting your partner
        hazards.onMuttHit(source.getEntity(), player); // snakebites, tracker jacker venom...
        return true;
    }

    public boolean allowDeath(LivingEntity entity, DamageSource source, float amount) {
        if (entity instanceof ServerPlayer sp && toSpectate.containsKey(sp.getUUID())) {
            sp.setHealth(sp.getMaxHealth());
            return false;
        }
        if (phase == Phase.IDLE || !(entity instanceof ServerPlayer player) || !alive.contains(player.getUUID())) return true;
        ServerPlayer killer = source.getEntity() instanceof ServerPlayer k && k != player ? k : null;
        if (killer == null && player.getKillCredit() instanceof ServerPlayer credited && credited != player) killer = credited;
        eliminate(player, source.getLocalizedDeathMessage(player), killer);
        return false; // we handle the "death" ourselves: no death screen, straight to spectator
    }

    public void onDisconnect(ServerPlayer player) {
        if (phase == Phase.IDLE) return;
        if (alive.contains(player.getUUID())) {
            eliminate(player, Component.literal(player.getScoreboardName() + " fled the arena"), null);
        }
    }

    public void onJoin(ServerPlayer player) {
        UUID id = player.getUUID();
        if (phase == Phase.IDLE || phase == Phase.VOTING || phase == Phase.REAPING) {
            if (needsReset.remove(id)) {
                prepare(player, GameType.SURVIVAL);
            }
            if (config.lobbyBuilt && config.lobbyOnJoin) sendToLobby(player);
            return;
        }
        if (!alive.contains(id)) {
            sponsors.grant(id, config.sponsorStartPoints);
            if (config.nonParticipantsSpectate) makeSpectator(player);
            player.sendSystemMessage(Msg.info("A Block Games match is in progress. Sponsor a tribute with /hg sponsor."));
        }
    }

    private void eliminate(ServerPlayer player, Component deathMessage, ServerPlayer killer) {
        UUID id = player.getUUID();
        if (!alive.remove(id)) return;

        if (killer != null && alive.contains(killer.getUUID())) {
            int k = kills.merge(killer.getUUID(), 1, Integer::sum);
            sidebar.setKills(server, sidebarName(killer.getUUID()), k);
        }
        sidebar.remove(server, sidebarName(id));
        frozenAt.remove(id);
        fallen.add(names.get(id));
        stats.died(id, names.get(id), alive.size() + 1);
        if (killer != null) stats.kill(killer.getUUID(), killer.getScoreboardName());

        player.getInventory().dropAll();
        player.setHealth(player.getMaxHealth());
        player.removeAllEffects();
        player.clearFire();
        player.stopRiding();
        player.setDeltaMovement(Vec3.ZERO);
        // Switch to spectator on the next tick, outside Minecraft's damage handling: doing it in the middle
        // of a fatal hit could leave the player's game frozen. They're protected from damage until then.
        toSpectate.put(id, 1);
        sponsors.grant(id, config.sponsorStartPoints);

        broadcast(Msg.with(deathMessage.copy().withStyle(ChatFormatting.RED)));
        broadcast(Msg.info(alive.size() + (alive.size() == 1 ? " tribute remains." : " tributes remain.")));
        cannon();
        Msg.title(player, Component.literal("ELIMINATED").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                Component.literal("Placed #" + (alive.size() + 1) + ". Sponsor someone with /hg sponsor").withStyle(ChatFormatting.GRAY), 5, 60, 15);
        player.sendSystemMessage(Msg.info("You're spectating now: fly with space and shift, or click a tribute to watch through their eyes."));

        checkWin();
    }

    private void cannon() {
        soundAll(SoundEvents.LIGHTNING_BOLT_THUNDER, 0.7f, 1.6f);
    }

    private void checkWin() {
        if (phase == Phase.ENDING || phase == Phase.IDLE || phase == Phase.VOTING || phase == Phase.REAPING) return;
        if (startedWith < 2) return; // solo test games run until /hg stop
        boolean over = alive.size() <= 1; // one tribute left always ends it
        if (!over && quell && startedDistricts >= 2) {
            Set<Integer> left = new HashSet<>();
            for (UUID id : alive) left.add(districts.of(id));
            over = left.size() <= 1; // or one district left in a Quarter Quell
        }
        if (!over) return;
        winners.clear();
        winners.addAll(alive);
        for (UUID w : winners) {
            stats.won(w, names.get(w));
            ServerPlayer p = server.getPlayerList().getPlayer(w);
            if (p != null) p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, crown());
        }
        stats.save();
        setPhase(Phase.ENDING);
        shrinking = false;
        frozenAt.clear();
        fallen.stop(level);

        Component title;
        Component subtitle;
        if (winners.isEmpty()) {
            title = Component.literal("NO VICTOR").withStyle(ChatFormatting.GRAY, ChatFormatting.BOLD);
            subtitle = Component.literal("The arena claimed everyone").withStyle(ChatFormatting.GRAY);
        } else if (winners.size() == 1) {
            UUID w = winners.get(0);
            title = Component.literal(names.get(w)).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
            subtitle = Component.literal("is the victor of The Block Games! (" + kills.getOrDefault(w, 0) + " kills)")
                    .withStyle(ChatFormatting.YELLOW);
        } else {
            int d = districts.of(winners.get(0));
            List<String> who = new ArrayList<>();
            for (UUID w : winners) who.add(names.get(w));
            title = Component.literal("DISTRICT " + d + " WINS").withStyle(Districts.colour(d), ChatFormatting.BOLD);
            subtitle = Component.literal(String.join(" & ", who) + " are the victors!").withStyle(ChatFormatting.YELLOW);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) Msg.title(p, title, subtitle, 10, 100, 20);
        broadcast(Msg.with(title.copy().append(Component.literal(" ").append(subtitle))));
        soundAll(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
    }

    // ------------------------------------------------------------------ stop / cleanup

    /** Ends the match immediately and restores the world. */
    public void stop() {
        if (phase == Phase.IDLE) return;
        broadcast(Msg.bad("The match was stopped."));
        if (phase == Phase.VOTING || phase == Phase.REAPING) {
            setPhase(Phase.IDLE); // nothing was set up yet
            return;
        }
        finish();
    }

    public void shutdown() {
        training.cancelAll();
        stats.save();
        if (phase == Phase.VOTING || phase == Phase.REAPING) setPhase(Phase.IDLE);
        if (phase != Phase.IDLE) finish();
    }

    private void finish() {
        // Restore blocks in reverse order (chests first, then what was under them).
        List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(changedBlocks.entrySet());
        for (int i = entries.size() - 1; i >= 0; i--) {
            BlockPos pos = entries.get(i).getKey();
            if (level.getBlockEntity(pos) instanceof Container container) container.clearContent();
            level.setBlock(pos, entries.get(i).getValue(), 3);
        }
        changedBlocks.clear();
        rides.clear();
        liftTicks = 0;
        chests.clear();
        hazards.cleanup();
        sabotage.stop(level);
        fallen.stop(level);
        fallen.clear();
        parachutes.clear();
        if (quell) districts.removeTeams(server);
        quell = false;
        if (wasPeaceful) {
            server.setDifficulty(Difficulty.PEACEFUL, true);
            wasPeaceful = false;
        }

        // Clear dropped loot in the arena.
        double r = radius + 16;
        AABB box = new AABB(centerX - r, level.getMinY(), centerZ - r, centerX + r, level.getMaxY(), centerZ + r);
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box, e -> true)) item.discard();

        WorldBorder border = level.getWorldBorder();
        border.setCenter(savedBorderX, savedBorderZ);
        border.setSize(savedBorderSize);
        shrinking = false;

        sidebar.destroy(server);

        for (UUID id : participants) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                needsReset.add(id);
                continue;
            }
            prepare(p, GameType.SURVIVAL);
            if (config.lobbyBuilt) sendToLobby(p);
            else teleport(p, centerX + 0.5, centerY + 1, centerZ + 0.5, p.getYRot(), 0f);
            if (winners.contains(id)) p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, crown()); // victors keep the crown
        }
        stats.save();

        alive.clear();
        participants.clear();
        frozenAt.clear();
        toSpectate.clear();
        sponsors.clear();
        arena = null;
        setPhase(Phase.IDLE);
    }

    // ------------------------------------------------------------------ arena building

    /** Starts building an arena ("paradise" or "classic") around the command source. Returns an error or null. */
    public String buildArena(CommandSourceStack source, String style) {
        if (phase != Phase.IDLE) return "Stop the match before building the arena.";
        if (builder != null) return "The arena is already being built.";
        ServerLevel lvl = source.getLevel();
        Vec3 pos = source.getPosition();
        int cx = (int) Math.floor(pos.x), cz = (int) Math.floor(pos.z);
        int baseY = Math.max(lvl.getMinY() + 40, (int) Math.floor(pos.y) - 1);
        int r = config.arenaRadius;
        if (baseY + 70 > lvl.getMaxY()) return "Too high up: stand lower so the mountain fits under the build limit.";

        ArenaLayout layout = new ArenaLayout(cx, cz, baseY, r, style);
        for (ArenaLayout other : config.layouts()) { // arenas can't overlap
            if (other.style.equals(layout.style)) continue; // rebuilding the same style replaces it
            double gap = Math.hypot(other.cx - cx, other.cz - cz) - other.radius - r;
            if (gap < 16) {
                return "Too close to " + other.displayName() + " arena (at " + other.cx + ", " + other.cz + "). Move at least "
                        + (int) Math.ceil(16 - gap) + " blocks further away, or forget it first with /hg arena forget " + other.style + ".";
            }
        }
        MinecraftServer srv = source.getServer();
        HGConfig.BuildProgress bp = new HGConfig.BuildProgress();
        bp.style = style; bp.x = cx; bp.z = cz; bp.baseY = baseY; bp.radius = r;
        config.building = bp;
        config.save();
        startBuilder(srv, lvl, layout);
        srv.getPlayerList().broadcastSystemMessage(Msg.info("The Gamemakers are building the arena (radius " + r + ", centre "
                + cx + ", " + cz + "). Expect lag while it builds. If the server restarts, it carries on where it left off."), false);
        return null;
    }

    /** Creates the arena builder; when it finishes, the arena is saved and announced. */
    private void startBuilder(MinecraftServer srv, ServerLevel lvl, ArenaLayout layout) {
        int cx = layout.cx, cz = layout.cz, baseY = layout.baseY, r = layout.radius;
        builder = new ArenaBuilder(srv, lvl, layout, () -> {
            config.building = null;
            HGConfig.ArenaRecord rec = new HGConfig.ArenaRecord();
            rec.style = layout.style; rec.x = cx; rec.z = cz; rec.baseY = baseY; rec.radius = r;
            config.arenas.put(layout.style, rec);
            config.activeArena = layout.style;
            config.save();
            String ready = switch (layout.style) {
                case ArenaLayout.CLASSIC -> "The arena is ready: a forest, a lake, an open field and a golden horn. Let the games begin.";
                case ArenaLayout.FIRST -> "The Capitol Arena stands ready: an open field, concrete stands, locked gates. Nowhere to hide.";
                case ArenaLayout.TENTH -> "The bombed Capitol Arena is ready: craters, rubble, and tunnels underneath. Mind the snakes.";
                case ArenaLayout.CLOCK -> "The clock arena is ready: a saltwater lake, a jungle, and a horror for every hour. Tick, tock.";
                case ArenaLayout.DOME -> "The Dome is ready: eight lands under glass, and something waiting in every one of them.";
                default -> "The arena is ready. It looks like paradise. Everything in it wants you dead.";
            };
            srv.getPlayerList().broadcastSystemMessage(Msg.with(Component.literal(ready)
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)), false);
        });
    }

    /** Saves how far the build has got every 10 seconds, and picks up an unfinished build after a restart. */
    private void tickBuildSaving(MinecraftServer srv) {
        if (builder != null && config.building != null && srv.getTickCount() % 200 == 0) {
            int[] p = builder.progress();
            config.building.stage = p[0];
            config.building.index = p[1];
            config.save();
        }
        if (builder == null && config.building != null && srv.getTickCount() > 100 && phase == Phase.IDLE) {
            HGConfig.BuildProgress bp = config.building;
            ArenaLayout layout = new ArenaLayout(bp.x, bp.z, bp.baseY, bp.radius, bp.style);
            startBuilder(srv, srv.overworld(), layout);
            builder.resumeAt(bp.stage, bp.index);
            srv.getPlayerList().broadcastSystemMessage(Msg.info("Carrying on building the " + layout.displayName()
                    + " arena where it left off (centre " + bp.x + ", " + bp.z + ")..."), false);
        }
    }

    /** Stops using an arena for matches (the terrain stays). Returns false if there's no such arena. */
    public boolean forgetArena(String style) {
        if (config.building != null && style.equals(config.building.style)) { // also cancels an unfinished build
            config.building = null;
            builder = null;
            config.arenas.remove(style);
            config.save();
            return true;
        }
        if (config.arenas.remove(style) == null) return false;
        if (style.equals(config.activeArena)) config.activeArena = "";
        config.save();
        return true;
    }

    public boolean useArena(String style) {
        if (!config.arenas.containsKey(style)) return false;
        config.activeArena = style;
        config.save();
        return true;
    }

    public List<String> arenaInfo() {
        List<String> lines = new ArrayList<>();
        if (config.arenas.isEmpty()) {
            lines.add("No arenas built. In a fresh world: /hg arena build <first|tenth|paradise|classic|clock> confirm");
            return lines;
        }
        ArenaLayout active = config.activeLayout();
        for (ArenaLayout a : config.layouts()) {
            lines.add(a.style + ": " + a.displayName() + " at " + a.cx + ", " + a.baseY + ", " + a.cz + " (radius " + a.radius + ")"
                    + (active != null && active.style.equals(a.style) ? "  <- used when there's no vote" : ""));
        }
        lines.add("Voting " + (config.arenaVoting ? "on" : "off") + ", hazards " + (config.arenaHazards ? "on" : "off") + ".");
        return lines;
    }

    // ------------------------------------------------------------------ /event

    public static final List<String> EVENTS = List.of(
            "volcano", "butterflies", "squirrels", "birds", "porcupine", "trackerjackers", "firewall", "hounds", "bombs", "snakes",
            "lightning", "bloodrain", "fog", "monkeys", "jabberjays", "wave",
            "sandstorm", "blizzard", "junglemutts", "forestwolves", "grovejackers", "rockslide", "toxicfog", "peacekeepers",
            "feast", "refill", "border", "deathmatch", "glitch", "endgrace", "fallen");

    /** Sets off an event right now. Returns an error message, or null on success. */
    public String runEvent(String event) {
        if (phase != Phase.GRACE && phase != Phase.BATTLE) {
            return phase == Phase.IDLE ? "No match is running. Start one with /hg start."
                    : "Events can only be set off during the main part of a match (not the countdown, deathmatch or ending).";
        }
        boolean paradiseOnly = List.of("volcano", "butterflies", "squirrels", "birds", "porcupine").contains(event);
        boolean clockOnly = List.of("lightning", "bloodrain", "fog", "monkeys", "jabberjays", "wave").contains(event);
        if (clockOnly && (arena == null || !arena.isClock())) return "That horror belongs to the 75th Games clock arena.";
        boolean domeOnly = List.of("sandstorm", "blizzard", "junglemutts", "forestwolves", "grovejackers", "rockslide", "toxicfog", "peacekeepers").contains(event);
        if (domeOnly && (arena == null || !arena.isDome())) return "That storm belongs to the Dome arena.";
        boolean arenaOnly = paradiseOnly || List.of("glitch", "trackerjackers", "firewall", "hounds", "bombs", "snakes").contains(event);
        if (arenaOnly && arena == null) return "That event needs a built arena (/hg arena build confirm).";
        if (paradiseOnly && !arena.isParadise()) return "That event only exists in the paradise arena.";

        if (arenaOnly && sabotage.glitching()) return "The arena is offline right now. Wait for the backup generator.";

        switch (event) {
            case "volcano" -> {
                if (hazards.erupting()) return "The volcano is already erupting.";
                hazards.startEruption(this);
            }
            case "butterflies" -> hazards.spawnMuttWave(this, gameTicks, true);
            case "squirrels" -> hazards.spawnMuttWave(this, gameTicks, false);
            case "feast" -> {
                feastWarned = true;
                feastSpawned = true;
                spawnFeast();
            }
            case "refill" -> {
                refilled = true;
                refillChests();
            }
            case "border" -> {
                borderStarted = true;
                startShrink(level.getWorldBorder().getSize(), config.borderFinalSize, config.borderShrinkDurationSeconds);
                broadcast(Msg.bad("The arena is shrinking! Head for the centre."));
            }
            case "deathmatch" -> startDeathmatch();
            case "glitch" -> sabotage.startGlitch(this);
            case "snakes" -> hazards.releaseSnakes(this, arena, gameTicks);
            case "birds" -> hazards.releaseBirds(this, gameTicks);
            case "porcupine" -> hazards.releasePorcupine(this, gameTicks);
            case "lightning" -> hazards.strikeHorrorNearTribute(this, arena, ArenaHazards.Horror.LIGHTNING, gameTicks);
            case "bloodrain" -> hazards.strikeHorrorNearTribute(this, arena, ArenaHazards.Horror.BLOOD_RAIN, gameTicks);
            case "fog" -> hazards.strikeHorrorNearTribute(this, arena, ArenaHazards.Horror.FOG, gameTicks);
            case "monkeys" -> hazards.strikeHorrorNearTribute(this, arena, ArenaHazards.Horror.MONKEYS, gameTicks);
            case "jabberjays" -> hazards.strikeHorrorNearTribute(this, arena, ArenaHazards.Horror.JABBERJAYS, gameTicks);
            case "wave" -> hazards.strikeHorrorNearTribute(this, arena, ArenaHazards.Horror.WAVE, gameTicks);
            case "sandstorm" -> hazards.startStorm(this, arena, ArenaLayout.DESERT, gameTicks);
            case "blizzard" -> hazards.startStorm(this, arena, ArenaLayout.SNOW, gameTicks);
            case "junglemutts" -> hazards.startStorm(this, arena, ArenaLayout.JUNGLE, gameTicks);
            case "forestwolves" -> hazards.startStorm(this, arena, ArenaLayout.FOREST, gameTicks);
            case "grovejackers" -> hazards.startStorm(this, arena, ArenaLayout.CHERRY, gameTicks);
            case "rockslide" -> hazards.startStorm(this, arena, ArenaLayout.BADLANDS, gameTicks);
            case "toxicfog" -> hazards.startStorm(this, arena, ArenaLayout.SWAMP, gameTicks);
            case "peacekeepers" -> hazards.startStorm(this, arena, ArenaLayout.RUINS, gameTicks);
            case "trackerjackers" -> hazards.releaseTrackerJackers(this, gameTicks);
            case "firewall" -> hazards.startFireWall(this, arena);
            case "hounds" -> hazards.releaseHounds(this, arena, gameTicks, arena.isClassic());
            case "bombs" -> hazards.bombard(this, arena, gameTicks);
            case "fallen" -> {
                if (fallen.active()) return "The fallen are already being shown.";
                if (sabotage.glitching()) return "The arena is offline right now.";
                if (!fallen.start(this)) return "No tributes have fallen since the last showing.";
            }
            case "endgrace" -> {
                if (phase != Phase.GRACE) return "The grace period is already over.";
                setPhase(Phase.BATTLE);
                broadcast(Msg.bad("The Gamemakers have cut the grace period short. PvP is enabled!"));
                soundAll(SoundEvents.WITHER_SPAWN, 0.4f, 1.2f);
            }
            default -> {
                return "Unknown event. Try: " + String.join(", ", EVENTS);
            }
        }
        return null;
    }

    /** Rebuilds just the cornucopia in the built arena (swaps the old horn for the pavilion). */
    public String rebuildCornucopia(CommandSourceStack source) {
        if (config.arenas.isEmpty()) return "No arena built yet.";
        if (phase != Phase.IDLE) return "Stop the match first.";
        if (builder != null) return "The arena is still being built.";
        for (ArenaLayout a : config.layouts()) {
            if (a.isStadium()) continue; // the stadiums have no cornucopia structure
            new ArenaBuilder(source.getServer(), source.getLevel(), a, () -> {}).rebuildCornucopia();
        }
        return null;
    }

    // ------------------------------------------------------------------ lobby, training, stats, the crown

    /** Builds the Capitol hub around the command source. Returns an error or null. */
    public String buildCapitol(CommandSourceStack source) {
        if (capitolBuilder != null || builder != null) return "Something is already being built. Hang on!";
        if (phase != Phase.IDLE) return "Stop the match first.";
        Vec3 pos = source.getPosition();
        int x = (int) Math.floor(pos.x), y = (int) Math.floor(pos.y) - 1, z = (int) Math.floor(pos.z);
        for (ArenaLayout a : config.layouts()) {
            double gap = Math.hypot(a.cx - x, a.cz - z) - a.radius - CapitolPlan.RADIUS;
            if (gap < 16) return "Too close to " + a.displayName() + " arena. Move at least " + (int) Math.ceil(16 - gap) + " blocks further away.";
        }
        if (y + 125 > source.getLevel().getMaxY()) return "Too high up: stand lower so the giant towers fit.";
        MinecraftServer srv = source.getServer();
        capitolBuilder = new CapitolBuilder(srv, source.getLevel(), x, y, z, () -> {
            config.lobbyBuilt = true;
            config.lobbyX = x;
            config.lobbyY = y;
            config.lobbyZ = z;
            config.save();
            if (config.npcs) npcs.spawn(srv);
            srv.getPlayerList().broadcastSystemMessage(Msg.with(Component.literal(
                    "Welcome to the Capitol! This is the hub now: players come here between matches.")
                    .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)), false);
        });
        srv.getPlayerList().broadcastSystemMessage(Msg.info("Building the Capitol: " + (CapitolPlan.RADIUS * 2)
                + " blocks across, so it takes a few minutes. Turn on /hg set lite true first on a small server."), false);
        return null;
    }

    public void sendToLobby(ServerPlayer p) {
        if (!config.lobbyBuilt) return;
        ServerLevel target = server != null ? server.overworld() : (ServerLevel) p.level();
        // arrive on the City Circle, south of the fountain, facing the mansion
        p.teleportTo(target, config.lobbyX + 0.5, config.lobbyY + 1, config.lobbyZ + CapitolPlan.SPAWN_DZ + 0.5, Set.<Relative>of(), 180f, 0f, true);
        p.resetFallDistance();
    }

    public String train(ServerPlayer p) {
        if (phase != Phase.IDLE && phase != Phase.VOTING) return "Training happens between matches.";
        if (isAlive(p.getUUID())) return "You're in the arena!";
        return training.start(p, config.trainingSeconds);
    }

    public Integer trainingScore(UUID id) { return training.score(id); }

    /** Sponsor gift cost for a tribute: a training score of 9+ makes gifts 1 point cheaper. */
    public int giftCost(UUID tribute, int base) {
        Integer score = training.score(tribute);
        return score != null && score >= 9 ? Math.max(1, base - 1) : base;
    }

    public Stats stats() { return stats; }

    /** The Victor's Crown: a shining golden helmet. */
    private static ItemStack crown() {
        ItemStack crown = new ItemStack(Items.GOLDEN_HELMET);
        crown.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.literal("Victor's Crown").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        crown.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return crown;
    }

    /** Fireworks around the victors. */
    private void victoryFireworks() {
        String[] colours = {"[I;15778903,16777215]", "[I;14692394,15778903]", "[I;6143215,16777215]"};
        for (UUID w : winners) {
            ServerPlayer p = server.getPlayerList().getPlayer(w);
            if (p == null) continue;
            double angle = rnd.nextDouble() * Math.PI * 2;
            double x = p.getX() + Math.cos(angle) * 6, z = p.getZ() + Math.sin(angle) * 6;
            String cmd = String.format(java.util.Locale.ROOT,
                    "summon firework_rocket %.1f %.1f %.1f {LifeTime:%d,FireworksItem:{id:\"minecraft:firework_rocket\",count:1,"
                            + "components:{\"minecraft:fireworks\":{flight_duration:1,explosions:[{shape:\"large_ball\",colors:%s,has_trail:true,has_twinkle:true}]}}}}",
                    x, p.getY() + 1, z, 25 + rnd.nextInt(15), colours[rnd.nextInt(colours.length)]);
            try {
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), cmd);
            } catch (Exception ignored) {
                // fireworks are only decoration
            }
        }
    }

    // ------------------------------------------------------------------ for ArenaHazards

    ServerLevel level() { return level; }
    MinecraftServer server() { return server; }
    int gameSeconds() { return gameSeconds; }

    List<ServerPlayer> aliveTributes() {
        List<ServerPlayer> list = new ArrayList<>();
        for (UUID id : alive) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    void broadcastMsg(Component message) { broadcast(message); }

    /** Places a block and remembers what was there, so it is put back after the match. */
    void placeRecorded(BlockPos pos, BlockState state) { place(pos, state); }

    void suspendHazards() { hazards.cleanup(); }

    void stopFallen() { fallen.stop(level); }

    /** Sends a sponsor gift down on a parachute near the tribute. */
    /** Spends the sender's points and parachutes the gift to the tribute. Returns an error or null. */
    public String sponsor(ServerPlayer sender, ServerPlayer target, Sponsors.Gift gift) {
        if (!isRunning()) return "There's no match running.";
        if (isAlive(sender.getUUID())) return "Tributes can't sponsor. Survive first!";
        if (!isAlive(target.getUUID())) return target.getScoreboardName() + " isn't a living tribute.";
        if (gift == null) return "Unknown gift. See /hg gifts.";
        int cost = giftCost(target.getUUID(), gift.cost()); // tributes who trained well are cheaper to sponsor
        if (!sponsors.spend(sender.getUUID(), cost)) {
            return "That costs " + cost + " points; you have " + sponsors.points(sender.getUUID()) + ".";
        }
        sendGift(target, gift.stack().get());
        Msg.sound(target, SoundEvents.PLAYER_LEVELUP, 1f, 1.5f);
        Msg.title(target, Component.literal("").withStyle(ChatFormatting.LIGHT_PURPLE),
                Component.literal("A silver parachute is drifting down to you: " + gift.description()).withStyle(ChatFormatting.LIGHT_PURPLE), 5, 50, 10);
        target.sendSystemMessage(Msg.with(Component.literal("A sponsor sent you a gift: " + gift.description()
                + "! Look up, and grab it before anyone else does.").withStyle(ChatFormatting.LIGHT_PURPLE)));
        return null;
    }

    public void sendGift(ServerPlayer target, ItemStack gift) {
        parachutes.drop(level, target, target.getScoreboardName(), gift, rnd);
    }

    // ------------------------------------------------------------------ districts

    public void chooseDistrict(ServerPlayer player, int d) {
        districts.choose(player.getUUID(), d);
    }

    public Map<UUID, Integer> districtChoices() {
        return districts.choices();
    }

    public Integer chosenDistrict(UUID id) {
        return districts.chosen(id);
    }

    private String sidebarName(UUID id) {
        String name = names.get(id);
        if (!quell || name == null) return name;
        return "D" + districts.of(id) + " " + name;
    }

    // ------------------------------------------------------------------ sabotage hooks

    public InteractionResult onUseBlock(Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        BlockPos clicked = hit.getBlockPos();

        // Lobby signs
        String action = Lobby.actionAt(config, clicked);
        if (action != null) {
            lobbyAction(sp, action);
            return InteractionResult.SUCCESS;
        }

        ItemStack held = player.getItemInHand(hand);
        boolean igniter = held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE);

        // Burning a path through the ladybug hedge (during a match in the paradise arena)
        if (igniter && this.arena != null && this.arena.isParadise() && isAlive(sp.getUUID())
                && this.arena.isHedge(clicked.getX(), clicked.getZ())) {
            BlockState st = level.getBlockState(clicked);
            if (st.is(Blocks.FLOWERING_AZALEA_LEAVES) || st.is(Blocks.AZALEA_LEAVES)) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dy = -1; dy <= 3; dy++) {
                            BlockPos b = clicked.offset(dx, dy, dz);
                            BlockState bs = level.getBlockState(b);
                            if (bs.is(Blocks.FLOWERING_AZALEA_LEAVES) || bs.is(Blocks.AZALEA_LEAVES)) place(b, Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                level.sendParticles(ParticleTypes.FLAME, clicked.getX() + 0.5, clicked.getY() + 1, clicked.getZ() + 0.5, 60, 1.2, 1.5, 1.2, 0.02);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, clicked.getX() + 0.5, clicked.getY() + 2, clicked.getZ() + 0.5, 20, 1, 1.5, 1, 0.02);
                Msg.sound(sp, SoundEvents.FIRECHARGE_USE, 1f, 1f);
                hazards.burnLadybugs(clicked.getX(), clicked.getY(), clicked.getZ(), 6);
                return InteractionResult.SUCCESS;
            }
        }

        ArenaLayout arena = null; // the paradise arena whose tank chamber was clicked, if any
        for (ArenaLayout a : config.layouts()) {
            if (a.isParadise() && (clicked.equals(Sabotage.fuse(a)) || a.inChamber(clicked.getX(), clicked.getY(), clicked.getZ()))) arena = a;
        }
        if (arena == null) return InteractionResult.PASS;
        if (!clicked.equals(Sabotage.fuse(arena))) {
            // No lighting fires anywhere else in the chamber: it would set the TNT off for real.
            if (igniter && arena.inChamber(clicked.getX(), clicked.getY(), clicked.getZ())) {
                sp.sendSystemMessage(Msg.info("Too damp down here to start a fire. Try lighting the fuse itself."));
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        }
        if (phase != Phase.IDLE && sp.level() != level) return InteractionResult.PASS;
        return sabotage.onUseFuse(this, arena, sp, player.getItemInHand(hand));
    }

    /** Survival players can't dig into a tank chamber or break the lobby signs. */
    public boolean allowBreak(Player player, BlockPos pos) {
        if (player.isCreative()) return true;
        if (Lobby.actionAt(config, pos) != null) return false;
        if (phase == Phase.COUNTDOWN && alive.contains(player.getUUID())) return false; // no digging out of the lift or off the pedestal
        for (ArenaLayout a : config.layouts()) {
            if (a.inChamber(pos.getX(), pos.getY(), pos.getZ())) return false;
        }
        return true;
    }

    void lobbyAction(ServerPlayer p, String action) {
        if (action.startsWith("kit:")) {
            String kit = action.substring(4);
            if (isRunning() && isAlive(p.getUUID())) { p.sendSystemMessage(Msg.bad("Too late, the games have begun.")); return; }
            chooseKit(p, kit);
            Kits.Kit k = Kits.get(kit);
            p.sendSystemMessage(Msg.good("Kit selected: " + kit + (k != null ? " (" + k.description() + ")" : "")));
            return;
        }
        switch (action) {
            case "join" -> {
                if (isRunning() && phase != Phase.VOTING) { p.sendSystemMessage(Msg.bad("A match is already running. You can still sponsor tributes.")); return; }
                if (join(p)) broadcast(Msg.good(p.getScoreboardName() + " volunteered as tribute! (" + lobby.size() + " in lobby)"));
                else p.sendSystemMessage(Msg.info("You're already in the lobby."));
            }
            case "leave" -> p.sendSystemMessage(leave(p) ? Msg.good("You left the lobby.") : Msg.info("You aren't in the lobby."));
            case "train" -> {
                String err = train(p);
                if (err != null) p.sendSystemMessage(Msg.bad(err));
            }
            case "stats" -> {
                Stats.Record r = stats.get(p.getUUID(), p.getScoreboardName());
                p.sendSystemMessage(Msg.info("You: " + r.wins + " wins, " + r.kills + " kills, " + r.games + " games."));
                int i = 1;
                for (Stats.Record t : stats.top("wins", 5)) {
                    p.sendSystemMessage(Msg.info("#" + (i++) + " " + t.name + ": " + t.wins + " wins, " + t.kills + " kills"));
                }
            }
            default -> {}
        }
    }

    void playAll(SoundEvent sound, float volume, float pitch) { soundAll(sound, volume, pitch); }

    // ------------------------------------------------------------------ helpers

    private void setPhase(Phase next) {
        phase = next;
        phaseTicks = 0;
    }

    private void prepare(ServerPlayer p, GameType mode) {
        p.setGameMode(mode);
        p.getInventory().clearContent();
        p.removeAllEffects();
        p.clearFire();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.getFoodData().setSaturation(5.0f);
        p.resetFallDistance();
    }

    private void makeSpectator(ServerPlayer p) {
        participants.add(p.getUUID());
        p.setGameMode(GameType.SPECTATOR);
        teleport(p, centerX + 0.5, centerY + 15, centerZ + 0.5, p.getYRot(), 45f);
    }

    private void teleport(ServerPlayer p, double x, double y, double z, float yaw, float pitch) {
        p.teleportTo(level, x, y, z, Set.<Relative>of(), yaw, pitch, true);
        p.resetFallDistance();
    }

    /**
     * Safety net: a tribute who has left the server, died without the mod catching it, or been switched
     * to spectator mode is no longer in the game.
     */
    private void sweepAlive() {
        for (UUID id : new ArrayList<>(alive)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                alive.remove(id);
                frozenAt.remove(id);
                sidebar.remove(server, sidebarName(id));
                fallen.add(names.get(id));
                stats.died(id, names.get(id), alive.size() + 1);
                broadcast(Msg.with(Component.literal(names.getOrDefault(id, "A tribute") + " is gone from the arena").withStyle(ChatFormatting.RED)));
                broadcast(Msg.info(alive.size() + (alive.size() == 1 ? " tribute remains." : " tributes remain.")));
                cannon();
            } else if (p.isSpectator() || p.isDeadOrDying()) {
                eliminate(p, Component.literal(p.getScoreboardName() + " left the arena"), null);
            }
        }
    }

    private void switchToSpectators(MinecraftServer server) {
        for (UUID id : new ArrayList<>(toSpectate.keySet())) {
            int wait = toSpectate.get(id) - 1;
            if (wait > 0) { toSpectate.put(id, wait); continue; }
            toSpectate.remove(id);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || alive.contains(id)) continue;
            if (phase == Phase.IDLE) continue; // the match ended meanwhile; finish() already reset them
            p.setHealth(p.getMaxHealth());
            p.setGameMode(GameType.SPECTATOR);
            p.onUpdateAbilities(); // make sure their game knows they can fly
            // a fresh position update unsticks the player's game, lifted a little off the ground
            ServerLevel lvl = (ServerLevel) p.level();
            p.teleportTo(lvl, p.getX(), p.getY() + 1.5, p.getZ(), Set.<Relative>of(), p.getYRot(), p.getXRot(), true);
            p.resetFallDistance();
        }
    }

    // ------------------------------------------------------------ launch lifts

    /**
     * Digs a glass launch tube under a pedestal (lit with sea lanterns) and puts the tribute on a platform at the
     * bottom. A short glass tube also stands round the pedestal until the lift arrives. Every block goes back
     * as soon as the ride is over (and again at the end of the match, as a safety net).
     */
    private Ride buildLift(ServerPlayer p, BlockPos ground, float yaw) {
        int gx = ground.getX(), gy = ground.getY(), gz = ground.getZ();
        Ride ride = new Ride(p.getUUID(), gx, gz, gy, gy - LIFT_DEPTH, yaw);
        for (int y = ride.bottomY - 1; y <= gy + 2; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos at = new BlockPos(gx + dx, y, gz + dz);
                    boolean centre = dx == 0 && dz == 0;
                    BlockState state;
                    if (y == ride.bottomY - 1) state = centre ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState();
                    else if (centre) state = Blocks.AIR.defaultBlockState();
                    else if (y > gy) state = Blocks.GLASS.defaultBlockState();                 // the tube round the pedestal
                    else state = (y - ride.bottomY) % 3 == 0 && (dx == 0 || dz == 0)
                            ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.GLASS.defaultBlockState();
                    place(at, state);
                    ride.shaft.add(at);
                }
            }
        }
        teleport(p, gx + 0.5, ride.bottomY, gz + 0.5, yaw, 0f);
        Msg.title(p, Component.literal("Get ready").withStyle(ChatFormatting.GOLD), Component.literal("Your lift is rising into the arena").withStyle(ChatFormatting.GRAY), 5, 70, 10);
        Msg.sound(p, SoundEvents.BEACON_AMBIENT, 1f, 0.7f);
        return ride;
    }

    /** Moves everyone up their tube a little each tick; when they arrive, the tube opens and the countdown starts. */
    private void tickLifts() {
        liftTicks++;
        boolean anyRoom = false;
        for (Ride r : rides) anyRoom |= r.room;
        int prep = anyRoom ? Math.max(5, config.launchRoomSeconds) * 20 : 0;
        if (liftTicks <= prep) { // everyone is getting ready in their launch room
            tickLaunchRooms(prep);
            return;
        }
        int wait = 30, rise = Math.max(40, config.liftSeconds * 20);
        double progress = Math.max(0, Math.min(1, (liftTicks - prep - wait) / (double) rise));
        for (Ride ride : rides) {
            ServerPlayer p = server.getPlayerList().getPlayer(ride.id);
            double y = ride.bottomY + (ride.groundY + 1 - ride.bottomY) * progress;
            int floor = (int) Math.floor(y) - 1;
            // the platform under their feet moves up with them
            BlockPos under = new BlockPos(ride.x, floor, ride.z);
            if (floor >= ride.bottomY && floor < ride.groundY && !level.getBlockState(under).is(Blocks.POLISHED_ANDESITE)) {
                level.setBlock(under, Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
                level.setBlock(under.below(), Blocks.AIR.defaultBlockState(), 3);
            }
            if (p != null && alive.contains(ride.id)) {
                p.teleportTo(level, ride.x + 0.5, y, ride.z + 0.5, Set.of(Relative.X_ROT, Relative.Y_ROT), 0f, 0f, true);
                p.setDeltaMovement(Vec3.ZERO);
                p.resetFallDistance();
                if (liftTicks == prep + wait) Msg.sound(p, SoundEvents.PISTON_EXTEND, 1f, 0.6f);
                if (liftTicks > prep + wait && liftTicks % 10 == 0) level.sendParticles(ParticleTypes.END_ROD, ride.x + 0.5, y - 0.2, ride.z + 0.5, 4, 0.3, 0.1, 0.3, 0.01);
            }
        }
        if (progress < 1) return;

        // arrived: put the ground back, open the tube and freeze everyone on their pedestal
        for (Ride ride : rides) {
            for (BlockPos at : ride.shaft) {
                BlockState original = changedBlocks.get(at);
                if (original != null) level.setBlock(at, original, 3);
            }
            BlockPos ground = new BlockPos(ride.x, ride.groundY, ride.z);
            level.setBlock(ground, Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
            ServerPlayer p = server.getPlayerList().getPlayer(ride.id);
            Vec3 top = new Vec3(ride.x + 0.5, ride.groundY + 1, ride.z + 0.5);
            if (p != null && alive.contains(ride.id)) {
                p.teleportTo(level, top.x, top.y, top.z, Set.of(Relative.X_ROT, Relative.Y_ROT), 0f, 0f, true);
                frozenAt.put(ride.id, top);
            }
            level.sendParticles(ParticleTypes.CLOUD, top.x, top.y, top.z, 12, 0.6, 0.2, 0.6, 0.02);
        }
        soundAll(SoundEvents.BEACON_ACTIVATE, 1f, 1.2f);
        rides.clear();
        roomKeep.clear();
        liftTicks = 0;
    }

    // ------------------------------------------------------------ launch rooms

    /** True while tributes are waiting in their launch rooms or riding up (stylist NPCs may exist). */
    public boolean launchRoomsActive() { return phase == Phase.COUNTDOWN && !rides.isEmpty(); }

    private final Set<BlockPos> roomKeep = new HashSet<>(); // launch-room air and tubes other rooms mustn't wall over

    private static Direction dir(int dx, int dz) {
        if (dx > 0) return Direction.EAST;
        if (dx < 0) return Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private void roomBlock(Ride ride, BlockPos pos, BlockState state, boolean force) {
        BlockPos key = pos.immutable();
        if (!force && roomKeep.contains(key)) return;
        place(key, state);
        ride.shaft.add(key);
    }

    /**
     * Builds the tribute's launch room beside the bottom of their tube, on the side away from the Cornucopia:
     * white walls, a lit ceiling, a mirror, a wardrobe, a bench, a red carpet to the tube, a name sign and a
     * stylist. Everything goes back when the lifts arrive, like the tube itself.
     */
    private void buildLaunchRoom(Ride ride, ServerPlayer p, int index) {
        for (BlockPos at : ride.shaft) roomKeep.add(at);
        double ox = ride.x + 0.5 - centerX, oz = ride.z + 0.5 - centerZ;
        final int dx = Math.abs(ox) >= Math.abs(oz) ? (ox >= 0 ? 1 : -1) : 0;
        final int dz = dx != 0 ? 0 : (oz >= 0 ? 1 : -1);
        final int px = -dz, pz = dx;     // across the room
        int y0 = ride.bottomY;           // the room's floor level matches the lift platform
        final int cx = ride.x + dx * 5, cz = ride.z + dz * 5;
        java.util.function.BiFunction<Integer, Integer, int[]> at = (u, v) -> new int[]{cx + dx * u + px * v, cz + dz * u + pz * v};

        // the shell first, then the inside
        for (int u = -3; u <= 4; u++) {
            for (int v = -3; v <= 3; v++) {
                for (int y = y0 - 1; y <= y0 + 4; y++) {
                    int[] xz = at.apply(u, v);
                    BlockPos pos = new BlockPos(xz[0], y, xz[1]);
                    boolean inside = Math.abs(u) <= 2 && Math.abs(v) <= 2 && y >= y0 && y <= y0 + 3;
                    if (inside) continue;
                    BlockState st;
                    if (u == 4) {
                        if (Math.abs(v) > 1 || y < y0 + 1 || y > y0 + 2) continue;
                        st = Blocks.BLACK_CONCRETE.defaultBlockState();      // the dark behind the mirror
                    } else if (y == y0 - 1) st = Blocks.POLISHED_DIORITE.defaultBlockState();
                    else if (y == y0 + 4) st = Math.abs(u) == 1 && Math.abs(v) == 1 && u < 3
                            ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.SMOOTH_QUARTZ.defaultBlockState();
                    else if (u == 3 && Math.abs(v) <= 1 && (y == y0 + 1 || y == y0 + 2)) st = Blocks.TINTED_GLASS.defaultBlockState();
                    else st = Blocks.WHITE_CONCRETE.defaultBlockState();
                    roomBlock(ride, pos, st, false);
                }
            }
        }
        for (int u = -2; u <= 2; u++) {
            for (int v = -2; v <= 2; v++) {
                for (int y = y0; y <= y0 + 3; y++) {
                    int[] xz = at.apply(u, v);
                    BlockPos pos = new BlockPos(xz[0], y, xz[1]);
                    roomBlock(ride, pos, Blocks.AIR.defaultBlockState(), true);
                    roomKeep.add(pos);
                }
            }
        }
        // furniture
        Direction across = dir(px, pz), out = dir(dx, dz);
        for (int u = -2; u <= 2; u++) {
            int[] xz = at.apply(u, 0);
            roomBlock(ride, new BlockPos(xz[0], y0, xz[1]), Blocks.RED_CARPET.defaultBlockState(), true);
        }
        for (int u = 1; u <= 2; u++) { // a wardrobe
            int[] xz = at.apply(u, -2);
            for (int y = y0; y <= y0 + 1; y++) {
                roomBlock(ride, new BlockPos(xz[0], y, xz[1]),
                        Blocks.BARREL.defaultBlockState().setValue(net.minecraft.world.level.block.BarrelBlock.FACING, across), true);
            }
        }
        for (int u = 0; u <= 1; u++) { // a bench against the other wall
            int[] xz = at.apply(u, 2);
            roomBlock(ride, new BlockPos(xz[0], y0, xz[1]),
                    Blocks.QUARTZ_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, across), true);
        }
        int[] pot = at.apply(2, 2);
        roomBlock(ride, new BlockPos(pot[0], y0, pot[1]), Blocks.POTTED_ALLIUM.defaultBlockState(), true);

        // the doorway into the tube: through the tube's glass and the room's wall
        for (int k = 1; k <= 2; k++) {
            for (int y = y0; y <= y0 + 1; y++) {
                BlockPos d = new BlockPos(ride.x + dx * k, y, ride.z + dz * k);
                roomBlock(ride, d, Blocks.AIR.defaultBlockState(), true);
                if (k == 1) ride.doorway.add(d);
            }
        }

        // a name plate by the door
        int[] sg = at.apply(-2, 1);
        BlockPos signPos = new BlockPos(sg[0], y0 + 1, sg[1]);
        roomBlock(ride, signPos, Blocks.AIR.defaultBlockState(), true);
        int d = districts.of(p.getUUID());
        String name = p.getScoreboardName().replaceAll("[^A-Za-z0-9_]", "");
        String cmd = String.format(java.util.Locale.ROOT,
                "setblock %d %d %d minecraft:birch_wall_sign[facing=%s]{front_text:{messages:[\"TRIBUTE\",\"%s\",\"%s\",\"\"]}}",
                signPos.getX(), signPos.getY(), signPos.getZ(), out.getSerializedName(), name, d > 0 ? "District " + d : "No. " + (index + 1));
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), cmd);
        } catch (Exception ignored) {}

        // the stylist, waiting by the wardrobe
        int[] st = at.apply(1, -1);
        npcs.prepStylist(server, level, st[0] + 0.5, y0, st[1] + 0.5, CapitolNpcs.yawTowards(-dx, -dz), index);

        ride.room = true;
        int[] mid = at.apply(0, 0);
        teleport(p, mid[0] + 0.5, y0, mid[1] + 0.5, CapitolNpcs.yawTowards(-dx, -dz), 0f);
        Msg.title(p, Component.literal("The Launch Room").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                Component.literal("Get changed. Your tube rises in " + config.launchRoomSeconds + " seconds").withStyle(ChatFormatting.GRAY), 5, 70, 10);
        Msg.sound(p, SoundEvents.BEACON_AMBIENT, 1f, 0.7f);
    }

    /** The stylist hands every tribute the same arena jacket (in their district's colour in a Quell). No armour value. */
    private void giveJacket(ServerPlayer p, int index) {
        if (!p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty()) return; // their kit has something there
        int d = districts.of(p.getUUID());
        Integer c = quell && d > 0 ? Districts.colour(d).getColor() : null;
        ItemStack jacket = new ItemStack(Items.LEATHER_CHESTPLATE);
        jacket.set(net.minecraft.core.component.DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(c != null ? c : 0x2F4858));
        jacket.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
        jacket.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Arena Jacket").withStyle(ChatFormatting.WHITE));
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, jacket);
    }

    private static final String[] STYLIST_PREP = {
            "Arms up, darling. There. The arena jacket. Everyone gets the same one, but you wear it best.",
            "Breathe. Chin up. When that tube opens, the whole Capitol will be looking at you.",
            "Remember: grab what you can and run. I'd hate to lose my best work on the first day."};

    /** While tributes wait in their launch rooms: a countdown, the stylist's advice, and then into the tube. */
    private void tickLaunchRooms(int prep) {
        int left = Math.max(0, (prep - liftTicks + 19) / 20);
        for (Ride ride : rides) {
            ServerPlayer p = server.getPlayerList().getPlayer(ride.id);
            if (p == null || !alive.contains(ride.id)) continue;
            if (!ride.room) continue;
            if (liftTicks % 20 == 0 && left > 0) {
                p.displayClientMessage(Component.literal("Launch in " + left + "s").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                        .append(Component.literal("  ·  step into your tube when you're ready").withStyle(ChatFormatting.GRAY)), true);
                if (left <= 5) Msg.sound(p, SoundEvents.NOTE_BLOCK_HAT.value(), 1f, 1.2f);
            }
            int line = liftTicks == 40 ? 0 : liftTicks == prep / 2 ? 1 : liftTicks == prep - 100 ? 2 : -1;
            if (line >= 0) {
                p.sendSystemMessage(Component.literal("[Stylist] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                        .append(Component.literal(STYLIST_PREP[line]).withStyle(ChatFormatting.WHITE)));
            }
            // no climbing out of the tube early
            if (p.getY() > ride.bottomY + 2.5) {
                p.teleportTo(level, ride.x + 0.5, ride.bottomY, ride.z + 0.5, Set.of(Relative.X_ROT, Relative.Y_ROT), 0f, 0f, true);
            }
        }
        if (liftTicks < prep) return;
        // time's up: everyone into their tube, and the glass slides shut behind them
        for (Ride ride : rides) {
            if (!ride.room) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(ride.id);
            if (p != null && alive.contains(ride.id)) {
                p.teleportTo(level, ride.x + 0.5, ride.bottomY, ride.z + 0.5, Set.of(Relative.X_ROT, Relative.Y_ROT), 0f, 0f, true);
                p.setDeltaMovement(Vec3.ZERO);
                Msg.title(p, Component.literal("Launch").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                        Component.literal("Good luck, tribute").withStyle(ChatFormatting.GRAY), 3, 40, 10);
            }
            for (BlockPos dpos : ride.doorway) level.setBlock(dpos, Blocks.GLASS.defaultBlockState(), 3);
        }
        npcs.clearPrep(level);
        soundAll(SoundEvents.IRON_DOOR_CLOSE, 1f, 0.8f);
    }

    // ------------------------------------------------------------ the Dome's traps

    private void checkTraps() {
        for (UUID id : new ArrayList<>(alive)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            BlockPos at = p.blockPosition();
            if (!traps.remove(at)) continue;
            if (!level.getBlockState(at).is(Blocks.STONE_PRESSURE_PLATE)) continue; // someone broke it
            springTrap(p, at);
        }
    }

    private void springTrap(ServerPlayer p, BlockPos at) {
        place(at, Blocks.AIR.defaultBlockState());
        Msg.title(p, Component.literal("TRAP!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD), Component.empty(), 0, 30, 10);
        Msg.sound(p, SoundEvents.TRIPWIRE_CLICK_ON, 1f, 0.6f);
        double x = p.getX(), y = p.getY(), z = p.getZ();
        switch (rnd.nextInt(5)) {
            case 0 -> { // an arrow volley from above
                for (int i = 0; i < 9; i++) {
                    var arrow = EntityType.ARROW.create(level, EntitySpawnReason.EVENT);
                    if (arrow == null) continue;
                    arrow.setPos(x + (rnd.nextDouble() - 0.5) * 3, y + 7 + rnd.nextDouble() * 2, z + (rnd.nextDouble() - 0.5) * 3);
                    arrow.setDeltaMovement(0, -1.6, 0);
                    level.addFreshEntity(arrow);
                }
                soundAt(at, SoundEvents.ARROW_SHOOT);
            }
            case 1 -> { // a ring of fire
                for (int i = 0; i < 10; i++) {
                    double ang = i * Math.PI / 5;
                    BlockPos f = BlockPos.containing(x + Math.cos(ang) * 2, y, z + Math.sin(ang) * 2);
                    if (level.getBlockState(f).isAir() && level.getBlockState(f.below()).isFaceSturdy(level, f.below(), net.minecraft.core.Direction.UP))
                        place(f, Blocks.FIRE.defaultBlockState());
                }
                p.igniteForSeconds(3);
                soundAt(at, SoundEvents.FIRECHARGE_USE);
            }
            case 2 -> { // a net of cobwebs
                for (BlockPos w : new BlockPos[]{at, at.above(), at.north(), at.south(), at.east(), at.west()})
                    if (level.getBlockState(w).canBeReplaced()) place(w, Blocks.COBWEB.defaultBlockState());
                p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20 * 6, 2));
                soundAt(at, SoundEvents.WOOL_PLACE);
            }
            case 3 -> { // an alarm: everyone hears where you are, and you glow
                p.addEffect(new MobEffectInstance(MobEffects.GLOWING, 20 * 20, 0));
                broadcast(Msg.with(Component.literal("An alarm is ringing near the " + areaName(at) + "...").withStyle(ChatFormatting.YELLOW)));
                soundAll(SoundEvents.BELL_BLOCK, 1f, 0.8f);
            }
            default -> { // a small blast that hurts but doesn't break the ground
                level.explode(null, x, y, z, 2.2f, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            }
        }
    }

    private void soundAt(BlockPos at, SoundEvent sound) {
        level.playSound(null, at, sound, SoundSource.HOSTILE, 1f, 1f);
    }

    private String areaName(BlockPos at) {
        if (arena == null || !arena.isDome()) return "arena";
        return switch (arena.biome(at.getX(), at.getZ())) {
            case ArenaLayout.FOREST -> "forest";
            case ArenaLayout.CHERRY -> "cherry grove";
            case ArenaLayout.DESERT -> "desert";
            case ArenaLayout.BADLANDS -> "badlands";
            case ArenaLayout.SNOW -> "snowy mountains";
            case ArenaLayout.SWAMP -> "swamp";
            case ArenaLayout.JUNGLE -> "jungle";
            case ArenaLayout.RUINS -> "ruins";
            default -> "cornucopia";
        };
    }

    /** Sends a watcher (not a tribute) up to the Dome's spectator gallery. Returns an error or null. */
    public String watch(ServerPlayer p) {
        ArenaLayout dome = null;
        for (ArenaLayout a : config.layouts()) if (a.isDome()) dome = a;
        if (dome == null) return "There's no Dome arena built.";
        if (isRunning() && alive.contains(p.getUUID())) return "Tributes can't leave the arena!";
        ServerLevel lvl = server.overworld();
        p.teleportTo(lvl, dome.cx + 13.5, dome.galleryY() + 1, dome.cz + 0.5, Set.<Relative>of(), 90f, 30f, true);
        return null;
    }

    /** Settings for a big 24-player event on an 850-block Dome. Returns a summary. */
    public List<String> eventPreset() {
        config.arenaRadius = 425;
        config.arenaStyle = "dome";
        config.quarterQuell = true;
        config.districtSize = 2;
        config.cornucopiaChests = 12;
        config.feastChests = 12;
        config.lootChests = 320;
        config.countdownSeconds = 15;
        config.gracePeriodSeconds = 60;
        config.chestRefillAtSeconds = 600;
        config.feastAtSeconds = 900;
        config.borderShrinkAtSeconds = 900;
        config.borderShrinkDurationSeconds = 1200;
        config.borderFinalSize = 80;
        config.deathmatchAtSeconds = 2400;
        config.lifts = true;
        config.launchRooms = true;
        config.pedestalMines = true;
        config.domeStormSeconds = 120;
        config.minPlayers = 2;
        config.save();
        return List.of(
                "Arena: the Dome, 850 blocks across (radius 425)",
                "Quarter Quell on: 24 tributes in 12 districts of 2",
                "12 cornucopia chests, 12 feast chests, 320 chests across the map plus landmark and bunker loot",
                "15s countdown on the lifts, 60s grace period",
                "Chest refill at 10 min, feast at 15 min",
                "Border starts shrinking at 15 min, down to 80 blocks over 20 min",
                "Deathmatch at 40 min if it's still going, storms every 2 min");
    }

    /** Pedestal mines: anyone who steps off before the gong is blown up. */
    private void checkMines() {
        for (Map.Entry<UUID, Vec3> entry : new ArrayList<>(frozenAt.entrySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(entry.getKey());
            if (p == null) continue;
            Vec3 at = entry.getValue();
            double dx = p.getX() - at.x, dz = p.getZ() - at.z;
            if (dx * dx + dz * dz <= 0.5) continue; // jumping on the spot is fine
            frozenAt.remove(entry.getKey());
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 0.5, at.z, 30, 0.8, 0.8, 0.8, 0.05);
            soundAll(SoundEvents.DRAGON_FIREBALL_EXPLODE, 1f, 0.8f);
            place(BlockPos.containing(at.x, at.y - 1, at.z), Blocks.AIR.defaultBlockState()); // the pedestal is gone
            eliminate(p, Component.literal(p.getScoreboardName() + " stepped off their pedestal too early and was blown up"), null);
        }
    }

    /** Keeps frozen players on their pedestal, letting them look around. */
    private void enforceFreeze() {
        for (Map.Entry<UUID, Vec3> entry : frozenAt.entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(entry.getKey());
            if (p == null) continue;
            Vec3 at = entry.getValue();
            double dx = p.getX() - at.x, dz = p.getZ() - at.z;
            if (dx * dx + dz * dz > 0.04 || Math.abs(p.getY() - at.y) > 1.2) {
                p.teleportTo(level, at.x, at.y, at.z, Set.of(Relative.X_ROT, Relative.Y_ROT), 0f, 0f, true);
            }
        }
    }

    private BlockPos surface(int x, int z) {
        return new BlockPos(x, Ground.y(level, x, z, false), z); // under the dome's roof in a domed arena
    }

    private void place(BlockPos pos, BlockState state) {
        BlockPos key = pos.immutable();
        changedBlocks.putIfAbsent(key, level.getBlockState(key));
        level.setBlock(key, state, 3);
    }

    private void placeChest(BlockPos pos, LootTables.Tier tier) {
        placeChest(pos, tier, Double.NaN);
    }

    /** Places a loot chest; with an angle, it faces outward from the centre so its front is on show. */
    private void placeChest(BlockPos pos, LootTables.Tier tier, double angle) {
        BlockState state = Blocks.CHEST.defaultBlockState();
        if (!Double.isNaN(angle)) {
            double cx = Math.cos(angle), cz = Math.sin(angle);
            Direction facing = Math.abs(cx) >= Math.abs(cz)
                    ? (cx >= 0 ? Direction.EAST : Direction.WEST)
                    : (cz >= 0 ? Direction.SOUTH : Direction.NORTH);
            state = state.setValue(ChestBlock.FACING, facing);
        }
        place(pos, state);
        if (level.getBlockEntity(pos) instanceof Container container) {
            LootTables.fill(container, tier, rnd);
            chests.add(pos.immutable());
        }
    }

    private void broadcast(Component message) {
        server.getPlayerList().broadcastSystemMessage(message, false);
    }

    private void soundAll(SoundEvent sound, float volume, float pitch) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Msg.sound(p, sound, volume, pitch);
        }
    }

    private void soundAll(Holder<SoundEvent> sound, float volume, float pitch) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Msg.sound(p, sound, volume, pitch);
        }
    }

    private void updateActionBars() {
        String phaseName = switch (phase) {
            case GRACE, BATTLE -> sabotage.glitching() ? "ARENA OFFLINE"
                    : (phase == Phase.GRACE ? "Grace " + Msg.time(config.gracePeriodSeconds - gameSeconds) : nextEvent());
            case DEATHMATCH -> "DEATHMATCH";
            default -> "";
        };
        int borderSize = (int) Math.round(level.getWorldBorder().getSize());
        Component bar = Component.literal(phaseName).withStyle(phase == Phase.GRACE ? ChatFormatting.GREEN : ChatFormatting.RED)
                .append(Component.literal("  |  ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(alive.size() + " alive").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("  |  ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal("Border " + borderSize).withStyle(shrinking ? ChatFormatting.RED : ChatFormatting.AQUA));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (alive.contains(p.getUUID())) {
                Msg.actionBar(p, bar);
            } else {
                Msg.actionBar(p, bar.copy().append(Component.literal("  |  ").withStyle(ChatFormatting.DARK_GRAY))
                        .append(Component.literal(sponsors.points(p.getUUID()) + " sponsor pts").withStyle(ChatFormatting.LIGHT_PURPLE)));
            }
        }
    }

    private String nextEvent() {
        if (!refilled) return "Refill in " + Msg.time(config.chestRefillAtSeconds - gameSeconds);
        if (!feastSpawned) return "Feast in " + Msg.time(config.feastAtSeconds - gameSeconds);
        if (!borderStarted) return "Border in " + Msg.time(config.borderShrinkAtSeconds - gameSeconds);
        return "Deathmatch in " + Msg.time(config.deathmatchAtSeconds - gameSeconds);
    }

    /** One-line status for /hg status. */
    public String status() {
        if (phase == Phase.IDLE) return "No match running. " + lobby.size() + " in the lobby.";
        return "Phase: " + phase + ", " + alive.size() + "/" + startedWith + " tributes alive, "
                + Msg.time(gameSeconds) + " elapsed." + (quell ? " Quarter Quell (" + startedDistricts + " districts)." : "");
    }

    public String nameOf(UUID id) {
        return names.get(id);
    }
}
