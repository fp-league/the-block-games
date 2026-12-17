package com.hungergames;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Builds the poisoned-paradise arena a few hundred columns per tick so the server doesn't freeze.
 * Pass 1 shapes the terrain, pass 2 decorates it (flowers, trees, hedge, lily pads), then the
 * golden horn is built. The arena is permanent: build it once, play as many matches as you like.
 */
public class ArenaBuilder {
    private static final int FLAGS = 2 | 16; // send to clients, skip neighbour shape updates (fast, and water stays put)

    private final MinecraftServer server;
    private final ServerLevel level;
    private final ArenaLayout a;
    private final Runnable onDone;
    private final int side, total;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private java.util.List<Runnable> jobs; // the dome's last pass
    private int jobIndex;

    private int stage = 0; // 0 terrain, 1 decoration
    private int index = 0;
    private int lastPercent = -1;

    private static final BlockState[] FLOWERS = {
            Blocks.POPPY.defaultBlockState(), Blocks.DANDELION.defaultBlockState(),
            Blocks.CORNFLOWER.defaultBlockState(), Blocks.AZURE_BLUET.defaultBlockState(),
            Blocks.OXEYE_DAISY.defaultBlockState(), Blocks.PINK_TULIP.defaultBlockState(),
            Blocks.ORANGE_TULIP.defaultBlockState(), Blocks.RED_TULIP.defaultBlockState(),
            Blocks.WHITE_TULIP.defaultBlockState(), Blocks.BLUE_ORCHID.defaultBlockState(),
            Blocks.CORNFLOWER.defaultBlockState(), Blocks.PINK_TULIP.defaultBlockState(),
            // the deadly ones (see ArenaHazards)
            Blocks.ALLIUM.defaultBlockState(), Blocks.LILY_OF_THE_VALLEY.defaultBlockState()
    };

    public ArenaBuilder(MinecraftServer server, ServerLevel level, ArenaLayout layout, Runnable onDone) {
        this.server = server;
        this.level = level;
        this.a = layout;
        this.onDone = onDone;
        this.side = layout.radius * 2 + 1;
        this.total = side * side;
    }

    /** Where the build has got to, for saving: {stage, index}. Stage 99 is the last pass (landmarks). */
    public int[] progress() {
        return jobs != null ? new int[]{99, jobIndex} : new int[]{stage, index};
    }

    /** Carries on from a saved point (a little before it, to be safe: redoing a few columns is harmless). */
    public void resumeAt(int savedStage, int savedIndex) {
        if (savedStage == 99) {
            jobs = a.isDome() ? domeJobs() : null;
            if (jobs == null) { stage = 2; index = total; return; }
            jobIndex = Math.max(0, Math.min(savedIndex - 1, jobs.size()));
        } else {
            stage = Math.max(0, savedStage);
            index = Math.max(0, Math.min(total, savedIndex - side * 3));
        }
    }

    /** Does one tick of work. Returns true when the arena is finished. */
    public boolean tick() {
        if (jobs != null) { // the last pass: landmarks, bridges, bunkers, a few per tick
            long until = System.nanoTime() + GameManager.buildMillis * 1_000_000L;
            while (jobIndex < jobs.size() && System.nanoTime() < until) jobs.get(jobIndex++).run();
            if (jobIndex < jobs.size()) return false;
            onDone.run();
            return true;
        }
        int budget = stage == 0 ? 300 : 500; // big trees make decoration heavier
        long stopAt = System.nanoTime() + GameManager.buildMillis * 1_000_000L; // stop early if the tick is getting long
        int stages = a.isDome() ? 3 : 2; // the dome arena has a third pass: the glass dome itself
        while (budget-- > 0 && (budget % 8 != 0 || System.nanoTime() < stopAt)) {
            if (index >= total) {
                index = 0;
                stage++;
                if (stage == 1) {
                    say("Terrain done. Planting trees and flowers...");
                } else if (stage < stages) {
                    say("Raising the glass dome...");
                } else {
                    if (a.isDome()) {
                        jobs = domeJobs();
                        say("Dome raised. Building the cornucopia, landmarks, bridges and bunkers...");
                        return false;
                    }
                    if (a.isParadise()) {
                        buildCornucopia();
                        buildTankChamber();
                    } else if (a.isClassic()) {
                        buildHorn();
                    } else if (a.isClock()) {
                        buildHorn();
                        lightningTree();
                    } else if (a.isStadium()) {
                        buildStadiumDetails();
                    }
                    // the stadium arenas have no cornucopia: supplies are just piled in the middle of the field
                    onDone.run();
                    return true;
                }
                break;
            }
            int x = a.cx - a.radius + index % side;
            int z = a.cz - a.radius + index / side;
            index++;
            if (stage == 0) terrain(x, z);
            else if (stage == 1) decorate(x, z);
            else domeShell(x, z);
        }
        int percent = (stage * 100 + index * 100 / total) / stages;
        if (percent / 10 != lastPercent / 10) {
            lastPercent = percent;
            if (percent > 0 && percent < 100) say("Building the arena... " + percent + "%");
        }
        return false;
    }

    private void say(String text) {
        server.getPlayerList().broadcastSystemMessage(Msg.info(text), false);
    }

    // ------------------------------------------------------------ pass 1: terrain

    private void terrain(int x, int z) {
        int h = a.height(x, z);
        boolean water = a.isWater(x, z);
        int groundTop = water ? h - 1 - a.waterDepth(x, z) : h;

        int oldTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z); // first free block above old terrain/trees
        int from = Math.max(level.getMinY() + 1, Math.min(groundTop, oldTop - 1) - 4);
        if (a.isTunnel(x, z) || a.isTunnelWall(x, z)) from = Math.max(level.getMinY() + 1, Math.min(from, a.tunnelFloorY() - 1));
        int to = Math.min(level.getMaxY() - 1, Math.max(h + 1, oldTop + 2));

        for (int y = from; y <= to; y++) {
            BlockState state;
            if (y <= groundTop) state = solid(x, y, z, groundTop, h, water);
            else if (water && y <= h - 1) state = a.isDome() && y == h - 1 && a.biome(x, z) == ArenaLayout.SNOW
                    ? Blocks.ICE.defaultBlockState() : Blocks.WATER.defaultBlockState();
            else state = Blocks.AIR.defaultBlockState();
            if (a.isStadium()) state = stadiumCarve(x, y, z, groundTop, state);
            set(x, y, z, state);
        }
    }

    private BlockState solid(int x, int y, int z, int top, int h, boolean water) {
        int depth = top - y;
        int n = ArenaLayout.hash(x, y * 31 + z, 11);
        if (a.isStadium()) return stadiumSolid(x, z, depth, n);
        if (a.isDome()) return domeSolid(x, y, z, depth, n, water, h);

        if (a.isRavine(x, z)) {
            return depth == 0 ? Blocks.BLACKSTONE.defaultBlockState()
                    : (n % 3 == 0 ? Blocks.BASALT.defaultBlockState() : Blocks.STONE.defaultBlockState());
        }
        if (a.isCrater(x, z)) {
            if (depth == 0) return Blocks.LAVA.defaultBlockState();
            return depth < 3 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BASALT.defaultBlockState();
        }
        if (water) {
            if (depth == 0) return n % 3 == 0 ? Blocks.CLAY.defaultBlockState() : Blocks.SAND.defaultBlockState();
            return depth < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }

        int rise = h - a.baseY;
        if (a.onMountain(x, z) && rise >= a.peak() * 0.55) {
            return depth < 2 ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        if ((a.onMountain(x, z) && rise >= 6) || (a.isRockyEdge(x, z) && rise >= 2)) {
            if (n % 5 == 0) return Blocks.ANDESITE.defaultBlockState();
            if (n % 7 == 0) return Blocks.TUFF.defaultBlockState();
            if (n % 11 == 0) return Blocks.CALCITE.defaultBlockState();
            return Blocks.STONE.defaultBlockState();
        }
        if (a.isBeach(x, z)) {
            if (depth < 3) return Blocks.SAND.defaultBlockState();
            return depth < 5 ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        if (depth == 0) return Blocks.GRASS_BLOCK.defaultBlockState();
        return depth < 4 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    // ------------------------------------------------------------ the stadium (1st and 10th Games)

    private BlockState stadiumSolid(int x, int z, int depth, int n) {
        double d = a.dist(x, z);
        boolean tenth = a.isTenth();
        boolean cratered = a.craterDepth(x, z) > 0.5;

        if (a.isCollapsed(x, z)) {
            if (depth > 3) return Blocks.STONE.defaultBlockState();
            int r = n % 4;
            return r == 0 ? Blocks.GRAVEL.defaultBlockState() : r == 1 ? Blocks.COBBLESTONE.defaultBlockState()
                    : r == 2 ? Blocks.CRACKED_STONE_BRICKS.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
        }
        if (cratered && depth == 0) {
            return n % 3 == 0 ? Blocks.BLACKSTONE.defaultBlockState() : n % 3 == 1 ? Blocks.GRAVEL.defaultBlockState()
                    : Blocks.COBBLESTONE.defaultBlockState(); // scorched
        }
        if (d <= a.fieldRadius()) { // the field: bare, trampled dirt
            if (depth == 0) {
                if (tenth) return n % 4 == 0 ? Blocks.DIRT.defaultBlockState() : n % 9 == 0 ? Blocks.GRAVEL.defaultBlockState()
                        : Blocks.COARSE_DIRT.defaultBlockState();
                return n % 4 == 0 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
            }
            return depth < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        if (d <= a.fieldRadius() + 2) return Blocks.POLISHED_ANDESITE.defaultBlockState(); // barrier wall
        if (d <= a.standsOuter()) { // concrete seating tiers, alternating shades
            if (depth > 1) return Blocks.STONE.defaultBlockState();
            if (tenth && n % 7 == 0) return Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
            int row = (int) ((d - a.fieldRadius() - 2) / 1.5);
            return row % 2 == 0 ? Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState() : Blocks.GRAY_CONCRETE.defaultBlockState();
        }
        if (d <= a.wallOuter()) {
            if (tenth && n % 6 == 0) return Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
            return Blocks.GRAY_CONCRETE.defaultBlockState();
        }
        return depth == 0 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.STONE.defaultBlockState(); // plaza
    }

    /** Cuts the gate passages and, in the 10th arena, the tunnels. */
    private BlockState stadiumCarve(int x, int y, int z, int groundTop, BlockState state) {
        if (a.isGate(x, z) && y >= a.baseY + 1 && y <= a.baseY + 4) {
            return a.isGateBars(x, z) ? Blocks.IRON_BARS.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        if (!a.isTenth()) return state;
        int tf = a.tunnelFloorY();
        int n = ArenaLayout.hash(x, y * 17 + z, 13);
        if (a.isTunnel(x, z)) {
            if (y > tf && y < tf + 4) return Blocks.AIR.defaultBlockState();
            if (y == tf) return tunnelBrick(n);
            if (y == tf + 4 && y <= groundTop) {
                return n % 11 == 0 ? Blocks.SEA_LANTERN.defaultBlockState() : tunnelBrick(n); // a few old lights
            }
        } else if (a.isTunnelWall(x, z) && y >= tf && y <= tf + 4 && y <= groundTop) {
            return tunnelBrick(n);
        }
        return state;
    }

    private static BlockState tunnelBrick(int n) {
        int r = n % 6;
        if (r == 0) return Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        if (r == 1) return Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
        return Blocks.STONE_BRICKS.defaultBlockState();
    }

    private void decorateStadium(int x, int z, int h, int r) {
        BlockState top = level.getBlockState(pos.set(x, h, z));
        if (!level.getBlockState(pos.set(x, h + 1, z)).isAir() || a.isGate(x, z)) return;
        double d = a.dist(x, z);
        int roll = r % 1000;
        if (!a.isTenth()) {
            // The 1st Games: nothing but a few tufts of grass. Nowhere to hide.
            if (d <= a.fieldRadius() && top.is(Blocks.GRASS_BLOCK) && roll < 50) {
                set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
            }
            return;
        }
        // The 10th Games: debris from the bombing
        if (d <= a.standsOuter() && roll < (d <= a.fieldRadius() ? 30 : 18)) {
            BlockState rubble = switch ((r / 1000) % 5) {
                case 0 -> Blocks.COBBLESTONE.defaultBlockState();
                case 1 -> Blocks.GRAVEL.defaultBlockState();
                case 2 -> Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
                case 3 -> Blocks.COBBLESTONE_SLAB.defaultBlockState();
                default -> Blocks.ANDESITE.defaultBlockState();
            };
            set(x, h + 1, z, rubble);
            if (roll < 6) set(x, h + 2, z, Blocks.COBBLESTONE.defaultBlockState()); // a bigger chunk
        } else if (d <= a.fieldRadius() && top.is(Blocks.DIRT) && roll < 60) {
            set(x, h + 1, z, Blocks.DEAD_BUSH.defaultBlockState());
        }
    }

    // ------------------------------------------------------------ pass 2: decoration

    private void decorate(int x, int z) {
        if (a.isRavine(x, z)) return;
        int h = a.height(x, z);
        int r = ArenaLayout.hash(x, z, 21);

        if (a.isDome()) {
            decorateDome(x, z, h, r);
            return;
        }
        if (a.isStadium()) {
            decorateStadium(x, z, h, r);
            return;
        }
        if (a.isWater(x, z)) {
            if (a.isPool(x, z) && r % 100 < 10) set(x, h, z, Blocks.LILY_PAD.defaultBlockState());
            return;
        }
        if (!level.getBlockState(pos.set(x, h, z)).is(Blocks.GRASS_BLOCK)) return;
        if (!level.getBlockState(pos.set(x, h + 1, z)).isAir()) return; // a tree's leaves got here first

        if (a.isHedge(x, z)) {
            int height = 3 + r % 2;
            for (int i = 1; i <= height; i++) {
                set(x, h + i, z, leaves(i == height && r % 3 == 0 ? Blocks.AZALEA_LEAVES : Blocks.FLOWERING_AZALEA_LEAVES));
            }
            return;
        }

        if (a.isClassic()) {
            decorateClassic(x, z, h, r);
            return;
        }
        if (a.isClock()) {
            decorateClock(x, z, h, r);
            return;
        }

        if (a.inWoods(x, z)) {
            int roll = r % 1000;
            if (roll < 10) {
                bigCherry(x, h + 1, z, r);
            } else if (roll < 18) {
                tallBirch(x, h + 1, z, r);
            } else if (roll < 34) {
                tree(x, h + 1, z, r);
            } else if (roll < 40) {
                fallenLog(x, z, r, Blocks.BIRCH_LOG);
            } else if (roll < 260) {
                set(x, h + 1, z, (r % 3 == 0 ? Blocks.FERN : Blocks.SHORT_GRASS).defaultBlockState());
            } else if (roll < 290) {
                set(x, h + 1, z, Blocks.LILY_OF_THE_VALLEY.defaultBlockState());
            }
            return;
        }

        double d = a.dist(x, z);
        int roll = r % 100;
        if (d < 16) { // the plaza: short grass only, so the bloodbath has room
            if (roll < 8) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
            return;
        }
        if (roll == 99 && (r / 100) % 40 == 0 && d > 30) { // a lone blossoming tree in the meadow
            bigCherry(x, h + 1, z, r);
            return;
        }
        if (roll >= 52 && roll < 56) {
            Block tall = switch ((r / 100) % 3) { case 0 -> Blocks.ROSE_BUSH; case 1 -> Blocks.LILAC; default -> Blocks.PEONY; };
            doublePlant(x, h + 1, z, tall);
            return;
        }
        if (roll < 26) {
            set(x, h + 1, z, FLOWERS[(r / 100) % FLOWERS.length]);
        } else if (roll < 30) {
            set(x, h + 1, z, Blocks.PINK_PETALS.defaultBlockState());
        } else if (roll < 52) {
            set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
        }
    }

    private void tree(int x, int y, int z, int r) {
        boolean cherry = r % 5 < 3;
        int height = 5 + (r / 7) % 3;
        BlockState log = (cherry ? Blocks.CHERRY_LOG : Blocks.BIRCH_LOG).defaultBlockState();
        BlockState leaf = leaves(cherry ? Blocks.CHERRY_LEAVES
                : ((r / 11) % 2 == 0 ? Blocks.BIRCH_LEAVES : Blocks.FLOWERING_AZALEA_LEAVES));
        blobTree(x, y, z, height, log, leaf);
    }

    // ------------------------------------------------------------ classic arena decoration

    private void decorateClassic(int x, int z, int h, int r) {
        if (a.inWoods(x, z)) {
            int roll = r % 1000;
            int kind = (r / 1000) % 100;
            if (roll < 9) {
                megaSpruce(x, h + 1, z, r);
            } else if (roll < 18) {
                bigOak(x, h + 1, z, r, kind < 40);
            } else if (roll < 24) {
                darkOak(x, h + 1, z, r);
            } else if (roll < 50) {
                classicTree(x, h + 1, z, r);
            } else if (roll < 54) {
                fallenLog(x, z, r, Blocks.OAK_LOG);
            } else if (roll < 60) {
                doublePlant(x, h + 1, z, Blocks.LARGE_FERN);
            } else if (roll < 100) {
                set(x, h + 1, z, Blocks.MOSS_CARPET.defaultBlockState());
            } else if (roll < 132) {
                set(x, h + 1, z, leaves(Blocks.OAK_LEAVES)); // bush
                if (r % 2 == 0) set(x, h + 2, z, leaves(Blocks.OAK_LEAVES));
            } else if (roll < 330) {
                set(x, h + 1, z, ((r / 1000) % 5 < 2 ? Blocks.FERN : Blocks.SHORT_GRASS).defaultBlockState());
            } else if (roll < 342) {
                set(x, h + 1, z, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3));
            } else if (roll < 348) {
                set(x, h + 1, z, Blocks.MOSSY_COBBLESTONE.defaultBlockState()); // boulder
                if (r % 3 == 0) set(x, h + 2, z, Blocks.MOSSY_COBBLESTONE.defaultBlockState());
            } else if (roll < 356) {
                set(x, h + 1, z, (r % 2 == 0 ? Blocks.BROWN_MUSHROOM : Blocks.RED_MUSHROOM).defaultBlockState());
            }
            return;
        }

        // The open field around the cornucopia
        double d = a.dist(x, z);
        int roll = r % 100;
        if (d < 26) {
            if (roll < 15) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
            return;
        }
        if (roll < 9) {
            set(x, h + 1, z, Blocks.TALL_GRASS.defaultBlockState());
            set(x, h + 2, z, Blocks.TALL_GRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
        } else if (roll < 50) {
            set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
        } else if (roll < 51) {
            set(x, h + 1, z, Blocks.DANDELION.defaultBlockState());
        } else if (roll < 52) {
            set(x, h + 1, z, Blocks.POPPY.defaultBlockState());
        }
    }

    private void classicTree(int x, int y, int z, int r) {
        int kind = (r / 13) % 20;
        if (kind >= 14) { // spruce
            int height = 8 + (r / 7) % 4;
            BlockState leaf = leaves(Blocks.SPRUCE_LEAVES);
            for (int i = 0; i < height; i++) set(x, y + i, z, Blocks.SPRUCE_LOG.defaultBlockState());
            for (int dy = 2; dy <= height + 1; dy++) {
                double layer = Math.min(3.0, (height + 1 - dy) * 0.38 + 0.6);
                if ((height - dy) % 2 == 1) layer *= 0.65;
                int lr = (int) Math.ceil(layer);
                for (int dx = -lr; dx <= lr; dx++) {
                    for (int dz = -lr; dz <= lr; dz++) {
                        if (dx * dx + dz * dz > layer * layer) continue;
                        if (level.getBlockState(pos.set(x + dx, y + dy, z + dz)).isAir()) set(x + dx, y + dy, z + dz, leaf);
                    }
                }
            }
            return;
        }
        boolean birch = kind >= 9;
        int height = (birch ? 5 : 4) + (r / 7) % 3;
        blobTree(x, y, z, height,
                (birch ? Blocks.BIRCH_LOG : Blocks.OAK_LOG).defaultBlockState(),
                leaves(birch ? Blocks.BIRCH_LEAVES : Blocks.OAK_LEAVES));
    }

    private void blobTree(int x, int y, int z, int height, BlockState log, BlockState leaf) {
        for (int i = 0; i < height; i++) set(x, y + i, z, log);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = height - 2; dy <= height + 1; dy++) {
                    double dyc = dy - height + 0.5;
                    if (dx * dx + dz * dz + dyc * dyc * 1.6 > 6.5) continue;
                    if (level.getBlockState(pos.set(x + dx, y + dy, z + dz)).isAir()) {
                        set(x + dx, y + dy, z + dz, leaf);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ big trees

    /** A rough ball of leaves (ragged at the edge so it doesn't look like a sphere). */
    private void leafBlob(double cx, double cy, double cz, double r, BlockState leaf) {
        int ir = (int) Math.ceil(r);
        for (int dx = -ir; dx <= ir; dx++) {
            for (int dz = -ir; dz <= ir; dz++) {
                for (int dy = -ir; dy <= ir; dy++) {
                    double d2 = dx * dx + dz * dz + dy * dy * 1.6;
                    if (d2 > r * r) continue;
                    int x = (int) Math.floor(cx) + dx, y = (int) Math.floor(cy) + dy, z = (int) Math.floor(cz) + dz;
                    if (d2 > (r - 1) * (r - 1) && ArenaLayout.hash(x, y * 7 + z, 31) % 4 == 0) continue;
                    if (level.getBlockState(pos.set(x, y, z)).isAir()) set(x, y, z, leaf);
                }
            }
        }
    }

    /** A straight run of wood from one point to another (for branches). */
    private void branch(double x0, double y0, double z0, double x1, double y1, double z1, BlockState wood) {
        int steps = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.max(Math.abs(y1 - y0), Math.abs(z1 - z0)))) + 1;
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            set((int) Math.floor(x0 + (x1 - x0) * t), (int) Math.floor(y0 + (y1 - y0) * t), (int) Math.floor(z0 + (z1 - z0) * t), wood);
        }
    }

    /** A broad old oak: thick trunk, spreading branches, a leaf cluster on each, maybe a tracker jacker nest. */
    private void bigOak(int x, int y, int z, int r, boolean nest) {
        BlockState log = Blocks.OAK_LOG.defaultBlockState(), wood = Blocks.OAK_WOOD.defaultBlockState();
        BlockState leaf = leaves(Blocks.OAK_LEAVES);
        int height = 9 + r % 4;
        for (int i = 0; i < height; i++) set(x, y + i, z, log);
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) { // root flare
            if (ArenaLayout.hash(x + d[0], z + d[1], 3) % 3 != 0) set(x + d[0], y, z + d[1], wood);
        }
        int branches = 3 + r % 2;
        double start = (r % 360) * Math.PI / 180;
        for (int i = 0; i < branches; i++) {
            double angle = start + i * Math.PI * 2 / branches;
            double len = 3.5 + (r >> (i + 2)) % 2;
            double by = y + height - 4 - (i % 2);
            double ex = x + 0.5 + Math.cos(angle) * len, ez = z + 0.5 + Math.sin(angle) * len, ey = by + 2.5;
            branch(x + 0.5, by, z + 0.5, ex, ey, ez, wood);
            leafBlob(ex, ey + 1, ez, 3.0, leaf);
            if (nest && i == 0) { // a tracker jacker nest hanging under the first branch
                int nx = (int) Math.floor(ex), ny = (int) Math.floor(ey) - 1, nz = (int) Math.floor(ez);
                if (level.getBlockState(pos.set(nx, ny, nz)).isAir() || level.getBlockState(pos).is(Blocks.OAK_LEAVES)) {
                    set(nx, ny, nz, Blocks.BEE_NEST.defaultBlockState());
                }
            }
        }
        leafBlob(x + 0.5, y + height + 0.5, z + 0.5, 3.8, leaf);
    }

    /** A towering 2x2 spruce, up to about 30 blocks, with a podzol floor around it. */
    private void megaSpruce(int x, int y, int z, int r) {
        BlockState log = Blocks.SPRUCE_LOG.defaultBlockState();
        BlockState leaf = leaves(Blocks.SPRUCE_LEAVES);
        int height = 20 + r % 10;
        for (int i = 0; i < height; i++) {
            set(x, y + i, z, log);
            set(x + 1, y + i, z, log);
            set(x, y + i, z + 1, log);
            set(x + 1, y + i, z + 1, log);
        }
        for (int dy = 5; dy <= height + 2; dy++) {
            double layer = Math.min(6.5, (height + 2 - dy) * 0.3 + 1.2);
            if ((height - dy) % 3 == 0) layer *= 0.65;
            int lr = (int) Math.ceil(layer) + 1;
            for (int dx = -lr; dx <= lr + 1; dx++) {
                for (int dz = -lr; dz <= lr + 1; dz++) {
                    double ox = dx - 0.5, oz = dz - 0.5;
                    if (ox * ox + oz * oz > layer * layer) continue;
                    if (level.getBlockState(pos.set(x + dx, y + dy, z + dz)).isAir()) set(x + dx, y + dy, z + dz, leaf);
                }
            }
        }
        for (int dx = -3; dx <= 4; dx++) { // podzol and coarse dirt underneath
            for (int dz = -3; dz <= 4; dz++) {
                if (ArenaLayout.hash(x + dx, z + dz, 41) % 3 == 0) continue;
                int gy = a.height(x + dx, z + dz);
                if (level.getBlockState(pos.set(x + dx, gy, z + dz)).is(Blocks.GRASS_BLOCK)) {
                    set(x + dx, gy, z + dz, (dx + dz) % 3 == 0 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.PODZOL.defaultBlockState());
                }
            }
        }
    }

    /** A dark oak: 2x2 trunk with a wide, flat, shady canopy. */
    private void darkOak(int x, int y, int z, int r) {
        BlockState log = Blocks.DARK_OAK_LOG.defaultBlockState();
        BlockState leaf = leaves(Blocks.DARK_OAK_LEAVES);
        int height = 9 + r % 4;
        for (int i = 0; i < height; i++) {
            set(x, y + i, z, log);
            set(x + 1, y + i, z, log);
            set(x, y + i, z + 1, log);
            set(x + 1, y + i, z + 1, log);
        }
        double cx = x + 1, cz = z + 1, cy = y + height;
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    double e = (dx * dx + dz * dz) / 36.0 + (dy * dy) / 4.0;
                    if (e > 1.0) continue;
                    int bx = (int) Math.floor(cx) + dx, by = (int) cy + dy, bz = (int) Math.floor(cz) + dz;
                    if (e > 0.75 && ArenaLayout.hash(bx, by * 5 + bz, 33) % 3 == 0) continue;
                    if (level.getBlockState(pos.set(bx, by, bz)).isAir()) set(bx, by, bz, leaf);
                }
            }
        }
    }

    /** A big blossoming cherry with arching branches. */
    private void bigCherry(int x, int y, int z, int r) {
        BlockState log = Blocks.CHERRY_LOG.defaultBlockState(), wood = Blocks.CHERRY_WOOD.defaultBlockState();
        BlockState leaf = leaves(Blocks.CHERRY_LEAVES);
        int height = 6 + r % 3;
        for (int i = 0; i < height; i++) set(x, y + i, z, log);
        double start = (r % 360) * Math.PI / 180;
        for (int i = 0; i < 3; i++) {
            double angle = start + i * Math.PI * 2 / 3;
            double len = 3.5 + (r >> (i + 3)) % 2;
            double ex = x + 0.5 + Math.cos(angle) * len, ez = z + 0.5 + Math.sin(angle) * len, ey = y + height + 1.5;
            branch(x + 0.5, y + height - 2, z + 0.5, ex, ey, ez, wood);
            leafBlob(ex, ey + 0.5, ez, 3.2, leaf);
        }
        leafBlob(x + 0.5, y + height + 1.5, z + 0.5, 3.0, leaf);
    }

    /** A tall, slim birch. */
    private void tallBirch(int x, int y, int z, int r) {
        BlockState leaf = leaves(Blocks.BIRCH_LEAVES);
        int height = 10 + r % 4;
        for (int i = 0; i < height; i++) set(x, y + i, z, Blocks.BIRCH_LOG.defaultBlockState());
        leafBlob(x + 0.5, y + height - 3, z + 0.5, 2.8, leaf);
        leafBlob(x + 0.5, y + height, z + 0.5, 2.2, leaf);
    }

    /** A mossy fallen log lying on the forest floor. */
    private void fallenLog(int x, int z, int r, Block logBlock) {
        boolean alongX = r % 2 == 0;
        int length = 4 + r % 3;
        BlockState log = logBlock.defaultBlockState()
                .setValue(RotatedPillarBlock.AXIS, alongX ? Direction.Axis.X : Direction.Axis.Z);
        for (int i = 0; i < length; i++) {
            int lx = alongX ? x + i : x, lz = alongX ? z : z + i;
            if (a.isWater(lx, lz)) return;
            int gy = a.height(lx, lz) + 1;
            if (!level.getBlockState(pos.set(lx, gy, lz)).canBeReplaced()) return;
            set(lx, gy, lz, log);
            if (ArenaLayout.hash(lx, lz, 43) % 2 == 0 && level.getBlockState(pos.set(lx, gy + 1, lz)).isAir()) {
                set(lx, gy + 1, lz, Blocks.MOSS_CARPET.defaultBlockState());
            }
        }
    }

    private void doublePlant(int x, int y, int z, Block plant) {
        if (!level.getBlockState(pos.set(x, y + 1, z)).isAir()) return;
        set(x, y, z, plant.defaultBlockState());
        set(x, y + 1, z, plant.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
    }

    // ------------------------------------------------------------ the clock arena (75th)

    private void decorateClock(int x, int z, int h, int r) {
        if (!a.inWoods(x, z)) { // beach: the odd dead bush on the sand
            if (a.isBeach(x, z) && !a.isSpoke(x, z) && a.dist(x, z) > a.lakeRadiusClock() + 1 && r % 100 < 2) {
                set(x, h + 1, z, Blocks.DEAD_BUSH.defaultBlockState());
            }
            return;
        }
        // keep the lightning tree's clearing open
        if (Math.hypot(x - a.lightningTreeX(), z - a.lightningTreeZ()) < 7) {
            if (r % 100 < 30) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
            return;
        }
        int roll = r % 1000;
        if (roll < 10) {
            megaJungle(x, h + 1, z, r);
        } else if (roll < 30) {
            jungleTree(x, h + 1, z, r);
        } else if (roll < 48) {
            set(x, h + 1, z, Blocks.JUNGLE_LOG.defaultBlockState()); // bush
            leafBlob(x + 0.5, h + 2, z + 0.5, 1.7, leaves(Blocks.JUNGLE_LEAVES));
        } else if (roll < 70) {
            doublePlant(x, h + 1, z, Blocks.LARGE_FERN);
        } else if (roll < 420) {
            set(x, h + 1, z, ((r / 1000) % 3 == 0 ? Blocks.SHORT_GRASS : Blocks.FERN).defaultBlockState());
        } else if (roll < 426) {
            set(x, h + 1, z, Blocks.MELON.defaultBlockState());
        } else if (roll < 470) {
            set(x, h + 1, z, Blocks.MOSS_CARPET.defaultBlockState());
        }
    }

    /** Vines draped down the sides of a trunk. */
    private void vines(int x0, int x1, int z0, int z1, int yFrom, int yTo, int r) {
        BlockState north = Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true);
        BlockState south = Blocks.VINE.defaultBlockState().setValue(VineBlock.SOUTH, true);
        BlockState east = Blocks.VINE.defaultBlockState().setValue(VineBlock.EAST, true);
        BlockState west = Blocks.VINE.defaultBlockState().setValue(VineBlock.WEST, true);
        for (int y = yFrom; y <= yTo; y++) {
            for (int x = x0; x <= x1; x++) {
                if (ArenaLayout.hash(x, y, r + 1) % 3 == 0) placeVine(x, y, z1 + 1, north); // south face, hangs on the block to its north
                if (ArenaLayout.hash(x, y, r + 2) % 3 == 0) placeVine(x, y, z0 - 1, south);
            }
            for (int z = z0; z <= z1; z++) {
                if (ArenaLayout.hash(z, y, r + 3) % 3 == 0) placeVine(x1 + 1, y, z, west);
                if (ArenaLayout.hash(z, y, r + 4) % 3 == 0) placeVine(x0 - 1, y, z, east);
            }
        }
    }

    private void placeVine(int x, int y, int z, BlockState vine) {
        if (level.getBlockState(pos.set(x, y, z)).isAir()) set(x, y, z, vine);
    }

    /** A giant jungle tree: 2x2 trunk, branches near the top, vines down the sides. */
    private void megaJungle(int x, int y, int z, int r) {
        BlockState log = Blocks.JUNGLE_LOG.defaultBlockState(), wood = Blocks.JUNGLE_WOOD.defaultBlockState();
        BlockState leaf = leaves(Blocks.JUNGLE_LEAVES);
        int height = 18 + r % 9;
        for (int i = 0; i < height; i++) {
            set(x, y + i, z, log);
            set(x + 1, y + i, z, log);
            set(x, y + i, z + 1, log);
            set(x + 1, y + i, z + 1, log);
        }
        double start = (r % 360) * Math.PI / 180;
        for (int i = 0; i < 3; i++) {
            double angle = start + i * Math.PI * 2 / 3;
            double by = y + height - 6 + i * 2;
            double ex = x + 1 + Math.cos(angle) * 5, ez = z + 1 + Math.sin(angle) * 5, ey = by + 2;
            branch(x + 1, by, z + 1, ex, ey, ez, wood);
            leafBlob(ex, ey + 1, ez, 3.0, leaf);
        }
        leafBlob(x + 1, y + height + 1, z + 1, 4.5, leaf);
        vines(x, x + 1, z, z + 1, y + 2, y + height - 2, r);
    }

    private void jungleTree(int x, int y, int z, int r) {
        int height = 6 + r % 4;
        for (int i = 0; i < height; i++) set(x, y + i, z, Blocks.JUNGLE_LOG.defaultBlockState());
        leafBlob(x + 0.5, y + height, z + 0.5, 2.6, leaves(Blocks.JUNGLE_LEAVES));
        vines(x, x, z, z, y + 1, y + height - 2, r);
    }

    /** The lightning tree: a tall, bare, scorched tree standing alone at twelve o'clock. */
    private void lightningTree() {
        int x = a.lightningTreeX(), z = a.lightningTreeZ();
        int y = a.height(x, z) + 1;
        int height = 26;
        for (int i = 0; i < height; i++) {
            BlockState st = i > height - 5 ? Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState() : Blocks.DARK_OAK_LOG.defaultBlockState();
            set(x, y + i, z, st);
        }
        // a few bare, forked branches
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < 4; i++) {
            int[] d = dirs[i];
            int by = y + 12 + i * 3;
            branch(x + 0.5, by, z + 0.5, x + 0.5 + d[0] * 4, by + 3, z + 0.5 + d[1] * 4, Blocks.DARK_OAK_WOOD.defaultBlockState());
        }
        // scorched ground around it
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx * dx + dz * dz > 10 || ArenaLayout.hash(x + dx, z + dz, 71) % 3 == 0) continue;
                int gy = a.height(x + dx, z + dz);
                set(x + dx, gy, z + dz, Blocks.COARSE_DIRT.defaultBlockState());
                set(x + dx, gy + 1, z + dz, Blocks.AIR.defaultBlockState());
            }
        }
    }

    // ------------------------------------------------------------ stadium details

    /** Floodlight towers, flags, a VIP box, a big screen, gate arches, field markings and lamp posts. */
    private void buildStadiumDetails() {
        boolean tenth = a.isTenth();
        int cx = a.cx, cz = a.cz, b = a.baseY;
        double wallMid = (a.standsOuter() + a.wallOuter()) / 2;
        int wallTop = a.height(cx + (int) a.wallOuter() - 1, cz); // height of the outer wall

        // Floodlight towers on the outer wall (some broken in the 10th)
        for (int k = 0; k < 8; k++) {
            double angle = Math.toRadians(k * 45 + 22.5);
            int tx = cx + (int) Math.round(Math.cos(angle) * wallMid), tz = cz + (int) Math.round(Math.sin(angle) * wallMid);
            boolean broken = tenth && k % 3 == 0;
            int top = wallTop + (broken ? 5 : 15);
            for (int y = wallTop + 1; y <= top; y++) {
                set(tx, y, tz, Blocks.POLISHED_ANDESITE.defaultBlockState());
                set(tx + 1, y, tz, Blocks.POLISHED_ANDESITE.defaultBlockState());
                set(tx, y, tz + 1, Blocks.POLISHED_ANDESITE.defaultBlockState());
                set(tx + 1, y, tz + 1, Blocks.POLISHED_ANDESITE.defaultBlockState());
            }
            if (broken) {
                for (int i = 0; i < 6; i++) { // its head lies in the stands
                    int rx = tx - (int) Math.round(Math.cos(angle) * (3 + i)), rz = tz - (int) Math.round(Math.sin(angle) * (3 + i));
                    set(rx, a.height(rx, rz) + 1, rz, (i % 2 == 0 ? Blocks.IRON_BLOCK : Blocks.CRACKED_STONE_BRICKS).defaultBlockState());
                }
                continue;
            }
            for (int dx = -1; dx <= 2; dx++) {
                for (int dz = -1; dz <= 2; dz++) {
                    set(tx + dx, top + 1, tz + dz, Blocks.SEA_LANTERN.defaultBlockState());
                    set(tx + dx, top + 2, tz + dz, Blocks.IRON_BLOCK.defaultBlockState());
                }
            }
        }

        // Capitol flags along the top of the outer wall: red and gold (scorched black in the 10th)
        for (int deg = 0; deg < 360; deg += 6) {
            double angle = Math.toRadians(deg);
            int fx = cx + (int) Math.round(Math.cos(angle) * (a.wallOuter() - 1)), fz = cz + (int) Math.round(Math.sin(angle) * (a.wallOuter() - 1));
            if (a.isGate(fx, fz)) continue;
            int n = ArenaLayout.hash(fx, fz, 51);
            BlockState flag = (deg / 6) % 2 == 0 ? Blocks.RED_WOOL.defaultBlockState() : Blocks.YELLOW_WOOL.defaultBlockState();
            if (tenth && n % 2 == 0) flag = (n % 3 == 0 ? Blocks.BLACK_WOOL : Blocks.GRAY_WOOL).defaultBlockState();
            int fy = a.height(fx, fz);
            for (int i = 1; i <= 3; i++) set(fx, fy + i, fz, flag);
        }

        // The VIP box on the north stands: red frame, glass front looking down on the field
        double rMid = (a.fieldRadius() + a.standsOuter()) / 2;
        int bz0 = cz - (int) rMid - 2, bz1 = cz - (int) rMid + 2;
        int floor = a.height(cx, bz0) + 1;
        for (int x = cx - 6; x <= cx + 6; x++) {
            for (int z = bz0; z <= bz1; z++) {
                for (int y = a.height(x, z) + 1; y < floor; y++) set(x, y, z, Blocks.RED_CONCRETE.defaultBlockState());
                for (int y = floor; y <= floor + 4; y++) {
                    boolean edgeX = x == cx - 6 || x == cx + 6, back = z == bz0, front = z == bz1;
                    BlockState st;
                    if (y == floor) st = Blocks.RED_CONCRETE.defaultBlockState();
                    else if (y == floor + 4) st = Blocks.GOLD_BLOCK.defaultBlockState();
                    else if (edgeX || back) st = Blocks.RED_CONCRETE.defaultBlockState();
                    else if (front) st = (tenth && (x + y) % 3 == 0) ? Blocks.AIR.defaultBlockState() : Blocks.GLASS.defaultBlockState();
                    else st = Blocks.AIR.defaultBlockState();
                    set(x, y, z, st);
                }
            }
        }

        // A big screen on the south side, facing the field
        int sz = cz + (int) a.wallOuter() - 1;
        int screenBase = a.height(cx, sz) + 1;
        for (int x = cx - 11; x <= cx + 11; x++) {
            for (int y = screenBase; y <= screenBase + 10; y++) {
                boolean frame = x == cx - 11 || x == cx + 11 || y == screenBase || y == screenBase + 10;
                BlockState st = frame ? Blocks.GRAY_CONCRETE.defaultBlockState() : Blocks.BLACK_CONCRETE.defaultBlockState();
                if (tenth && !frame && ArenaLayout.hash(x, y, 61) % 6 == 0) st = Blocks.AIR.defaultBlockState(); // smashed
                set(x, y, sz, st);
            }
        }

        // Stone arches over the gate mouths
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            int along = (int) a.fieldRadius() + 1;
            for (int p = -3; p <= 3; p++) {
                int gx = cx + d[0] * along + d[1] * p, gz = cz + d[1] * along + d[0] * p;
                for (int y = b + 1; y <= b + 6; y++) {
                    boolean side = Math.abs(p) == 3, lintel = y >= b + 5;
                    if (side || lintel) set(gx, y, gz, (y == b + 6 && p == 0 ? Blocks.CHISELED_STONE_BRICKS : Blocks.STONE_BRICKS).defaultBlockState());
                }
            }
        }

        // Field markings (the old sports field): a white centre circle and a halfway line
        if (!tenth) {
            for (int x = cx - 13; x <= cx + 13; x++) {
                for (int z = cz - 13; z <= cz + 13; z++) {
                    double d = a.dist(x, z);
                    if ((d >= 11.5 && d <= 12.4) || (x == cx && d <= a.fieldRadius() - 2 && d > 12.4)) {
                        set(x, b, z, Blocks.WHITE_CONCRETE.defaultBlockState());
                        if (level.getBlockState(pos.set(x, b + 1, z)).is(Blocks.SHORT_GRASS)) set(x, b + 1, z, Blocks.AIR.defaultBlockState());
                    }
                }
            }
            for (int z = cz - (int) a.fieldRadius() + 2; z <= cz + (int) a.fieldRadius() - 2; z++) {
                if (Math.abs(z - cz) > 12) set(cx, b, z, Blocks.WHITE_CONCRETE.defaultBlockState());
            }
        }

        // Lamp posts on the plaza outside
        for (int deg = 0; deg < 360; deg += 15) {
            double angle = Math.toRadians(deg);
            int lx = cx + (int) Math.round(Math.cos(angle) * (a.wallOuter() + 4)), lz = cz + (int) Math.round(Math.sin(angle) * (a.wallOuter() + 4));
            if (a.dist(lx, lz) > a.radius - 2) continue;
            int gy = a.height(lx, lz);
            for (int i = 1; i <= 3; i++) set(lx, gy + i, lz, Blocks.POLISHED_ANDESITE.defaultBlockState());
            set(lx, gy + 4, lz, Blocks.LANTERN.defaultBlockState());
        }
    }

    // ------------------------------------------------------------ the cornucopia pavilion

    /**
     * The cornucopia: a round pavilion on a two-step white terrace, eight copper columns with gold
     * capitals, a copper ring beam and a golden-glass dome with gold ribs. Chests go on the floor inside.
     */
    private void buildCornucopia() {
        int cx = a.cx, cz = a.cz, b = a.baseY;
        BlockState quartz = Blocks.SMOOTH_QUARTZ.defaultBlockState();
        BlockState gold = Blocks.GOLD_BLOCK.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // Terrace (two steps) and the floor inlay, with everything above cleared
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 9.5) continue;
                int x = cx + dx, z = cz + dz;
                set(x, b + 1, z, quartz);
                int top = b + 1;
                if (d <= 7.5) {
                    boolean inlay = d <= 1.5 || (d >= 4.4 && d <= 5.2);
                    set(x, b + 2, z, inlay ? gold : quartz);
                    top = b + 2;
                }
                for (int y = top + 1; y <= b + 19; y++) set(x, y, z, air);
            }
        }

        // Eight columns
        for (int k = 0; k < 8; k++) {
            double angle = Math.PI * 2 * k / 8;
            int x = cx + (int) Math.round(Math.cos(angle) * 6);
            int z = cz + (int) Math.round(Math.sin(angle) * 6);
            for (int y = b + 3; y <= b + 8; y++) set(x, y, z, Blocks.OXIDIZED_COPPER.defaultBlockState());
            set(x, b + 9, z, gold);
        }

        // Ring beam resting on the capitals
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d >= 5.3 && d <= 7.0) set(cx + dx, b + 10, cz + dz, Blocks.OXIDIZED_CUT_COPPER.defaultBlockState());
            }
        }

        // Dome: golden glass with gold ribs every 45 degrees
        double domeR = 6.2;
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                for (int dy = 1; dy <= 7; dy++) {
                    double r = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (r < domeR - 0.9 || r > domeR + 0.5) continue;
                    double ang = (Math.toDegrees(Math.atan2(dz, dx)) + 360.0) % 45.0;
                    boolean rib = ang < 6 || ang > 39 || (dx == 0 && dz == 0);
                    set(cx + dx, b + 10 + dy, cz + dz, rib ? gold : Blocks.YELLOW_STAINED_GLASS.defaultBlockState());
                }
            }
        }

        // Finial
        set(cx, b + 17, cz, gold);
        set(cx, b + 18, cz, Blocks.END_ROD.defaultBlockState());
    }

    // ------------------------------------------------------------ the golden horn (classic)

    /**
     * A big hollow golden horn lying in the field, mouth facing east onto the centre, tail curling up
     * to the west. Its floor is open so the supplies inside sit on the grass.
     */
    private void buildHorn() {
        if (a.isClock()) buildHorn(a.baseY + 2, 8, 3.6);
        else buildHorn(a.baseY + 1, 15, 5.5);
    }

    /** @param floorY first air block above the ground; @param length horn length; @param mouth mouth radius */
    private void buildHorn(int floorY, int length, double mouth) {
        int mouthX = a.cx - 4;
        double groundY = floorY;
        BlockState gold = Blocks.GOLD_BLOCK.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int bx = mouthX - length - 1; bx <= mouthX; bx++) {
            double t = (mouthX - bx) / (double) length;
            if (t < 0 || t > 1) continue;
            double r = mouth * (1 - t) + 0.9;
            double axisY = groundY + r - 0.5 + (length * 0.47) * t * t;
            for (int by = floorY; by <= floorY + 24; by++) {
                for (int bz = a.cz - 8; bz <= a.cz + 8; bz++) {
                    double dy = by - axisY, dz = bz - a.cz;
                    double dist = Math.sqrt(dy * dy + dz * dz);
                    if (dist > r) continue;
                    if (by == floorY) {
                        set(bx, by, bz, Math.abs(dz) > r - 1.6 ? gold : air); // open floor, low side walls
                    } else if (dist >= r - 1.1) {
                        set(bx, by, bz, gold);
                    } else {
                        set(bx, by, bz, air);
                    }
                }
            }
        }
    }

    /** Replaces the cornucopia in an arena that is already built. */
    public void rebuildCornucopia() {
        if (a.isDome()) {
            buildDomeCornucopia();
            return;
        }
        if (a.isClassic() || a.isClock()) {
            for (int x = a.cx - 23; x <= a.cx - 3; x++) {
                for (int z = a.cz - 9; z <= a.cz + 9; z++) {
                    for (int y = a.baseY + 1; y <= a.baseY + 26; y++) {
                        if (level.getBlockState(pos.set(x, y, z)).is(Blocks.GOLD_BLOCK)) set(x, y, z, Blocks.AIR.defaultBlockState());
                    }
                }
            }
            buildHorn();
            return;
        }
        // Remove the old golden horn (it was made only of gold blocks, west of the centre)
        for (int x = a.cx - 23; x <= a.cx - 5; x++) {
            for (int z = a.cz - 8; z <= a.cz + 8; z++) {
                for (int y = a.baseY + 1; y <= a.baseY + 24; y++) {
                    if (level.getBlockState(pos.set(x, y, z)).is(Blocks.GOLD_BLOCK)) set(x, y, z, Blocks.AIR.defaultBlockState());
                }
            }
        }
        buildCornucopia();
    }

    // ------------------------------------------------------------ the hidden water tank

    /**
     * An underground room beneath the woods holding the arena's water tank, reached by a ladder
     * under a trapdoor hidden among the trees. A TNT fuse sits in front of the tank.
     */
    private void buildTankChamber() {
        int tx = a.tankX(), tz = a.tankZ(), fy = a.chamberFloorY();
        int half = ArenaLayout.CHAMBER_HALF, top = ArenaLayout.CHAMBER_HEIGHT;

        // The room
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                for (int dy = 0; dy <= top; dy++) {
                    boolean wall = Math.abs(dx) == half || Math.abs(dz) == half || dy == 0 || dy == top;
                    BlockState state;
                    if (!wall) state = Blocks.AIR.defaultBlockState();
                    else if (dy == top && Math.abs(dx) == 3 && Math.abs(dz) == 3) state = Blocks.SEA_LANTERN.defaultBlockState();
                    else if (dy == 0) state = ((dx + dz) & 1) == 0 ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : Blocks.DEEPSLATE_TILES.defaultBlockState();
                    else state = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
                    set(tx + dx, fy + dy, tz + dz, state);
                }
            }
        }

        // The tank: iron base and lid, glass walls, full of water
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 3.2) continue;
                for (int dy = 1; dy <= 5; dy++) {
                    BlockState state;
                    if (dy == 1 || dy == 5) state = Blocks.IRON_BLOCK.defaultBlockState();
                    else if (d > 2.2) state = Blocks.GLASS.defaultBlockState();
                    else state = Blocks.WATER.defaultBlockState();
                    set(tx + dx, fy + dy, tz + dz, state);
                }
            }
        }
        // Pipes up into the ceiling
        set(tx, fy + top, tz, Blocks.IRON_BLOCK.defaultBlockState());
        set(tx - 2, fy + top, tz, Blocks.IRON_BLOCK.defaultBlockState());

        // The fuse
        set(a.fuseX(), a.fuseY(), a.fuseZ(), Blocks.TNT.defaultBlockState());

        // Ladder shaft from the surface down into the room, in the south wall
        int hx = a.hatchX(), hz = a.hatchZ();
        int surface = a.height(hx, hz);
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH);
        for (int y = fy + 1; y < surface; y++) {
            set(hx, y, hz + 1, Blocks.STONE.defaultBlockState()); // what the ladder hangs on
            if (y > fy + top) {
                set(hx - 1, y, hz, Blocks.STONE.defaultBlockState());
                set(hx + 1, y, hz, Blocks.STONE.defaultBlockState());
                set(hx, y, hz - 1, Blocks.STONE.defaultBlockState());
            }
            set(hx, y, hz, ladder);
        }
        // A closed trapdoor flush with the grass, hidden among the trees
        set(hx, surface, hz + 1, Blocks.STONE.defaultBlockState());
        set(hx, surface, hz, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.HALF, Half.TOP));
        for (int y = surface + 1; y <= surface + 3; y++) set(hx, y, hz, Blocks.AIR.defaultBlockState());
    }

    // ------------------------------------------------------------ helpers

    // ------------------------------------------------------------ the dome arena

    private static final Block[] STRATA = {Blocks.TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA,
            Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.ORANGE_TERRACOTTA};

    private BlockState domeSolid(int x, int y, int z, int depth, int n, boolean water, int h) {
        int biome = a.biome(x, z);
        if (water) {
            if (depth == 0) return biome == ArenaLayout.SNOW ? Blocks.GRAVEL.defaultBlockState()
                    : biome == ArenaLayout.SWAMP ? Blocks.MUD.defaultBlockState()
                    : n % 3 == 0 ? Blocks.CLAY.defaultBlockState() : Blocks.SAND.defaultBlockState();
            return depth < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        if (a.isBeach(x, z) && biome != ArenaLayout.BADLANDS) return depth < 3 ? Blocks.SAND.defaultBlockState() : Blocks.SANDSTONE.defaultBlockState();
        int rise = h - a.baseY;
        switch (biome) {
            case ArenaLayout.DESERT -> {
                if (depth < 3) return n % 45 == 0 && depth == 0 ? Blocks.RED_SAND.defaultBlockState() : Blocks.SAND.defaultBlockState();
                return depth < 6 ? Blocks.SANDSTONE.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
            case ArenaLayout.BADLANDS -> {
                if (rise <= 3) return depth < 2 ? Blocks.RED_SAND.defaultBlockState() : Blocks.TERRACOTTA.defaultBlockState();
                if (depth == 0 && rise >= 15 && n % 3 == 0) return Blocks.COARSE_DIRT.defaultBlockState(); // scrubby mesa tops
                return STRATA[Math.floorMod(y, STRATA.length)].defaultBlockState();               // coloured bands in the cliffs
            }
            case ArenaLayout.SNOW -> {
                if (rise > 14 && depth == 0 && n % 4 == 0) return Blocks.PACKED_ICE.defaultBlockState();
                if (rise > 9 && depth > 0) return n % 6 == 0 ? Blocks.CALCITE.defaultBlockState() : Blocks.STONE.defaultBlockState();
                return depth == 0 ? Blocks.SNOW_BLOCK.defaultBlockState() : depth < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
            case ArenaLayout.JUNGLE -> {
                if (depth == 0) return n % 9 == 0 ? Blocks.MOSS_BLOCK.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
                return depth < 4 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
            case ArenaLayout.SWAMP -> {
                if (depth == 0) return n % 4 == 0 ? Blocks.MUD.defaultBlockState() : n % 7 == 0 ? Blocks.MOSS_BLOCK.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
                return depth < 3 ? Blocks.MUD.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
            case ArenaLayout.RUINS -> {
                if (depth == 0) {
                    int r = n % 12;
                    if (r == 0) return Blocks.GRAVEL.defaultBlockState();
                    if (r == 1) return Blocks.COBBLESTONE.defaultBlockState();
                    if (r == 2) return Blocks.MOSSY_COBBLESTONE.defaultBlockState();
                    if (r == 3) return Blocks.COARSE_DIRT.defaultBlockState();
                    return Blocks.GRASS_BLOCK.defaultBlockState();
                }
                return depth < 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
            case ArenaLayout.FOREST, ArenaLayout.CHERRY -> {
                if (depth == 0) return n % 11 == 0 && biome == ArenaLayout.FOREST ? Blocks.PODZOL.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
                return depth < 4 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
            default -> {
                return depth == 0 ? Blocks.GRASS_BLOCK.defaultBlockState() : depth < 4 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            }
        }
    }

    /** True near a landmark's pad, where nothing is planted so the building has room. */
    private boolean nearLandmark(int x, int z) {
        for (int i = 0; i < 8; i++) {
            int[] c = a.sectorPoint(i, 0.62, 0);
            if (Math.hypot(x - c[0], z - c[1]) < ArenaLayout.LANDMARK_PAD[i] + 3) return true;
        }
        return false;
    }

    private void decorateDome(int x, int z, int h, int r) {
        double d = a.dist(x, z);
        if (d > a.radius - 6 || d < a.domeCornucopiaRadius() + 2) return; // keep the cornucopia and the dome's foot clear
        int biome = a.biome(x, z);
        if (a.isWater(x, z)) {
            if ((biome == ArenaLayout.FOREST || biome == ArenaLayout.JUNGLE || biome == ArenaLayout.SWAMP || biome == ArenaLayout.CHERRY)
                    && r % 100 < (biome == ArenaLayout.SWAMP ? 22 : 8)) set(x, h, z, Blocks.LILY_PAD.defaultBlockState());
            return;
        }
        if (!level.getBlockState(pos.set(x, h + 1, z)).isAir()) return; // a tree got here first
        if (Math.abs(d - a.pedestalRadius()) < 3 || a.isBridge(x, z)) return;
        boolean bigOk = !nearLandmark(x, z) && a.domeWaterDist(x, z) > 2; // no trees on the landmark pads or shores
        int roll = r % 1000;
        switch (biome) {
            case ArenaLayout.MEADOW -> {
                if (d > a.domeCornucopiaRadius() + 4 && roll < 60) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
                else if (d > a.domeCornucopiaRadius() + 4 && roll < 80) set(x, h + 1, z, (r % 2 == 0 ? Blocks.CORNFLOWER : Blocks.OXEYE_DAISY).defaultBlockState());
            }
            case ArenaLayout.FOREST -> {
                if (bigOk && roll < 7) bigOak(x, h + 1, z, r, r % 3 == 0);
                else if (bigOk && roll < 22) tallBirch(x, h + 1, z, r);
                else if (bigOk && roll < 34) tree(x, h + 1, z, r);
                else if (bigOk && roll < 36) fallenLog(x, z, r, Blocks.OAK_LOG);
                else if (roll < 180) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
                else if (roll < 200) set(x, h + 1, z, (r % 3 == 0 ? Blocks.POPPY : r % 3 == 1 ? Blocks.DANDELION : Blocks.LILY_OF_THE_VALLEY).defaultBlockState());
                else if (roll < 215) set(x, h + 1, z, Blocks.SWEET_BERRY_BUSH.defaultBlockState());
            }
            case ArenaLayout.CHERRY -> {
                if (bigOk && roll < 14) bigCherry(x, h + 1, z, r);
                else if (roll < 260) set(x, h + 1, z, Blocks.PINK_PETALS.defaultBlockState());
                else if (roll < 300) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
                else if (roll < 310) set(x, h + 1, z, (r % 2 == 0 ? Blocks.ALLIUM : Blocks.PINK_TULIP).defaultBlockState());
            }
            case ArenaLayout.DESERT -> {
                if (a.isBeach(x, z)) { // the oasis: palms and reeds
                    if (roll < 25) jungleTree(x, h + 1, z, r);
                    else if (roll < 120 && a.domeWaterDist(x, z) < 1.2) {
                        for (int i = 1; i <= 2 + r % 2; i++) set(x, h + i, z, Blocks.SUGAR_CANE.defaultBlockState());
                    }
                    return;
                }
                if (roll < 6) { for (int i = 1; i <= 2 + r % 3; i++) set(x, h + i, z, Blocks.CACTUS.defaultBlockState()); }
                else if (roll < 22) set(x, h + 1, z, Blocks.DEAD_BUSH.defaultBlockState());
                else if (bigOk && roll < 24) {
                    for (int i = 1; i <= 2 + r % 4; i++) set(x, h + i, z, (i == 1 ? Blocks.CHISELED_SANDSTONE : Blocks.CUT_SANDSTONE).defaultBlockState());
                }
            }
            case ArenaLayout.BADLANDS -> {
                if (roll < 3) { for (int i = 1; i <= 1 + r % 3; i++) set(x, h + i, z, Blocks.CACTUS.defaultBlockState()); }
                else if (roll < 30) set(x, h + 1, z, Blocks.DEAD_BUSH.defaultBlockState());
                else if (bigOk && roll < 32 && h - a.baseY >= 15) tree(x, h + 1, z, r); // lonely trees on the mesa tops
            }
            case ArenaLayout.SNOW -> {
                int rise = h - a.baseY;
                if (bigOk && rise < 12 && roll < 20) megaSpruce(x, h + 1, z, r);
                else if (bigOk && rise < 16 && roll < 55) snowSpruce(x, h + 1, z, r);
                else if (roll < 75 && rise < 10) set(x, h + 1, z, Blocks.SWEET_BERRY_BUSH.defaultBlockState());
                if (level.getBlockState(pos.set(x, h + 1, z)).isAir() && !level.getBlockState(pos.set(x, h, z)).is(Blocks.PACKED_ICE)) {
                    set(x, h + 1, z, Blocks.SNOW.defaultBlockState());
                }
            }
            case ArenaLayout.SWAMP -> {
                if (bigOk && roll < 16) swampOak(x, h + 1, z, r);
                else if (roll < 60) set(x, h + 1, z, Blocks.BLUE_ORCHID.defaultBlockState());
                else if (roll < 200) set(x, h + 1, z, (r % 3 == 0 ? Blocks.FERN : Blocks.SHORT_GRASS).defaultBlockState());
                else if (roll < 210) set(x, h + 1, z, (r % 2 == 0 ? Blocks.BROWN_MUSHROOM : Blocks.RED_MUSHROOM).defaultBlockState());
            }
            case ArenaLayout.JUNGLE -> {
                if (bigOk && roll < 9) megaJungle(x, h + 1, z, r);
                else if (bigOk && roll < 45) jungleTree(x, h + 1, z, r);
                else if (roll < 52) { for (int i = 1; i <= 4 + r % 6; i++) set(x, h + i, z, Blocks.BAMBOO.defaultBlockState()); }
                else if (roll < 56) set(x, h + 1, z, Blocks.MELON.defaultBlockState());
                else if (roll < 330) set(x, h + 1, z, (r % 3 == 0 ? Blocks.FERN : Blocks.SHORT_GRASS).defaultBlockState());
                else if (roll < 345) leafBush(x, h + 1, z);
            }
            case ArenaLayout.RUINS -> {
                if (bigOk && roll < 6) rubble(x, h, z, r);
                else if (bigOk && roll < 9) tree(x, h + 1, z, r);
                else if (roll < 120) set(x, h + 1, z, Blocks.SHORT_GRASS.defaultBlockState());
                else if (roll < 130) set(x, h + 1, z, Blocks.COBWEB.defaultBlockState());
            }
            default -> {}
        }
    }

    /** An oak hung with leaves to the ground, for the swamp. */
    private void swampOak(int x, int y, int z, int r) {
        int height = 5 + r % 3;
        BlockState log = Blocks.OAK_LOG.defaultBlockState(), leaf = leaves(Blocks.OAK_LEAVES);
        for (int i = 0; i < height; i++) set(x, y + i, z, log);
        for (int dy = height - 2; dy <= height; dy++) {
            int rad = dy == height ? 2 : 3;
            for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) {
                if (dx * dx + dz * dz <= rad * rad + 1) placeLeaf(x + dx, y + dy, z + dz, leaf);
            }
        }
        for (int k = 0; k < 6; k++) { // drooping strands of leaves
            int dx = (r >> (k * 2)) % 7 - 3, dz = (r >> (k * 2 + 1)) % 7 - 3;
            for (int dy = 1; dy <= 2 + (r >> k) % 3; dy++) placeLeaf(x + dx, y + height - 2 - dy, z + dz, leaf);
        }
    }

    /** A pile of broken masonry in the ruins. */
    private void rubble(int x, int h, int z, int r) {
        Block[] bits = {Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE};
        int tall = 1 + r % 4;
        for (int i = 1; i <= tall; i++) set(x, h + i, z, bits[(r >> i) % bits.length].defaultBlockState());
        for (int k = 0; k < 3; k++) {
            int dx = (r >> (k + 3)) % 3 - 1, dz = (r >> (k + 5)) % 3 - 1;
            if (dx != 0 || dz != 0) set(x + dx, h + 1, z + dz, bits[(r >> k) % bits.length].defaultBlockState());
        }
    }

    /** A small snowy spruce. */
    private void snowSpruce(int x, int y, int z, int r) {
        int height = 6 + r % 4;
        BlockState log = Blocks.SPRUCE_LOG.defaultBlockState(), leaf = leaves(Blocks.SPRUCE_LEAVES);
        for (int i = 0; i < height; i++) set(x, y + i, z, log);
        for (int i = 2; i <= height; i++) {
            int rad = Math.max(0, (height - i) / 2 + (i % 2 == 0 ? 1 : 0));
            if (i == height) rad = 0;
            for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) {
                if ((dx != 0 || dz != 0) && Math.abs(dx) + Math.abs(dz) <= rad + 1) placeLeaf(x + dx, y + i, z + dz, leaf);
            }
        }
        set(x, y + height, z, leaf);
        set(x, y + height + 1, z, Blocks.SNOW.defaultBlockState());
    }

    private void leafBush(int x, int y, int z) {
        BlockState leaf = leaves(Blocks.JUNGLE_LEAVES);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (Math.abs(dx) + Math.abs(dz) < 2) placeLeaf(x + dx, y, z + dz, leaf);
        placeLeaf(x, y + 1, z, leaf);
    }

    private void placeLeaf(int x, int y, int z, BlockState leaf) {
        if (level.getBlockState(pos.set(x, y, z)).isAir()) set(x, y, z, leaf);
    }

    /** One column of the glass dome: a white ribbed frame with clear glass panels and a gold crown on top. */
    private void domeShell(int x, int z) {
        double d = a.dist(x, z);
        if (d > a.radius + 0.5) return;
        int top = a.baseY + a.domeY(Math.min(d, a.radius - 0.01));
        int low = d >= a.radius - 1.5 ? a.baseY - 3 : a.baseY + a.domeY(Math.min(a.radius - 0.01, d + 0.85));
        low = Math.min(low, top);
        double angle = (Math.toDegrees(Math.atan2(z - a.cz, x - a.cx)) + 360) % 360;
        double ribOff = Math.abs(((angle + 11.25) % 22.5) - 11.25);   // sixteen ribs
        boolean rib = Math.toRadians(ribOff) * d <= 0.55;
        for (int y = low; y <= top; y++) {
            int up = y - a.baseY;
            BlockState b;
            if (d < 4) b = d < 1.2 ? Blocks.SEA_LANTERN.defaultBlockState() : Blocks.GOLD_BLOCK.defaultBlockState(); // the crown
            else if (rib || (up > 0 && up % 12 == 0)) b = Blocks.WHITE_CONCRETE.defaultBlockState();
            else b = Blocks.GLASS.defaultBlockState();
            set(x, y, z, b);
        }
    }

    /**
     * The dome's cornucopia (an original design): a round quartz platform with a gold rim, a ring of gold pillars,
     * and a glass dome with gold ribs on top, open at the sides so tributes can run in from every direction.
     * It grows with the arena: on an 850-block map it's more than twice the size.
     */
    private void buildDomeCornucopia() {
        int cx = a.cx, cz = a.cz, b = a.baseY;
        double k = a.domeScale(), R = a.domeCornucopiaRadius();
        int reach = (int) Math.ceil(R) + 1;
        int pillarTop = b + 2 + (int) Math.round(6 * k);
        double domeR = 8.0 * k;
        int clearTo = pillarTop + (int) Math.ceil(domeR / 1.1) + 4;
        for (int x = cx - reach; x <= cx + reach; x++) {
            for (int z = cz - reach; z <= cz + reach; z++) {
                double d = Math.hypot(x - cx, z - cz);
                if (d > R) continue;
                Block floor = d > R - 1 ? Blocks.GOLD_BLOCK : (d < 2.5 ? Blocks.CHISELED_QUARTZ_BLOCK
                        : Math.floorMod(x + z, 2) == 0 ? Blocks.SMOOTH_QUARTZ : Blocks.QUARTZ_BRICKS);
                set(x, b + 1, z, floor.defaultBlockState());
                if (d > R - 1 - 3 * k && d < R - 1 && Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(z - cz, x - cx))), 30) < 4)
                    set(x, b + 1, z, Blocks.GOLD_BLOCK.defaultBlockState()); // gold spokes out to the rim
                for (int y = b + 2; y <= clearTo; y++) set(x, y, z, Blocks.AIR.defaultBlockState());
            }
        }
        int pillars = k > 1.5 ? 12 : 8;
        double pr = 7.2 * k;
        for (int i = 0; i < pillars; i++) {
            double ang = i * Math.PI * 2 / pillars + Math.PI / pillars;
            int px = (int) Math.round(cx + Math.cos(ang) * pr), pz = (int) Math.round(cz + Math.sin(ang) * pr);
            for (int y = b + 2; y <= pillarTop; y++) {
                BlockState st = (y == b + 2 || y == pillarTop ? Blocks.GOLD_BLOCK : Blocks.QUARTZ_PILLAR).defaultBlockState();
                set(px, y, pz, st);
                if (k > 1.5) { set(px + 1, y, pz, st); set(px, y, pz + 1, st); set(px + 1, y, pz + 1, st); } // thicker on big maps
            }
        }
        int base = pillarTop;
        int span = (int) Math.ceil(domeR) + 1;
        for (int x = cx - span; x <= cx + span; x++) {
            for (int z = cz - span; z <= cz + span; z++) {
                for (int y = base; y <= base + (int) Math.ceil(domeR / 1.1) + 1; y++) {
                    double dx = x - cx, dz = z - cz, dy = (y - base) * 1.1;
                    double dist = Math.sqrt(dx * dx + dz * dz + dy * dy);
                    if (dist > domeR || dist < domeR - 1.1) continue;
                    double ang = (Math.toDegrees(Math.atan2(dz, dx)) + 360) % 360;
                    double off = Math.abs(((ang + 22.5) % 45) - 22.5);
                    boolean rib = Math.toRadians(off) * Math.hypot(dx, dz) <= 0.6 || y == base;
                    set(x, y, z, (rib ? Blocks.GOLD_BLOCK : Blocks.LIGHT_BLUE_STAINED_GLASS).defaultBlockState());
                }
            }
        }
        int top = base + (int) Math.floor(domeR / 1.1);
        set(cx, top + 1, cz, Blocks.GOLD_BLOCK.defaultBlockState());
        set(cx, top + 2, cz, Blocks.END_ROD.defaultBlockState());
        set(cx, top - 1, cz, Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
    }

    // ------------------------------------------------------------ the dome's landmarks, bridges, bunkers and traps

    private java.util.List<Runnable> domeJobs() {
        java.util.List<Runnable> list = new java.util.ArrayList<>();
        list.add(this::buildDomeCornucopia);
        list.add(this::gallery);
        for (int i = 0; i < 8; i++) {
            int idx = i;
            list.add(() -> bridge(idx));
            list.add(() -> landmark(idx));
            list.add(() -> bunker(idx));
        }
        list.add(this::traps);
        return list;
    }

    private BlockState st(Block b) { return b.defaultBlockState(); }

    private void fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++)
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) set(x, y, z, state);
    }

    private BlockState ladder(net.minecraft.core.Direction facing) {
        return Blocks.LADDER.defaultBlockState().setValue(net.minecraft.world.level.block.LadderBlock.FACING, facing);
    }

    /** A ring-shaped viewing gallery hanging under the dome's crown, for spectators (/hg watch). */
    private void gallery() {
        int y = a.galleryY();
        for (int x = a.cx - 17; x <= a.cx + 17; x++) {
            for (int z = a.cz - 17; z <= a.cz + 17; z++) {
                double d = Math.hypot(x - a.cx, z - a.cz);
                if (d < 9.5 || d > 16.5) continue;
                set(x, y, z, st(d > 15.5 || d < 10.5 ? Blocks.GOLD_BLOCK : Blocks.LIGHT_GRAY_STAINED_GLASS));
                if (d > 15.5 || d < 10.5) set(x, y + 1, z, st(Blocks.GLASS)); // a glass rail
            }
        }
        for (int i = 0; i < 8; i++) { // chains up to the crown
            double ang = i * Math.PI / 4;
            int x = (int) Math.round(a.cx + Math.cos(ang) * 13), z = (int) Math.round(a.cz + Math.sin(ang) * 13);
            int top = a.baseY + a.domeY(13) - 1;
            for (int yy = y + 1; yy <= top; yy++) set(x, yy, z, st(Blocks.IRON_CHAIN));
            set(x, y + 1, z, Blocks.LANTERN.defaultBlockState());
        }
    }

    /** A wooden bridge across the river in an area, with rails and lanterns. */
    private void bridge(int i) {
        double ang = Math.toRadians(i * 45);
        double sx = Math.sin(ang), sz = -Math.cos(ang), px = Math.cos(ang), pz = Math.sin(ang); // along, and across
        double from = a.riverRadius() - a.riverWidth() - a.radius * 0.05, to = a.riverRadius() + a.riverWidth() + a.radius * 0.05;
        int deck = a.baseY;
        for (double t = from; t <= to; t += 0.5) {
            for (int w = -3; w <= 3; w++) {
                int x = (int) Math.round(a.cx + sx * t + px * w), z = (int) Math.round(a.cz + sz * t + pz * w);
                boolean overWater = a.isWater(x, z);
                boolean nearWater = overWater || a.domeWaterDist(x, z) < 2;
                if (!nearWater) continue;
                if (Math.abs(w) == 3) {
                    set(x, deck, z, st(Blocks.SPRUCE_LOG));
                    set(x, deck + 1, z, st(Blocks.SPRUCE_FENCE));
                    if (Math.floorMod((int) Math.round(t), 7) == 0) set(x, deck + 2, z, Blocks.LANTERN.defaultBlockState());
                } else {
                    set(x, deck, z, st(Blocks.SPRUCE_PLANKS));
                    for (int y = deck + 1; y <= deck + 3; y++) set(x, y, z, st(Blocks.AIR));
                }
                if (overWater && Math.abs(w) == 3 && Math.floorMod((int) Math.round(t), 6) == 0) { // posts down to the riverbed
                    for (int y = deck - 1; y >= deck - 6; y--) {
                        if (!level.getBlockState(pos.set(x, y, z)).getFluidState().isEmpty() || level.getBlockState(pos).isAir()) set(x, y, z, st(Blocks.SPRUCE_LOG));
                        else break;
                    }
                }
            }
        }
    }

    private void landmark(int i) {
        int[] c = a.sectorPoint(i, 0.62, 0);
        int G = a.baseY + a.landmarkBase(i) + 1; // first block above the flat pad
        int x = c[0], z = c[1];
        // clear the pad of anything that grew there and make the ground solid
        int pad = ArenaLayout.LANDMARK_PAD[i];
        for (int dx = -pad; dx <= pad; dx++) for (int dz = -pad; dz <= pad; dz++) {
            if (dx * dx + dz * dz > pad * pad) continue;
            for (int y = G; y <= G + 30; y++) {
                if (level.getBlockState(pos.set(x + dx, y, z + dz)).is(BlockTags.LEAVES) || level.getBlockState(pos).is(BlockTags.LOGS)
                        || !level.getBlockState(pos).blocksMotion()) set(x + dx, y, z + dz, st(Blocks.AIR));
            }
        }
        switch (ArenaLayout.SECTORS[i]) {
            case ArenaLayout.FOREST -> watchtower(x, G, z);
            case ArenaLayout.CHERRY -> pavilion(x, G, z);
            case ArenaLayout.DESERT -> pyramid(x, G, z);
            case ArenaLayout.BADLANDS -> canyonFort(x, G, z);
            case ArenaLayout.SNOW -> iceFortress(x, G, z);
            case ArenaLayout.SWAMP -> stiltHut(x, G, z);
            case ArenaLayout.JUNGLE -> jungleTemple(x, G, z);
            case ArenaLayout.RUINS -> ruinedCastle(x, G, z);
            default -> {}
        }
    }

    /** Forest: a tall timber watchtower with a lookout platform (loot at the bottom and at the top). */
    private void watchtower(int x, int G, int z) {
        for (int[] k : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) fill(x + k[0], G, z + k[1], x + k[0], G + 25, z + k[1], st(Blocks.SPRUCE_LOG));
        for (int lvl : new int[]{G + 7, G + 14}) { // cross beams
            fill(x - 3, lvl, z - 3, x + 3, lvl, z - 3, st(Blocks.SPRUCE_PLANKS)); fill(x - 3, lvl, z + 3, x + 3, lvl, z + 3, st(Blocks.SPRUCE_PLANKS));
            fill(x - 3, lvl, z - 3, x - 3, lvl, z + 3, st(Blocks.SPRUCE_PLANKS)); fill(x + 3, lvl, z - 3, x + 3, lvl, z + 3, st(Blocks.SPRUCE_PLANKS));
        }
        fill(x - 3, G + 21, z - 3, x + 3, G + 21, z + 3, st(Blocks.SPRUCE_PLANKS)); // lookout floor
        for (int d = -3; d <= 3; d++) {
            for (int[] e : new int[][]{{d, -3}, {d, 3}, {-3, d}, {3, d}}) if (Math.abs(e[0]) != 3 || Math.abs(e[1]) != 3) set(x + e[0], G + 22, z + e[1], st(Blocks.SPRUCE_FENCE));
        }
        fill(x - 4, G + 26, z - 4, x + 4, G + 26, z + 4, st(Blocks.DARK_OAK_PLANKS)); // roof
        fill(x - 2, G + 27, z - 2, x + 2, G + 27, z + 2, st(Blocks.DARK_OAK_PLANKS));
        // a ladder up the middle, against a log column
        fill(x, G, z + 3, x, G + 21, z + 3, st(Blocks.SPRUCE_LOG));
        for (int y = G; y <= G + 21; y++) set(x, y, z + 2, ladder(net.minecraft.core.Direction.NORTH));
        set(x, G + 24, z, Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
        set(x, G + 25, z, st(Blocks.SPRUCE_PLANKS));
    }

    /** Cherry grove: a raised stone pavilion with tiered roofs. */
    private void pavilion(int x, int G, int z) {
        fill(x - 7, G, z - 7, x + 7, G, z + 7, st(Blocks.STONE_BRICKS));
        fill(x - 6, G + 1, z - 6, x + 6, G + 1, z + 6, st(Blocks.POLISHED_ANDESITE));
        for (int[] k : new int[][]{{-5, -5}, {5, -5}, {-5, 5}, {5, 5}, {0, -5}, {0, 5}, {-5, 0}, {5, 0}})
            fill(x + k[0], G + 2, z + k[1], x + k[0], G + 6, z + k[1], st(Blocks.CHERRY_LOG));
        int[][] tiers = {{7, 7}, {5, 9}, {3, 11}, {1, 13}};
        for (int[] t : tiers) fill(x - t[0], G + t[1], z - t[0], x + t[0], G + t[1], z + t[0], st(t[0] == 7 ? Blocks.CHERRY_PLANKS : t[0] == 1 ? Blocks.GOLD_BLOCK : Blocks.CHERRY_PLANKS));
        for (int[] t : new int[][]{{6, 8}, {4, 10}, {2, 12}}) fill(x - t[0], G + t[1], z - t[0], x + t[0], G + t[1], z + t[0], st(Blocks.DARK_OAK_PLANKS));
        for (int y = G + 2; y <= G + 6; y++) for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) set(x + dx, y, z + dz, st(Blocks.AIR));
        set(x, G + 6, z, Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
        for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++) {
            if (Math.abs(dx) == 8 || Math.abs(dz) == 8) if (ArenaLayout.hash(x + dx, z + dz, 3) % 2 == 0) set(x + dx, G, z + dz, st(Blocks.PINK_PETALS));
        }
    }

    /** Desert: a sandstone pyramid with a tunnel into a treasure chamber. */
    private void pyramid(int x, int G, int z) {
        int half = 15;
        for (int k = 0; k <= half; k++) {
            int h = half - k;
            Block b = k % 4 == 3 ? Blocks.SMOOTH_SANDSTONE : k == half ? Blocks.GOLD_BLOCK : Blocks.SANDSTONE;
            fill(x - h, G + k, z - h, x + h, G + k, z + h, st(b));
        }
        fill(x - 4, G, z - 4, x + 4, G + 4, z + 4, st(Blocks.AIR));                 // the chamber
        fill(x - 4, G - 1, z - 4, x + 4, G - 1, z + 4, st(Blocks.CHISELED_SANDSTONE));
        fill(x - 1, G, z + 5, x + 1, G + 2, z + half + 1, st(Blocks.AIR));          // tunnel in from the south
        for (int[] k : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}})
            set(x + k[0], G + 4, z + k[1], Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
        fill(x - 2, G + 3, z + half - 1, x + 2, G + 3, z + half, st(Blocks.CHISELED_SANDSTONE)); // a carved lintel
    }

    /** Badlands: a terracotta fort with corner towers. */
    private void canyonFort(int x, int G, int z) {
        BlockState wall = st(Blocks.ORANGE_TERRACOTTA), trim = st(Blocks.RED_TERRACOTTA);
        for (int d = -8; d <= 8; d++) {
            for (int[] e : new int[][]{{d, -8}, {d, 8}, {-8, d}, {8, d}}) {
                for (int y = G; y <= G + 5; y++) set(x + e[0], y, z + e[1], y == G + 5 ? trim : wall);
                if (Math.floorMod(d, 2) == 0) set(x + e[0], G + 6, z + e[1], trim);
            }
        }
        for (int[] e : new int[][]{{0, -8}, {0, 8}, {-8, 0}, {8, 0}}) // gates
            for (int w = -1; w <= 1; w++) for (int y = G; y <= G + 3; y++)
                set(x + e[0] + (e[0] == 0 ? w : 0), y, z + e[1] + (e[1] == 0 ? w : 0), st(Blocks.AIR));
        for (int[] k : new int[][]{{-8, -8}, {8, -8}, {-8, 8}, {8, 8}}) {
            fill(x + k[0] - 1, G, z + k[1] - 1, x + k[0] + 1, G + 6, z + k[1] + 1, st(Blocks.TERRACOTTA));
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0) set(x + k[0] + dx, G + 7, z + k[1] + dz, trim);
        }
        set(x + 8, G + 7, z + 8, st(Blocks.AIR)); // the tower chest's spot
        set(x + 8, G + 7, z + 7, st(Blocks.AIR));
        set(x + 7, G + 7, z + 8, st(Blocks.AIR)); // step off the ladder onto the tower
        for (int y = G; y <= G + 7; y++) set(x + 6, y, z + 8, ladder(net.minecraft.core.Direction.WEST));
        fill(x - 2, G + 4, z - 2, x + 2, G + 4, z + 2, st(Blocks.DARK_OAK_PLANKS)); // shade over the middle
        for (int[] k : new int[][]{{-2, -2}, {2, -2}, {-2, 2}, {2, 2}}) fill(x + k[0], G, z + k[1], x + k[0], G + 3, z + k[1], st(Blocks.DARK_OAK_FENCE));
    }

    /** Snowy mountains: an ice fortress with snow-capped towers. */
    private void iceFortress(int x, int G, int z) {
        for (int d = -9; d <= 9; d++) {
            for (int[] e : new int[][]{{d, -9}, {d, 9}, {-9, d}, {9, d}}) {
                for (int y = G; y <= G + 7; y++) set(x + e[0], y, z + e[1], st(y == G + 3 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE));
                if (Math.floorMod(d, 2) == 0) set(x + e[0], G + 8, z + e[1], st(Blocks.SNOW_BLOCK));
            }
        }
        for (int[] e : new int[][]{{0, -9}, {0, 9}, {-9, 0}, {9, 0}})
            for (int w = -1; w <= 1; w++) for (int y = G; y <= G + 4; y++)
                set(x + e[0] + (e[0] == 0 ? w : 0), y, z + e[1] + (e[1] == 0 ? w : 0), st(Blocks.AIR));
        for (int[] k : new int[][]{{-9, -9}, {9, -9}, {-9, 9}, {9, 9}}) {
            fill(x + k[0] - 1, G, z + k[1] - 1, x + k[0] + 1, G + 8, z + k[1] + 1, st(Blocks.PACKED_ICE));
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0) set(x + k[0] + dx, G + 9, z + k[1] + dz, st(Blocks.SNOW_BLOCK));
            fill(x + k[0], G + 10, z + k[1], x + k[0], G + 12, z + k[1], st(Blocks.BLUE_ICE));
        }
        set(x - 9, G + 9, z - 9, st(Blocks.AIR)); // the tower chest's spot
        set(x - 9, G + 10, z - 9, st(Blocks.AIR));
        set(x - 9, G + 11, z - 9, st(Blocks.AIR));
        set(x - 8, G + 9, z - 9, st(Blocks.AIR)); // step off the ladder onto the tower
        for (int y = G; y <= G + 9; y++) set(x - 7, y, z - 9, ladder(net.minecraft.core.Direction.EAST));
        for (int[] k : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) fill(x + k[0], G, z + k[1], x + k[0], G + 4, z + k[1], st(Blocks.PACKED_ICE));
        set(x, G + 5, z, st(Blocks.SEA_LANTERN));
    }

    /** Swamp: a hut on stilts with a ladder. */
    private void stiltHut(int x, int G, int z) {
        for (int[] k : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) fill(x + k[0], G - 2, z + k[1], x + k[0], G + 6, z + k[1], st(Blocks.OAK_LOG));
        fill(x - 3, G + 3, z - 3, x + 3, G + 3, z + 3, st(Blocks.SPRUCE_PLANKS));
        for (int d = -3; d <= 3; d++) for (int[] e : new int[][]{{d, -3}, {d, 3}, {-3, d}, {3, d}}) {
            for (int y = G + 4; y <= G + 6; y++) {
                boolean window = y == G + 5 && Math.abs(d) == 1;
                if (Math.abs(e[0]) == 3 && Math.abs(e[1]) == 3) continue;
                set(x + e[0], y, z + e[1], st(window ? Blocks.AIR : Blocks.SPRUCE_PLANKS));
            }
        }
        fill(x - 4, G + 7, z - 4, x + 4, G + 7, z + 4, st(Blocks.DARK_OAK_PLANKS));
        fill(x - 2, G + 8, z - 2, x + 2, G + 8, z + 2, st(Blocks.DARK_OAK_PLANKS));
        set(x, G + 4, z - 3, st(Blocks.AIR)); set(x, G + 5, z - 3, st(Blocks.AIR)); // door
        fill(x, G, z - 3, x, G + 2, z - 3, st(Blocks.OAK_LOG));
        for (int y = G; y <= G + 3; y++) set(x, y, z - 4, ladder(net.minecraft.core.Direction.NORTH));
        set(x, G + 6, z, Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
        set(x - 2, G + 4, z + 2, st(Blocks.CAULDRON));
    }

    /** Jungle: a stepped mossy temple with a shrine on top. */
    private void jungleTemple(int x, int G, int z) {
        Block[] stone = {Blocks.MOSSY_STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_COBBLESTONE};
        for (int k = 0; k < 6; k++) {
            int h = 13 - 2 * k;
            for (int y = G + 2 * k; y <= G + 2 * k + 1; y++)
                for (int dx = -h; dx <= h; dx++) for (int dz = -h; dz <= h; dz++)
                    set(x + dx, y, z + dz, st(stone[ArenaLayout.hash(x + dx, z + dz + y, 9) % stone.length]));
        }
        fill(x - 3, G + 12, z - 3, x + 3, G + 12, z + 3, st(Blocks.CHISELED_STONE_BRICKS)); // shrine floor
        for (int[] k : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) fill(x + k[0], G + 13, z + k[1], x + k[0], G + 16, z + k[1], st(Blocks.MOSSY_STONE_BRICKS));
        fill(x - 3, G + 17, z - 3, x + 3, G + 17, z + 3, st(Blocks.MOSSY_STONE_BRICKS));
        fill(x - 1, G + 18, z - 1, x + 1, G + 18, z + 1, st(Blocks.GOLD_BLOCK));
        // a staircase up the south face
        for (int y = G; y <= G + 12; y++) fill(x - 1, y, z + 13 - (y - G), x + 1, y, z + 13 - (y - G), st(Blocks.STONE_BRICKS));
        set(x, G + 16, z, Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
    }

    /** Ruins: a broken castle with crumbling walls, towers and a keep. */
    private void ruinedCastle(int x, int G, int z) {
        Block[] stone = {Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.COBBLESTONE};
        for (int d = -14; d <= 14; d++) for (int[] e : new int[][]{{d, -14}, {d, 14}, {-14, d}, {14, d}}) {
            int r = ArenaLayout.hash(x + e[0], z + e[1], 41);
            if (r % 6 == 0) continue; // gaps
            int tall = 2 + r % 7;
            for (int y = G; y < G + tall; y++) set(x + e[0], y, z + e[1], st(stone[(r >> (y - G)) % stone.length]));
        }
        for (int[] k : new int[][]{{-14, -14}, {14, -14}, {-14, 14}, {14, 14}}) {
            int tall = 6 + ArenaLayout.hash(x + k[0], z + k[1], 5) % 8;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if (dx * dx + dz * dz > 5) continue;
                boolean rim = dx * dx + dz * dz >= 3;
                for (int y = G; y < G + tall; y++) if (rim) set(x + k[0] + dx, y, z + k[1] + dz, st(stone[(dx + dz + y) & 3]));
            }
        }
        // the keep
        for (int d = -4; d <= 4; d++) for (int[] e : new int[][]{{d, -4}, {d, 4}, {-4, d}, {4, d}}) {
            int tall = 8 + ArenaLayout.hash(x + e[0], z + e[1], 77) % 4;
            for (int y = G; y < G + tall; y++) set(x + e[0], y, z + e[1], st(stone[(e[0] + e[1] + y) & 3]));
        }
        fill(x, G, z + 4, x, G + 2, z + 4, st(Blocks.AIR)); // doorway
        fill(x - 1, G, z + 4, x + 1, G + 1, z + 4, st(Blocks.AIR));
        set(x + 2, G, z + 2, Blocks.LANTERN.defaultBlockState());
        fill(x - 3, G + 4, z - 3, x + 3, G + 4, z - 3, st(Blocks.OAK_PLANKS)); // a broken upper floor
    }

    /** A hidden underground bunker: a hatch, a ladder down, and a lit stone room with two chests. */
    private void bunker(int i) {
        int[] bk = a.sectorPoint(i, 0.88, 14);
        int x = bk[0], z = bk[1], F = a.bunkerFloor(i);
        fill(x - 5, F, z - 5, x + 5, F + 5, z + 5, st(Blocks.STONE_BRICKS));
        fill(x - 4, F + 1, z - 4, x + 4, F + 4, z + 4, st(Blocks.AIR));
        fill(x - 4, F, z - 4, x + 4, F, z + 4, st(Blocks.POLISHED_ANDESITE));
        for (int[] k : new int[][]{{-3, 0}, {3, 0}, {0, -3}})
            set(x + k[0], F + 4, z + k[1], Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
        set(x - 4, F + 1, z + 3, st(Blocks.BARREL));
        set(x + 4, F + 1, z + 3, st(Blocks.CRAFTING_TABLE));
        // the shaft up to the surface
        int top = a.height(x, z + 4);
        for (int y = F + 5; y <= top; y++) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = 3; dz <= 5; dz++) if (dx != 0 || dz != 4) set(x + dx, y, z + dz, st(Blocks.STONE_BRICKS));
            set(x, y, z + 4, st(Blocks.AIR));
        }
        for (int y = F + 1; y < top; y++) set(x, y, z + 4, ladder(net.minecraft.core.Direction.NORTH));
        set(x, F + 1, z + 5, st(Blocks.STONE_BRICKS));
        set(x, top, z + 4, st(Blocks.SPRUCE_TRAPDOOR)); // the hatch
        set(x + 1, top + 1, z + 4, st(Blocks.MOSSY_COBBLESTONE));
    }

    /** Hidden pressure-plate traps round the landmarks and along the paths. */
    private void traps() {
        for (int[] t : a.domeTrapSpots()) {
            BlockState here = level.getBlockState(pos.set(t[0], t[1], t[2]));
            if (here.isAir() || here.canBeReplaced()) set(t[0], t[1], t[2], st(Blocks.STONE_PRESSURE_PLATE));
        }
    }

    private static BlockState leaves(Block block) {
        return block.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
    }

    private void set(int x, int y, int z, BlockState state) {
        pos.set(x, y, z);
        if (level.getBlockState(pos) != state) level.setBlock(pos, state, FLAGS);
    }
}
