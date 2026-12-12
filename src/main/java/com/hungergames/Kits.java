package com.hungergames;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Small starting kits. Picked with /hg kit <name> before the match starts. */
public final class Kits {
    private Kits() {}

    public record Kit(String id, String description, Consumer<ServerPlayer> apply) {}

    private static final Map<String, Kit> KITS = new LinkedHashMap<>();

    static {
        add("archer", "Bow and 10 arrows", p -> {
            item(p, new ItemStack(Items.BOW));
            item(p, new ItemStack(Items.ARROW, 10));
        });
        add("warrior", "Wooden sword and leather chestplate", p -> {
            item(p, new ItemStack(Items.WOODEN_SWORD));
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
        });
        add("scout", "Leather helmet and boots, an ender pearl, 3 cooked chicken", p -> {
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
            item(p, new ItemStack(Items.ENDER_PEARL));
            item(p, new ItemStack(Items.COOKED_CHICKEN, 3));
        });
        add("medic", "Golden apple, healing potion, 2 bread", p -> {
            item(p, new ItemStack(Items.GOLDEN_APPLE));
            item(p, LootTables.splashHealing());
            item(p, new ItemStack(Items.BREAD, 2));
        });
        add("hunter", "Fishing rod, flint and steel, 3 cooked porkchops", p -> {
            item(p, new ItemStack(Items.FISHING_ROD));
            item(p, new ItemStack(Items.FLINT_AND_STEEL));
            item(p, new ItemStack(Items.COOKED_PORKCHOP, 3));
        });
        add("builder", "Wooden pickaxe, 32 cobblestone, 2 bread", p -> {
            item(p, new ItemStack(Items.WOODEN_PICKAXE));
            item(p, new ItemStack(Items.COBBLESTONE, 32));
            item(p, new ItemStack(Items.BREAD, 2));
        });
    }

    private static void add(String id, String description, Consumer<ServerPlayer> apply) {
        KITS.put(id, new Kit(id, description, apply));
    }

    private static void item(ServerPlayer p, ItemStack stack) {
        p.getInventory().placeItemBackInInventory(stack);
    }

    public static Set<String> ids() {
        return KITS.keySet();
    }

    public static Kit get(String id) {
        return id == null ? null : KITS.get(id.toLowerCase());
    }

    public static Iterable<Kit> all() {
        return KITS.values();
    }

    /** Gives the chosen kit, if any. */
    public static void give(ServerPlayer player, String kitId) {
        Kit kit = get(kitId);
        if (kit != null) kit.apply().accept(player);
    }
}
