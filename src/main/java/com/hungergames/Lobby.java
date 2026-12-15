package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * The lobby's clickable signs: Join, Leave, Train, Stats and one per kit, in a ring around the centre
 * of the Capitol's City Circle (see CapitolBuilder).
 */
public final class Lobby {
    private Lobby() {}

    public static final int RADIUS = 10;

    /** One clickable sign: where it is (relative to the lobby centre) and what it does. */
    public record SignSpot(int dx, int dz, String action, String line1, String line2, ChatFormatting colour) {}

    public static List<SignSpot> signs() {
        List<String[]> entries = new ArrayList<>();
        entries.add(new String[]{"join", "[ JOIN ]", "Volunteer!"});
        entries.add(new String[]{"leave", "[ LEAVE ]", "Step back"});
        entries.add(new String[]{"train", "[ TRAIN ]", "Get a score"});
        entries.add(new String[]{"stats", "[ STATS ]", "Leaderboard"});
        for (Kits.Kit kit : Kits.all()) {
            String name = kit.id().substring(0, 1).toUpperCase() + kit.id().substring(1);
            entries.add(new String[]{"kit:" + kit.id(), "[ KIT ]", name});
        }
        List<SignSpot> out = new ArrayList<>();
        int n = entries.size();
        for (int i = 0; i < n; i++) {
            double angle = Math.PI * 2 * i / n;
            int dx = (int) Math.round(Math.cos(angle) * 6), dz = (int) Math.round(Math.sin(angle) * 6);
            String[] e = entries.get(i);
            ChatFormatting colour = e[0].startsWith("kit:") ? ChatFormatting.DARK_AQUA
                    : e[0].equals("join") ? ChatFormatting.DARK_GREEN : e[0].equals("leave") ? ChatFormatting.DARK_RED
                    : ChatFormatting.DARK_PURPLE;
            out.add(new SignSpot(dx, dz, e[0], e[1], e[2], colour));
        }
        return out;
    }

    /** The action of the sign at a position, or null. */
    public static String actionAt(HGConfig c, BlockPos pos) {
        if (!c.lobbyBuilt || pos.getY() != c.lobbyY + 1) return null;
        for (SignSpot s : signs()) {
            if (pos.getX() == c.lobbyX + s.dx() && pos.getZ() == c.lobbyZ + s.dz()) return s.action();
        }
        return null;
    }

    /** Builds the lobby with its floor at y (players stand at y + 1). */
    public static void build(ServerLevel level, int cx, int y, int cz) {
        // Platform: smooth quartz with a gold ring and a gold centre, glass rail, clear air above
        for (int dx = -RADIUS - 1; dx <= RADIUS + 1; dx++) {
            for (int dz = -RADIUS - 1; dz <= RADIUS + 1; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > RADIUS + 0.5) continue;
                BlockPos floor = new BlockPos(cx + dx, y, cz + dz);
                BlockState st = (d <= 1.5 || (d >= 3.4 && d <= 4.2)) ? Blocks.GOLD_BLOCK.defaultBlockState()
                        : d > RADIUS - 0.6 ? Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                        : Blocks.SMOOTH_QUARTZ.defaultBlockState();
                level.setBlock(floor, st, 3);
                for (int h = 1; h <= 6; h++) level.setBlock(floor.above(h), Blocks.AIR.defaultBlockState(), 3);
                if (d > RADIUS - 0.6) level.setBlock(floor.above(), Blocks.GLASS.defaultBlockState(), 3); // rail
            }
        }
        // Lamp posts around the edge
        for (int k = 0; k < 8; k++) {
            double angle = Math.PI * 2 * k / 8 + Math.PI / 8;
            int lx = cx + (int) Math.round(Math.cos(angle) * (RADIUS - 1.5)), lz = cz + (int) Math.round(Math.sin(angle) * (RADIUS - 1.5));
            for (int h = 1; h <= 2; h++) level.setBlock(new BlockPos(lx, y + h, lz), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), 3);
            level.setBlock(new BlockPos(lx, y + 3, lz), Blocks.LANTERN.defaultBlockState(), 3);
        }
        placeSigns(level, cx, y, cz);
    }

    /** The clickable signs in a ring around the centre, facing it. Floor at y. */
    public static void placeSigns(ServerLevel level, int cx, int y, int cz) {
        for (SignSpot s : signs()) {
            BlockPos pos = new BlockPos(cx + s.dx(), y + 1, cz + s.dz());
            double yaw = Math.toDegrees(Math.atan2(s.dx(), -s.dz())); // facing back towards the centre
            int rotation = Math.floorMod((int) Math.round(yaw / 22.5), 16);
            BlockState sign = Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation);
            level.setBlock(pos, sign, 3);
            if (level.getBlockEntity(pos) instanceof SignBlockEntity be) {
                SignText text = be.getFrontText()
                        .setMessage(0, Component.literal(""))
                        .setMessage(1, Component.literal(s.line1()).withStyle(s.colour(), ChatFormatting.BOLD))
                        .setMessage(2, Component.literal(s.line2()))
                        .setMessage(3, Component.literal("(click)").withStyle(ChatFormatting.GRAY));
                be.setText(text, true);
                be.setWaxed(true); // nobody can edit the text
                be.setChanged();
                level.sendBlockUpdated(pos, sign, sign, 3);
            }
        }
    }
}
