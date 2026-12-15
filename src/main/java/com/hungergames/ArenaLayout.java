package com.hungergames;

/**
 * The shape of a built arena, as pure maths so the builder, the hazards and the match all agree.
 *
 * "paradise" (the 50th Games, the new film):
 *   north (-Z): a snow-capped mountain that is really a volcano, with a lava crater
 *   east  (+X): colourful woods (cherry, birch, azalea), with the hidden water tank underneath
 *   centre:     a flat plaza in a flower meadow with the pavilion cornucopia
 *   south:      a winding stream and a few pools (all poisoned)
 *   edge:       a ring of flowering hedge, then jagged rocks, then a sheer drop to the force field
 *
 * "first" (the 1st Games) and "tenth" (the 10th Games): the old Capitol Arena stadium.
 *   centre:     a bare dirt field with the supplies piled in the middle, nowhere to hide
 *   around it:  a low barrier wall, then tiers of concrete stands, then a tall outer wall
 *   gates:      four tunnels through the stands, locked with iron bars at the far end
 *   "tenth" only: bombed. Craters, collapsed stands and rubble, and a network of tunnels
 *               under the field that the craters break into
 *
 * "clock" (the 75th Games, the third Quarter Quell):
 *   centre:     a small sand island with a golden horn, in a round saltwater lake
 *   spokes:     twelve sand paths run from the island to the shore, like the hands of a clock
 *   all round:  a beach, then thick jungle (giant jungle trees, vines, ferns) rising to the edge
 *   north:      the lightning tree, at twelve o'clock
 *   the arena is a clock: every hour a different horror strikes one wedge of it
 *
 * "classic" (the 74th Games, the first film):
 *   centre:     a wide open grass field with a big golden horn cornucopia, mouth facing east
 *   all round:  dense rolling forest of oak, birch and spruce right up to the force field
 *   north-east: a lake with a sandy shore, feeding a stream that runs south
 *   south-west: a small pond
 *
 * "dome" (an original arena):
 *   the whole arena sits under a giant glass dome
 *   centre:     a flat meadow with a glass-and-gold cornucopia on a quartz platform
 *   north:      forest (big oaks, birch, a pond)      east: desert (dunes, cactus, an oasis)
 *   south:      snow (spruce, a frozen lake, a peak)  west: jungle (giant trees, a lake)
 *   every so often a storm sweeps one of the biomes: sandstorm, blizzard, monkeys or wolves
 */
public final class ArenaLayout {
    public static final String PARADISE = "paradise";
    public static final String CLASSIC = "classic";
    public static final String FIRST = "first";
    public static final String TENTH = "tenth";
    public static final String CLOCK = "clock";
    public static final String DOME = "dome";
    public static final int FOREST = 0, DESERT = 1, SNOW = 2, JUNGLE = 3, MEADOW = -1;

    public final int cx, cz, baseY, radius;
    public final String style;

    public ArenaLayout(int cx, int cz, int baseY, int radius, String style) {
        this.cx = cx;
        this.cz = cz;
        this.baseY = baseY;
        this.radius = radius;
        if (CLASSIC.equals(style) || FIRST.equals(style) || TENTH.equals(style) || CLOCK.equals(style) || DOME.equals(style)) this.style = style;
        else this.style = PARADISE;
    }

    public static ArenaLayout fromConfig(HGConfig c) {
        return c.activeLayout();
    }

    public boolean isParadise() { return PARADISE.equals(style); }
    public boolean isClassic() { return CLASSIC.equals(style); }
    public boolean isStadium() { return FIRST.equals(style) || TENTH.equals(style); }
    public boolean isTenth() { return TENTH.equals(style); }
    public boolean isClock() { return CLOCK.equals(style); }
    public boolean isDome() { return DOME.equals(style); }

    /** Where tributes start, clear of the cornucopia. */
    public int pedestalRadius() {
        if (isClock()) return (int) Math.round((islandRadius() + lakeRadiusClock()) / 2); // plates in the water
        return isClassic() ? 22 : 16;
    }

    /** Floor level (first air block) inside/around the cornucopia, where its chests go. */
    public int cornucopiaFloorY() {
        if (isDome()) return baseY + 2; // on the quartz platform
        if (isParadise() || isClock()) return baseY + (isClock() ? 2 : 3);
        return baseY + 1;
    }

    /** Readable name for chat. */
    public String displayName() {
        return switch (style) {
            case FIRST -> "the 1st Games";
            case TENTH -> "the 10th Games";
            case CLASSIC -> "the 74th Games";
            case CLOCK -> "the 75th Games";
            case DOME -> "the Dome";
            default -> "the 50th Games";
        };
    }

    // --- the clock (75th)

    public double islandRadius() { return Math.max(10, radius * 0.09); }
    public double lakeRadiusClock() { return radius * 0.34; }
    public double beachOuter() { return lakeRadiusClock() + 6; }

    /** Clockwise angle from north, 0-360. */
    private double clockAngle(double x, double z) {
        return (Math.toDegrees(Math.atan2(x - cx, -(z - cz))) + 360.0) % 360.0;
    }

    /** Which hour's wedge a point is in: 1-12 (12 is north). */
    public int hourAt(double x, double z) {
        int h = (int) Math.round(clockAngle(x, z) / 30.0) % 12;
        return h == 0 ? 12 : h;
    }

    public boolean isSpoke(int x, int z) {
        if (!isClock()) return false;
        double d = dist(x, z);
        if (d < islandRadius() - 1 || d > lakeRadiusClock() + 1) return false;
        double a = clockAngle(x, z);
        double off = Math.abs((a % 30) - 15); // degrees from the nearest spoke (spokes sit between the hours)
        return Math.toRadians(off) * d <= 1.3;
    }

    /** The lightning tree, at twelve o'clock. */
    public int lightningTreeX() { return cx; }
    public int lightningTreeZ() { return cz - (int) Math.round(beachOuter() + 12); }

    private int clockHeight(int x, int z) {
        double d = dist(x, z);
        if (d <= islandRadius() || d <= lakeRadiusClock()) return baseY + 1;                 // island, spokes (and the lake's land level)
        if (d <= beachOuter()) return baseY + 1 + (int) Math.round((d - lakeRadiusClock()) / 4.0); // beach rising gently
        double t = (d - beachOuter()) / Math.max(1, radius - beachOuter());
        double hills = 2.0 * Math.sin(x * 0.06 + 2) * Math.cos(z * 0.05) + 1.2 * Math.sin((x + z) * 0.09);
        return (int) Math.round(baseY + 3 + t * 16 + hills * Math.min(1, t * 3));          // jungle slopes up to the rim
    }

    // --- the stadium (first / tenth)

    public double fieldRadius() { return radius * 0.5; }
    public double standsOuter() { return radius * 0.85; }
    public double wallOuter() { return radius * 0.88; }
    private int standsTopRise() { return 2 + (int) ((standsOuter() - fieldRadius() - 2) / 1.5); }

    /** The four gate passages through the stands (north, south, east, west). */
    public boolean isGate(int x, int z) {
        if (!isStadium()) return false;
        int dx = x - cx, dz = z - cz;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            double along = dx * d[0] + dz * d[1];
            double perp = Math.abs(dx * d[1] - dz * d[0]);
            if (perp <= 2 && along > fieldRadius() - 1 && along <= wallOuter()) return true;
        }
        return false;
    }

    /** The locked iron gates at the outer end of each passage. */
    public boolean isGateBars(int x, int z) {
        return isGate(x, z) && dist(x, z) >= wallOuter() - 1.5;
    }

    /** Stands that the bombing brought down (two sectors). */
    public boolean isCollapsed(int x, int z) {
        if (!isTenth()) return false;
        double d = dist(x, z);
        if (d <= fieldRadius() + 2 || d > wallOuter()) return false;
        double angle = (Math.toDegrees(Math.atan2(z - cz, x - cx)) + 360.0) % 360.0;
        return Math.abs(angle - 45) < 13 || Math.abs(angle - 225) < 10;
    }

    /** Bomb craters in the 10th arena: {angle, radius as a fraction of the arena (or ring), size}. */
    private static final double[][] CRATERS = {
            {20, -1, 5}, {110, -1, 5}, {200, -1, 5}, {290, -1, 5},   // on the tunnel ring: they break into it
            {65, 0.24, 4}, {160, 0.42, 4}, {250, 0.22, 3.5}, {335, 0.40, 4.5},
            {45, 0.70, 6}, {225, 0.66, 5}, {140, 0.75, 5.5}
    };

    public double craterDepth(int x, int z) {
        if (!isTenth()) return 0;
        double deepest = 0;
        for (double[] c : CRATERS) {
            double r = c[1] < 0 ? tunnelRing() : Math.max(24, c[1] * radius);
            double a = Math.toRadians(c[0]);
            double px = cx + Math.cos(a) * r, pz = cz + Math.sin(a) * r;
            double dc = Math.hypot(x - px, z - pz);
            if (dc < c[2]) deepest = Math.max(deepest, (c[2] - dc) * 1.25);
        }
        return deepest;
    }

    // --- tunnels under the 10th arena

    public int tunnelFloorY() { return baseY - 7; }
    public double tunnelRing() { return Math.max(20, radius * 0.3); }

    /** Distance to the nearest tunnel centre line (a ring plus eight spokes). */
    private double tunnelDist(int x, int z) {
        double dx = x - cx, dz = z - cz;
        double d = Math.hypot(dx, dz);
        double best = Math.abs(d - tunnelRing());
        double start = Math.max(8, radius * 0.08), end = radius * 0.8;
        for (int k = 0; k < 8; k++) {
            double a = Math.toRadians(k * 45);
            double ux = Math.cos(a), uz = Math.sin(a);
            double along = dx * ux + dz * uz;
            if (along < start || along > end) continue;
            best = Math.min(best, Math.abs(dx * uz - dz * ux));
        }
        return best;
    }

    public boolean isTunnel(int x, int z) {
        return isTenth() && tunnelDist(x, z) <= 1.5;
    }

    public boolean isTunnelWall(int x, int z) {
        if (!isTenth()) return false;
        double t = tunnelDist(x, z);
        if (t > 1.5 && t <= 2.6) return true;
        // caps at the ends of the spokes
        double dx = x - cx, dz = z - cz;
        double start = Math.max(8, radius * 0.08), end = radius * 0.8;
        for (int k = 0; k < 8; k++) {
            double a = Math.toRadians(k * 45);
            double ux = Math.cos(a), uz = Math.sin(a);
            double along = dx * ux + dz * uz, perp = Math.abs(dx * uz - dz * ux);
            if (perp <= 2.6 && ((along >= start - 1.5 && along < start) || (along > end && along <= end + 1.5))) return true;
        }
        return false;
    }

    /** Chest spots inside the tunnels (on the ring, between the spokes). */
    public java.util.List<int[]> tunnelChestSpots() {
        java.util.List<int[]> spots = new java.util.ArrayList<>();
        if (!isTenth()) return spots;
        for (int k = 0; k < 8; k++) {
            double a = Math.toRadians(k * 45 + 22.5);
            spots.add(new int[]{(int) Math.round(cx + Math.cos(a) * tunnelRing()), tunnelFloorY() + 1,
                    (int) Math.round(cz + Math.sin(a) * tunnelRing())});
        }
        return spots;
    }

    private int stadiumHeight(int x, int z) {
        double d = dist(x, z);
        double h;
        double field = fieldRadius();
        if (d <= field) h = baseY;
        else if (d <= field + 2) h = baseY + 2;                                   // barrier wall
        else if (d <= standsOuter()) h = baseY + 2 + (int) ((d - field - 2) / 1.5); // tiers of seats
        else if (d <= wallOuter()) h = baseY + standsTopRise() + 4;              // outer wall
        else h = baseY;                                                           // the plaza outside
        if (isCollapsed(x, z)) {
            h = baseY + 2 + (h - baseY - 2) * 0.3 + hash(x >> 1, z >> 1, 5) % 3; // a slope of rubble
        }
        h -= craterDepth(x, z);
        return (int) Math.round(h);
    }

    // ------------------------------------------------------------ geometry

    public double dist(double x, double z) {
        double dx = x - cx, dz = z - cz;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    // --- paradise: mountain / volcano

    public int mountainX() { return cx; }
    public int mountainZ() { return cz - (int) (radius * 0.52); }
    public double mountainRadius() { return radius * 0.34; }
    public double peak() { return Math.max(24, Math.min(60, radius * 0.4)); }
    public double craterRadius() { return mountainRadius() * 0.16; }

    public double mountainDist(double x, double z) {
        double dx = x - mountainX(), dz = z - mountainZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    public boolean onMountain(double x, double z) {
        return isParadise() && mountainDist(x, z) < mountainRadius();
    }

    public boolean isRavine(int x, int z) {
        return isParadise() && dist(x, z) > radius - 4;
    }

    public boolean isCrater(int x, int z) {
        return isParadise() && mountainDist(x, z) < craterRadius();
    }

    public boolean isRockyEdge(int x, int z) {
        if (!isParadise()) return false;
        double d = dist(x, z);
        return d > radius - 11 && d <= radius - 4;
    }

    public boolean isHedge(int x, int z) {
        if (!isParadise()) return false;
        double d = dist(x, z);
        if (d < radius - 17 || d >= radius - 14) return false;
        if (mountainDist(x, z) < mountainRadius() * 1.05) return false;
        double angle = Math.toDegrees(Math.atan2(z - cz, x - cx)) + 360.0;
        return (angle % 30.0) > 5.0; // a gap every 30 degrees
    }

    // --- classic: lake, pond, stream

    public double lakeX() { return cx + radius * 0.42; }
    public double lakeZ() { return cz - radius * 0.38; }
    public double lakeRadius() { return Math.max(9, radius * 0.13); }
    public double pondX() { return cx - radius * 0.45; }
    public double pondZ() { return cz + radius * 0.42; }
    public double pondRadius() { return Math.max(4, radius * 0.05); }

    private double lakeDist(double x, double z) { return Math.hypot(x - lakeX(), z - lakeZ()); }
    private double pondDist(double x, double z) { return Math.hypot(x - pondX(), z - pondZ()); }

    /** Distance from the classic stream's centre line (it runs south from the lake), or a big number. */
    private double streamOffset(double x, double z) {
        if (z < lakeZ() || z > cz + radius * 0.85) return 999;
        double sx = lakeX() + 6 * Math.sin((z - lakeZ()) / 12.0) + 3 * Math.sin((z - lakeZ()) / 5.0);
        return Math.abs(x - sx);
    }

    public boolean isBeach(int x, int z) {
        if (isDome()) return !isWater(x, z) && domeWaterDist(x, z) <= 2.5 && biome(x, z) != SNOW;
        if (isClock()) return !isWater(x, z) && dist(x, z) <= beachOuter();
        if (!isClassic() || isWater(x, z)) return false;
        return lakeDist(x, z) <= lakeRadius() + 3.5 || pondDist(x, z) <= pondRadius() + 2.5;
    }

    // --- water (both styles)

    /** Pool centres as fractions of the radius (paradise). */
    private static final double[][] POOLS = {{-0.45, 0.12}, {-0.28, 0.5}, {0.18, 0.55}, {-0.55, -0.2}};

    /** Still water where lily pads grow. */
    public boolean isPool(int x, int z) {
        if (isStadium() || isClock()) return false;
        if (isClassic()) {
            return lakeDist(x, z) <= lakeRadius() || pondDist(x, z) <= pondRadius();
        }
        for (double[] p : POOLS) {
            double px = cx + p[0] * radius, pz = cz + p[1] * radius;
            double dx = x - px, dz = z - pz;
            if (dx * dx + dz * dz <= 5.2 * 5.2) return true;
        }
        return false;
    }

    public boolean isStream(int x, int z) {
        if (isStadium() || isClock()) return false;
        if (isClassic()) return streamOffset(x, z) <= 1.4 && dist(x, z) < radius - 6;
        double sz = cz + radius * 0.3 + 9 * Math.sin((x - cx) / 15.0) + 4 * Math.sin((x - cx) / 7.0);
        return Math.abs(z - sz) <= 1.6;
    }

    public boolean isWater(int x, int z) {
        if (isStadium()) return false;
        if (isDome()) return domeWaterDist(x, z) <= 0;
        if (isClock()) {
            double d = dist(x, z);
            return d > islandRadius() && d <= lakeRadiusClock() && !isSpoke(x, z);
        }
        if (isClassic()) return isPool(x, z) || isStream(x, z);
        double d = dist(x, z);
        if (d > radius - 12 || d < 20) return false;
        if (mountainDist(x, z) < mountainRadius() * 1.08) return false;
        return isStream(x, z) || isPool(x, z);
    }

    /** How many blocks deep the water in a water column is. */
    public int waterDepth(int x, int z) {
        if (isDome()) return 1 + (int) Math.round(Math.min(3, -domeWaterDist(x, z) / 3.0));
        if (isClock()) {
            double d = dist(x, z);
            double edge = Math.min(d - islandRadius(), lakeRadiusClock() - d); // shallow near the island and the shore
            return 2 + (int) Math.round(Math.min(5, edge / 3.0));
        }
        if (isClassic()) {
            double ld = lakeDist(x, z);
            if (ld <= lakeRadius()) return 1 + (int) Math.round(4 * (1 - ld / lakeRadius()));
            double pd = pondDist(x, z);
            if (pd <= pondRadius()) return 1 + (int) Math.round(2 * (1 - pd / pondRadius()));
        }
        return 2;
    }

    // --- woods

    public boolean inWoods(int x, int z) {
        if (isStadium()) return false;
        if (isDome()) return biome(x, z) != MEADOW && biome(x, z) != DESERT && !isWater(x, z) && !isBeach(x, z);
        if (isClock()) return dist(x, z) > beachOuter() + 2;
        if (isClassic()) {
            double angle = Math.atan2(z - cz, x - cx);
            double edge = Math.max(32, radius * 0.33) + 6 * Math.sin(angle * 3) + 3 * Math.sin(angle * 7 + 1);
            return dist(x, z) > edge && !isWater(x, z) && !isBeach(x, z);
        }
        double edge = radius * 0.25 + 7 * Math.sin((z - cz) / 11.0) + 3 * Math.sin((z - cz) / 4.0);
        return (x - cx) > edge && dist(x, z) > 26 && mountainDist(x, z) > mountainRadius();
    }

    // ------------------------------------------------------------ height

    /** Height of the top solid block of a column (for water columns, the land level beside it). */
    public int height(int x, int z) {
        if (isStadium()) return stadiumHeight(x, z);
        if (isDome()) return domeHeight(x, z);
        if (isClock()) return clockHeight(x, z);
        return isClassic() ? classicHeight(x, z) : paradiseHeight(x, z);
    }

    private int paradiseHeight(int x, int z) {
        double d = dist(x, z);
        if (d > radius - 4) return baseY - 28;

        double meadow = baseY + 1.6 * Math.sin(x * 0.07) * Math.cos(z * 0.05) + 0.8 * Math.sin((x + z) * 0.11);
        double h;
        if (d < 16) h = baseY;
        else if (d < 26) h = baseY + (meadow - baseY) * (d - 16) / 10.0;
        else h = meadow;

        if (d > radius - 11 && hash(x, z, 7) % 100 < 38) {
            h += 2 + hash(x >> 1, z >> 1, 9) % 7; // jagged rocks
        }

        double md = mountainDist(x, z), mr = mountainRadius();
        if (md < mr) {
            double t = 1 - md / mr;
            double mh = peak() * Math.pow(t, 1.5) + (hash(x, z, 3) % 3) * t;
            double crater = craterRadius();
            if (md < crater) {
                mh = peak() * Math.pow(1 - crater / mr, 1.5) - (crater - md) * 1.3;
            }
            h = Math.max(h, baseY + mh);
        }
        return (int) Math.round(h);
    }

    private int classicHeight(int x, int z) {
        double d = dist(x, z);
        // Rolling hills in the forest, a flat field in the middle
        double hills = 3.0 * Math.sin(x * 0.045 + 1) * Math.cos(z * 0.037)
                + 1.8 * Math.sin((x - z) * 0.061) + 1.2 * Math.sin(z * 0.11 + x * 0.02);
        double h = baseY + hills * smooth((d - 26) / 30.0);

        // Water sits at baseY. Flatten its shores to baseY + 1 so it never spills, blending back to the hills.
        double level = baseY + 1;
        h = flattenAround(h, level, lakeDist(x, z), lakeRadius() + 4, 8);
        h = flattenAround(h, level, pondDist(x, z), pondRadius() + 3, 6);
        double so = streamOffset(x, z);
        if (so < 10) { // raise low banks so the stream can't spill out
            double target = so < 5 ? level : level + (h - level) * smooth((so - 5) / 5.0);
            h = Math.max(h, target);
        }

        if (isWater(x, z)) return (int) level;
        return (int) Math.round(h);
    }

    private static double flattenAround(double h, double level, double dist, double flatR, double blend) {
        if (dist <= flatR) return level;
        if (dist <= flatR + blend) return level + (h - level) * smooth((dist - flatR) / blend);
        return h;
    }

    public int craterTopY() {
        return baseY + (int) Math.round(peak() * Math.pow(1 - craterRadius() / mountainRadius(), 1.5));
    }

    // ------------------------------------------------------------ the hidden water tank (paradise sabotage)

    /** Centre of the underground tank chamber, beneath the woods. */
    public int tankX() { return cx + (int) (radius * 0.55); }
    public int tankZ() { return cz + (int) (radius * 0.08); }
    public int chamberFloorY() { return baseY - 14; }
    public static final int CHAMBER_HALF = 6;   // walls at +-6
    public static final int CHAMBER_HEIGHT = 6; // ceiling at floor + 6

    /** The hatch and ladder shaft, in the chamber's south wall. */
    public int hatchX() { return tankX() + 4; }
    public int hatchZ() { return tankZ() + CHAMBER_HALF; }

    /** The TNT fuse in front of the tank. Light it with flint and steel. */
    public int fuseX() { return tankX(); }
    public int fuseY() { return chamberFloorY() + 1; }
    public int fuseZ() { return tankZ() + 4; }

    public boolean inChamber(int x, int y, int z) {
        return isParadise()
                && Math.abs(x - tankX()) <= CHAMBER_HALF && Math.abs(z - tankZ()) <= CHAMBER_HALF
                && y >= chamberFloorY() && y <= chamberFloorY() + CHAMBER_HEIGHT;
    }

    // ------------------------------------------------------------ deterministic randomness

    // ------------------------------------------------------------ the dome

    public double domeHeightAt(double d) { return radius * 0.55; } // how tall the dome is at its centre

    /** The glass dome's height above baseY at distance d from the centre (an ellipse). */
    public int domeY(double d) {
        if (d >= radius) return 0;
        return (int) Math.floor(domeHeightAt(d) * Math.sqrt(1 - (d / radius) * (d / radius)));
    }

    /** Clockwise angle from north with a wavy edge, so the biomes don't meet in straight lines. */
    private double biomeAngle(int x, int z) {
        double a = Math.toDegrees(Math.atan2(x - cx, -(z - cz)));
        double d = dist(x, z);
        return (a + 360 + 9 * Math.sin(d / 13.0) + 4 * Math.sin(d / 5.0 + 1)) % 360;
    }

    /** Which biome a spot is in: FOREST (north), DESERT (east), SNOW (south), JUNGLE (west) or the central MEADOW. */
    public int biome(int x, int z) {
        double d = dist(x, z);
        double angle = Math.atan2(z - cz, x - cx);
        if (d < 30 + 4 * Math.sin(angle * 5)) return MEADOW;
        double a = biomeAngle(x, z);
        if (a >= 315 || a < 45) return FOREST;
        if (a < 135) return DESERT;
        if (a < 225) return SNOW;
        return JUNGLE;
    }

    /** Centre of each biome's water: a pond, an oasis, a frozen lake and a jungle lake (as fractions of the radius). */
    private static final double[][] DOME_WATER = {{0.0, -0.6, 0.11}, {0.58, 0.05, 0.08}, {-0.05, 0.6, 0.13}, {-0.6, -0.08, 0.13}};

    /** Distance from the edge of the nearest water (negative inside it). */
    public double domeWaterDist(int x, int z) {
        double best = 1e9;
        for (double[] w : DOME_WATER) {
            double wx = cx + w[0] * radius, wz = cz + w[1] * radius, wr = w[2] * radius;
            double wobble = 2 * Math.sin((x + z) / 7.0);
            best = Math.min(best, Math.hypot(x - wx, z - wz) - wr - wobble);
        }
        return best;
    }

    /** Where the snowy peak stands, south-east of the frozen lake. */
    public double peakDist(int x, int z) {
        return Math.hypot(x - (cx + radius * 0.32), z - (cz + radius * 0.55));
    }

    private int domeHeight(int x, int z) {
        double d = dist(x, z);
        if (d > radius - 4) return baseY;
        if (d < 26) return baseY; // flat meadow round the cornucopia
        double rise = Math.min(1, (d - 26) / 14.0); // smooth out of the meadow
        int b = biome(x, z);
        double h = switch (b) {
            case DESERT -> 3.5 * Math.sin(x * 0.09 + z * 0.03) * Math.cos(z * 0.07) + 2 * Math.sin((x - z) * 0.05) + 2;
            case SNOW -> {
                double pk = peakDist(x, z), pr = radius * 0.17;
                double peak = pk < pr ? 28 * Math.pow(1 - pk / pr, 1.6) : 0;
                yield 2 + 2.5 * Math.sin(x * 0.06) * Math.cos(z * 0.05) + peak;
            }
            case JUNGLE -> 2 + 3 * Math.sin(x * 0.11) * Math.sin(z * 0.09) + 1.5 * Math.cos((x + z) * 0.15);
            case FOREST -> 1.5 + 2.5 * Math.sin(x * 0.07 + 1) * Math.cos(z * 0.06) + Math.sin(z * 0.13);
            default -> 0;
        };
        // ease the edge down to the dome's foot
        double edge = Math.min(1, (radius - 4 - d) / 10.0);
        h *= rise * edge;
        double wd = domeWaterDist(x, z);
        if (wd < 4) h = Math.min(h, Math.max(0, wd)); // flat shores round the water
        return baseY + (int) Math.round(Math.max(0, h));
    }

    public static int hash(int x, int z, int salt) {
        long h = x * 341873128712L + z * 132897987541L + salt * 2654435761L;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= (h >>> 33);
        return (int) (h & 0x7fffffff);
    }
}
