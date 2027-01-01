package com.hungergames;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The permanent launch complex under a built arena: a ring of 24 launch rooms, one under each pedestal slot,
 * each joined to its launch tube by a short passage and to a circular corridor behind them. Tributes wait in
 * their room before the match; the rest of the time anyone can visit it (for filming the pre-game show, say)
 * with /hg launchroom.
 *
 * All the geometry comes from a few numbers (centre, floor height, pedestal radius), so the match and the
 * builder always agree on where everything is.
 */
public final class LaunchComplex {
    public static final int SLOTS = 24;

    final int cx, cz, y0, pedR, roomR, corrR, gen;

    LaunchComplex(HGConfig.ComplexInfo info) {
        this.cx = info.x;
        this.cz = info.z;
        this.y0 = info.y;
        this.pedR = info.pedestalRadius;
        this.roomR = roomRadius(pedR);
        this.corrR = roomR + 8;
        this.gen = info.gen;
    }

    /** Rooms sit far enough out that neighbouring rooms never overlap. */
    static int roomRadius(int pedR) {
        return Math.max(pedR + 6, (int) Math.ceil(8.8 * SLOTS / (2 * Math.PI)));
    }

    double angle(int slot) {
        return 2 * Math.PI * slot / SLOTS;
    }

    /** Which slot tribute i of n gets: spread evenly round the ring. */
    static int slotFor(int i, int n) {
        return (int) ((long) i * SLOTS / Math.max(1, n));
    }

    /** The pedestal / tube column for a slot. Matches the match's own pedestal maths exactly. */
    int[] tube(int slot) {
        double a = angle(slot);
        return new int[]{(int) Math.floor(cx + 0.5 + Math.cos(a) * pedR), (int) Math.floor(cz + 0.5 + Math.sin(a) * pedR)};
    }

    int[] roomCentre(int slot) {
        double a = angle(slot);
        return new int[]{(int) Math.floor(cx + 0.5 + Math.cos(a) * roomR), (int) Math.floor(cz + 0.5 + Math.sin(a) * roomR)};
    }

    /** The room's "outwards" axis: the compass direction closest to pointing away from the arena centre. */
    int[] axis(int slot) {
        double a = angle(slot), ox = Math.cos(a), oz = Math.sin(a);
        if (Math.abs(ox) >= Math.abs(oz)) return new int[]{ox >= 0 ? 1 : -1, 0};
        return new int[]{0, oz >= 0 ? 1 : -1};
    }

    /** A point in a room, u along the outwards axis and v across it. */
    int[] local(int slot, int u, int v) {
        int[] c = roomCentre(slot), d = axis(slot);
        int px = -d[1], pz = d[0];
        return new int[]{c[0] + d[0] * u + px * v, c[1] + d[1] * u + pz * v};
    }

    float facingTube(int slot) {
        int[] d = axis(slot);
        return CapitolNpcs.yawTowards(-d[0], -d[1]);
    }

    double dist(double x, double z) {
        double dx = x - (cx + 0.5), dz = z - (cz + 0.5);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** The passage from the tube's glass to the room's inner door: a walkable 4-connected line of cells. */
    List<int[]> innerPassage(int slot) {
        int[] t = tube(slot), door = local(slot, -3, 0);
        int[] ring = doorwayColumn(slot);
        List<int[]> out = new ArrayList<>();
        int x = ring[0], z = ring[1];
        out.add(new int[]{x, z});
        int guard = 0;
        while ((x != door[0] || z != door[1]) && guard++ < 64) {
            int ddx = door[0] - x, ddz = door[1] - z;
            if (Math.abs(ddx) >= Math.abs(ddz)) x += Integer.signum(ddx);
            else z += Integer.signum(ddz);
            out.add(new int[]{x, z});
        }
        return out;
    }

    /** The tube's glass cell facing the room: opened while the tribute waits, glass the rest of the time. */
    int[] doorwayColumn(int slot) {
        int[] t = tube(slot), door = local(slot, -3, 0);
        int ddx = door[0] - t[0], ddz = door[1] - t[1];
        if (Math.abs(ddx) >= Math.abs(ddz)) return new int[]{t[0] + Integer.signum(ddx), t[1]};
        return new int[]{t[0], t[1] + Integer.signum(ddz)};
    }

    List<BlockPos> doorway(int slot) {
        int[] c = doorwayColumn(slot);
        return List.of(new BlockPos(c[0], y0, c[1]), new BlockPos(c[0], y0 + 1, c[1]));
    }

    /** From the room's outer door straight out to the corridor. */
    List<int[]> outerPassage(int slot) {
        int[] d = axis(slot);
        List<int[]> out = new ArrayList<>();
        int[] p = local(slot, 3, 0);
        for (int k = 0; k < 20; k++) {
            int x = p[0] + d[0] * k, z = p[1] + d[1] * k;
            out.add(new int[]{x, z});
            if (dist(x + 0.5, z + 0.5) >= corrR - 1.5) break;
        }
        return out;
    }

    BlockPos spawn() {
        return new BlockPos(cx + corrR, y0, cz);
    }

    BlockPos roomSpot(int slot) {
        int[] c = roomCentre(slot);
        return new BlockPos(c[0], y0, c[1]);
    }

    BlockPos signPos(int slot) {
        int[] s = local(slot, -2, 1);
        return new BlockPos(s[0], y0 + 1, s[1]);
    }

    /** Is this block part of the complex? Used to stop tributes digging into it from the arena. */
    boolean contains(BlockPos pos) {
        if (pos.getY() < y0 - 1 || pos.getY() > y0 + 4) return false;
        double d = dist(pos.getX() + 0.5, pos.getZ() + 0.5);
        return d >= pedR - 3 && d <= corrR + 3;
    }

    // ------------------------------------------------------------------ building

    private static Direction dir(int dx, int dz) {
        if (dx > 0) return Direction.EAST;
        if (dx < 0) return Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private record Op(BlockPos pos, BlockState state) {}

    /** Builds the complex a little each tick. */
    static final class Builder {
        final LaunchComplex lc;
        final ServerLevel level;
        final CapitolNpcs npcs;
        private final List<Op> ops = new ArrayList<>();
        private int next;
        boolean done;

        Builder(LaunchComplex lc, ServerLevel level, CapitolNpcs npcs) {
            this.lc = lc;
            this.level = level;
            this.npcs = npcs;
            plan();
        }

        int total() { return ops.size(); }
        int placed() { return next; }

        private long key(int x, int z) {
            return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        }

        private final Set<Long> passageCols = new HashSet<>();
        private final Set<Long> tubeCols = new HashSet<>();

        private boolean inRoom(int x, int z, boolean interior) {
            for (int s = 0; s < SLOTS; s++) {
                int[] c = lc.roomCentre(s);
                int r = interior ? 2 : 3;
                if (Math.abs(x - c[0]) <= r && Math.abs(z - c[1]) <= r) return true;
            }
            return false;
        }

        /** Cells that must stay open: room insides, passages, the corridor and the middle of each tube. */
        private boolean open(int x, int y, int z) {
            int y0 = lc.y0;
            if (y < y0 || y > y0 + 3) return false;
            if (tubeCols.contains(key(x, z))) return y <= y0 + 2;
            if (passageCols.contains(key(x, z))) return y <= y0 + 1;
            double d = lc.dist(x + 0.5, z + 0.5);
            if (d >= lc.corrR - 1.5 && d <= lc.corrR + 1.5) return true;
            return inRoom(x, z, true);
        }

        private void set(int x, int y, int z, BlockState st) {
            ops.add(new Op(new BlockPos(x, y, z), st));
        }

        private void wall(int x, int y, int z, BlockState st) {
            if (!open(x, y, z)) set(x, y, z, st);
        }

        private void plan() {
            int y0 = lc.y0;
            BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState(), quartz = Blocks.SMOOTH_QUARTZ.defaultBlockState();
            BlockState air = Blocks.AIR.defaultBlockState(), lantern = Blocks.SEA_LANTERN.defaultBlockState();
            for (int s = 0; s < SLOTS; s++) {
                int[] t = lc.tube(s);
                tubeCols.add(key(t[0], t[1]));
                for (int[] c : lc.innerPassage(s)) passageCols.add(key(c[0], c[1]));
                for (int[] c : lc.outerPassage(s)) passageCols.add(key(c[0], c[1]));
                int[] ring = lc.doorwayColumn(s);
                passageCols.remove(key(ring[0], ring[1])); // the tube's glass stays shut between matches
            }

            // the corridor: a ring behind all the rooms
            int R = lc.corrR + 3;
            for (int x = lc.cx - R; x <= lc.cx + R; x++) {
                for (int z = lc.cz - R; z <= lc.cz + R; z++) {
                    double d = lc.dist(x + 0.5, z + 0.5);
                    if (d < lc.corrR - 2.5 || d > lc.corrR + 2.5) continue;
                    boolean inside = d >= lc.corrR - 1.5 && d <= lc.corrR + 1.5;
                    double ang = Math.toDegrees(Math.atan2(z + 0.5 - (lc.cz + 0.5), x + 0.5 - (lc.cx + 0.5)));
                    boolean centreLine = Math.abs(d - lc.corrR) < 0.5;
                    for (int y = y0 - 1; y <= y0 + 4; y++) {
                        if (y == y0 - 1) set(x, y, z, centreLine ? Blocks.RED_CONCRETE.defaultBlockState() : Blocks.POLISHED_ANDESITE.defaultBlockState());
                        else if (y == y0 + 4) set(x, y, z, centreLine && Math.floorMod((int) Math.round(ang), 8) == 0 ? lantern : quartz);
                        else if (inside) set(x, y, z, air);
                        else wall(x, y, z, y == y0 + 1 ? Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState() : white);
                    }
                }
            }

            for (int s = 0; s < SLOTS; s++) {
                int[] c = lc.roomCentre(s);
                // the room: white shell, lit quartz ceiling, pale floor
                for (int x = c[0] - 3; x <= c[0] + 3; x++) {
                    for (int z = c[1] - 3; z <= c[1] + 3; z++) {
                        boolean in = Math.abs(x - c[0]) <= 2 && Math.abs(z - c[1]) <= 2;
                        for (int y = y0 - 1; y <= y0 + 4; y++) {
                            if (y == y0 - 1) set(x, y, z, Blocks.POLISHED_DIORITE.defaultBlockState());
                            else if (y == y0 + 4) set(x, y, z, Math.abs(x - c[0]) == 1 && Math.abs(z - c[1]) == 1 ? lantern : quartz);
                            else if (in) set(x, y, z, air);
                            else wall(x, y, z, white);
                        }
                    }
                }
                // passages, with walls either side
                List<int[]> cells = new ArrayList<>(lc.innerPassage(s).subList(1, lc.innerPassage(s).size()));
                cells.addAll(lc.outerPassage(s));
                for (int[] p : cells) {
                    for (int ox = -1; ox <= 1; ox++) {
                        for (int oz = -1; oz <= 1; oz++) {
                            for (int y = y0 - 1; y <= y0 + 2; y++) {
                                int x = p[0] + ox, z = p[1] + oz;
                                if (ox == 0 && oz == 0) {
                                    if (y == y0 - 1) set(x, y, z, Blocks.POLISHED_DIORITE.defaultBlockState());
                                    else if (y == y0 + 2) { if (!open(x, y, z)) set(x, y, z, quartz); }
                                    else set(x, y, z, air);
                                } else if (y == y0 - 1) {
                                    if (!open(x, y0, z)) set(x, y, z, white);
                                } else wall(x, y, z, white);
                            }
                        }
                    }
                }
                for (int[] p : lc.innerPassage(s).subList(1, lc.innerPassage(s).size())) set(p[0], y0, p[1], Blocks.RED_CARPET.defaultBlockState());
                // the bottom of the launch tube: glass, lit corners, a cap on top
                int[] t = lc.tube(s);
                for (int ox = -1; ox <= 1; ox++) {
                    for (int oz = -1; oz <= 1; oz++) {
                        int x = t[0] + ox, z = t[1] + oz;
                        boolean mid = ox == 0 && oz == 0, corner = ox != 0 && oz != 0;
                        set(x, y0 - 1, z, mid ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState());
                        for (int y = y0; y <= y0 + 2; y++) {
                            set(x, y, z, mid ? air : corner && y == y0 + 1 ? lantern : Blocks.GLASS.defaultBlockState());
                        }
                        set(x, y0 + 3, z, quartz);
                    }
                }
                furnish(s);
            }
        }

        private void furnish(int s) {
            int y0 = lc.y0;
            int[] d = lc.axis(s);
            Direction across = dir(-d[1], d[0]);
            for (int u = -2; u <= 2; u++) { int[] p = lc.local(s, u, 0); set(p[0], y0, p[1], Blocks.RED_CARPET.defaultBlockState()); }
            for (int u = 1; u <= 2; u++) { // a wardrobe
                int[] p = lc.local(s, u, -2);
                for (int y = y0; y <= y0 + 1; y++) set(p[0], y, p[1], Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, across));
            }
            for (int u = -1; u <= 0; u++) { // a bench
                int[] p = lc.local(s, u, 2);
                set(p[0], y0, p[1], Blocks.QUARTZ_STAIRS.defaultBlockState().setValue(StairBlock.FACING, across));
            }
            int[] pot = lc.local(s, 2, 2);
            set(pot[0], y0, pot[1], Blocks.POTTED_ALLIUM.defaultBlockState());
            for (int u = -1; u <= 0; u++) { // a mirror on the wardrobe wall, dark behind
                int[] m = lc.local(s, u, -3), back = lc.local(s, u, -4);
                for (int y = y0 + 1; y <= y0 + 2; y++) {
                    set(m[0], y, m[1], Blocks.TINTED_GLASS.defaultBlockState());
                    set(back[0], y, back[1], Blocks.BLACK_CONCRETE.defaultBlockState());
                }
            }
        }

        /** Places blocks until the time budget runs out. Returns true once everything is built. */
        boolean tick(MinecraftServer server, long budgetMillis) {
            if (done) return true;
            long stop = System.currentTimeMillis() + budgetMillis;
            while (next < ops.size() && System.currentTimeMillis() < stop) {
                for (int k = 0; k < 64 && next < ops.size(); k++) {
                    Op op = ops.get(next++);
                    level.setBlock(op.pos(), op.state(), 2);
                }
            }
            if (next < ops.size()) return false;
            // finishing touches that need commands or entities: name plates and stylists
            for (int s = 0; s < SLOTS; s++) {
                writeSign(server, level, lc, s, "LAUNCH ROOM", "No. " + (s + 1), "");
                int[] st = lc.local(s, 1, -1);
                npcs.prepStylist(server, level, st[0] + 0.5, lc.y0, st[1] + 0.5, lc.facingTube(s), s, lc.gen);
            }
            done = true;
            return true;
        }
    }

    /** Puts a wall sign by the room's door with up to three lines of text. */
    static void writeSign(MinecraftServer server, ServerLevel level, LaunchComplex lc, int slot, String a, String b, String c) {
        BlockPos pos = lc.signPos(slot);
        int[] d = lc.axis(slot);
        String clean = "[^A-Za-z0-9_ .]";
        String cmd = String.format(Locale.ROOT,
                "setblock %d %d %d minecraft:birch_wall_sign[facing=%s]{front_text:{messages:[\"%s\",\"%s\",\"%s\",\"\"]}} replace",
                pos.getX(), pos.getY(), pos.getZ(), dir(d[0], d[1]).getSerializedName(),
                a.replaceAll(clean, ""), b.replaceAll(clean, ""), c.replaceAll(clean, ""));
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), cmd);
        } catch (Exception ignored) {}
    }
}
