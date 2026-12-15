package com.hungergames;

/**
 * The Capitol hub, as a plain list of blocks relative to its centre (dy = 0 is the floor). It has no
 * Minecraft code in it, so the same plan drives CapitolBuilder in game and the preview pictures.
 *
 *   centre: the City Circle, a white-and-gold plaza with a fountain and the clickable signs
 *   north:  the President's mansion, with columns, banners, a gold dome and a giant screen on the roof
 *   south:  the parade avenue, a red carpet lined with banner poles, up to the glass Training Center
 *   around: gardens with blossom trees, and six bright Capitol skyscrapers, all hung with banners
 *   beyond: a 500-block city: a ring boulevard, four grand avenues with gateway arches, an outer ring road,
 *           districts of flats, glass towers, shops and pyramids getting taller towards the edge, three
 *           giant towers, a park with a lake, and a white wall round it all
 */
public final class CapitolPlan {
    private CapitolPlan() {}

    public interface Sink {
        void set(int dx, int dy, int dz, String block);
    }

    public static final int RADIUS = 250; // the whole city is 500 blocks across
    static final int CORE = 86;           // the plaza, mansion, avenue and Training Center live inside this
    static final double RING_IN = 90, RING_OUT = 98;      // the ring boulevard round the core
    static final double OUTER_IN = 150, OUTER_OUT = 157;  // the outer ring road
    static final int PARK_X = 141, PARK_Z = -141, PARK_R = 48, LAKE_R = 17;
    static final int[][] GIANTS = {{-141, -141}, {141, 141}, {-141, 141}}; // giant towers on three diagonals
    public static final int SPAWN_DZ = 14; // players arrive south of the fountain, facing north

    private static double dist(int x, int z) {
        return Math.sqrt(x * x + z * z);
    }

    // ------------------------------------------------------------ the floor (dy = 0)

    public static String floor(int x, int z) {
        double d = dist(x, z);
        if (d > RADIUS - 4) return "smooth_quartz";            // promenade inside the city wall
        String road = road(x, z);
        if (road != null) return road;
        if (isPark(x, z)) {
            double ld = Math.hypot(x - PARK_X, z - PARK_Z);
            if (ld <= LAKE_R) return "water";
            if (ld <= LAKE_R + 1.5) return "sand";
            return "grass_block";
        }
        if (d <= 26) { // the City Circle
            if ((d >= 11.5 && d <= 12.4) || (d >= 24.5 && d <= 25.4)) return "gold_block";
            if (d > 13 && d < 24) {
                double a = Math.toDegrees(Math.atan2(z, x)) + 360;
                double off = Math.abs(((a + 22.5) % 45) - 22.5);
                if (Math.toRadians(off) * d <= 0.6) return "quartz_bricks";
            }
            return "smooth_quartz";
        }
        if (isAvenue(x, z)) {
            if (Math.abs(x) <= 1) return "red_concrete";
            if (Math.abs(x) == 5) return "gold_block";
            return "smooth_stone";
        }
        if (z < -26 && z >= -44 && Math.abs(x) <= 4) return "smooth_quartz"; // path to the mansion
        if (isGarden(x, z)) return "grass_block";
        return (Math.floorMod(x, 8) == 0 || Math.floorMod(z, 8) == 0) ? "smooth_stone" : "polished_andesite";
    }

    /** The roads of the outer city, or null. */
    static String road(int x, int z) {
        double d = dist(x, z);
        if ((d >= RING_IN && d <= RING_OUT) || (d >= OUTER_IN && d <= OUTER_OUT)) {
            double in = d >= OUTER_IN ? OUTER_IN : RING_IN, out = d >= OUTER_IN ? OUTER_OUT : RING_OUT;
            if (d - in < 1 || out - d < 1) return "gold_block";
            double mid = (in + out) / 2;
            if (Math.abs(d - mid) < 0.5 && Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(z, x)) * d / 57.3), 6) < 3) return "white_concrete";
            return "gray_concrete";
        }
        if (d > RING_OUT && d <= RADIUS - 4) {
            int across = Math.abs(x) <= 5 ? Math.abs(x) : Math.abs(z) <= 5 ? Math.abs(z) : -1;
            if (across >= 0) {
                if (across <= 1) return "red_concrete";
                if (across == 5) return "gold_block";
                return "smooth_stone";
            }
        }
        return null;
    }

    static boolean isPark(int x, int z) {
        return Math.hypot(x - PARK_X, z - PARK_Z) <= PARK_R && road(x, z) == null;
    }

    public static boolean isAvenue(int x, int z) {
        return z >= 26 && z <= 66 && Math.abs(x) <= 5;
    }

    public static boolean isGarden(int x, int z) {
        double d = dist(x, z);
        if (d < 27 || d > 38) return false;
        if (Math.abs(x) <= 7 && z > 0) return false;  // the avenue
        if (Math.abs(x) <= 4 && z < 0) return false;  // the mansion path
        return true;
    }

    private static int hash(int x, int z, int salt) {
        return ArenaLayout.hash(x, z, salt);
    }

    // ------------------------------------------------------------ everything above the floor

    /** Draws everything at once (used by the preview). */
    public static void structures(Sink s) {
        for (java.util.function.Consumer<Sink> part : parts()) part.accept(s);
    }

    /**
     * Every building as its own small job, so the builder can do a few per tick instead of freezing the
     * server on one huge job.
     */
    public static java.util.List<java.util.function.Consumer<Sink>> parts() {
        java.util.List<java.util.function.Consumer<Sink>> parts = new java.util.ArrayList<>();
        parts.add(CapitolPlan::fountain);
        parts.add(CapitolPlan::gardens);
        parts.add(CapitolPlan::lamps);
        parts.add(CapitolPlan::avenue);
        parts.add(CapitolPlan::mansion);
        parts.add(CapitolPlan::trainingCenter);
        int[][] towers = {{-46, -16, 34}, {46, -16, 40}, {-54, 22, 30}, {54, 22, 44}, {-34, 52, 28}, {34, 52, 36}};
        String[] colours = {"pink", "cyan", "lime", "magenta", "orange", "purple"};
        for (int i = 0; i < towers.length; i++) {
            int[] t = towers[i];
            String c = colours[i];
            parts.add(s -> skyscraper(s, t[0], t[1], t[2], c));
        }
        // the outer city
        String[] giantColours = {"cyan", "magenta", "yellow"};
        for (int i = 0; i < GIANTS.length; i++) {
            int[] g = GIANTS[i];
            String c = giantColours[i];
            parts.add(s -> giantTower(s, g[0], g[1], c));
        }
        parts.add(CapitolPlan::park);
        for (int side = 0; side < 4; side++) {
            int sd = side;
            parts.add(s -> grandAvenue(s, sd));
        }
        for (int q = 0; q < 8; q++) { // the city wall in eight pieces
            int qq = q;
            parts.add(s -> wall(s, qq));
        }
        city(parts, towers);
        return parts;
    }

    // ------------------------------------------------------------ the rest of the city

    private static final String[] CITY_COLOURS = {"pink", "cyan", "lime", "magenta", "orange", "purple", "yellow", "light_blue", "red", "blue"};

    /** True if a building of this footprint (plus a street round it) would hit something already there. */
    private static boolean blocked(int cx, int cz, int hx, int hz, int[][] towers) {
        int m = 3; // keep a street free all round
        for (int x = cx - hx - m; x <= cx + hx + m; x += 1) {
            for (int z = cz - hz - m; z <= cz + hz + m; z += 1) {
                if (dist(x, z) > RADIUS - 7) return true;           // off the edge, or on the promenade
                if (road(x, z) != null) return true;                // the roads stay clear
                if (Math.hypot(x - PARK_X, z - PARK_Z) <= PARK_R + 2) return true;
                for (int[] g : GIANTS) if (Math.abs(x - g[0]) <= 13 && Math.abs(z - g[1]) <= 13) return true;
                if (dist(x, z) < 42) return true;                   // gardens and plaza
                if (Math.abs(x) <= 12 && z > 18) return true;       // avenue and Training Center
                if (Math.abs(x) <= 30 && z < -36 && z > -72) return true; // mansion and screen
                if (Math.abs(x) <= 7 && z < 0) return true;         // the mansion path
                for (int[] t : towers) if (Math.abs(x - t[0]) <= 6 && Math.abs(z - t[1]) <= 6) return true;
            }
        }
        return false;
    }

    /** Fills every free plot round the plaza with a mix of buildings, so the Capitol looks lived in. */
    private static void city(java.util.List<java.util.function.Consumer<Sink>> parts, int[][] towers) {
        java.util.List<int[]> placed = new java.util.ArrayList<>();
        int lim = RADIUS - 6;
        for (int pass = 0; pass < 2; pass++) // landmarks (round towers, pyramids) first, then fill in
        for (int gx = -lim; gx <= lim; gx += 4) {
            for (int gz = -lim; gz <= lim; gz += 4) {
                if (dist(gx, gz) > lim) continue;
                int r = hash(gx, gz, 4242);
                int type = r % 5;
                if (pass == 0 && type != 2 && type != 4) continue;
                if (pass == 0 && (r / 3) % 3 != 0) continue; // only a few landmarks
                int hx = 3 + (r / 5) % 3, hz = 3 + (r / 15) % 3;
                if (type == 2) { hx = 4 + (r / 5) % 2; hz = hx; }          // round towers are round
                if (type == 3) { hx = Math.max(hx, 4); hz = 2 + (r / 15) % 2; } // shop rows are long and thin
                if (type == 3 && (r / 45) % 2 == 0) { int t = hx; hx = hz; hz = t; }
                if (type == 4) { hx = 4 + (r / 5) % 2; hz = hx; }
                boolean clash = false;
                for (int[] p : placed) {
                    if (Math.abs(gx - p[0]) <= hx + p[2] + 4 && Math.abs(gz - p[1]) <= hz + p[3] + 3) { clash = true; break; }
                }
                if (clash || blocked(gx, gz, hx, hz, towers)) continue;
                placed.add(new int[]{gx, gz, hx, hz});
                String colour = CITY_COLOURS[(r / 7) % CITY_COLOURS.length];
                int far = Math.min((int) dist(gx, gz), 180); // taller towards the edge of the city
                int x0 = gx, z0 = gz, fhx = hx, fhz = hz, t = type;
                int flats = Math.min(40, 10 + (r / 90) % 10 + (far - 40) / 5);
                int glass = Math.min(58, 22 + (r / 90) % 16 + (far - 40) / 5);
                parts.add(s -> {
                    switch (t) {
                        case 0, 1 -> apartments(s, x0, z0, fhx, fhz, flats, colour);
                        case 2 -> roundTower(s, x0, z0, fhx, glass, colour);
                        case 3 -> shops(s, x0, z0, fhx, fhz, r);
                        default -> ziggurat(s, x0, z0, fhx, colour);
                    }
                });
            }
        }
        // trees and lamps along the streets between the buildings
        java.util.List<int[]> extras = new java.util.ArrayList<>();
        for (int x = -lim; x <= lim; x += 6) {
            for (int z = -lim; z <= lim; z += 6) {
                if (dist(x, z) > lim) continue;
                int r = hash(x, z, 777);
                if (r % 3 != 0 || blocked(x, z, 0, 0, towers)) continue;
                boolean free = true;
                for (int[] p : placed) if (Math.abs(x - p[0]) <= p[2] + 2 && Math.abs(z - p[1]) <= p[3] + 2) { free = false; break; }
                if (!free) continue;
                extras.add(new int[]{x, z, r});
            }
        }
        for (int i = 0; i < extras.size(); i += 40) { // forty at a time
            java.util.List<int[]> batch = extras.subList(i, Math.min(extras.size(), i + 40));
            parts.add(s -> {
                for (int[] e : batch) {
                    if (e[2] % 2 == 0) blossom(s, e[0], e[1], e[2]);
                    else {
                        for (int y = 1; y <= 4; y++) s.set(e[0], y, e[1], "polished_andesite");
                        s.set(e[0], 5, e[1], "lantern");
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------ the outer city landmarks

    /** A giant stepped glass tower, three times as tall as the others, with banners and a lit crown. */
    private static void giantTower(Sink s, int cx, int cz, String colour) {
        int[][] tiers = {{11, 46}, {8, 82}, {5, 108}}; // half-width, top of tier
        int bottom = 1;
        for (int[] tier : tiers) {
            int half = tier[0], top = tier[1];
            for (int x = cx - half; x <= cx + half; x++) {
                for (int z = cz - half; z <= cz + half; z++) {
                    boolean ex = Math.abs(x - cx) == half, ez = Math.abs(z - cz) == half;
                    if (!ex && !ez) {
                        s.set(x, top, z, "white_concrete"); // a roof for each tier
                        continue;
                    }
                    for (int y = bottom; y <= top; y++) {
                        String b = ex && ez ? "white_concrete"
                                : y % 6 == 0 ? colour + "_concrete"
                                : Math.floorMod(ex ? z : x, 3) == 0 ? "white_concrete" : colour + "_stained_glass";
                        s.set(x, y, z, b);
                    }
                    s.set(x, top + 1, z, "gold_block"); // gold trim on every setback
                }
            }
            bottom = top + 1;
        }
        // the crown: a lit spire
        for (int y = 109; y <= 118; y++) s.set(cx, y, cz, y % 3 == 0 ? "sea_lantern" : "gold_block");
        s.set(cx, 119, cz, "end_rod");
        // big banners on all four faces of the lowest tier
        banner(s, cx, 40, cz - 12, true, 7, 20);
        banner(s, cx, 40, cz + 12, true, 7, 20);
        banner(s, cx - 12, 40, cz, false, 7, 20);
        banner(s, cx + 12, 40, cz, false, 7, 20);
        // an entrance on each side
        for (int side = -1; side <= 1; side += 2) {
            for (int y = 1; y <= 4; y++) {
                for (int k = -1; k <= 1; k++) {
                    s.set(cx + k, y, cz + side * 11, "air");
                    s.set(cx + side * 11, y, cz + k, "air");
                }
            }
        }
    }

    /** A round park with a lake, an island with a pavilion, blossom trees and paths. */
    private static void park(Sink s) {
        for (int x = PARK_X - PARK_R; x <= PARK_X + PARK_R; x++) {
            for (int z = PARK_Z - PARK_R; z <= PARK_Z + PARK_R; z++) {
                if (!isPark(x, z)) continue;
                double d = Math.hypot(x - PARK_X, z - PARK_Z);
                if (d <= LAKE_R + 2) continue;
                int r = hash(x, z, 515);
                if (d >= PARK_R - 1.2) { s.set(x, 1, z, "azalea_leaves"); continue; } // a hedge round the park
                boolean path = Math.abs(x - PARK_X) <= 1 || Math.abs(z - PARK_Z) <= 1 || Math.abs(d - (LAKE_R + 4)) < 1;
                if (path) { s.set(x, 0, z, "gravel"); continue; }
                if (r % 90 == 0) blossom(s, x, z, r);
                else if (r % 7 == 0) s.set(x, 1, z, r % 2 == 0 ? "poppy" : "dandelion");
                else if (r % 5 == 0) s.set(x, 1, z, "short_grass");
            }
        }
        // a bridge to a little island with a gold pavilion
        for (int x = PARK_X - LAKE_R - 2; x <= PARK_X - 3; x++) { s.set(x, 0, PARK_Z, "spruce_planks"); s.set(x, 0, PARK_Z + 1, "spruce_planks"); }
        for (int x = PARK_X - 3; x <= PARK_X + 3; x++) {
            for (int z = PARK_Z - 3; z <= PARK_Z + 3; z++) {
                if (Math.hypot(x - PARK_X, z - PARK_Z) <= 3.4) s.set(x, 0, z, "grass_block");
            }
        }
        for (int[] c : new int[][]{{-2, -2}, {2, -2}, {-2, 2}, {2, 2}}) {
            for (int y = 1; y <= 4; y++) s.set(PARK_X + c[0], y, PARK_Z + c[1], "quartz_pillar");
        }
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            if (Math.abs(x) + Math.abs(z) <= 5) s.set(PARK_X + x, 5, PARK_Z + z, "gold_block");
        }
        s.set(PARK_X, 6, PARK_Z, "gold_block");
        s.set(PARK_X, 4, PARK_Z, "lantern");
    }

    /** A grand avenue out to the city wall (0 north, 1 east, 2 south, 3 west): banner poles and a gateway arch. */
    private static void grandAvenue(Sink s, int side) {
        int sx = side == 1 ? 1 : side == 3 ? -1 : 0, sz = side == 2 ? 1 : side == 0 ? -1 : 0;
        boolean alongX = sx != 0; // the road runs along x
        // banner poles every 16 blocks on both sides
        for (int along = (int) RING_OUT + 8; along <= RADIUS - 10; along += 16) {
            if (along >= OUTER_IN - 3 && along <= OUTER_OUT + 3) continue;
            for (int k = -1; k <= 1; k += 2) {
                int x = alongX ? sx * along : k * 7, z = alongX ? k * 7 : sz * along;
                for (int y = 1; y <= 9; y++) s.set(x, y, z, "polished_andesite");
                s.set(x, 10, z, "gold_block");
                if (alongX) banner(s, x, 9, z - k, true, 3, 7);
                else banner(s, x - k, 9, z, false, 3, 7);
            }
        }
        // gateway arches where the avenue leaves the ring boulevard and at the outer ring
        for (int at : new int[]{(int) RING_OUT + 2, (int) OUTER_OUT + 2}) {
            for (int k = -8; k <= 8; k++) {
                for (int y = 1; y <= 16; y++) {
                    boolean pillar = Math.abs(k) >= 7;
                    boolean top = y >= 13;
                    if (!pillar && !top) continue;
                    String b = y == 16 ? "gold_block" : top && y == 13 ? "gold_block" : "quartz_bricks";
                    for (int depth = 0; depth <= 1; depth++) {
                        int x = alongX ? sx * (at + depth) : k, z = alongX ? k : sz * (at + depth);
                        s.set(x, y, z, b);
                    }
                }
            }
            int bx = alongX ? sx * (at - 1) : 0, bz = alongX ? 0 : sz * (at - 1);
            banner(s, bx, 12, bz, !alongX, 5, 9); // facing back towards the plaza
        }
    }

    /** One eighth of the white city wall, with gold battlements, lamps, and gaps for the avenues. */
    private static void wall(Sink s, int eighth) {
        double r0 = RADIUS - 2.5;
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                double d = dist(x, z);
                if (d < r0 || d > r0 + 1.2) continue;
                double a = (Math.toDegrees(Math.atan2(z, x)) + 360) % 360;
                if ((int) (a / 45) != eighth) continue;
                if (Math.abs(x) <= 5 || Math.abs(z) <= 5) continue; // the avenues go through
                for (int y = 1; y <= 5; y++) s.set(x, y, z, "quartz_bricks");
                s.set(x, 6, z, Math.floorMod(x + z, 2) == 0 ? "gold_block" : "air");
                if (hash(x, z, 1234) % 23 == 0) s.set(x, 7, z, "lantern");
            }
        }
    }

    /** A block of flats: coloured floors, rows of windows, a door facing the plaza and a garden on the roof. */
    private static void apartments(Sink s, int cx, int cz, int hx, int hz, int height, String colour) {
        height = Math.max(8, height - height % 4);
        int doorX = Math.abs(cx) >= Math.abs(cz) ? cx - Integer.signum(cx) * hx : cx;
        int doorZ = Math.abs(cx) >= Math.abs(cz) ? cz : cz - Integer.signum(cz) * hz;
        for (int x = cx - hx; x <= cx + hx; x++) {
            for (int z = cz - hz; z <= cz + hz; z++) {
                boolean ex = Math.abs(x - cx) == hx, ez = Math.abs(z - cz) == hz;
                if (!ex && !ez) {
                    for (int y = 4; y < height; y += 4) s.set(x, y, z, "white_concrete"); // floors inside
                    continue;
                }
                for (int y = 1; y <= height; y++) {
                    if (x == doorX && z == doorZ && y <= 2) continue;
                    int along = ex ? z - cz : x - cz;
                    String b;
                    if (ex && ez) b = "white_concrete";
                    else if (y % 4 == 0) b = colour + "_concrete";
                    else if (y % 4 != 1 && Math.floorMod(along, 2) == 0) b = "glass";
                    else b = colour + "_terracotta";
                    s.set(x, y, z, b);
                }
            }
        }
        if (Math.abs(doorX - cx) == hx) { s.set(doorX, 3, doorZ, "gold_block"); }
        else s.set(doorX, 3, doorZ, "gold_block");
        for (int x = cx - hx; x <= cx + hx; x++) {
            for (int z = cz - hz; z <= cz + hz; z++) {
                boolean edge = Math.abs(x - cx) == hx || Math.abs(z - cz) == hz;
                s.set(x, height + 1, z, edge ? "smooth_quartz" : "grass_block");
                if (edge) s.set(x, height + 2, z, "white_concrete");
                else if (hash(x, z, 31) % 4 == 0) s.set(x, height + 2, z, "azalea_leaves");
            }
        }
    }

    /** A round glass tower with white bands and a gold tip. */
    private static void roundTower(Sink s, int cx, int cz, int r, int height, String colour) {
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                double d = dist(x, z);
                if (d > r + 0.4) continue;
                boolean wall = d > r - 0.6;
                for (int y = 1; y <= height; y++) {
                    if (wall) s.set(cx + x, y, cz + z, y % 5 == 0 ? "white_concrete" : colour + "_stained_glass");
                    else if (y % 5 == 0) s.set(cx + x, y, cz + z, "white_concrete");
                }
                s.set(cx + x, height + 1, cz + z, "white_concrete");
            }
        }
        // a narrowing top
        for (int step = 1; step < r; step++) {
            int rr = r - step;
            for (int x = -rr; x <= rr; x++) {
                for (int z = -rr; z <= rr; z++) {
                    if (dist(x, z) <= rr + 0.4) s.set(cx + x, height + 1 + step, cz + z, step % 2 == 1 ? colour + "_concrete" : "white_concrete");
                }
            }
        }
        int top = height + r;
        for (int y = top; y <= top + 4; y++) s.set(cx, y, cz, "gold_block");
        s.set(cx, top + 5, cz, "end_rod");
    }

    /** A low row of shops with glass fronts and stripy awnings. */
    private static void shops(Sink s, int cx, int cz, int hx, int hz, int r) {
        String[] awnings = {"red", "yellow", "light_blue", "lime", "pink", "orange"};
        String a1 = awnings[r % awnings.length], a2 = "white";
        int height = 6;
        for (int x = cx - hx; x <= cx + hx; x++) {
            for (int z = cz - hz; z <= cz + hz; z++) {
                boolean ex = Math.abs(x - cx) == hx, ez = Math.abs(z - cz) == hz;
                if (ex || ez) {
                    for (int y = 1; y <= height; y++) {
                        String b = (ex && ez) || y >= 5 ? "smooth_quartz" : y == 1 ? "quartz_bricks" : "glass";
                        boolean door = y <= 2 && ((ez && Math.floorMod(x - cx, 4) == 0) || (ex && Math.floorMod(z - cz, 4) == 0)) && !(ex && ez);
                        if (!door) s.set(x, y, z, b);
                    }
                }
                s.set(x, height + 1, z, ex || ez ? "gold_block" : "smooth_quartz");
            }
        }
        // stripy awnings sticking out one block on every side
        for (int x = cx - hx - 1; x <= cx + hx + 1; x++) {
            for (int z = cz - hz - 1; z <= cz + hz + 1; z++) {
                boolean out = Math.abs(x - cx) == hx + 1 || Math.abs(z - cz) == hz + 1;
                if (!out) continue;
                if (Math.abs(x - cx) == hx + 1 && Math.abs(z - cz) == hz + 1) continue;
                s.set(x, 4, z, (Math.floorMod(x + z, 2) == 0 ? a1 : a2) + "_wool");
            }
        }
        // a sign-like gold strip and potted trees on top
        s.set(cx, height + 2, cz, "azalea_leaves");
    }

    /** A stepped pyramid in Capitol colours with glass stripes. */
    private static void ziggurat(Sink s, int cx, int cz, int half, String colour) {
        int y = 1;
        for (int h = half; h >= 1; h--) {
            for (int layer = 0; layer < 3; layer++, y++) {
                for (int x = -h; x <= h; x++) {
                    for (int z = -h; z <= h; z++) {
                        boolean edge = Math.abs(x) == h || Math.abs(z) == h;
                        if (!edge && layer < 2) continue;
                        String b = layer == 1 && edge && Math.abs(x) != Math.abs(z) ? colour + "_stained_glass"
                                : layer == 2 ? "white_concrete" : colour + "_concrete";
                        s.set(cx + x, y, cz + z, b);
                    }
                }
            }
        }
        s.set(cx, y, cz, "gold_block");
        s.set(cx, y + 1, cz, "gold_block");
        s.set(cx, y + 2, cz, "end_rod");
    }

    private static void fountain(Sink s) {
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                double d = dist(x, z);
                if (d > 3.5) continue;
                if (d > 2.6) s.set(x, 1, z, "quartz_bricks");
                else if (d > 0.6) s.set(x, 1, z, "water");
            }
        }
        for (int y = 1; y <= 4; y++) s.set(0, y, 0, "quartz_pillar");
        s.set(0, 5, 0, "gold_block");
        s.set(0, 6, 0, "end_rod");
    }

    private static void gardens(Sink s) {
        String[] flowers = {"pink_tulip", "red_tulip", "white_tulip", "orange_tulip", "allium", "cornflower", "azure_bluet", "oxeye_daisy"};
        for (int x = -38; x <= 38; x++) {
            for (int z = -38; z <= 38; z++) {
                if (!isGarden(x, z)) continue;
                double d = dist(x, z);
                int r = hash(x, z, 91);
                if (d > 37.4) { // trimmed hedge round the outside
                    s.set(x, 1, z, "azalea_leaves");
                    continue;
                }
                if (r % 1000 < 9 && d > 29 && d < 35.5) {
                    blossom(s, x, z, r);
                } else if (r % 100 < 22) {
                    s.set(x, 1, z, flowers[(r / 100) % flowers.length]);
                }
            }
        }
    }

    private static void blossom(Sink s, int x, int z, int r) {
        int h = 4 + r % 2;
        for (int y = 1; y <= h; y++) s.set(x, y, z, "cherry_log");
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    if (dx * dx + dz * dz + dy * dy * 1.5 > 6) continue;
                    if (dx == 0 && dz == 0 && dy <= 0) continue;
                    s.set(x + dx, h + 1 + dy, z + dz, "cherry_leaves");
                }
            }
        }
    }

    private static void lamps(Sink s) {
        for (int deg = 15; deg < 360; deg += 30) {
            double a = Math.toRadians(deg);
            int x = (int) Math.round(Math.cos(a) * 27), z = (int) Math.round(Math.sin(a) * 27);
            if (isAvenue(x, z) || (Math.abs(x) <= 4 && z < 0)) continue;
            for (int y = 1; y <= 3; y++) s.set(x, y, z, "polished_andesite");
            s.set(x, 4, z, "lantern");
        }
    }

    /** Banner poles both sides of the red carpet. */
    private static void avenue(Sink s) {
        for (int z = 30; z <= 62; z += 8) {
            for (int side = -1; side <= 1; side += 2) {
                int x = side * 7;
                for (int y = 1; y <= 9; y++) s.set(x, y, z, "polished_andesite");
                s.set(x, 10, z, "gold_block");
                banner(s, x - side, 9, z, false, 3, 7); // hanging on the avenue side of the pole
            }
            s.set(-8, 1, z + 4, "polished_andesite"); // lamps in between
            s.set(-8, 2, z + 4, "lantern");
            s.set(8, 1, z + 4, "polished_andesite");
            s.set(8, 2, z + 4, "lantern");
        }
    }

    private static void mansion(Sink s) {
        int x0 = -22, x1 = 22, z0 = -62, z1 = -44, top = 14;
        // walls with two rows of tall windows, a doorway at the front
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                if (!edge) continue;
                for (int y = 1; y <= top; y++) {
                    boolean window = ((x - x0) % 4 == 2 || (z - z0) % 4 == 2) && ((y >= 3 && y <= 5) || (y >= 9 && y <= 11));
                    boolean door = z == z1 && Math.abs(x) <= 2 && y <= 6;
                    if (door) continue;
                    s.set(x, y, z, window ? "glass" : "white_concrete");
                }
            }
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) s.set(x, top + 1, z, "smooth_quartz"); // roof
        }
        // the portico: a raised porch, a row of columns, a gold-trimmed beam and a pediment
        for (int x = x0; x <= x1; x++) {
            for (int z = z1 + 1; z <= z1 + 4; z++) {
                s.set(x, 1, z, "smooth_quartz");
                s.set(x, top - 1, z, "smooth_quartz");
            }
            s.set(x, top, z1 + 4, "gold_block");
        }
        for (int x = x0 + 2; x <= x1 - 2; x += 4) {
            for (int y = 2; y <= top - 2; y++) s.set(x, y, z1 + 4, "quartz_pillar");
        }
        for (int k = 0; k <= 6; k++) {
            for (int x = -13 + 2 * k; x <= 13 - 2 * k; x++) {
                for (int z = z1 + 3; z <= z1 + 4; z++) s.set(x, top + 1 + k, z, k == 6 || Math.abs(x) >= 12 - 2 * k ? "gold_block" : "smooth_quartz");
            }
        }
        // a gold dome
        int dz = (z0 + z1) / 2;
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                for (int y = 0; y <= 6; y++) {
                    double r = Math.sqrt(x * x + z * z + y * y);
                    if (r <= 6.2 && r >= 5.2) s.set(x, top + 2 + y, dz + z, "gold_block");
                }
            }
        }
        s.set(0, top + 9, dz, "end_rod");
        // banners on the front wall, between the windows
        for (int c : new int[]{-16, -8, 8, 16}) banner(s, c, top - 1, z1 + 1, true, 5, 12);
        screen(s, z0 + 1, top + 1);
    }

    /** The giant screen on the mansion roof, facing the plaza, spelling out the name in gold. */
    private static void screen(Sink s, int z, int base) {
        int x0 = -29, x1 = 29, y0 = base + 8, y1 = base + 28; // raised above the dome
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                boolean frame = x == x0 || x == x1 || y == y0 || y == y1;
                s.set(x, y, z, frame ? "gray_concrete" : "black_concrete");
            }
        }
        for (int x : new int[]{x0 + 6, x1 - 6}) { // legs to the roof
            for (int y = base + 1; y < y0; y++) s.set(x, y, z, "gray_concrete");
        }
        text(s, "THE BLOCK", y1 - 3, z);
        text(s, "GAMES", y1 - 12, z);
    }

    /** Writes text in gold blocks on the screen (read from the south), centred, top row at y. */
    private static void text(Sink s, String t, int y, int z) {
        int width = t.length() * 6 - 1;
        int start = -width / 2;
        for (int i = 0; i < t.length(); i++) {
            String g = FallenDisplay.FONT.get(t.charAt(i));
            if (g == null) continue;
            for (int row = 0; row < 7; row++) {
                for (int col = 0; col < 5; col++) {
                    if (g.charAt(row * 5 + col) == '#') s.set(start + i * 6 + col, y - row, z + 1, "gold_block");
                }
            }
        }
    }

    private static void trainingCenter(Sink s) {
        int cz = 76, half = 8, height = 56;
        for (int x = -half; x <= half; x++) {
            for (int z = cz - half; z <= cz + half; z++) {
                boolean edgeX = Math.abs(x) == half, edgeZ = Math.abs(z - cz) == half;
                if (!edgeX && !edgeZ) continue;
                for (int y = 1; y <= height; y++) {
                    boolean entrance = z == cz - half && Math.abs(x) <= 2 && y <= 5;
                    if (entrance) continue;
                    String b = (edgeX && edgeZ) || y % 6 == 0 ? "white_concrete" : "light_blue_stained_glass";
                    s.set(x, y, z, b);
                }
            }
        }
        for (int x = -half; x <= half; x++) {
            for (int z = cz - half; z <= cz + half; z++) {
                s.set(x, height + 1, z, "smooth_quartz");
                if (Math.abs(x) == half || Math.abs(z - cz) == half) s.set(x, height + 2, z, "gold_block");
            }
        }
        for (int y = height + 2; y <= height + 7; y++) s.set(0, y, cz, "sea_lantern");
        s.set(0, height + 8, cz, "gold_block");
        s.set(0, height + 9, cz, "end_rod");
        for (int x = -3; x <= 3; x++) s.set(x, 6, cz - half, "gold_block"); // over the entrance
        for (int y = 1; y <= 5; y++) {
            s.set(-3, y, cz - half, "gold_block");
            s.set(3, y, cz - half, "gold_block");
        }
        banner(s, -5, 44, cz - half - 1, true, 5, 14);
        banner(s, 5, 44, cz - half - 1, true, 5, 14);
    }

    private static void skyscraper(Sink s, int cx, int cz, int height, String colour) {
        int half = 5;
        for (int x = cx - half; x <= cx + half; x++) {
            for (int z = cz - half; z <= cz + half; z++) {
                boolean edgeX = Math.abs(x - cx) == half, edgeZ = Math.abs(z - cz) == half;
                if (!edgeX && !edgeZ) continue;
                for (int y = 1; y <= height; y++) {
                    String b = (edgeX && edgeZ) ? "white_concrete" : y % 4 == 0 ? colour + "_concrete" : colour + "_stained_glass";
                    s.set(x, y, z, b);
                }
            }
        }
        // a stepped crown and a lit spire
        for (int step = 0; step < 3; step++) {
            int h = half - 1 - step;
            for (int x = cx - h; x <= cx + h; x++) {
                for (int z = cz - h; z <= cz + h; z++) s.set(x, height + 1 + step, z, step == 2 ? "sea_lantern" : colour + "_concrete");
            }
        }
        for (int y = height + 4; y <= height + 8; y++) s.set(cx, y, cz, "white_concrete");
        s.set(cx, height + 9, cz, "end_rod");
        // a banner on the side facing the plaza
        if (Math.abs(cx) >= Math.abs(cz)) {
            int fx = cx - Integer.signum(cx) * (half + 1);
            banner(s, fx, height - 4, cz, false, 5, 14);
        } else {
            int fz = cz - Integer.signum(cz) * (half + 1);
            banner(s, cx, height - 4, fz, true, 5, 14);
        }
    }

    // ------------------------------------------------------------ Capitol banners

    /** The Capitol's banner emblem: a gold diamond around a block (original design). */
    private static final String[] EMBLEM = {
            "..#..",
            ".###.",
            "##.##",
            ".###.",
            "..#..",
    };

    /**
     * A hanging Capitol banner: red with gold borders, a gold rod at the top, the emblem, and a
     * swallowtail at the bottom. Centred on (cx, cz), top row at topY, flat along x (alongX) or z.
     */
    public static void banner(Sink s, int cx, int topY, int cz, boolean alongX, int width, int height) {
        int half = width / 2;
        int emblemTop = height >= 18 ? (height - 5) / 2 - 1 : 3; // lower down on the biggest banners
        for (int i = -half; i <= half; i++) {
            int x = alongX ? cx + i : cx, z = alongX ? cz : cz + i;
            for (int row = 0; row < height; row++) {
                int y = topY - row;
                boolean border = Math.abs(i) == half;
                String b;
                if (row == 0) b = "gold_block";                                     // the rod
                else if (row == height - 1) b = border ? "red_wool" : null;          // the swallowtail
                else if (row == height - 2) b = "yellow_wool";                       // gold fringe
                else if (border) b = "yellow_wool";
                else b = "red_wool";
                int er = row - emblemTop, ec = i + 2; // the emblem is 5x5, centred across
                if (width >= 5 && er >= 0 && er < EMBLEM.length && ec >= 0 && ec < 5 && EMBLEM[er].charAt(ec) == '#') b = "yellow_wool";
                if (width < 5 && row >= 2 && row <= 3 && i == 0) b = "yellow_wool"; // small banners: a gold mark
                if (b != null) s.set(x, y, z, b);
            }
        }
    }
}
