package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Random;

/**
 * The sabotage. Deep beneath the woods sits the arena's water tank. A tribute who finds the hidden
 * hatch and lights the fuse with flint and steel (or a fire charge) blows the tank:
 *  - the glass shatters and the chamber floods (with poisoned water)
 *  - the arena glitches: mutts vanish, the volcano dies down, the border stops shrinking,
 *    the sky flickers between day and night, the force field flashes red, lightning crackles
 *  - after a minute a backup generator outside the arena kicks in and everything comes back
 * It can only happen once per match, and only while the games are on (not in deathmatch).
 */
public class Sabotage {
    private final Random rnd = new Random();
    private boolean done;
    private int glitchTicks;
    private int glitchTotal;
    private long savedDayTime;
    private int savedWarningBlocks;

    public void reset() {
        done = false;
        glitchTicks = 0;
    }

    public boolean glitching() {
        return glitchTicks > 0;
    }

    public static BlockPos fuse(ArenaLayout a) {
        return new BlockPos(a.fuseX(), a.fuseY(), a.fuseZ());
    }

    /** Right-click on the fuse block. Always consumes the click so vanilla TNT never primes. */
    public InteractionResult onUseFuse(GameManager game, ArenaLayout a, ServerPlayer player, ItemStack held) {
        boolean igniter = held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE);
        if (!igniter) {
            player.sendSystemMessage(Msg.info("A fuse runs into the arena's water tank. Something could set it off..."));
            return InteractionResult.SUCCESS;
        }
        if (done) {
            player.sendSystemMessage(Msg.info("The tank is already wrecked."));
            return InteractionResult.SUCCESS;
        }
        GameManager.Phase phase = game.phase();
        if ((phase != GameManager.Phase.GRACE && phase != GameManager.Phase.BATTLE) || !game.isAlive(player.getUUID())) {
            player.sendSystemMessage(Msg.info("The fuse is damp. Nothing happens. (Only works for tributes during a match.)"));
            return InteractionResult.SUCCESS;
        }
        if (held.is(Items.FIRE_CHARGE)) held.shrink(1);
        trigger(game, a, player);
        return InteractionResult.SUCCESS;
    }

    private void trigger(GameManager game, ArenaLayout a, ServerPlayer saboteur) {
        done = true;
        ServerLevel level = game.level();
        int tx = a.tankX(), tz = a.tankZ(), fy = a.chamberFloorY();

        // Blow the fuse and shatter the tank's glass. These changes are recorded and undone after the match.
        game.placeRecorded(fuse(a), Blocks.AIR.defaultBlockState());
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = 2; dy <= 4; dy++) {
                    BlockPos pos = new BlockPos(tx + dx, fy + dy, tz + dz);
                    if (level.getBlockState(pos).is(Blocks.GLASS)) game.placeRecorded(pos, Blocks.AIR.defaultBlockState());
                }
            }
        }
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, tx + 0.5, fy + 3, tz + 0.5, 2, 1, 1, 1, 0);
        level.sendParticles(ParticleTypes.EXPLOSION, tx + 0.5, fy + 3, tz + 0.5, 30, 3, 2, 3, 0.1);

        game.playAll(SoundEvents.WITHER_DEATH, 0.5f, 0.6f);
        game.broadcastMsg(Msg.with(Component.literal("BOOM. Something deep beneath the arena just exploded...")
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)));
        startGlitch(game);
        saboteur.sendSystemMessage(Msg.with(Component.literal("You blew the tank. The Capitol saw that. They won't forget it.")
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.ITALIC)));
    }

    /** The arena loses power: also used by /event glitch (which leaves the tank intact). */
    public void startGlitch(GameManager game) {
        ServerLevel level = game.level();
        game.suspendHazards();
        game.stopFallen(); // both play with the sky
        glitchTotal = Math.max(20, game.config().sabotageGlitchSeconds * 20);
        glitchTicks = glitchTotal;
        savedDayTime = level.getDayTime();
        savedWarningBlocks = level.getWorldBorder().getWarningBlocks();
        game.playAll(SoundEvents.LIGHTNING_BOLT_THUNDER, 1f, 0.5f);
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("ARENA MALFUNCTION").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                    Component.literal("The Gamemakers have lost control").withStyle(ChatFormatting.GRAY), 3, 50, 10);
        }
    }

    /** Runs every tick while the arena is glitching. */
    public void tick(GameManager game, ArenaLayout a) {
        glitchTicks--;
        ServerLevel level = game.level();
        WorldBorder border = level.getWorldBorder();

        // Sky flickers between day and night
        if (glitchTicks % 15 == 0) {
            boolean night = (glitchTicks / 15) % 2 == 1;
            level.setDayTime(savedDayTime + (glitchTotal - glitchTicks) + (night ? 12000 : 0));
        }
        // The force field flashes red on everyone's screen
        if (glitchTicks % 10 == 0) {
            boolean flash = (glitchTicks / 10) % 2 == 1;
            border.setWarningBlocks(flash ? (int) border.getSize() : savedWarningBlocks);
        }
        // Stray lightning (harmless)
        if (glitchTicks % 30 == 0) {
            for (int i = 0; i < 2; i++) {
                double angle = rnd.nextDouble() * Math.PI * 2, dist = rnd.nextDouble() * a.radius * 0.8;
                int x = (int) Math.floor(a.cx + Math.cos(angle) * dist), z = (int) Math.floor(a.cz + Math.sin(angle) * dist);
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
                if (bolt != null) {
                    bolt.setPos(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z + 0.5);
                    bolt.setVisualOnly(true);
                    level.addFreshEntity(bolt);
                }
            }
        }
        // Sparks around every tribute
        if (glitchTicks % 20 == 0) {
            for (ServerPlayer p : game.aliveTributes()) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(), 8, 1.5, 1, 1.5, 0.2);
            }
        }

        if (glitchTicks == 0) {
            restore(level);
            game.playAll(SoundEvents.BEACON_ACTIVATE, 1f, 0.6f);
            game.broadcastMsg(Msg.with(Component.literal("A backup generator outside the arena hums to life. Everything comes back online.")
                    .withStyle(ChatFormatting.GOLD)));
            for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
                Msg.title(p, Component.literal("POWER RESTORED").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                        Component.literal("The backup generator has taken over").withStyle(ChatFormatting.GRAY), 5, 40, 10);
            }
        }
    }

    /** Called when the match ends mid-glitch. */
    public void stop(ServerLevel level) {
        if (glitchTicks > 0) {
            glitchTicks = 0;
            restore(level);
        }
    }

    private void restore(ServerLevel level) {
        level.setDayTime(savedDayTime + glitchTotal);
        level.getWorldBorder().setWarningBlocks(savedWarningBlocks);
    }
}
