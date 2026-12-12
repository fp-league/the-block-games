package com.hungergames;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Weighted loot for the three chest tiers. The lists below are the defaults: on first launch they are
 * written to config/hungergames-loot.json, and that file is what the game uses. Edit it (item id,
 * min and max count, weight: higher = more common) and run /hg reload.
 * Special ids: "potion:healing" and "potion:regeneration" give splash potions.
 */
public final class LootTables {
    private LootTables() {}

    public enum Tier { COMMON, CORNUCOPIA, FEAST }

    private record Entry(String id, Supplier<ItemStack> stack, int min, int max, int weight) {}

    private static Entry e(Item item, int min, int max, int weight) {
        return new Entry(BuiltInRegistries.ITEM.getKey(item).toString(), () -> new ItemStack(item), min, max, weight);
    }

    private static Entry potion(String which, int min, int max, int weight) {
        Supplier<ItemStack> s = which.equals("regeneration") ? LootTables::splashRegen : LootTables::splashHealing;
        return new Entry("potion:" + which, s, min, max, weight);
    }

    private static Entry e(Item item, int weight) {
        return e(item, 1, 1, weight);
    }

    public static ItemStack splashHealing() {
        return PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING);
    }

    public static ItemStack splashRegen() {
        return PotionContents.createItemStack(Items.SPLASH_POTION, Potions.REGENERATION);
    }

    private static final List<Entry> COMMON = List.of(
            // weapons
            e(Items.WOODEN_SWORD, 6), e(Items.STONE_SWORD, 4),
            e(Items.WOODEN_AXE, 4), e(Items.STONE_AXE, 3),
            e(Items.BOW, 3), e(Items.ARROW, 2, 6, 6),
            e(Items.FISHING_ROD, 3), e(Items.FLINT_AND_STEEL, 2),
            // armour
            e(Items.LEATHER_HELMET, 4), e(Items.LEATHER_CHESTPLATE, 4),
            e(Items.LEATHER_LEGGINGS, 4), e(Items.LEATHER_BOOTS, 4),
            e(Items.CHAINMAIL_HELMET, 2), e(Items.CHAINMAIL_BOOTS, 2),
            // food
            e(Items.BREAD, 1, 3, 8), e(Items.APPLE, 1, 3, 7), e(Items.CARROT, 1, 3, 6),
            e(Items.BAKED_POTATO, 1, 3, 6), e(Items.COOKED_CHICKEN, 1, 2, 5),
            e(Items.BEEF, 1, 3, 5), e(Items.MELON_SLICE, 2, 4, 5), e(Items.COOKIE, 2, 4, 4),
            e(Items.MUSHROOM_STEW, 2),
            // materials
            e(Items.STICK, 1, 3, 5), e(Items.FEATHER, 1, 3, 4), e(Items.FLINT, 1, 2, 3),
            e(Items.STRING, 1, 2, 3), e(Items.IRON_INGOT, 1, 1, 3), e(Items.GOLD_INGOT, 1, 1, 2),
            e(Items.OAK_PLANKS, 4, 8, 4), e(Items.COBWEB, 1, 2, 2),
            e(Items.COMPASS, 1), e(Items.EXPERIENCE_BOTTLE, 1, 3, 2)
    );

    private static final List<Entry> CORNUCOPIA = List.of(
            e(Items.STONE_SWORD, 6), e(Items.IRON_SWORD, 3), e(Items.IRON_AXE, 3),
            e(Items.BOW, 5), e(Items.CROSSBOW, 2), e(Items.ARROW, 4, 10, 7), e(Items.SHIELD, 2),
            e(Items.CHAINMAIL_CHESTPLATE, 4), e(Items.CHAINMAIL_LEGGINGS, 4),
            e(Items.IRON_HELMET, 3), e(Items.IRON_BOOTS, 3),
            e(Items.IRON_CHESTPLATE, 2), e(Items.IRON_LEGGINGS, 2),
            e(Items.COOKED_BEEF, 2, 4, 7), e(Items.COOKED_PORKCHOP, 2, 4, 6), e(Items.BREAD, 2, 4, 6),
            e(Items.GOLDEN_APPLE, 2),
            potion("healing", 1, 1, 2),
            e(Items.ENDER_PEARL, 1), e(Items.IRON_INGOT, 1, 2, 4), e(Items.DIAMOND, 1),
            e(Items.WATER_BUCKET, 1), e(Items.COBWEB, 2, 3, 2)
    );

    private static final List<Entry> FEAST = List.of(
            e(Items.IRON_SWORD, 5), e(Items.DIAMOND_SWORD, 1), e(Items.BOW, 3), e(Items.ARROW, 8, 16, 5),
            e(Items.IRON_HELMET, 4), e(Items.IRON_CHESTPLATE, 4), e(Items.IRON_LEGGINGS, 4), e(Items.IRON_BOOTS, 4),
            e(Items.DIAMOND_HELMET, 1), e(Items.DIAMOND_CHESTPLATE, 1),
            e(Items.GOLDEN_APPLE, 1, 2, 4),
            potion("healing", 1, 2, 4),
            potion("regeneration", 1, 1, 2),
            e(Items.ENDER_PEARL, 1, 2, 3), e(Items.COOKED_BEEF, 4, 6, 5),
            e(Items.EXPERIENCE_BOTTLE, 3, 6, 2), e(Items.DIAMOND, 1, 2, 2)
    );

    // ------------------------------------------------------------ the loot file

    private static final java.util.Map<Tier, List<Entry>> ACTIVE = new java.util.EnumMap<>(Tier.class);

    /** One line of the loot file. */
    public static class FileEntry {
        public String item;
        public int min = 1, max = 1, weight = 1;
    }

    private static java.nio.file.Path path() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("hungergames-loot.json");
    }

    private static List<Entry> defaults(Tier tier) {
        return switch (tier) {
            case COMMON -> COMMON;
            case CORNUCOPIA -> CORNUCOPIA;
            case FEAST -> FEAST;
        };
    }

    /** Loads the loot file, writing the defaults first if it doesn't exist. */
    public static void load() {
        com.google.gson.Gson gson = new com.google.gson.GsonBuilder().setPrettyPrinting().create();
        java.nio.file.Path path = path();
        ACTIVE.clear();
        if (!java.nio.file.Files.exists(path)) {
            java.util.Map<String, List<FileEntry>> out = new java.util.LinkedHashMap<>();
            for (Tier t : Tier.values()) {
                List<FileEntry> list = new ArrayList<>();
                for (Entry e : defaults(t)) {
                    FileEntry f = new FileEntry();
                    f.item = e.id(); f.min = e.min(); f.max = e.max(); f.weight = e.weight();
                    list.add(f);
                }
                out.put(t.name().toLowerCase(), list);
            }
            try {
                java.nio.file.Files.createDirectories(path.getParent());
                java.nio.file.Files.writeString(path, gson.toJson(out));
            } catch (Exception ex) {
                HungerGamesMod.LOGGER.error("Could not write the loot file", ex);
            }
        }
        try (java.io.Reader r = java.nio.file.Files.newBufferedReader(path)) {
            java.util.Map<String, List<FileEntry>> in = gson.fromJson(r,
                    new com.google.gson.reflect.TypeToken<java.util.Map<String, List<FileEntry>>>() {}.getType());
            for (Tier t : Tier.values()) {
                List<FileEntry> list = in == null ? null : in.get(t.name().toLowerCase());
                if (list == null) continue;
                List<Entry> entries = new ArrayList<>();
                for (FileEntry f : list) {
                    Entry e = parse(f);
                    if (e != null) entries.add(e);
                }
                if (!entries.isEmpty()) ACTIVE.put(t, entries);
            }
        } catch (Exception ex) {
            HungerGamesMod.LOGGER.error("Could not read the loot file, using the defaults", ex);
        }
    }

    private static Entry parse(FileEntry f) {
        if (f == null || f.item == null || f.weight <= 0) return null;
        int min = Math.max(1, f.min), max = Math.max(min, f.max);
        if (f.item.startsWith("potion:")) return potion(f.item.substring(7), min, max, f.weight);
        try {
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(f.item));
            if (item == null || item == Items.AIR) {
                HungerGamesMod.LOGGER.warn("Loot file: unknown item '{}', skipped", f.item);
                return null;
            }
            return new Entry(f.item, () -> new ItemStack(item), min, max, f.weight);
        } catch (Exception ex) {
            HungerGamesMod.LOGGER.warn("Loot file: bad item id '{}', skipped", f.item);
            return null;
        }
    }

    private static List<Entry> table(Tier tier) {
        List<Entry> list = ACTIVE.get(tier);
        return list != null ? list : defaults(tier);
    }

    private static int rolls(Tier tier, Random rnd) {
        return switch (tier) {
            case COMMON -> 3 + rnd.nextInt(4);      // 3-6 stacks
            case CORNUCOPIA -> 5 + rnd.nextInt(4);  // 5-8
            case FEAST -> 6 + rnd.nextInt(4);       // 6-9
        };
    }

    /** Clears the container and fills random slots with loot from the tier. */
    public static void fill(Container container, Tier tier, Random rnd) {
        container.clearContent();
        List<Entry> entries = table(tier);
        int totalWeight = entries.stream().mapToInt(Entry::weight).sum();

        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) slots.add(i);
        Collections.shuffle(slots, rnd);

        int rolls = Math.min(rolls(tier, rnd), slots.size());
        for (int r = 0; r < rolls; r++) {
            Entry entry = pick(entries, totalWeight, rnd);
            ItemStack stack = entry.stack().get();
            int count = entry.min() + (entry.max() > entry.min() ? rnd.nextInt(entry.max() - entry.min() + 1) : 0);
            stack.setCount(Math.min(count, stack.getMaxStackSize()));
            container.setItem(slots.get(r), stack);
        }
        container.setChanged();
    }

    private static Entry pick(List<Entry> entries, int totalWeight, Random rnd) {
        int roll = rnd.nextInt(totalWeight);
        for (Entry entry : entries) {
            roll -= entry.weight();
            if (roll < 0) return entry;
        }
        return entries.get(entries.size() - 1);
    }
}
