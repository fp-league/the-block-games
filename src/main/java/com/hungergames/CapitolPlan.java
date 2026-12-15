package com.hungergames;

/**
 * The Capitol hub, as a plain list of blocks relative to its centre (dy = 0 is the floor). It has no
 * Minecraft code in it, so the same plan drives CapitolBuilder in game and the preview pictures.
 *
 *   centre: the City Circle, a white-and-gold plaza with a fountain and the clickable signs
 *   north:  the President's mansion, with columns, banners, a gold dome and a giant screen on the roof
 *   south:  the parade avenue, a red carpet lined with banner poles, up to the glass Training Center
 *   around: gardens with blossom trees, and six bright Capitol skyscrapers, all hung with banners
 */
public final class CapitolPlan {
    private CapitolPlan() {}

    public interface Sink {
        void set(int dx, int dy, int dz, String block);
    }

    public static final int RADIUS = 86;
    public static final int SPAWN_DZ = 14; // players arrive south of the fountain, facing north

    private static double dist(int x, int z) {
        return Math.sqrt(x * x + z * z);
    }

    // ------------------------------------------------------------ the floor (dy = 0)

    public static String floor(int x, int z) {
        double d = dist(x, z);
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

    public static void structures(Sink s) {
        fountain(s);
        gardens(s);
        lamps(s);
        avenue(s);
        mansion(s);
        trainingCenter(s);
        int[][] towers = {{-46, -16, 34}, {46, -16, 40}, {-54, 22, 30}, {54, 22, 44}, {-34, 52, 28}, {34, 52, 36}};
        String[] colours = {"pink", "cyan", "lime", "magenta", "orange", "purple"};
        for (int i = 0; i < towers.length; i++) skyscraper(s, towers[i][0], towers[i][1], towers[i][2], colours[i]);
        city(s, towers);
    }

    // ------------------------------------------------------------ the rest of the city

    private static final String[] CITY_COLOURS = {"pink", "cyan", "lime", "magenta", "orange", "purple", "yellow", "light_blue", "red", "blue"};

    /** True if a building of this footprint (plus a street round it) would hit something already there. */
    private static boolean blocked(int cx, int cz, int hx, int hz, int[][] towers) {
        int m = 3; // keep a street free all round
        for (int x = cx - hx - m; x <= cx + hx + m; x += 1) {
            for (int z = cz - hz - m; z <= cz + hz + m; z += 1) {
                if (dist(x, z) > RADIUS - 3) return true;           // off the edge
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
    private static void city(Sink s, int[][] towers) {
        java.util.List<int[]> placed = new java.util.ArrayList<>();
        for (int pass = 0; pass < 2; pass++) // landmarks (round towers, pyramids) first, then fill in
        for (int gx = -80; gx <= 80; gx += 4) {
            for (int gz = -80; gz <= 80; gz += 4) {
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
                int far = (int) dist(gx, gz); // taller towards the edge of the city
                switch (type) {
                    case 0, 1 -> apartments(s, gx, gz, hx, hz, 10 + (r / 90) % 10 + (far - 40) / 4, colour);
                    case 2 -> roundTower(s, gx, gz, hx, 22 + (r / 90) % 16 + (far - 40) / 3, colour);
                    case 3 -> shops(s, gx, gz, hx, hz, r);
                    default -> ziggurat(s, gx, gz, hx, colour);
                }
            }
        }
        // trees and lamps along the streets between the buildings
        for (int x = -82; x <= 82; x += 6) {
            for (int z = -82; z <= 82; z += 6) {
                int r = hash(x, z, 777);
                if (r % 3 != 0 || blocked(x, z, 0, 0, towers)) continue;
                boolean free = true;
                for (int[] p : placed) if (Math.abs(x - p[0]) <= p[2] + 2 && Math.abs(z - p[1]) <= p[3] + 2) { free = false; break; }
                if (!free) continue;
                if (r % 2 == 0) blossom(s, x, z, r);
                else {
                    for (int y = 1; y <= 4; y++) s.set(x, y, z, "polished_andesite");
                    s.set(x, 5, z, "lantern");
                }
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
                if (width >= 5 && row >= 3 && row < 3 + EMBLEM.length && EMBLEM[row - 3].charAt(i + half) == '#') b = "yellow_wool";
                if (width < 5 && row >= 2 && row <= 3 && i == 0) b = "yellow_wool"; // small banners: a gold mark
                if (b != null) s.set(x, y, z, b);
            }
        }
    }
}
