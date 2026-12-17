package com.hungergames;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;

/**
 * Finds the ground. Normally that's the highest block, but inside a domed arena the highest block is the glass
 * roof, so there we look from just under the dome downwards instead.
 */
public final class Ground {
    private Ground() {}

    /** Domed arenas, kept up to date by GameManager. */
    static volatile List<ArenaLayout> domes = List.of();

    private static ArenaLayout domeAt(int x, int z) {
        for (ArenaLayout a : domes) if (a.dist(x, z) <= a.radius + 1) return a;
        return null;
    }

    /** First free block above the ground (like the MOTION_BLOCKING_NO_LEAVES heightmap, or MOTION_BLOCKING with leaves). */
    public static int y(ServerLevel level, int x, int z, boolean countLeaves) {
        int top = level.getHeight(countLeaves ? Heightmap.Types.MOTION_BLOCKING : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        ArenaLayout dome = domeAt(x, z);
        if (dome == null) return top;
        int start = Math.min(top - 1, dome.baseY + dome.domeY(Math.min(dome.radius - 0.01, dome.dist(x, z))) - 1);
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos(x, start, z);
        for (int y = start; y > level.getMinY(); y--) {
            pos.setY(y);
            BlockState st = level.getBlockState(pos);
            if (st.isAir()) continue;
            if (!countLeaves && st.is(BlockTags.LEAVES)) continue;
            if (!st.blocksMotion() && st.getFluidState().isEmpty()) continue; // grass, flowers, snow layers
            return y + 1;
        }
        return top;
    }

    public static int y(ServerLevel level, double x, double z) {
        return y(level, (int) Math.floor(x), (int) Math.floor(z), false);
    }

    /** The highest a thing may float here: just under the dome's roof, or the top of the world. */
    public static int ceiling(ServerLevel level, int x, int z) {
        ArenaLayout dome = domeAt(x, z);
        if (dome == null) return level.getMaxY() - 2;
        return dome.baseY + dome.domeY(Math.min(dome.radius - 0.01, dome.dist(x, z))) - 3;
    }
}
