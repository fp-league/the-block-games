package com.hungergames;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Hangs a picture on a wall as map art: the image (a PNG or JPG in config/hungergames/pictures) is cut into
 * 128x128 tiles, each drawn onto a locked map in the nearest map colours (with dithering so it looks smooth),
 * and the maps go into a grid of glowing item frames. Works for players without any mods or resource packs.
 */
public final class Pictures {
    private Pictures() {}

    public static Path folder() {
        Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("hungergames").resolve("pictures");
        try {
            if (!Files.isDirectory(dir)) {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("PUT PICTURES HERE.txt"),
                        "Put PNG or JPG pictures in this folder, then in game look at a wall and run:\n"
                                + "  /hg picture <name> <width> <height>\n"
                                + "width and height are in item frames (each is one block). Example: /hg picture capitol 4 3\n"
                                + "The name is the file name without .png or .jpg. /hg picture list shows what's here.\n");
            }
        } catch (Exception ignored) {
        }
        return dir;
    }

    public static List<String> list() {
        List<String> names = new ArrayList<>();
        File[] files = folder().toFile().listFiles();
        if (files == null) return names;
        for (File f : files) {
            String n = f.getName().toLowerCase();
            if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")) names.add(f.getName().replaceAll("\\.(?i)(png|jpe?g)$", ""));
        }
        return names;
    }

    private static File find(String name) {
        for (String ext : new String[]{".png", ".jpg", ".jpeg", ".PNG", ".JPG", ".JPEG"}) {
            File f = folder().resolve(name + ext).toFile();
            if (f.isFile()) return f;
        }
        return null;
    }

    /** Puts the picture on the wall the player is looking at. Returns an error, or null when it worked. */
    public static String hang(ServerPlayer player, String name, int width, int height) {
        File file = find(name);
        if (file == null) return "No picture called '" + name + "' in config/hungergames/pictures. /hg picture list shows what's there.";
        HitResult hit = player.pick(24.0, 0f, false);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK) return "Look at a wall (within 24 blocks) first.";
        Direction face = bhr.getDirection();
        if (face.getAxis().isVertical()) return "Look at the side of a wall, not the floor or ceiling.";

        BufferedImage source;
        try {
            source = ImageIO.read(file);
        } catch (Exception e) {
            return "Couldn't read that picture: " + e.getMessage();
        }
        if (source == null) return "That file isn't a picture Minecraft can read. Use PNG or JPG.";

        ServerLevel level = (ServerLevel) player.level();
        BufferedImage img = fit(source, width * 128, height * 128);
        byte[][] pixels = toMapColours(img);

        Direction right = face.getCounterClockWise(); // the player's right as they face the wall
        BlockPos wallFront = bhr.getBlockPos().relative(face);
        BlockPos topLeft = wallFront.relative(right, -(width - 1) / 2).above(height - 1);
        int placed = 0;
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                MapId id = level.getFreeMapId();
                MapItemSavedData data = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, level.dimension());
                for (int y = 0; y < 128; y++) {
                    for (int x = 0; x < 128; x++) data.setColor(x, y, pixels[col * 128 + x][row * 128 + y]);
                }
                level.setMapData(id, data.locked());
                ItemStack map = new ItemStack(Items.FILLED_MAP);
                map.set(DataComponents.MAP_ID, id);

                BlockPos at = topLeft.relative(right, col).below(row);
                GlowItemFrame frame = new GlowItemFrame(level, at, face);
                frame.setItem(map);
                frame.setInvisible(true);
                frame.setInvulnerable(true);
                if (level.addFreshEntity(frame)) placed++;
            }
        }
        return placed == 0 ? "Couldn't place any frames there. Is the wall solid?" : null;
    }

    /** Scales the picture to fill exactly w x h, cutting off the edges if the shape doesn't match. */
    private static BufferedImage fit(BufferedImage src, int w, int h) {
        double scale = Math.max(w / (double) src.getWidth(), h / (double) src.getHeight());
        int sw = (int) Math.ceil(src.getWidth() * scale), sh = (int) Math.ceil(src.getHeight() * scale);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, (w - sw) / 2, (h - sh) / 2, sw, sh, null);
        g.dispose();
        return out;
    }

    // every colour a map can show: base colour x brightness
    private static int[] paletteRgb;
    private static byte[] paletteId;

    private static void buildPalette() {
        if (paletteRgb != null) return;
        List<int[]> rgb = new ArrayList<>();
        List<Byte> ids = new ArrayList<>();
        for (int i = 1; i < 64; i++) {
            MapColor mc = MapColor.byId(i);
            if (mc == null || mc == MapColor.NONE || mc.col == 0) continue;
            for (MapColor.Brightness b : MapColor.Brightness.values()) {
                int c = mc.col;
                int r = ((c >> 16) & 255) * b.modifier / 255, g = ((c >> 8) & 255) * b.modifier / 255, bl = (c & 255) * b.modifier / 255;
                rgb.add(new int[]{r, g, bl});
                ids.add(mc.getPackedId(b));
            }
        }
        paletteRgb = new int[rgb.size() * 3];
        paletteId = new byte[ids.size()];
        for (int i = 0; i < rgb.size(); i++) {
            paletteRgb[i * 3] = rgb.get(i)[0]; paletteRgb[i * 3 + 1] = rgb.get(i)[1]; paletteRgb[i * 3 + 2] = rgb.get(i)[2];
            paletteId[i] = ids.get(i);
        }
    }

    private static int nearest(float r, float g, float b) {
        int best = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < paletteId.length; i++) {
            float dr = r - paletteRgb[i * 3], dg = g - paletteRgb[i * 3 + 1], db = b - paletteRgb[i * 3 + 2];
            float d = dr * dr * 0.3f + dg * dg * 0.59f + db * db * 0.11f; // eyes care most about green
            if (d < bestD) { bestD = d; best = i; }
        }
        return best;
    }

    /** Turns the picture into map colour ids with Floyd-Steinberg dithering; see-through pixels stay clear. */
    private static byte[][] toMapColours(BufferedImage img) {
        buildPalette();
        int w = img.getWidth(), h = img.getHeight();
        float[][] r = new float[w][h], g = new float[w][h], b = new float[w][h];
        boolean[][] clear = new boolean[w][h];
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) {
            int c = img.getRGB(x, y);
            clear[x][y] = ((c >>> 24) & 255) < 128;
            r[x][y] = (c >> 16) & 255; g[x][y] = (c >> 8) & 255; b[x][y] = c & 255;
        }
        byte[][] out = new byte[w][h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (clear[x][y]) { out[x][y] = 0; continue; }
                int i = nearest(r[x][y], g[x][y], b[x][y]);
                out[x][y] = paletteId[i];
                float er = r[x][y] - paletteRgb[i * 3], eg = g[x][y] - paletteRgb[i * 3 + 1], eb = b[x][y] - paletteRgb[i * 3 + 2];
                spread(r, g, b, x + 1, y, w, h, er, eg, eb, 7 / 16f);
                spread(r, g, b, x - 1, y + 1, w, h, er, eg, eb, 3 / 16f);
                spread(r, g, b, x, y + 1, w, h, er, eg, eb, 5 / 16f);
                spread(r, g, b, x + 1, y + 1, w, h, er, eg, eb, 1 / 16f);
            }
        }
        return out;
    }

    private static void spread(float[][] r, float[][] g, float[][] b, int x, int y, int w, int h, float er, float eg, float eb, float f) {
        if (x < 0 || y < 0 || x >= w || y >= h) return;
        r[x][y] += er * f; g[x][y] += eg * f; b[x][y] += eb * f;
    }
}
