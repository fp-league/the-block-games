package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Private training with the Gamemakers: /hg train puts six training dummies around you, some near,
 * some far. Hit all of them (fists, sword or bow) as fast as you can. Your score, 1 to 12, is shown at
 * the reaping, and tributes scoring 9 or more get cheaper sponsor gifts. Anyone who doesn't train is
 * given a middling score by the Gamemakers.
 */
public class Training {
    private static final int DUMMIES = 6;

    private static class Session {
        final List<Mob> dummies = new ArrayList<>();
        final int started;
        int hits;
        Session(int started) { this.started = started; }
    }

    private final Random rnd = new Random();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Integer> scores = new HashMap<>();
    private final Map<UUID, Boolean> trained = new HashMap<>();
    private int ticks;

    public Integer score(UUID id) {
        return scores.get(id);
    }

    /** Gives untrained tributes a score from the Gamemakers (3-7). */
    public int scoreOrAssign(UUID id) {
        return scores.computeIfAbsent(id, k -> 3 + rnd.nextInt(5));
    }

    public boolean didTrain(UUID id) {
        return trained.getOrDefault(id, false);
    }

    public void clearScores() {
        scores.clear();
        trained.clear();
    }

    public String start(ServerPlayer player, int seconds) {
        if (sessions.containsKey(player.getUUID())) return "You're already training!";
        ServerLevel level = (ServerLevel) player.level();
        Session s = new Session(ticks);
        for (int i = 0; i < DUMMIES; i++) {
            double angle = (Math.PI * 2 * i) / DUMMIES + rnd.nextDouble() * 0.4;
            double dist = 5 + (i % 3) * 5 + rnd.nextDouble() * 2; // near, middle, far
            double x = player.getX() + Math.cos(angle) * dist, z = player.getZ() + Math.sin(angle) * dist;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
            Mob dummy = EntityType.HUSK.create(level, EntitySpawnReason.EVENT); // husks don't burn in daylight
            if (dummy == null) continue;
            dummy.setPos(x, y, z);
            dummy.setNoAi(true);
            dummy.setSilent(true);
            dummy.setPersistenceRequired();
            dummy.setCustomName(Component.literal("Training Dummy").withStyle(ChatFormatting.AQUA));
            dummy.setCustomNameVisible(true);
            level.addFreshEntity(dummy);
            s.dummies.add(dummy);
        }
        sessions.put(player.getUUID(), s);
        Msg.title(player, Component.literal("TRAINING").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                Component.literal("Hit all " + DUMMIES + " dummies in " + seconds + "s").withStyle(ChatFormatting.GRAY), 5, 40, 10);
        return null;
    }

    /** Handles damage to a training dummy. Returns true if the entity was a dummy (the damage is then cancelled). */
    public boolean onDamage(Entity target, DamageSource source) {
        for (Map.Entry<UUID, Session> e : sessions.entrySet()) {
            Session s = e.getValue();
            if (!s.dummies.contains(target)) continue;
            Entity attacker = source.getEntity();
            if (attacker != null && attacker.getUUID().equals(e.getKey()) && target.isAlive()) {
                s.hits++;
                ServerLevel level = (ServerLevel) target.level();
                level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1, target.getZ(), 15, 0.3, 0.5, 0.3, 0.2);
                if (attacker instanceof ServerPlayer p) Msg.sound(p, SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1f + s.hits * 0.1f);
                target.discard();
            }
            return true;
        }
        return false;
    }

    public void tick(MinecraftServer server, int limitSeconds) {
        ticks++;
        Iterator<Map.Entry<UUID, Session>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Session> e = it.next();
            Session s = e.getValue();
            int elapsed = ticks - s.started;
            if (s.hits < DUMMIES && elapsed < limitSeconds * 20) continue;
            for (Mob d : s.dummies) d.discard();
            int score;
            if (s.hits == DUMMIES) {
                double secondsLeft = Math.max(0, limitSeconds - elapsed / 20.0);
                score = 9 + (int) Math.round(3 * secondsLeft / limitSeconds); // all six: 9-12, faster is better
            } else {
                score = Math.max(1, 1 + s.hits * 4 / 3);                      // fewer: 1-7
            }
            score = Math.min(12, score);
            scores.put(e.getKey(), score);
            trained.put(e.getKey(), true);
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) {
                Msg.title(p, Component.literal(String.valueOf(score)).withStyle(score >= 9 ? ChatFormatting.GOLD : ChatFormatting.WHITE, ChatFormatting.BOLD),
                        Component.literal("The Gamemakers' score for you (" + s.hits + "/" + DUMMIES + " hit)").withStyle(ChatFormatting.GRAY), 5, 60, 10);
                p.sendSystemMessage(Msg.info("Training score: " + score + " out of 12." + (score >= 9 ? " Sponsors will love you: their gifts cost you 1 point less." : "")));
            }
            it.remove();
        }
    }

    public void cancelAll() {
        for (Session s : sessions.values()) for (Mob d : s.dummies) d.discard();
        sessions.clear();
    }
}
