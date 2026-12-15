package com.hungergames;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * Builds the Capitol hub from CapitolPlan, a few hundred columns per tick so the server keeps running:
 * first the ground (cleared above, firmed up below, the floor laid), then every building, banner and
 * the clickable signs.
 */
public class CapitolBuilder {
    private static final int FLAGS = 2 | 16;

    private final MinecraftServer server;
    private final ServerLevel level;
    private final int cx, y, cz;
    private final Runnable onDone;
    private final int side;
    private final int total;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final Map<String, BlockState> states = new HashMap<>();
    private int index;
    private java.util.List<java.util.function.Consumer<CapitolPlan.Sink>> parts; // the buildings, done a few per tick
    private int partIndex;
    private int lastPercent = -1;
    private int lastBuildingPercent = -1;

    public CapitolBuilder(MinecraftServer server, ServerLevel level, int cx, int y, int cz, Runnable onDone) {
        this.server = server;
        this.level = level;
        this.cx = cx;
        this.y = y;
        this.cz = cz;
        this.onDone = onDone;
        this.side = CapitolPlan.RADIUS * 2 + 1;
        this.total = side * side;
    }

    /** One tick of work. Returns true when the Capitol is finished. */
    public boolean tick() {
        int budget = 400;
        long stopAt = System.nanoTime() + GameManager.buildMillis * 1_000_000L; // stop early if the tick is getting long
        while (budget-- > 0 && (budget % 8 != 0 || System.nanoTime() < stopAt) && index < total) {
            int dx = index % side - CapitolPlan.RADIUS, dz = index / side - CapitolPlan.RADIUS;
            index++;
            if (dx * dx + dz * dz > CapitolPlan.RADIUS * CapitolPlan.RADIUS) continue;
            ground(cx + dx, cz + dz, CapitolPlan.floor(dx, dz));
        }
        int percent = index * 100 / total;
        if (percent / 20 != lastPercent / 20 && percent < 100) {
            lastPercent = percent;
            if (percent > 0) say("Clearing the ground for the Capitol... " + percent + "%");
        }
        if (index < total) return false;

        if (parts == null) {
            parts = CapitolPlan.parts();
            say("Ground done. Putting up " + parts.size() + " buildings...");
        }
        CapitolPlan.Sink sink = (dx, dy, dz, block) -> set(cx + dx, y + dy, cz + dz, state(block));
        long partsStopAt = System.nanoTime() + GameManager.buildMillis * 1_000_000L;
        while (partIndex < parts.size() && System.nanoTime() < partsStopAt) parts.get(partIndex++).accept(sink);
        int done = partIndex * 100 / parts.size();
        if (done / 20 != lastBuildingPercent / 20 && partIndex < parts.size()) {
            lastBuildingPercent = done;
            if (done > 0) say("Buildings... " + done + "%");
        }
        if (partIndex < parts.size()) return false;

        Lobby.placeSigns(level, cx, y, cz);
        onDone.run();
        return true;
    }

    private void ground(int x, int z, String floor) {
        int oldTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        int clearTo = Math.min(level.getMaxY() - 1, Math.max(y + 2, Math.min(oldTop + 2, y + 100)));
        for (int yy = y + 1; yy <= clearTo; yy++) set(x, yy, z, Blocks.AIR.defaultBlockState());
        for (int yy = y - 4; yy < y; yy++) { // firm up the ground under the floor
            BlockState st = level.getBlockState(pos.set(x, yy, z));
            if (st.isAir() || st.canBeReplaced() || !st.getFluidState().isEmpty()) set(x, yy, z, Blocks.STONE.defaultBlockState());
        }
        set(x, y, z, state(floor));
    }

    private BlockState state(String name) {
        return states.computeIfAbsent(name, n -> {
            Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:" + n));
            if (block == null) block = Blocks.STONE;
            BlockState st = block.defaultBlockState();
            if (block instanceof LeavesBlock) st = st.setValue(LeavesBlock.PERSISTENT, true); // garden trees never decay
            return st;
        });
    }

    private void set(int x, int yy, int z, BlockState state) {
        pos.set(x, yy, z);
        if (level.getBlockState(pos) != state) level.setBlock(pos, state, FLAGS);
    }

    private void say(String text) {
        server.getPlayerList().broadcastSystemMessage(Msg.info(text), false);
    }
}
