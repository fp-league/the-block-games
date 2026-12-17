package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Sponsor gifts drift down from the sky on a silver parachute and land near the tribute.
 * (Under the hood: an invisible, invulnerable chicken carries the gift, because chickens fall
 * slowly, and the "parachute" is drawn with particles. When it lands it turns into the item.)
 * Whoever gets there first can take it.
 */
public class Parachutes {
    private record Drop(Mob carrier, ItemStack gift) {}

    private final List<Drop> drops = new ArrayList<>();

    public void drop(ServerLevel level, ServerPlayer target, String targetName, ItemStack gift, Random rnd) {
        double angle = rnd.nextDouble() * Math.PI * 2;
        double x = target.getX() + Math.cos(angle) * 3;
        double z = target.getZ() + Math.sin(angle) * 3;
        int ground = Ground.y(level, (int) Math.floor(x), (int) Math.floor(z), true);
        double y = Math.min(Ground.ceiling(level, (int) Math.floor(x), (int) Math.floor(z)), Math.max(target.getY(), ground) + 22);

        Mob carrier = EntityType.CHICKEN.create(level, EntitySpawnReason.EVENT);
        if (carrier == null) { // fall back to dropping it right there
            level.addFreshEntity(new ItemEntity(level, target.getX(), target.getY() + 1, target.getZ(), gift));
            return;
        }
        carrier.setPos(x, y, z);
        carrier.setNoAi(true);
        carrier.setInvulnerable(true);
        carrier.setSilent(true);
        carrier.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 20 * 120, 0, false, false));
        carrier.setCustomName(Component.literal("Gift for " + targetName).withStyle(ChatFormatting.LIGHT_PURPLE));
        carrier.setCustomNameVisible(true);
        level.addFreshEntity(carrier);
        drops.add(new Drop(carrier, gift));
    }

    public void tick(ServerLevel level) {
        Iterator<Drop> it = drops.iterator();
        while (it.hasNext()) {
            Drop d = it.next();
            Mob c = d.carrier();
            boolean landed = !c.isAlive() || c.onGround() || c.isInWater() || c.tickCount > 20 * 60;
            if (!landed) {
                if (c.tickCount % 2 == 0) {
                    // the parachute canopy and a silver trail
                    level.sendParticles(ParticleTypes.CLOUD, c.getX(), c.getY() + 1.8, c.getZ(), 6, 0.6, 0.05, 0.6, 0.0);
                    level.sendParticles(ParticleTypes.END_ROD, c.getX(), c.getY() + 0.4, c.getZ(), 1, 0.05, 0.05, 0.05, 0.0);
                }
                continue;
            }
            ItemEntity item = new ItemEntity(level, c.getX(), c.getY() + 0.3, c.getZ(), d.gift());
            item.setGlowingTag(true);
            level.addFreshEntity(item);
            level.sendParticles(ParticleTypes.POOF, c.getX(), c.getY() + 0.5, c.getZ(), 12, 0.4, 0.3, 0.4, 0.02);
            c.discard();
            it.remove();
        }
    }

    public void clear() {
        for (Drop d : drops) d.carrier().discard();
        drops.clear();
    }
}
