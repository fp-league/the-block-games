package com.hungergames;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Spectators (eliminated tributes and anyone not playing) earn sponsor points over time and spend
 * them sending gifts to living tributes with /hg sponsor <tribute> <gift>.
 */
public class Sponsors {
    public record Gift(String id, int cost, String description, Supplier<ItemStack> stack) {}

    private static final Map<String, Gift> GIFTS = new LinkedHashMap<>();

    static {
        add("bread", 1, "4 bread", () -> new ItemStack(Items.BREAD, 4));
        add("steak", 2, "4 steak", () -> new ItemStack(Items.COOKED_BEEF, 4));
        add("arrows", 2, "12 arrows", () -> new ItemStack(Items.ARROW, 12));
        add("flint", 2, "Flint and steel", () -> new ItemStack(Items.FLINT_AND_STEEL));
        add("potion", 3, "Splash potion of healing", LootTables::splashHealing);
        add("sword", 4, "Iron sword", () -> new ItemStack(Items.IRON_SWORD));
        add("pearl", 4, "Ender pearl", () -> new ItemStack(Items.ENDER_PEARL));
        add("armor", 5, "Iron chestplate", () -> new ItemStack(Items.IRON_CHESTPLATE));
        add("gapple", 6, "Golden apple", () -> new ItemStack(Items.GOLDEN_APPLE));
    }

    private static void add(String id, int cost, String description, Supplier<ItemStack> stack) {
        GIFTS.put(id, new Gift(id, cost, description, stack));
    }

    public static Gift gift(String id) {
        return id == null ? null : GIFTS.get(id.toLowerCase());
    }

    public static Iterable<Gift> gifts() {
        return GIFTS.values();
    }

    public static Iterable<String> giftIds() {
        return GIFTS.keySet();
    }

    private final Map<UUID, Integer> points = new HashMap<>();

    public int points(UUID id) {
        return points.getOrDefault(id, 0);
    }

    public void grant(UUID id, int amount) {
        points.merge(id, amount, Integer::sum);
    }

    /** Takes the points if the player can afford it. */
    public boolean spend(UUID id, int amount) {
        int have = points(id);
        if (have < amount) return false;
        points.put(id, have - amount);
        return true;
    }

    public void clear() {
        points.clear();
    }
}
