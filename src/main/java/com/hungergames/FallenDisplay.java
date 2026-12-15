package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The nightly recap of the fallen. The sky goes dark, a short solemn tune plays, and the name of
 * every tribute who died since the last showing is written in glowing particles in the sky, one
 * after another, in front of every player.
 */
public class FallenDisplay {
    private static final int INTRO = 70;   // ticks of tune before the first name
    private static final int HOLD = 80;    // ticks each name is drawn
    private static final int PER = 130;    // ticks per name (includes a gap so names don't overlap)
    private static final int REDRAW = 15;  // particles last a few seconds; redraw this often

    /** Original solemn tune: {tick, semitone}. */
    private static final int[][] TUNE = {
            {0, 0}, {10, 0}, {20, 3}, {30, 5}, {40, 3}, {50, 0}, {58, -2}, {66, 0}
    };

    /** 5x7 pixel font, rows top to bottom, '#' = lit. */
    static final Map<Character, String> FONT = new HashMap<>(); // also used to write on the Capitol's big screen
    static {
        FONT.put('A', ".###.#...##...#######...##...##...#");
        FONT.put('B', "####.#...##...#####.#...##...#####.");
        FONT.put('C', ".###.#...##....#....#....#...#.###.");
        FONT.put('D', "####.#...##...##...##...##...#####.");
        FONT.put('E', "######....#....####.#....#....#####");
        FONT.put('F', "######....#....####.#....#....#....");
        FONT.put('G', ".###.#...##....#.####...##...#.###.");
        FONT.put('H', "#...##...##...#######...##...##...#");
        FONT.put('I', ".###...#....#....#....#....#...###.");
        FONT.put('J', "..###...#....#....#....#.#..#..##..");
        FONT.put('K', "#...##..#.#.#..##...#.#..#..#.#...#");
        FONT.put('L', "#....#....#....#....#....#....#####");
        FONT.put('M', "#...###.###.#.##.#.##...##...##...#");
        FONT.put('N', "#...##...###..##.#.##..###...##...#");
        FONT.put('O', ".###.#...##...##...##...##...#.###.");
        FONT.put('P', "####.#...##...#####.#....#....#....");
        FONT.put('Q', ".###.#...##...##...##.#.##..#..##.#");
        FONT.put('R', "####.#...##...#####.#.#..#..#.#...#");
        FONT.put('S', ".#####....#.....###.....#....#####.");
        FONT.put('T', "#####..#....#....#....#....#....#..");
        FONT.put('U', "#...##...##...##...##...##...#.###.");
        FONT.put('V', "#...##...##...##...##...#.#.#...#..");
        FONT.put('W', "#...##...##...##.#.##.#.##.#.#.#.#.");
        FONT.put('X', "#...##...#.#.#...#...#.#.#...##...#");
        FONT.put('Y', "#...##...#.#.#...#....#....#....#..");
        FONT.put('Z', "#####....#...#...#...#...#....#####");
        FONT.put('0', ".###.#...##..###.#.###..##...#.###.");
        FONT.put('1', "..#...##....#....#....#....#...###.");
        FONT.put('2', ".###.#...#....#...#...#...#...#####");
        FONT.put('3', "####.....#....#.###.....#....#####.");
        FONT.put('4', "...#...##..#.#.#..#.#####...#....#.");
        FONT.put('5', "######....####.....#....##...#.###.");
        FONT.put('6', ".###.#....#....####.#...##...#.###.");
        FONT.put('7', "#####....#...#...#...#....#....#...");
        FONT.put('8', ".###.#...##...#.###.#...##...#.###.");
        FONT.put('9', ".###.#...##...#.####....#....#.###.");
        FONT.put('_', "..............................#####");
    }

    private final List<String> queue = new ArrayList<>();
    private List<String> showing;
    private int ticks;
    private long savedDayTime;
    private boolean darkened;
    private final Map<UUID, Vec3[]> anchors = new HashMap<>(); // per player: {base, right}

    public void add(String name) {
        if (name != null) queue.add(name);
    }

    public void clear() {
        queue.clear();
        showing = null;
        anchors.clear();
    }

    public boolean active() {
        return showing != null;
    }

    /** Starts the recap. Returns false if nobody has fallen since the last one. */
    public boolean start(GameManager game) {
        if (showing != null || queue.isEmpty()) return false;
        showing = new ArrayList<>(queue);
        queue.clear();
        ticks = 0;
        anchors.clear();

        ServerLevel level = game.level();
        savedDayTime = level.getDayTime();
        long timeOfDay = savedDayTime % 24000L;
        darkened = timeOfDay < 13000L || timeOfDay > 23000L;
        if (darkened) level.setDayTime(savedDayTime - timeOfDay + 18000L);

        game.broadcastMsg(Msg.with(Component.literal("The fallen: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.join(", ", showing)).withStyle(ChatFormatting.WHITE))));
        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
            Msg.title(p, Component.literal("THE FALLEN").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD),
                    Component.literal("Look to the sky").withStyle(ChatFormatting.GRAY), 10, 50, 10);
        }
        return true;
    }

    public void tick(GameManager game) {
        if (showing == null) return;
        int t = ticks++;

        for (int[] note : TUNE) {
            if (note[0] == t) {
                float pitch = (float) Math.pow(2.0, note[1] / 12.0);
                for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
                    Msg.sound(p, SoundEvents.NOTE_BLOCK_BELL, 0.8f, pitch);
                    Msg.sound(p, SoundEvents.NOTE_BLOCK_HARP, 0.5f, pitch);
                }
            }
        }

        if (t >= INTRO) {
            int index = (t - INTRO) / PER;
            int local = (t - INTRO) % PER;
            if (index >= showing.size()) {
                stop(game.level());
                return;
            }
            if (local == 0) {
                anchors.clear();
                game.playAll(SoundEvents.LIGHTNING_BOLT_THUNDER, 0.5f, 1.6f); // a cannon for each name
            }
            if (local < HOLD && local % REDRAW == 0) draw(game, showing.get(index));
        }
    }

    /** Ends the recap and gives the sky back. */
    public void stop(ServerLevel level) {
        if (showing == null) return;
        if (darkened && level != null) level.setDayTime(savedDayTime + ticks);
        showing = null;
        anchors.clear();
    }

    private void draw(GameManager game, String name) {
        String text = name.toUpperCase();
        int width = text.length() * 6 - 1;
        double scale = Math.min(0.45, 24.0 / Math.max(1, width));

        for (ServerPlayer p : game.server().getPlayerList().getPlayers()) {
            Vec3[] anchor = anchors.computeIfAbsent(p.getUUID(), id -> {
                double yaw = Math.toRadians(p.getYRot());
                Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
                Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
                Vec3 base = p.getEyePosition().add(forward.scale(20)).add(0, 7, 0);
                return new Vec3[]{base, right};
            });
            Vec3 base = anchor[0], right = anchor[1];

            for (int i = 0; i < text.length(); i++) {
                String glyph = FONT.get(text.charAt(i));
                if (glyph == null) continue;
                for (int row = 0; row < 7; row++) {
                    for (int col = 0; col < 5; col++) {
                        if (glyph.charAt(row * 5 + col) != '#') continue;
                        double across = (i * 6 + col - width / 2.0) * scale;
                        double up = (3 - row) * scale;
                        double x = base.x + right.x * across, y = base.y + up, z = base.z + right.z * across;
                        p.connection.send(new ClientboundLevelParticlesPacket(ParticleTypes.END_ROD, true, true,
                                x, y, z, 0f, 0f, 0f, 0f, 1));
                    }
                }
            }
        }
    }
}
