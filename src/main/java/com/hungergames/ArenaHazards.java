package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The Gamemakers' tricks, per arena (all can also be set off with /event):
 *
 *  every built arena: the force field throws back anything thrown at it; mutts hunt the nearest tribute
 *  paradise (50th):   poisoned water and flowers; stinging butterflies, golden squirrels and candy-pink
 *                     birds in waves; the volcano erupts
 *  classic (74th):    tracker jacker swarms (poison + blindness); a wall of fire sweeps the forest;
 *                     wolf mutts hunt the last tributes in the deathmatch
 *  first (1st):       Capitol hounds are let loose in the stadium
 *  tenth (10th):      rebel bombs keep falling (watch for the flames marking where they'll land);
 *                     rainbow snakes are released, and their bite is poison
 *  clock (75th):      every hour a horror strikes one wedge of the clock: lightning, blood rain,
 *                     poison fog, monkey mutts, jabberjays or a giant wave
 *  paradise also:     touching the hedge brings out a ladybug swarm (burn through with flint and
 *                     steel); a porcupine mutt shoots poison quills
 */
public class ArenaHazards {
    private enum Kind { BUTTERFLY, SQUIRREL, BIRD, SNAKE, TRACKER_JACKER, HOUND, WOLF, LADYBUG, PORCUPINE, MONKEY, PEACEKEEPER }

    /** The clock's horrors, by hour (12 = twelve o'clock). */
    public enum Horror { LIGHTNING, BLOOD_RAIN, FOG, MONKEYS, JABBERJAYS, WAVE }
    private static final Horror[] BY_HOUR = { // index = hour % 12
            Horror.LIGHTNING, Horror.BLOOD_RAIN, Horror.FOG, Horror.MONKEYS, Horror.JABBERJAYS, Horror.WAVE,
            Horror.LIGHTNING, Horror.BLOOD_RAIN, Horror.FOG, Horror.MONKEYS, Horror.JABBERJAYS, Horror.WAVE};

    private int clockHour;            // the current hour (0 = not started)
    private int nextHourAt;           // gameSeconds when the next hour strikes
    private int nextStormAt;          // dome: gameSeconds when the next storm starts
    private int stormBiome = -1;      // dome: which biome the storm is in (-1 none)
    private int stormTicks;           // dome: ticks left in the current storm
    private int stormCount;
    private int horrorTicks;          // ticks left of the current horror
    private int horrorHour;           // the wedge it is in
    private Horror horror;
    private final Map<UUID, Integer> ladybugCooldown = new HashMap<>();

    private record Mutt(Mob mob, Kind kind, int expiresAt) {}

    private record Strike(double x, double y, double z, int at) {}

    private final Random rnd = new Random();
    private final List<Mutt> mutts = new ArrayList<>();
    private final Map<UUID, Kind> kinds = new HashMap<>();
    private final List<Strike> strikes = new ArrayList<>();
    private final Set<UUID> warnedWater = new HashSet<>();
    private final Set<UUID> warnedFlowers = new HashSet<>();

    private int nextMuttAt, muttWave;
    private boolean erupted, snakesReleased, fireWallDone;
    private int eruptionTicks;
    private int nextTrackerJackersAt, nextHoundsAt, nextBombsAt;

    // The fire wall
    private int fireTicks, fireTotal;
    private double fireUx, fireUz;

    public void reset(HGConfig config) {
        cleanup();
        warnedWater.clear();
        warnedFlowers.clear();
        nextMuttAt = config.muttFirstAtSeconds;
        muttWave = 0;
        erupted = snakesReleased = fireWallDone = false;
        nextTrackerJackersAt = config.trackerJackersAtSeconds;
        nextHoundsAt = config.houndsAtSeconds;
        nextBombsAt = config.bombardAtSeconds;
        clockHour = 0;
        nextHourAt = 0;
        nextStormAt = 0;
        stormBiome = -1;
        stormTicks = 0;
        stormCount = 0;
        horrorTicks = 0;
        ladybugCooldown.clear();
    }

    public void tick(GameManager game, ArenaLayout arena, int gameTicks, boolean newSecond) {
        ServerLevel level = game.level();
        HGConfig config = game.config();
        boolean natural = config.arenaHazards; // when off, only /event hazards happen

        if (natural && gameTicks % (GameManager.lite ? 6 : 2) == 0) forceField(level);
        if (natural && arena.isParadise() && gameTicks % 10 == 0) {
            poison(game, level);
            hedge(game, arena, level, gameTicks);
        }
        if (horrorTicks > 0) tickHorror(game, arena, level, gameTicks);
        if (stormTicks > 0) tickStorm(game, arena, level, gameTicks);
        if (eruptionTicks > 0) tickEruption(game, arena, level);
        if (fireTicks > 0) tickFireWall(game, arena, level, gameTicks);
        tickStrikes(game, level, gameTicks);
        tickMutts(game, gameTicks);

        if (!natural || !newSecond || game.phase() == GameManager.Phase.DEATHMATCH) return;
        if (game.phase() == GameManager.Phase.GRACE) return; // the Gamemakers wait for the grace period to end
        int s = game.gameSeconds();

        switch (arena.style) {
            case ArenaLayout.PARADISE -> {
                if (!erupted && config.eruptionAtSeconds > 0 && s >= config.eruptionAtSeconds) startEruption(game);
                if (config.muttFirstAtSeconds > 0 && s >= nextMuttAt) {
                    nextMuttAt += Math.max(30, config.muttIntervalSeconds);
                    switch (muttWave++ % 4) {
                        case 0 -> spawnMuttWave(game, gameTicks, true);
                        case 1 -> spawnMuttWave(game, gameTicks, false);
                        case 2 -> releaseBirds(game, gameTicks);
                        default -> releasePorcupine(game, gameTicks);
                    }
                }
            }
            case ArenaLayout.CLASSIC -> {
                if (config.trackerJackersAtSeconds > 0 && s >= nextTrackerJackersAt) {
                    nextTrackerJackersAt += Math.max(30, config.trackerJackersIntervalSeconds);
                    releaseTrackerJackers(game, gameTicks);
                }
                if (!fireWallDone && config.fireWallAtSeconds > 0 && s >= config.fireWallAtSeconds) startFireWall(game, arena);
            }
            case ArenaLayout.FIRST -> {
                if (config.houndsAtSeconds > 0 && s >= nextHoundsAt) {
                    nextHoundsAt += Math.max(30, config.houndsIntervalSeconds);
                    releaseHounds(game, arena, gameTicks, false);
                }
            }
            case ArenaLayout.TENTH -> {
                if (config.bombardAtSeconds > 0 && s >= nextBombsAt) {
                    nextBombsAt += Math.max(30, config.bombardIntervalSeconds);
                    bombard(game, arena, gameTicks);
                }
                if (!snakesReleased && config.snakesAtSeconds > 0 && s >= config.snakesAtSeconds) releaseSnakes(game, arena, gameTicks);
            }
            case ArenaLayout.CLOCK -> {
                if (nextHourAt == 0) nextHourAt = s; // the clock starts ticking when the grace period ends
                if (s >= nextHourAt) {
                    nextHourAt = s + config.clockHourSeconds;
                    clockHour = clockHour % 12 + 1;
                    strikeHour(game, arena, clockHour, gameTicks);
                }
            }
            case ArenaLayout.DOME -> {
                if (nextStormAt == 0) nextStormAt = s + 15; // the first storm soon after the grace period
                if (s >= nextStormAt) {
                    nextStormAt = s + Math.max(30, config.domeStormSeconds);
                    int[] order = {ArenaLayout.DESERT, ArenaLayout.SWAMP, ArenaLayout.SNOW, ArenaLayout.CHERRY,
                            ArenaLayout.JUNGLE, ArenaLayout.BADLANDS, ArenaLayout.FOREST, ArenaLayout.RUINS};
                    startStorm(game, arena, order[stormCount++ % order.length], gameTicks);
                }
            }
            default -> {}
        }
    }

    // ------------------------------------------------------------ the dome's storms

    private static String biomeName(int biome) {
        return switch (biome) {
            case ArenaLayout.DESERT -> "desert";
            case ArenaLayout.SNOW -> "snowfield";
            case ArenaLayout.JUNGLE -> "jungle";
            case ArenaLayout.FOREST -> "forest";
            case ArenaLayout.CHERRY -> "cherry grove";
            case ArenaLayout.BADLANDS -> "badlands";
            case ArenaLayout.SWAMP -> "swamp";
            case ArenaLayout.RUINS -> "ruins";
            default -> "meadow";
        };
    }

    /** Starts a storm in one biome of the dome: a sandstorm, a blizzard, monkeys or wolves. */
    public void startStorm(GameManager game, ArenaLayout arena, int biome, int gameTicks) {
        stormBiome = biome;
        stormTicks = Math.max(5, game.config().domeStormLengthSeconds) * 20;
        String what = switch (biome) {
            case ArenaLayout.DESERT -> "A sandstorm is sweeping the desert!";
            case ArenaLayout.SNOW -> "A blizzard is freezing the snowfield!";
            case ArenaLayout.JUNGLE -> "Monkey mutts are swarming the jungle!";
            case ArenaLayout.CHERRY -> "Tracker jackers are swarming in the cherry grove!";
            case ArenaLayout.BADLANDS -> "A rockslide is crashing down in the badlands!";
            case ArenaLayout.SWAMP -> "Toxic fog is rising from the swamp!";
            case ArenaLayout.RUINS -> "Peacekeeper mutts are patrolling the ruins!";
            default -> "Wolf mutts are hunting in the forest!";
        };
        game.broadcastMsg(Msg.with(Component.literal(what).withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                .append(Component.literal(" Get out of the " + biomeName(biome) + "!").withStyle(ChatFormatting.GRAY))));
        sound(game, biome == ArenaLayout.SNOW || biome == ArenaLayout.DESERT ? SoundEvents.ELYTRA_FLYING : SoundEvents.ENDER_DRAGON_GROWL, 0.8f, 1.6f);
        boolean mutts = biome == ArenaLayout.JUNGLE || biome == ArenaLayout.FOREST || biome == ArenaLayout.CHERRY || biome == ArenaLayout.RUINS;
        if (mutts) {
            ServerLevel level = game.level();
            int expire = gameTicks + stormTicks + 20 * 10;
            int spawned = 0;
            for (ServerPlayer p : game.aliveTributes()) {
                if (arena.biome(p.getBlockX(), p.getBlockZ()) != biome) continue;
                for (int i = 0; i < 2 && spawned < 10; i++, spawned++) {
                    double angle = rnd.nextDouble() * Math.PI * 2;
                    double x = p.getX() + Math.cos(angle) * 8, z = p.getZ() + Math.sin(angle) * 8;
                    stormMutt(level, biome, x, groundY(level, x, z), z, p, expire);
                }
            }
            if (spawned == 0) { // nobody there: a few still roam the area, waiting
                int index = 0;
                for (int i = 0; i < 8; i++) if (ArenaLayout.SECTORS[i] == biome) index = i;
                for (int i = 0; i < 3; i++) {
                    int[] at = arena.sectorPoint(index, 0.35 + rnd.nextDouble() * 0.4, (rnd.nextDouble() - 0.5) * 30);
                    stormMutt(level, biome, at[0] + 0.5, groundY(level, at[0], at[1]), at[1] + 0.5, null, gameTicks + stormTicks + 20 * 30);
                }
            }
        }
    }

    /** One of a storm's mutts, depending on the area. */
    private void stormMutt(ServerLevel level, int biome, double x, double y, double z, ServerPlayer target, int expire) {
        switch (biome) {
            case ArenaLayout.JUNGLE -> {
                Mob monkey = spawn(level, EntityType.ZOMBIE, Kind.MONKEY, Component.literal("Monkey Mutt").withStyle(ChatFormatting.GOLD), x, y, z, target, expire);
                if (monkey != null) {
                    monkey.setBaby(true);
                    monkey.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 300, 0, false, false));
                }
            }
            case ArenaLayout.CHERRY -> {
                for (int n = 0; n < 2; n++) spawn(level, EntityType.VEX, Kind.TRACKER_JACKER, Component.literal("Tracker Jacker").withStyle(ChatFormatting.YELLOW),
                        x + rnd.nextGaussian(), y + 4, z + rnd.nextGaussian(), target, expire);
            }
            case ArenaLayout.RUINS -> {
                Mob pk = spawn(level, EntityType.SKELETON, Kind.PEACEKEEPER, Component.literal("Peacekeeper Mutt").withStyle(ChatFormatting.WHITE), x, y, z, target, expire);
                if (pk != null) {
                    pk.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
                    pk.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE));
                    pk.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
                    pk.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 300, 0, false, false));
                }
            }
            default -> spawn(level, EntityType.WOLF, Kind.WOLF, Component.literal("Wolf Mutt").withStyle(ChatFormatting.DARK_RED), x, y, z, target, expire);
        }
    }

    private void tickStorm(GameManager game, ArenaLayout arena, ServerLevel level, int now) {
        stormTicks--;
        if (stormTicks == 0) {
            String gone = switch (stormBiome) {
                case ArenaLayout.DESERT -> "sandstorm"; case ArenaLayout.SNOW -> "blizzard";
                case ArenaLayout.BADLANDS -> "rockslide"; case ArenaLayout.SWAMP -> "toxic fog";
                default -> null;
            };
            if (gone != null) game.broadcastMsg(Msg.info("The " + gone + " has passed."));
            stormBiome = -1;
            return;
        }
        if (now % 10 != 0) return;
        if (stormBiome == ArenaLayout.BADLANDS || stormBiome == ArenaLayout.SWAMP) {
            boolean rocks = stormBiome == ArenaLayout.BADLANDS;
            for (ServerPlayer p : game.aliveTributes()) {
                if (arena.biome(p.getBlockX(), p.getBlockZ()) != stormBiome) continue;
                if (rocks) {
                    level.sendParticles(ParticleTypes.LARGE_SMOKE, p.getX(), p.getY() + 4, p.getZ(), GameManager.lite ? 8 : 25, 4, 2, 4, 0.02);
                    level.sendParticles(ParticleTypes.EXPLOSION, p.getX() + (rnd.nextDouble() - 0.5) * 8, p.getY() + 1, p.getZ() + (rnd.nextDouble() - 0.5) * 8, 1, 0, 0, 0, 0);
                    if (now % 40 == 0) {
                        p.hurtServer(level, level.damageSources().fallingBlock(null), 3.0f);
                        Msg.sound(p, SoundEvents.GRAVEL_BREAK, 1f, 0.5f);
                    }
                    p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 0));
                } else {
                    level.sendParticles(ParticleTypes.ITEM_SLIME, p.getX(), p.getY() + 1, p.getZ(), GameManager.lite ? 10 : 30, 3, 1, 3, 0.02);
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, p.getX(), p.getY() + 0.5, p.getZ(), GameManager.lite ? 3 : 8, 3, 0.5, 3, 0.01);
                    p.addEffect(new MobEffectInstance(MobEffects.POISON, 50, 0));
                    p.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 80, 0));
                }
            }
            return;
        }
        if (stormBiome != ArenaLayout.DESERT && stormBiome != ArenaLayout.SNOW) return;
        boolean sand = stormBiome == ArenaLayout.DESERT;
        for (ServerPlayer p : game.aliveTributes()) {
            if (arena.biome(p.getBlockX(), p.getBlockZ()) != stormBiome) continue;
            level.sendParticles(sand ? ParticleTypes.WHITE_ASH : ParticleTypes.SNOWFLAKE, p.getX(), p.getY() + 1.5, p.getZ(),
                    GameManager.lite ? 20 : 60, 5, 2, 5, 0.15);
            if (sand) {
                p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0));
                p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
                if (now % 40 == 0) p.hurtServer(level, level.damageSources().dryOut(), 1.0f);
            } else {
                p.setTicksFrozen(Math.min(p.getTicksRequiredToFreeze() + 60, p.getTicksFrozen() + 30)); // freezing hurts and slows
                p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
            }
        }
    }

    /** Called when the deathmatch fight begins. */
    public void onDeathmatch(GameManager game, ArenaLayout arena, int gameTicks) {
        if (!game.config().arenaHazards) return;
        if (arena.isClassic()) releaseHounds(game, arena, gameTicks, true); // the wolf mutts of the 74th Games
    }

    // ------------------------------------------------------------ mutts (shared)

    private void tickMutts(GameManager game, int gameTicks) {
        Iterator<Mutt> it = mutts.iterator();
        while (it.hasNext()) {
            Mutt m = it.next();
            if (!m.mob().isAlive() || gameTicks >= m.expiresAt()) {
                kinds.remove(m.mob().getUUID());
                m.mob().discard();
                it.remove();
            }
        }
        // Mutts don't give up: every second, point them at the nearest living tribute
        if (gameTicks % 20 != 0) return;
        List<ServerPlayer> tributes = game.aliveTributes();
        if (tributes.isEmpty()) return;
        for (Mutt m : mutts) {
            LivingEntity current = m.mob().getTarget();
            if (current instanceof ServerPlayer p && p.isAlive() && game.isAlive(p.getUUID())) continue;
            ServerPlayer nearest = null;
            double best = 64 * 64;
            for (ServerPlayer p : tributes) {
                double d = p.distanceToSqr(m.mob());
                if (d < best) { best = d; nearest = p; }
            }
            if (nearest != null) m.mob().setTarget(nearest);
        }
    }

    private Mob spawn(ServerLevel level, EntityType<? extends Mob> type, Kind kind, Component name,
                      double x, double y, double z, ServerPlayer target, int expiresAt) {
        if (GameManager.lite) { // low-lag mode: no more than 6 mutts alive at once
            int alive = 0;
            for (Mutt m : mutts) if (m.mob().isAlive()) alive++;
            if (alive >= 6) return null;
        }
        Mob mob = type.create(level, EntitySpawnReason.EVENT);
        if (mob == null) return null;
        mob.setPos(x, y, z);
        mob.setCustomName(name);
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        if (target != null) mob.setTarget(target);
        level.addFreshEntity(mob);
        mutts.add(new Mutt(mob, kind, expiresAt));
        kinds.put(mob.getUUID(), kind);
        return mob;
    }

    private static double groundY(ServerLevel level, double x, double z) {
        return Ground.y(level, x, z);
    }

    /** Picks about a third of the living tributes (at least one) to be hunted. */
    private List<ServerPlayer> victims(GameManager game, int divisor) {
        List<ServerPlayer> targets = new ArrayList<>(game.aliveTributes());
        Collections.shuffle(targets, rnd);
        int n = Math.min(targets.size(), Math.max(1, targets.size() / divisor));
        return targets.subList(0, n);
    }

    private int lifetime(GameManager game) {
        return Math.max(10, game.config().muttLifetimeSeconds) * 20;
    }

    /** Extra effects when a mutt hurts a tribute (called from GameManager.allowDamage). */
    public void onMuttHit(Entity attacker, ServerPlayer victim) {
        if (attacker == null) return;
        Kind kind = kinds.get(attacker.getUUID());
        if (kind == null) return;
        switch (kind) {
            case SNAKE, BUTTERFLY -> {
                if (!victim.hasEffect(MobEffects.POISON)) victim.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 0));
            }
            case PORCUPINE -> { // poison quills
                victim.addEffect(new MobEffectInstance(MobEffects.POISON, 100, 1));
            }
            case TRACKER_JACKER -> { // venom: poison and hallucinations
                if (!victim.hasEffect(MobEffects.POISON)) victim.addEffect(new MobEffectInstance(MobEffects.POISON, 120, 0));
                victim.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 80, 0));
            }
            default -> {}
        }
    }

    // ------------------------------------------------------------ paradise (50th)

    public void spawnMuttWave(GameManager game, int now, boolean butterflies) {
        ServerLevel level = game.level();
        if (butterflies) {
            game.broadcastMsg(Msg.with(Component.literal("A shimmer of wings rises from the flowers... ").withStyle(ChatFormatting.AQUA)
                    .append(Component.literal("stinging butterflies!").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))));
        } else {
            game.broadcastMsg(Msg.with(Component.literal("Something golden scurries through the grass... ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("carnivorous squirrels!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))));
        }
        for (ServerPlayer target : victims(game, 3)) {
            int count = butterflies ? 4 : 6;
            for (int n = 0; n < count; n++) {
                double angle = rnd.nextDouble() * Math.PI * 2, dist = 5 + rnd.nextDouble() * 3;
                double x = target.getX() + Math.cos(angle) * dist, z = target.getZ() + Math.sin(angle) * dist;
                if (butterflies) {
                    spawn(level, EntityType.VEX, Kind.BUTTERFLY, Component.literal("Stinging Butterfly").withStyle(ChatFormatting.LIGHT_PURPLE),
                            x, target.getY() + 3, z, target, now + lifetime(game));
                } else {
                    spawn(level, EntityType.SILVERFISH, Kind.SQUIRREL, Component.literal("Golden Squirrel").withStyle(ChatFormatting.GOLD),
                            x, groundY(level, x, z), z, target, now + lifetime(game));
                }
            }
        }
    }

    /** Candy-pink birds with beaks like needles swoop down from the sky. */
    public void releaseBirds(GameManager game, int now) {
        ServerLevel level = game.level();
        game.broadcastMsg(Msg.with(Component.literal("A flock of ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("candy-pink birds").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
                .append(Component.literal(" darkens the sky. Their beaks are like needles.").withStyle(ChatFormatting.GRAY))));
        for (ServerPlayer target : victims(game, 3)) {
            for (int n = 0; n < 3; n++) {
                double angle = rnd.nextDouble() * Math.PI * 2;
                double x = target.getX() + Math.cos(angle) * 8, z = target.getZ() + Math.sin(angle) * 8;
                Mob bird = spawn(level, EntityType.PHANTOM, Kind.BIRD, Component.literal("Candy-Pink Bird").withStyle(ChatFormatting.LIGHT_PURPLE),
                        x, target.getY() + 14, z, target, now + lifetime(game));
                // phantoms burn in daylight; these don't
                if (bird != null) bird.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 300, 0, false, false));
            }
        }
    }

    public void startEruption(GameManager game) {
        erupted = true;
        eruptionTicks = Math.max(20, game.config().eruptionDurationSeconds * 20);
        game.broadcastMsg(Msg.with(Component.literal("The mountain is a volcano, and it's erupting! Get off the slopes!")
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)));
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("ERUPTION").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                    Component.literal("Stay off the mountain").withStyle(ChatFormatting.GOLD), 5, 40, 10);
        }
    }

    public boolean erupting() {
        return eruptionTicks > 0;
    }

    private void tickEruption(GameManager game, ArenaLayout arena, ServerLevel level) {
        eruptionTicks--;
        double x = arena.mountainX() + 0.5, y = arena.craterTopY() + 1, z = arena.mountainZ() + 0.5;
        if (eruptionTicks % 3 == 0) {
            level.sendParticles(ParticleTypes.LAVA, x, y, z, 25, 3, 1, 3, 0.6);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 4, z, 15, 4, 6, 4, 0.05);
        }
        if (eruptionTicks % 20 == 0) {
            game.playAll(SoundEvents.LIGHTNING_BOLT_THUNDER, 0.4f, 0.5f);
            for (ServerPlayer p : game.aliveTributes()) {
                if (arena.mountainDist(p.getX(), p.getZ()) < arena.mountainRadius() * 1.1) {
                    p.setRemainingFireTicks(Math.max(p.getRemainingFireTicks(), 80));
                    level.sendParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 1, p.getZ(), 10, 0.4, 0.6, 0.4, 0.02);
                }
            }
        }
        if (eruptionTicks == 0) game.broadcastMsg(Msg.info("The volcano falls quiet... for now."));
    }

    private void poison(GameManager game, ServerLevel level) {
        for (ServerPlayer p : game.aliveTributes()) {
            UUID id = p.getUUID();
            if (p.isInWater()) {
                if (!p.hasEffect(MobEffects.POISON)) p.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
                if (warnedWater.add(id)) p.sendSystemMessage(Msg.bad("The water is poisoned. Get out!"));
            }
            BlockState feet = level.getBlockState(p.blockPosition());
            if (feet.is(Blocks.ALLIUM) || feet.is(Blocks.LILY_OF_THE_VALLEY)) {
                if (!p.hasEffect(MobEffects.POISON)) p.addEffect(new MobEffectInstance(MobEffects.POISON, 50, 0));
                if (warnedFlowers.add(id)) p.sendSystemMessage(Msg.bad("The scent of those flowers is poison. Don't breathe it in!"));
            }
        }
    }

    /** A porcupine mutt: tough, and it shoots poison quills. */
    public void releasePorcupine(GameManager game, int now) {
        ServerLevel level = game.level();
        game.broadcastMsg(Msg.with(Component.literal("Something huge rustles in the undergrowth... a ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("porcupine mutt").withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD))
                .append(Component.literal(". Its quills are poison.").withStyle(ChatFormatting.GRAY))));
        for (ServerPlayer target : victims(game, 4)) {
            double angle = rnd.nextDouble() * Math.PI * 2;
            double x = target.getX() + Math.cos(angle) * 12, z = target.getZ() + Math.sin(angle) * 12;
            Mob mob = spawn(level, EntityType.SKELETON, Kind.PORCUPINE, Component.literal("Porcupine Mutt").withStyle(ChatFormatting.DARK_GREEN),
                    x, groundY(level, x, z), z, target, now + lifetime(game) * 2);
            if (mob != null) {
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW)); // to shoot its quills
                mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 600, 0, false, false));
                mob.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 20 * 600, 4, false, false)); // tough hide
            }
        }
    }

    /** Touching the hedge brings out a swarm of ladybugs. */
    private void hedge(GameManager game, ArenaLayout arena, ServerLevel level, int now) {
        for (ServerPlayer p : game.aliveTributes()) {
            if (ladybugCooldown.getOrDefault(p.getUUID(), 0) > now) continue;
            boolean touching = false;
            int px = (int) Math.floor(p.getX()), py = (int) Math.floor(p.getY()), pz = (int) Math.floor(p.getZ());
            for (int dx = -1; dx <= 1 && !touching; dx++) {
                for (int dz = -1; dz <= 1 && !touching; dz++) {
                    for (int dy = 0; dy <= 1; dy++) {
                        BlockState st = level.getBlockState(new net.minecraft.core.BlockPos(px + dx, py + dy, pz + dz));
                        if ((st.is(Blocks.FLOWERING_AZALEA_LEAVES) || st.is(Blocks.AZALEA_LEAVES)) && arena.isHedge(px + dx, pz + dz)) {
                            touching = true;
                            break;
                        }
                    }
                }
            }
            if (!touching) continue;
            ladybugCooldown.put(p.getUUID(), now + 20 * 40);
            p.sendSystemMessage(Msg.bad("Ladybugs pour out of the hedge! Burn your way through with flint and steel."));
            for (int i = 0; i < 7; i++) {
                double x = p.getX() + rnd.nextGaussian() * 1.5, z = p.getZ() + rnd.nextGaussian() * 1.5;
                spawn(level, EntityType.ENDERMITE, Kind.LADYBUG, Component.literal("Ladybug").withStyle(ChatFormatting.RED),
                        x, p.getY(), z, p, now + 20 * 30);
            }
        }
    }

    /** Burning the hedge kills the ladybugs nearby. */
    public void burnLadybugs(double x, double y, double z, double radius) {
        for (Mutt m : mutts) {
            if (m.kind() == Kind.LADYBUG && m.mob().distanceToSqr(x, y, z) < radius * radius) m.mob().discard();
        }
    }

    // ------------------------------------------------------------ clock (75th)

    /** Strikes an hour: announces it and starts that hour's horror in its wedge. */
    public void strikeHour(GameManager game, ArenaLayout arena, int hour, int now) {
        strikeHorror(game, arena, hour, BY_HOUR[hour % 12], now);
    }

    /** Sets off a horror in the wedge where a random living tribute is (for /event). */
    public void strikeHorrorNearTribute(GameManager game, ArenaLayout arena, Horror h, int now) {
        List<ServerPlayer> t = game.aliveTributes();
        int hour = t.isEmpty() ? 12 : arena.hourAt(t.get(rnd.nextInt(t.size())).getX(), t.get(0).getZ());
        if (!t.isEmpty()) {
            ServerPlayer p = t.get(rnd.nextInt(t.size()));
            hour = arena.hourAt(p.getX(), p.getZ());
        }
        strikeHorror(game, arena, hour, h, now);
    }

    public void strikeHorror(GameManager game, ArenaLayout arena, int hour, Horror h, int now) {
        horrorHour = hour;
        horror = h;
        horrorTicks = Math.max(5, game.config().clockHazardSeconds) * 20;
        String what = switch (horror) {
            case LIGHTNING -> "lightning strikes the tree";
            case BLOOD_RAIN -> "blood rain falls";
            case FOG -> "a poison fog rolls in";
            case MONKEYS -> "the monkey mutts attack";
            case JABBERJAYS -> "the jabberjays scream";
            case WAVE -> "a giant wave crashes down";
        };
        String clockFace = hour + " o'clock";
        game.broadcastMsg(Msg.with(Component.literal("Tick, tock. ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(clockFace).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(Component.literal(": " + what + " in the " + hour + " o'clock wedge.").withStyle(ChatFormatting.GRAY))));
        sound(game, SoundEvents.NOTE_BLOCK_HAT, 1f, 1.2f);
        for (ServerPlayer p : game.aliveTributes()) {
            if (inWedge(arena, p)) {
                Msg.title(p, Component.literal(clockFace.toUpperCase()).withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                        Component.literal("You're in its wedge: " + what + "!").withStyle(ChatFormatting.GOLD), 3, 40, 10);
            }
        }
        if (horror == Horror.MONKEYS) {
            ServerLevel level = game.level();
            for (ServerPlayer p : game.aliveTributes()) {
                if (!inWedge(arena, p)) continue;
                for (int i = 0; i < 3; i++) {
                    double angle = rnd.nextDouble() * Math.PI * 2;
                    double x = p.getX() + Math.cos(angle) * 7, z = p.getZ() + Math.sin(angle) * 7;
                    Mob monkey = spawn(level, EntityType.ZOMBIE, Kind.MONKEY, Component.literal("Monkey Mutt").withStyle(ChatFormatting.GOLD),
                            x, groundY(level, x, z), z, p, now + horrorTicks + 20 * 20);
                    if (monkey != null) {
                        monkey.setBaby(true); // small and fast
                        monkey.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 300, 0, false, false));
                    }
                }
            }
        }
    }

    /** Is the player in the wedge of the current horror (off the island and the water)? */
    private boolean inWedge(ArenaLayout arena, ServerPlayer p) {
        return arena.hourAt(p.getX(), p.getZ()) == horrorHour && arena.dist(p.getX(), p.getZ()) > arena.islandRadius() + 1;
    }

    private void tickHorror(GameManager game, ArenaLayout arena, ServerLevel level, int now) {
        horrorTicks--;
        if (horror == Horror.LIGHTNING && now % 20 == 0) {
            // the tree is always hit, and bolts land across the wedge
            boltAt(level, arena.lightningTreeX() + 0.5, arena.lightningTreeZ() + 0.5, game);
            double base = Math.toRadians(horrorHour * 30 - 90);
            for (int i = 0; i < 3; i++) {
                double a = base + (rnd.nextDouble() - 0.5) * Math.toRadians(28);
                double d = arena.islandRadius() + 2 + rnd.nextDouble() * (arena.radius - arena.islandRadius() - 6);
                boltAt(level, arena.cx + 0.5 + Math.cos(a) * d, arena.cz + 0.5 + Math.sin(a) * d, game);
            }
        }
        for (ServerPlayer p : game.aliveTributes()) {
            if (!inWedge(arena, p)) continue;
            switch (horror) {
                case BLOOD_RAIN -> {
                    if (now % 3 == 0) level.sendParticles(ParticleTypes.FALLING_LAVA, p.getX(), p.getY() + 8, p.getZ(), 40, 6, 1, 6, 0);
                    if (now % 20 == 0) p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 50, 0));
                }
                case FOG -> {
                    if (now % 4 == 0) {
                        level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 1, p.getZ(), 30, 4, 1.5, 4, 0.01);
                        level.sendParticles(ParticleTypes.WHITE_ASH, p.getX(), p.getY() + 1, p.getZ(), 30, 5, 2, 5, 0.01);
                    }
                    if (now % 20 == 0) {
                        if (!p.hasEffect(MobEffects.POISON)) p.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
                        p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0));
                    }
                }
                case JABBERJAYS -> {
                    if (now % 30 == 0) {
                        Msg.sound(p, SoundEvents.GHAST_SCREAM, 1f, 0.8f + rnd.nextFloat() * 0.4f);
                        p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 70, 0));
                    }
                }
                case WAVE -> {
                    int elapsed = Math.max(5, game.config().clockHazardSeconds) * 20 - horrorTicks;
                    if (elapsed < 60) { // the wave hits in the first three seconds, dragging tributes towards the lake
                        Vec3 in = new Vec3(arena.cx - p.getX(), 0, arena.cz - p.getZ()).normalize().scale(0.7);
                        p.setDeltaMovement(p.getDeltaMovement().add(in.x, 0.15, in.z));
                        p.connection.send(new ClientboundSetEntityMotionPacket(p));
                        if (now % 3 == 0) level.sendParticles(ParticleTypes.SPLASH, p.getX(), p.getY() + 1, p.getZ(), 60, 3, 2, 3, 0.4);
                        if (elapsed == 20) p.hurtServer(level, level.damageSources().drown(), 4f);
                    }
                }
                default -> {}
            }
        }
        if (horrorTicks == 0) horror = null;
    }

    private void boltAt(ServerLevel level, double x, double z, GameManager game) {
        double y = groundY(level, x, z);
        net.minecraft.world.entity.LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
        if (bolt != null) {
            bolt.setPos(x, y, z);
            bolt.setVisualOnly(true); // we do the damage ourselves so it can't set the jungle on fire
            level.addFreshEntity(bolt);
        }
        for (ServerPlayer p : game.aliveTributes()) {
            if (p.distanceToSqr(x, y, z) < 5 * 5) {
                p.hurtServer(level, level.damageSources().lightningBolt(), 6f);
                p.setRemainingFireTicks(Math.max(p.getRemainingFireTicks(), 60));
            }
        }
    }

    // ------------------------------------------------------------ classic (74th)

    /** A swarm of tracker jackers: venomous wasps whose stings blind and poison. */
    public void releaseTrackerJackers(GameManager game, int now) {
        ServerLevel level = game.level();
        game.broadcastMsg(Msg.with(Component.literal("A nest has been disturbed... ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("TRACKER JACKERS!").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                .append(Component.literal(" Their venom brings nightmares. Run for water!").withStyle(ChatFormatting.GRAY))));
        for (ServerPlayer target : victims(game, 3)) {
            Msg.title(target, Component.literal("").withStyle(ChatFormatting.YELLOW),
                    Component.literal("You hear a terrible buzzing...").withStyle(ChatFormatting.YELLOW), 5, 40, 10);
            double angle = rnd.nextDouble() * Math.PI * 2;
            double nx = target.getX() + Math.cos(angle) * 9, nz = target.getZ() + Math.sin(angle) * 9;
            for (int n = 0; n < 5; n++) {
                spawn(level, EntityType.VEX, Kind.TRACKER_JACKER, Component.literal("Tracker Jacker").withStyle(ChatFormatting.YELLOW),
                        nx + rnd.nextGaussian(), target.getY() + 4, nz + rnd.nextGaussian(), target, now + lifetime(game));
            }
        }
    }

    /** The Gamemakers' fire: a wall of flame sweeps across the arena, herding the tributes together. */
    public void startFireWall(GameManager game, ArenaLayout arena) {
        fireWallDone = true;
        double angle = rnd.nextInt(4) * Math.PI / 2; // comes from the north, south, east or west
        fireUx = Math.cos(angle);
        fireUz = Math.sin(angle);
        fireTotal = Math.max(10, game.config().fireWallDurationSeconds) * 20;
        fireTicks = fireTotal;
        String from = fireUx > 0.5 ? "west" : fireUx < -0.5 ? "east" : fireUz > 0.5 ? "north" : "south";
        game.broadcastMsg(Msg.with(Component.literal("FIRE! A wall of flame is sweeping in from the " + from + ". Run!")
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)));
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("FIRE").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                    Component.literal("Coming from the " + from).withStyle(ChatFormatting.RED), 5, 40, 10);
        }
    }

    private void tickFireWall(GameManager game, ArenaLayout arena, ServerLevel level, int now) {
        fireTicks--;
        double t = 1.0 - fireTicks / (double) fireTotal;
        double front = -arena.radius + t * arena.radius * 1.35; // stops a third of the way past the middle
        for (ServerPlayer p : game.aliveTributes()) {
            double along = (p.getX() - arena.cx) * fireUx + (p.getZ() - arena.cz) * fireUz;
            double perp = -(p.getX() - arena.cx) * fireUz + (p.getZ() - arena.cz) * fireUx;
            if (along < front && !p.isInWater()) p.setRemainingFireTicks(Math.max(p.getRemainingFireTicks(), 60));
            // draw the wall near each player
            if (now % 4 == 0 && Math.abs(along - front) < 48) {
                for (int k = -15; k <= 15; k++) {
                    double w = perp + k * 2;
                    double x = arena.cx + fireUx * front - fireUz * w;
                    double z = arena.cz + fireUz * front + fireUx * w;
                    double y = groundY(level, x, z);
                    level.sendParticles(ParticleTypes.FLAME, x, y + 1, z, 6, 0.4, 1.2, 0.4, 0.02);
                    if (k % 3 == 0) level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 3, z, 2, 0.5, 1.5, 0.5, 0.02);
                }
            }
        }
        if (fireTicks % 30 == 0) sound(game, SoundEvents.FIRE_AMBIENT, 1f, 0.6f);
        if (fireTicks == 0) game.broadcastMsg(Msg.info("The fire dies down, leaving smoke over the trees."));
    }

    /** Hounds (1st Games) or wolf mutts (74th deathmatch). */
    public void releaseHounds(GameManager game, ArenaLayout arena, int now, boolean wolfMutts) {
        ServerLevel level = game.level();
        if (wolfMutts) {
            game.broadcastMsg(Msg.with(Component.literal("Howling from the trees... the ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal("wolf mutts").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD))
                    .append(Component.literal(" are coming for the last tributes!").withStyle(ChatFormatting.GRAY))));
        } else {
            game.broadcastMsg(Msg.with(Component.literal("The gates grind open... ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal("the Capitol's hounds").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD))
                    .append(Component.literal(" are loose in the arena!").withStyle(ChatFormatting.GRAY))));
        }
        sound(game, SoundEvents.ENDER_DRAGON_GROWL, 0.6f, 1.7f); // a snarl
        List<ServerPlayer> tributes = game.aliveTributes();
        int count = wolfMutts ? Math.max(4, tributes.size() * 2) : Math.max(3, tributes.size());
        for (int i = 0; i < count; i++) {
            double x, z;
            if (!wolfMutts && arena.isStadium()) { // they come in through the gates
                int gate = i % 4;
                double r = arena.fieldRadius() + 3;
                x = arena.cx + 0.5 + (gate == 0 ? r : gate == 1 ? -r : 0);
                z = arena.cz + 0.5 + (gate == 2 ? r : gate == 3 ? -r : 0);
            } else {
                double angle = rnd.nextDouble() * Math.PI * 2, dist = 22 + rnd.nextDouble() * 10;
                x = arena.cx + Math.cos(angle) * dist;
                z = arena.cz + Math.sin(angle) * dist;
            }
            ServerPlayer target = tributes.isEmpty() ? null : tributes.get(i % tributes.size());
            Component name = wolfMutts ? Component.literal("Mutt").withStyle(ChatFormatting.DARK_RED)
                    : Component.literal("Capitol Hound").withStyle(ChatFormatting.RED);
            spawn(level, EntityType.WOLF, wolfMutts ? Kind.WOLF : Kind.HOUND, name, x, groundY(level, x, z), z, target,
                    now + lifetime(game) * 2);
        }
    }

    // ------------------------------------------------------------ tenth (10th)

    /** Rebel bombs: flames mark where each will land a few seconds before it does. */
    public void bombard(GameManager game, ArenaLayout arena, int now) {
        ServerLevel level = game.level();
        game.broadcastMsg(Msg.with(Component.literal("Sirens wail over the Capitol... ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("BOMBS INCOMING!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
                .append(Component.literal(" Get away from the flames!").withStyle(ChatFormatting.GRAY))));
        sound(game, SoundEvents.RAID_HORN, 1f, 1f); // the siren
        for (ServerPlayer p : game.aliveTributes()) {
            for (int i = 0; i < 2; i++) {
                double x = p.getX() + rnd.nextGaussian() * 5, z = p.getZ() + rnd.nextGaussian() * 5;
                strikes.add(new Strike(x, groundY(level, x, z), z, now + 60 + rnd.nextInt(60)));
            }
        }
        for (int i = 0; i < 6; i++) { // and some anywhere in the stadium
            double angle = rnd.nextDouble() * Math.PI * 2, dist = rnd.nextDouble() * arena.radius * 0.8;
            double x = arena.cx + Math.cos(angle) * dist, z = arena.cz + Math.sin(angle) * dist;
            strikes.add(new Strike(x, groundY(level, x, z), z, now + 60 + rnd.nextInt(80)));
        }
    }

    private void tickStrikes(GameManager game, ServerLevel level, int now) {
        Iterator<Strike> it = strikes.iterator();
        while (it.hasNext()) {
            Strike s = it.next();
            if (now < s.at()) {
                if (now % 5 == 0) level.sendParticles(ParticleTypes.FLAME, s.x(), s.y() + 0.2, s.z(), 14, 1.4, 0.05, 1.4, 0.0);
                continue;
            }
            it.remove();
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, s.x(), s.y() + 0.5, s.z(), 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, s.x(), s.y() + 1, s.z(), 25, 1.5, 1.5, 1.5, 0.05);
            for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
                if (p.distanceToSqr(s.x(), s.y(), s.z()) < 80 * 80) Msg.sound(p, SoundEvents.DRAGON_FIREBALL_EXPLODE, 1.2f, 0.7f);
            }
            for (ServerPlayer p : game.aliveTributes()) {
                double d = Math.sqrt(p.distanceToSqr(s.x(), s.y(), s.z()));
                if (d > 4.5) continue;
                float damage = (float) (3 + 11 * (1 - d / 4.5));
                p.hurtServer(level, level.damageSources().explosion(null, null), damage);
                Vec3 push = new Vec3(p.getX() - s.x(), 0, p.getZ() - s.z()).normalize().scale(0.9);
                p.setDeltaMovement(p.getDeltaMovement().add(push.x, 0.55, push.z));
                p.connection.send(new ClientboundSetEntityMotionPacket(p));
            }
        }
    }

    /** Brightly coloured snakes: a nest in the middle of the field and a few near some tributes. */
    public void releaseSnakes(GameManager game, ArenaLayout arena, int now) {
        snakesReleased = true;
        ServerLevel level = game.level();
        int life = lifetime(game) * 2;
        game.broadcastMsg(Msg.with(Component.literal("The Gamemakers have released ").withStyle(ChatFormatting.GRAY)
                .append(rainbow("rainbow snakes"))
                .append(Component.literal(" into the arena. Their bite is poison.").withStyle(ChatFormatting.GRAY))));
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
            Msg.title(p, rainbow("SNAKES"), Component.literal("Don't let them bite").withStyle(ChatFormatting.GRAY), 5, 40, 10);
        }
        for (int i = 0; i < 10; i++) {
            double x = arena.cx + 0.5 + rnd.nextGaussian() * 4, z = arena.cz + 0.5 + rnd.nextGaussian() * 4;
            spawn(level, EntityType.ENDERMITE, Kind.SNAKE, rainbow("Snake"), x, groundY(level, x, z), z, null, now + life);
        }
        for (ServerPlayer t : victims(game, 2)) {
            for (int n = 0; n < 3; n++) {
                double angle = rnd.nextDouble() * Math.PI * 2;
                double x = t.getX() + Math.cos(angle) * 6, z = t.getZ() + Math.sin(angle) * 6;
                spawn(level, EntityType.ENDERMITE, Kind.SNAKE, rainbow("Snake"), x, t.getY(), z, t, now + life);
            }
        }
    }

    private static Component rainbow(String text) {
        ChatFormatting[] colours = {ChatFormatting.RED, ChatFormatting.GOLD, ChatFormatting.YELLOW,
                ChatFormatting.GREEN, ChatFormatting.AQUA, ChatFormatting.LIGHT_PURPLE};
        MutableComponent out = Component.empty();
        int i = 0;
        for (char c : text.toCharArray()) {
            out.append(Component.literal(String.valueOf(c)).withStyle(colours[i++ % colours.length], ChatFormatting.BOLD));
        }
        return out;
    }

    // ------------------------------------------------------------ force field (all arenas)

    /** Anything flying into the border bounces back, like the arena's force field. */
    private void forceField(ServerLevel level) {
        WorldBorder border = level.getWorldBorder();
        double half = border.getSize() / 2.0;
        double bx = border.getCenterX(), bz = border.getCenterZ();
        double minY = level.getMinY(), maxY = level.getMaxY();
        AABB[] sides = {
                new AABB(bx - half - 4, minY, bz - half - 4, bx - half + 4, maxY, bz + half + 4),
                new AABB(bx + half - 4, minY, bz - half - 4, bx + half + 4, maxY, bz + half + 4),
                new AABB(bx - half - 4, minY, bz - half - 4, bx + half + 4, maxY, bz - half + 4),
                new AABB(bx - half - 4, minY, bz + half - 4, bx + half + 4, maxY, bz + half + 4)
        };
        Set<Entity> seen = new HashSet<>();
        for (AABB box : sides) {
            for (Entity e : level.getEntitiesOfClass(Entity.class, box, ent -> !(ent instanceof LivingEntity))) {
                if (!seen.add(e)) continue;
                Vec3 v = e.getDeltaMovement();
                if (v.horizontalDistanceSqr() < 0.0025) continue;
                double dx = e.getX() - bx, dz = e.getZ() - bz;
                double vx = v.x, vz = v.z;
                boolean bounced = false;
                if (Math.abs(dx) > half - 1.5 && Math.signum(dx) == Math.signum(vx)) { vx = -vx * 0.8; bounced = true; }
                if (Math.abs(dz) > half - 1.5 && Math.signum(dz) == Math.signum(vz)) { vz = -vz * 0.8; bounced = true; }
                if (bounced) {
                    e.setDeltaMovement(vx, v.y, vz);
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, e.getX(), e.getY(), e.getZ(), 12, 0.3, 0.3, 0.3, 0.1);
                }
            }
        }
    }

    // ------------------------------------------------------------ sounds (overloads cover both ways Minecraft stores sounds)

    private static void sound(GameManager game, net.minecraft.sounds.SoundEvent s, float volume, float pitch) {
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) Msg.sound(p, s, volume, pitch);
    }

    private static void sound(GameManager game, net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> s, float volume, float pitch) {
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) Msg.sound(p, s, volume, pitch);
    }

    // ------------------------------------------------------------ cleanup

    /** Removes every mutt and pending hazard (end of match, or the arena glitching). */
    public void cleanup() {
        for (Mutt m : mutts) m.mob().discard();
        mutts.clear();
        kinds.clear();
        strikes.clear();
        eruptionTicks = 0;
        fireTicks = 0;
    }
}
