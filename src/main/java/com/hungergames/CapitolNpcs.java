package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;

/**
 * The people of the Capitol: peacekeepers standing guard, cheering crowds along the parade avenue,
 * citizens strolling the streets, and people to talk to and shop with on the City Circle.
 *
 * They are vanilla mannequins (player-shaped entities with player skins), so players need no mods to
 * see them. Each one has a made-up UUID that says what it is: which "generation" of NPCs it belongs to
 * (bumped every time they are respawned, so stale copies in unloaded chunks get cleared when they load),
 * its role, and its number within that role.
 */
public final class CapitolNpcs {
    enum Role { PEACEKEEPER, CROWD, WALKER, TALKER, SHOP, PREP }

    private static final long MAGIC_HI = 0x7462676EL;   // "tbgn"
    private static final long MAGIC_LO = 0x6E7063L;     // "npc"
    private static final int MAX_PER_ROLE = 128;

    // talkers and shopkeepers stand on the City Circle, radius 21, at these angles (0 = east, 90 = south)
    private static final String[] TALKERS = {"escort", "mentor", "stylist", "president"};
    static final int LAYOUT = 2; // bump when the set of NPCs changes, so servers respawn them once
    private static final int[] TALKER_ANGLES = {110, 345, 0};
    private static final String[] SHOPS = {"kits", "treats", "sponsor"};
    private static final int[] SHOP_ANGLES = {40, 150, 195};

    private static final String[] SKINS = {"wide/steve", "wide/alex", "wide/ari", "wide/efe", "wide/kai", "wide/makena",
            "wide/noor", "wide/sunny", "wide/zuri", "slim/alex", "slim/ari", "slim/efe", "slim/kai", "slim/makena",
            "slim/noor", "slim/steve", "slim/sunny", "slim/zuri"};
    // loud Capitol fashion
    private static final int[] FASHION = {0xFF4FB4, 0x35E0E0, 0x9BFF3A, 0xD13CFF, 0xFFA21F, 0xFFE83A, 0x5C7CFF, 0xFF3A3A,
            0xFFFFFF, 0xB98CFF, 0x3AFF9B, 0xFFC1E3};
    private static final String[] BANNERS = {"pink", "cyan", "lime", "magenta", "orange", "yellow", "light_blue", "red", "purple", "white"};
    private static final String[] FLOWERS = {"pink_tulip", "allium", "cornflower", "poppy", "oxeye_daisy", "", "", ""};

    private static final String[] CITIZEN_LINES = {
            "Have you seen the arena this year? A whole dome! How thrilling!",
            "I've put all my sponsor points on District 7. Don't tell anyone.",
            "The fountain water is imported, you know. Only the best for the Capitol.",
            "Smile, darling! The cameras love a smile.",
            "I simply can't wait for the cannon. It's tradition!",
            "My stylist dyed my hair to match the banners. Do you like it?",
            "Is it true the lifts shoot you straight up into the arena?",
            "Try the sweets at the Treats stall. Divine!",
            "Every year the tributes look braver. Or hungrier.",
            "Hush! The Gamemakers might be listening.",
            "Ooh, a tribute! May I touch your sleeve? For luck!",
            "I watched every single replay of last year's finale. Twice."};
    private static final String[] PEACEKEEPER_LINES = {
            "Move along.", "Keep the peace, tribute.", "No fighting in the Capitol.", "Eyes forward.",
            "Stay inside the city walls.", "The Gamemakers are watching. So am I.", "Report to the City Circle for the Reaping."};
    private static final Map<String, String[]> TALK = Map.of(
            "escort", new String[]{
                    "Welcome, welcome to the Capitol! Isn't it marvellous?",
                    "Click the JOIN sign by the fountain to volunteer for the next Games.",
                    "The Outfitter will sort your kit, and the Stylist will make you unforgettable.",
                    "Visit the Training Center down the avenue for a training score. Sponsors adore a high score!",
                    "And do try to be on time. Manners matter, even here."},
            "mentor", new String[]{
                    "Listen. At the Cornucopia, grab one thing and run. Greedy tributes don't last.",
                    "Chests refill. Remember where they were.",
                    "In the Dome every biome has its own storm. Watch the sky and move early.",
                    "Find water and high ground. The border pushes everyone together in the end.",
                    "Sponsors love a show. Make them like you and the parachutes will come.",
                    "Trust nobody. Well, maybe your district partner. Maybe."},
            "president", new String[]{
                    "Welcome to my Capitol. Do enjoy the fountains.",
                    "The Games remind us all of who keeps the peace. And who does not.",
                    "Every tribute is a story. I simply decide how it ends.",
                    "Hope is a wonderful thing, tribute. In small amounts.",
                    "I do so enjoy a good finale. Don't disappoint me.",
                    "The Peacekeepers tell me you've been behaving. Keep it that way.",
                    "Smile for the cameras. The whole Capitol is watching."},
            "stylist", new String[]{
                    "Hold still, darling, let me look at you... yes. YES.",
                    "There! A whole new look. The crowds will scream.",
                    "Colour is courage, darling. Wear it loud."});

    private final GameManager game;
    private final Random rnd = new Random();
    private final Map<UUID, Double> walkerProgress = new HashMap<>();
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private final Map<UUID, Integer> talkStep = new HashMap<>();
    private final Map<UUID, Long> treatTime = new HashMap<>();
    private final List<Entity> toDiscard = new ArrayList<>();
    private final List<Runnable> nextTick = new ArrayList<>();
    private final Set<UUID> crouching = new HashSet<>();

    public CapitolNpcs(GameManager game) {
        this.game = game;
    }

    // ------------------------------------------------------------------ ids

    private static UUID id(int gen, Role role, int index) {
        return new UUID((MAGIC_HI << 32) | (gen & 0xFFFFFFFFL), (MAGIC_LO << 40) | ((long) role.ordinal() << 16) | index);
    }

    /** True if this is one of our NPCs (of any generation). */
    static boolean isNpc(Entity e) {
        UUID u = e.getUUID();
        return (u.getMostSignificantBits() >>> 32) == MAGIC_HI && (u.getLeastSignificantBits() >>> 40) == MAGIC_LO;
    }

    private static int genOf(Entity e) {
        return (int) e.getUUID().getMostSignificantBits();
    }

    private static Role roleOf(Entity e) {
        int r = (int) ((e.getUUID().getLeastSignificantBits() >>> 16) & 0xFF);
        Role[] roles = Role.values();
        return r < roles.length ? roles[r] : null;
    }

    private static int indexOf(Entity e) {
        return (int) (e.getUUID().getLeastSignificantBits() & 0xFFFF);
    }

    private static String uuidArray(UUID u) {
        long m = u.getMostSignificantBits(), l = u.getLeastSignificantBits();
        return "[I;" + (int) (m >> 32) + "," + (int) m + "," + (int) (l >> 32) + "," + (int) l + "]";
    }

    // ------------------------------------------------------------------ spawning

    private record Spot(Role role, int index, double x, double z, float yaw, String kind) {}

    static float yawTowards(double dx, double dz) {
        return yawFacing(dx, dz);
    }

    private static float yawFacing(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static List<Spot> guardSpots() {
        List<Spot> out = new ArrayList<>();
        int i = 0;
        // either side of the mansion doors, facing the plaza
        out.add(new Spot(Role.PEACEKEEPER, i++, -3, -39, 0, null));
        out.add(new Spot(Role.PEACEKEEPER, i++, 3, -39, 0, null));
        // at the Training Center doors, facing the plaza
        out.add(new Spot(Role.PEACEKEEPER, i++, -4, 65, 180, null));
        out.add(new Spot(Role.PEACEKEEPER, i++, 4, 65, 180, null));
        // lining the parade avenue, facing the red carpet
        for (int z = 34; z <= 58; z += 8) {
            out.add(new Spot(Role.PEACEKEEPER, i++, -4, z, -90, null));
            out.add(new Spot(Role.PEACEKEEPER, i++, 4, z, 90, null));
        }
        // round the City Circle, facing out
        for (int deg : new int[]{30, 150, 210, 330}) {
            double a = Math.toRadians(deg);
            double x = Math.cos(a) * 24.5, z = Math.sin(a) * 24.5;
            out.add(new Spot(Role.PEACEKEEPER, i++, x, z, yawFacing(x, z), null));
        }
        // at the inner gateway arches of the four grand avenues, facing out of the city
        int at = 103;
        for (int k : new int[]{-5, 5}) {
            out.add(new Spot(Role.PEACEKEEPER, i++, k, -at, 180, null));  // north
            out.add(new Spot(Role.PEACEKEEPER, i++, at, k, -90, null));   // east
            out.add(new Spot(Role.PEACEKEEPER, i++, k, at, 0, null));     // south
            out.add(new Spot(Role.PEACEKEEPER, i++, -at, k, 90, null));   // west
        }
        return out;
    }

    private static List<Spot> crowdSpots() {
        List<Spot> out = new ArrayList<>();
        int i = 0;
        // two rows both sides of the parade avenue, facing the carpet
        for (int z = 29; z <= 63; z += 2) {
            out.add(new Spot(Role.CROWD, i++, -10, z, -90, null));
            out.add(new Spot(Role.CROWD, i++, 10, z, 90, null));
            out.add(new Spot(Role.CROWD, i++, -11, z + 1, -90, null));
            out.add(new Spot(Role.CROWD, i++, 11, z + 1, 90, null));
        }
        // an arc on the north of the City Circle, watching the giant screen on the mansion
        for (int deg = 228; deg <= 312; deg += 7) {
            double a = Math.toRadians(deg);
            out.add(new Spot(Role.CROWD, i++, Math.cos(a) * 23, Math.sin(a) * 23, 180, null));
        }
        return out;
    }

    private static List<Spot> standSpots() {
        List<Spot> out = new ArrayList<>();
        for (int k = 0; k < TALKER_ANGLES.length; k++) {
            double a = Math.toRadians(TALKER_ANGLES[k]);
            double x = Math.cos(a) * 21, z = Math.sin(a) * 21;
            out.add(new Spot(Role.TALKER, k, x, z, yawFacing(-x, -z), TALKERS[k]));
        }
        // the President, on the mansion porch in front of the doors, looking down over the plaza
        out.add(new Spot(Role.TALKER, 3, 0, -42, 0, "president"));
        for (int k = 0; k < SHOPS.length; k++) {
            double a = Math.toRadians(SHOP_ANGLES[k]);
            double x = Math.cos(a) * 21, z = Math.sin(a) * 21;
            out.add(new Spot(Role.SHOP, k, x, z, yawFacing(-x, -z), SHOPS[k]));
        }
        return out;
    }

    /** Clears the old NPCs and places a fresh set. Returns how many were placed. */
    public int spawn(MinecraftServer server) {
        HGConfig c = game.config();
        if (!c.lobbyBuilt) return 0;
        ServerLevel level = server.overworld();
        removeLoaded(level);
        c.npcGen++;
        c.npcs = true;
        c.npcLayout = LAYOUT;
        c.save();
        int gen = c.npcGen;
        walkerProgress.clear();
        crouching.clear();

        boolean lite = GameManager.lite;
        int placed = 0;
        for (Spot s : guardSpots()) if (summon(server, level, gen, s)) placed++;
        for (Spot s : standSpots()) if (summon(server, level, gen, s)) placed++;
        int crowdMax = lite ? c.npcCrowd / 2 : c.npcCrowd, crowd = 0;
        List<Spot> cs = crowdSpots();
        // spread the crowd out evenly if there are fewer people than spots
        double step = Math.max(1, cs.size() / (double) Math.max(1, crowdMax));
        for (double k = 0; k < cs.size() && crowd < crowdMax; k += step) {
            if (summon(server, level, gen, cs.get((int) k))) { placed++; crowd++; }
        }
        int walkers = Math.min(MAX_PER_ROLE, lite ? c.npcWalkers / 2 : c.npcWalkers);
        for (int i = 0; i < walkers; i++) {
            double[] p = walkerAt(i, startProgress(i));
            if (summon(server, level, gen, new Spot(Role.WALKER, i, p[0], p[1], (float) p[2], null))) placed++;
        }
        return placed;
    }

    /** Removes every NPC. */
    public void remove(MinecraftServer server) {
        HGConfig c = game.config();
        removeLoaded(server.overworld());
        c.npcGen++; // any copies in unloaded chunks are cleared when they load
        c.npcs = false;
        c.save();
    }

    private void removeLoaded(ServerLevel level) {
        List<Entity> ours = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (isNpc(e) && roleOf(e) != Role.PREP) ours.add(e);
        for (Entity e : ours) e.discard();
    }

    /** Called whenever an entity loads: stale NPCs from an older set are cleared. */
    public void onEntityLoad(Entity e) {
        if (!isNpc(e)) return;
        if (roleOf(e) == Role.PREP) { // launch-room stylists belong to the current launch complex
            HGConfig.ComplexInfo lc = game.config().launchComplex;
            if (lc == null || genOf(e) != lc.gen) toDiscard.add(e);
            return;
        }
        HGConfig c = game.config();
        if (!c.npcs || genOf(e) != c.npcGen) toDiscard.add(e);
    }

    private boolean summon(MinecraftServer server, ServerLevel level, int gen, Spot s) {
        HGConfig c = game.config();
        double x = c.lobbyX + s.x() + 0.5, z = c.lobbyZ + s.z() + 0.5;
        int y = c.lobbyY + 1 + ("president".equals(s.kind()) ? 1 : 0); // the porch is one block up
        BlockPos feet = BlockPos.containing(x, y, z);
        level.getChunk(feet.getX() >> 4, feet.getZ() >> 4); // make sure the chunk is loaded
        if (s.role() == Role.CROWD) {
            // only where there's room: not inside a tree, a lamp or a wall
            if (!clear(level, feet) || !clear(level, feet.above()) || level.getBlockState(feet.below()).isAir()) return false;
        }
        UUID id = id(gen, s.role(), s.index());
        String cmd = String.format(Locale.ROOT, "summon minecraft:mannequin %.2f %d %.2f {UUID:%s,Invulnerable:1b,Silent:1b,NoGravity:1b,immovable:1b,Rotation:[%.1ff,0f],profile:{texture:\"entity/player/%s\"}%s}",
                x, y, z, uuidArray(id), s.yaw(), skin(s), extras(s));
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), cmd);
        } catch (Exception ex) {
            HungerGamesMod.LOGGER.warn("Couldn't place NPC: {}", ex.toString());
            return false;
        }
        return true;
    }

    /** A stylist waiting in a tribute's launch room under the arena. */
    public void prepStylist(MinecraftServer server, ServerLevel level, double x, double y, double z, float yaw, int index, int gen) {
        UUID id = id(gen, Role.PREP, index);
        Entity old = level.getEntity(id);
        if (old != null) old.discard();
        Spot s = new Spot(Role.PREP, index, 0, 0, yaw, "stylist");
        String cmd = String.format(Locale.ROOT, "summon minecraft:mannequin %.2f %.2f %.2f {UUID:%s,Invulnerable:1b,Silent:1b,NoGravity:1b,immovable:1b,Rotation:[%.1ff,0f],profile:{texture:\"entity/player/%s\"}%s}",
                x, y, z, uuidArray(id), yaw, skin(s), extras(s));
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), cmd);
        } catch (Exception ex) {
            HungerGamesMod.LOGGER.warn("Couldn't place a launch-room stylist: {}", ex.toString());
        }
    }

    /** Removes every launch-room stylist. */
    public void clearPrep(ServerLevel level) {
        List<Entity> ours = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (isNpc(e) && roleOf(e) == Role.PREP) ours.add(e);
        for (Entity e : ours) e.discard();
    }

    private static boolean clear(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        return st.getCollisionShape(level, pos).isEmpty() && st.getFluidState().isEmpty();
    }

    private String skin(Spot s) {
        return SKINS[Math.floorMod(s.index() * 7 + s.role().ordinal() * 3, SKINS.length)];
    }

    private String extras(Spot s) {
        StringBuilder b = new StringBuilder();
        int seed = s.index() * 31 + s.role().ordinal() * 7;
        switch (s.role()) {
            case PEACEKEEPER -> {
                b.append(",CustomName:{text:\"Peacekeeper\",color:\"white\",bold:true},description:{text:\"Capitol Guard\",color:\"gray\"}");
                b.append(",equipment:{").append(armour(0xF4F4F4, 0xF4F4F4, 0xF4F4F4, 0x2B2B2B, true))
                        .append(",mainhand:{id:\"minecraft:crossbow\",count:1}}");
            }
            case CROWD, WALKER -> {
                b.append(",hide_description:1b");
                int c1 = FASHION[Math.floorMod(seed, FASHION.length)], c2 = FASHION[Math.floorMod(seed / 3 + 5, FASHION.length)];
                boolean hat = Math.floorMod(seed, 3) == 0; // a wild coloured wig on some
                b.append(",equipment:{").append(armour(c1, c2, c1, c2, hat));
                if (s.role() == Role.CROWD) {
                    b.append(",mainhand:{id:\"minecraft:").append(BANNERS[Math.floorMod(seed, BANNERS.length)]).append("_banner\",count:1}");
                } else {
                    String flower = FLOWERS[Math.floorMod(seed, FLOWERS.length)];
                    if (!flower.isEmpty()) b.append(",mainhand:{id:\"minecraft:").append(flower).append("\",count:1}");
                }
                b.append("}");
            }
            case PREP -> {
                b.append(",CustomName:{text:\"Stylist\",color:\"gold\",bold:true},hide_description:1b");
                int c1 = FASHION[Math.floorMod(seed, FASHION.length)];
                b.append(",equipment:{").append(armour(c1, 0x111111, 0x111111, c1, true))
                        .append(",mainhand:{id:\"minecraft:shears\",count:1}}");
            }
            case TALKER -> {
                if (s.kind().equals("president")) {
                    b.append(",CustomName:{text:\"").append(snbt(game.config().presidentName)).append("\",color:\"gold\",bold:true}")
                            .append(",description:{text:\"Click to talk\",color:\"yellow\"}");
                    b.append(",equipment:{").append(armour(0x111111, 0x1A1A1A, 0x1A1A1A, 0x0A0A0A, false))
                            .append(",mainhand:{id:\"minecraft:writable_book\",count:1},offhand:{id:\"minecraft:golden_sword\",count:1}}");
                    break;
                }
                String title = switch (s.kind()) {
                    case "escort" -> "Escort";
                    case "mentor" -> "Mentor";
                    default -> "Stylist";
                };
                String hold = switch (s.kind()) {
                    case "escort" -> "clock";
                    case "mentor" -> "bow";
                    default -> "shears";
                };
                int c1 = s.kind().equals("mentor") ? 0x4A3A2A : s.kind().equals("escort") ? 0xFF4FB4 : 0xFFD700;
                int c2 = s.kind().equals("mentor") ? 0x2B2B2B : s.kind().equals("escort") ? 0xFFC1E3 : 0x111111;
                b.append(",CustomName:{text:\"").append(title).append("\",color:\"gold\",bold:true}")
                        .append(",description:{text:\"Click to talk\",color:\"yellow\"}");
                b.append(",equipment:{").append(armour(c1, c2, c2, c1, s.kind().equals("escort")))
                        .append(",mainhand:{id:\"minecraft:").append(hold).append("\",count:1}}");
            }
            case SHOP -> {
                String title = switch (s.kind()) {
                    case "kits" -> "Outfitter";
                    case "treats" -> "Capitol Treats";
                    default -> "Sponsor Office";
                };
                String hold = switch (s.kind()) {
                    case "kits" -> "iron_sword";
                    case "treats" -> "cake";
                    default -> "gold_ingot";
                };
                int c1 = s.kind().equals("kits") ? 0x3A5CFF : s.kind().equals("treats") ? 0xFF8AD8 : 0xD13CFF;
                b.append(",CustomName:{text:\"").append(title).append("\",color:\"aqua\",bold:true}")
                        .append(",description:{text:\"Click to shop\",color:\"yellow\"}");
                b.append(",equipment:{").append(armour(c1, 0xFFFFFF, c1, 0xFFFFFF, false))
                        .append(",mainhand:{id:\"minecraft:").append(hold).append("\",count:1}}");
            }
        }
        return b.toString();
    }

    private static String snbt(String text) {
        return text.replace("\\", "").replace("\"", "'");
    }

    private static String armour(int head, int chest, int legs, int feet, boolean withHead) {
        StringBuilder b = new StringBuilder();
        if (withHead) b.append(dyed("head", "leather_helmet", head)).append(",");
        b.append(dyed("chest", "leather_chestplate", chest)).append(",")
                .append(dyed("legs", "leather_leggings", legs)).append(",")
                .append(dyed("feet", "leather_boots", feet));
        return b.toString();
    }

    private static String dyed(String slot, String item, int colour) {
        return slot + ":{id:\"minecraft:" + item + "\",count:1,components:{\"minecraft:dyed_color\":" + colour + "}}";
    }

    // ------------------------------------------------------------------ walking

    private static final int ROUTES = 6;
    private static final double SPEED = 0.11; // blocks per tick: a stroll

    private static double startProgress(int i) {
        return (i / ROUTES) * 37.0 + i * 5.3;
    }

    /** Where walker i is after walking this far: {x, z, yaw}, relative to the Capitol centre. */
    private static double[] walkerAt(int i, double s) {
        int route = i % ROUTES;
        switch (route) {
            case 0, 1, 4, 5 -> { // circles: the City Circle (r 16 and 18) and the ring boulevard (r 92 and 96)
                double r = route == 0 ? 16 : route == 1 ? 18 : route == 4 ? 92 : 96;
                int dir = route % 2 == 0 ? 1 : -1;
                double a = s / r * dir;
                double x = Math.cos(a) * r, z = Math.sin(a) * r;
                double dx = -Math.sin(a) * dir, dz = Math.cos(a) * dir;
                return new double[]{x, z, yawFacing(dx, dz)};
            }
            default -> { // up and down the parade avenue, either side of the carpet
                double len = 36, m = s % (2 * len);
                boolean out = m < len;
                double z = 28 + (out ? m : 2 * len - m);
                double x = route == 2 ? -2 : 2;
                return new double[]{x, z, out ? 0 : 180};
            }
        }
    }

    // ------------------------------------------------------------------ every tick

    public void tick(MinecraftServer server) {
        if (!toDiscard.isEmpty()) {
            for (Entity e : toDiscard) if (!e.isRemoved()) e.discard();
            toDiscard.clear();
        }
        if (!nextTick.isEmpty()) {
            List<Runnable> run = new ArrayList<>(nextTick);
            nextTick.clear();
            run.forEach(Runnable::run);
        }
        HGConfig c = game.config();
        if (!c.lobbyBuilt) return;
        // the first time this version runs on a server with a Capitol, people move in by themselves
        if (c.npcs && c.npcLayout < LAYOUT && server.getTickCount() == 200) {
            int n = spawn(server);
            HungerGamesMod.LOGGER.info("Placed {} Capitol NPCs.", n);
            return;
        }
        if (!c.npcs) return;
        ServerLevel level = server.overworld();
        int gen = c.npcGen;
        double y = c.lobbyY + 1;

        // citizens out for a stroll
        int walkers = Math.min(MAX_PER_ROLE, c.npcWalkers);
        for (int i = 0; i < walkers; i++) {
            UUID id = id(gen, Role.WALKER, i);
            Entity e = level.getEntity(id);
            if (e == null) continue;
            final int idx = i;
            double s = walkerProgress.computeIfAbsent(id, k -> startProgress(idx)) + SPEED;
            double[] p = walkerAt(i, s);
            double x = c.lobbyX + p[0] + 0.5, z = c.lobbyZ + p[1] + 0.5;
            if (!level.hasChunkAt(BlockPos.containing(x, y, z))) continue; // wait at the edge of the loaded world
            walkerProgress.put(id, s);
            e.setPos(x, y, z);
            turn(e, (float) p[2]);
        }

        long t = server.getTickCount();
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return;

        // every five minutes the President addresses everyone near the plaza
        if (t % 6000 == 3000) {
            String[] lines = TALK.get("president");
            speech(server, lines[rnd.nextInt(lines.length)]);
        }

        // guards, talkers and shopkeepers turn their heads to watch people walk past
        if (t % 4 == 0) {
            List<UUID> watchers = new ArrayList<>();
            for (int i = 0; i < guardSpots().size(); i++) watchers.add(id(gen, Role.PEACEKEEPER, i));
            for (int i = 0; i < TALKERS.length; i++) watchers.add(id(gen, Role.TALKER, i));
            for (int i = 0; i < SHOPS.length; i++) watchers.add(id(gen, Role.SHOP, i));
            for (UUID id : watchers) {
                Entity e = level.getEntity(id);
                if (!(e instanceof LivingEntity le)) continue;
                ServerPlayer near = nearest(players, e, roleOf(e) == Role.PEACEKEEPER ? 6 : 8);
                if (near == null) continue;
                le.setYHeadRot(yawFacing(near.getX() - e.getX(), near.getZ() - e.getZ()));
                if (roleOf(e) != Role.PEACEKEEPER) le.setYRot(le.getYHeadRot()); // guards keep their bodies square
            }
        }

        // the crowd cheers whenever someone comes near: waving banners, bobbing, fireworks
        if (t % 10 == 0) {
            int max = crowdSpots().size();
            for (int i = 0; i < max; i++) {
                UUID id = id(gen, Role.CROWD, i);
                Entity e = level.getEntity(id);
                if (!(e instanceof LivingEntity le)) continue;
                ServerPlayer near = nearest(players, e, 14);
                if (near == null) {
                    if (crouching.remove(id)) le.setPose(Pose.STANDING);
                    continue;
                }
                le.setYHeadRot(yawFacing(near.getX() - e.getX(), near.getZ() - e.getZ()));
                if (rnd.nextInt(3) == 0) le.swing(InteractionHand.MAIN_HAND, true);
                if (crouching.remove(id)) le.setPose(Pose.STANDING);
                else if (rnd.nextInt(4) == 0) { le.setPose(Pose.CROUCHING); crouching.add(id); }
                if (rnd.nextInt(60) == 0) {
                    level.sendParticles(ParticleTypes.FIREWORK, e.getX(), e.getY() + 3, e.getZ(), 25, 0.4, 0.4, 0.4, 0.12);
                    level.playSound(null, e.getX(), e.getY() + 3, e.getZ(), SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.NEUTRAL, 0.5f, 1.2f);
                }
            }
        }
    }

    /** The President speaks to everyone in the Capitol's centre (used by /hg president say too). */
    public int speech(MinecraftServer server, String text) {
        HGConfig c = game.config();
        ServerLevel level = server.overworld();
        Entity pres = level.getEntity(id(c.npcGen, Role.TALKER, 3));
        if (pres instanceof LivingEntity le) le.swing(InteractionHand.OFF_HAND, true);
        int heard = 0;
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - (c.lobbyX + 0.5), dz = p.getZ() - (c.lobbyZ - 42 + 0.5);
            if (dx * dx + dz * dz > 90 * 90) continue;
            p.sendSystemMessage(Component.literal("[" + c.presidentName + "] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                    .append(Component.literal(text).withStyle(ChatFormatting.YELLOW, ChatFormatting.ITALIC)));
            Msg.sound(p, SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 0.8f);
            heard++;
        }
        return heard;
    }

    private static void turn(Entity e, float yaw) {
        e.setYRot(yaw);
        if (e instanceof LivingEntity le) {
            le.setYHeadRot(yaw);
            le.setYBodyRot(yaw);
        }
    }

    private static ServerPlayer nearest(List<ServerPlayer> players, Entity e, double range) {
        ServerPlayer best = null;
        double bestD = range * range;
        for (ServerPlayer p : players) {
            if (p.isSpectator()) continue;
            double d = p.distanceToSqr(e);
            if (d < bestD) { bestD = d; best = p; }
        }
        return best;
    }

    // ------------------------------------------------------------------ clicking on people

    public InteractionResult onUse(Player player, Entity entity, InteractionHand hand) {
        if (!isNpc(entity)) return InteractionResult.PASS;
        if (!(player instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS;
        long now = p.level().getGameTime();
        Long last = lastClick.get(p.getUUID());
        if (last != null && now - last < 10) return InteractionResult.SUCCESS;
        lastClick.put(p.getUUID(), now);
        Role role = roleOf(entity);
        if (role == null) return InteractionResult.SUCCESS;
        int index = indexOf(entity);
        switch (role) {
            case PEACEKEEPER -> say(p, "Peacekeeper", ChatFormatting.WHITE, PEACEKEEPER_LINES[rnd.nextInt(PEACEKEEPER_LINES.length)]);
            case CROWD, WALKER -> {
                say(p, "Capitol Citizen", ChatFormatting.LIGHT_PURPLE, CITIZEN_LINES[rnd.nextInt(CITIZEN_LINES.length)]);
                if (entity instanceof LivingEntity le) le.swing(InteractionHand.MAIN_HAND, true);
            }
            case TALKER -> talk(p, index < TALKERS.length ? TALKERS[index] : "escort");
            case PREP -> say(p, "Stylist", ChatFormatting.GOLD, "Don't fidget, darling. You look perfect.");
            case SHOP -> {
                String kind = index < SHOPS.length ? SHOPS[index] : "kits";
                switch (kind) {
                    case "kits" -> openKits(p);
                    case "treats" -> openTreats(p);
                    default -> openSponsor(p);
                }
            }
        }
        return InteractionResult.SUCCESS;
    }

    private static void say(ServerPlayer p, String who, ChatFormatting colour, String line) {
        p.sendSystemMessage(Component.literal("[" + who + "] ").withStyle(colour, ChatFormatting.BOLD)
                .append(Component.literal(line).withStyle(ChatFormatting.WHITE)));
    }

    private void talk(ServerPlayer p, String who) {
        String[] lines = TALK.get(who);
        int step = talkStep.merge(p.getUUID(), 1, Integer::sum) - 1;
        String name = who.equals("president") ? game.config().presidentName
                : who.substring(0, 1).toUpperCase(Locale.ROOT) + who.substring(1);
        if (who.equals("stylist")) {
            say(p, name, ChatFormatting.GOLD, lines[rnd.nextInt(lines.length)]);
            dressUp(p);
            return;
        }
        say(p, name, ChatFormatting.GOLD, lines[Math.floorMod(step, lines.length)]);
    }

    /** The Stylist puts you in a loud Capitol outfit (only between matches, and only over empty or leather slots). */
    private void dressUp(ServerPlayer p) {
        if (game.isRunning() && game.isAlive(p.getUUID())) {
            say(p, "Stylist", ChatFormatting.GOLD, "Not now, darling, you're on camera in the arena!");
            return;
        }
        MinecraftServer server = ((ServerLevel) p.level()).getServer();
        int c1 = FASHION[rnd.nextInt(FASHION.length)], c2 = FASHION[rnd.nextInt(FASHION.length)];
        String[][] parts = {{"head", "leather_helmet"}, {"chest", "leather_chestplate"}, {"legs", "leather_leggings"}, {"feet", "leather_boots"}};
        net.minecraft.world.entity.EquipmentSlot[] slots = {net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
                net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
        for (int k = 0; k < parts.length; k++) {
            ItemStack worn = p.getItemBySlot(slots[k]);
            if (!worn.isEmpty() && !(worn.is(Items.LEATHER_HELMET) || worn.is(Items.LEATHER_CHESTPLATE) || worn.is(Items.LEATHER_LEGGINGS) || worn.is(Items.LEATHER_BOOTS))) continue;
            String cmd = "item replace entity " + p.getStringUUID() + " armor." + parts[k][0] + " with minecraft:" + parts[k][1]
                    + "[dyed_color=" + (k % 2 == 0 ? c1 : c2) + "]";
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
        }
        ServerLevel level = (ServerLevel) p.level();
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.getX(), p.getY() + 1, p.getZ(), 20, 0.4, 0.8, 0.4, 0.02);
        Msg.sound(p, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1f, 1.2f);
    }

    // ------------------------------------------------------------------ shops

    /** A chest-style menu whose items are buttons: clicking one runs the action and takes nothing. */
    static final class ShopMenu extends ChestMenu {
        private final int size;
        private final IntConsumer onClick;

        ShopMenu(int id, Inventory inv, SimpleContainer items, IntConsumer onClick) {
            super(MenuType.GENERIC_9x3, id, inv, items, 3);
            this.size = items.getContainerSize();
            this.onClick = onClick;
        }

        @Override
        public void clicked(int slot, int button, ClickType type, Player player) {
            if (slot >= 0 && slot < size && type == ClickType.PICKUP) onClick.accept(slot);
            sendAllDataToRemote(); // undo whatever the client thought it moved
        }

        @Override
        public ItemStack quickMoveStack(Player player, int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }
    }

    private static ItemStack button(Item item, int count, String name, ChatFormatting colour, String... lore) {
        ItemStack s = new ItemStack(item, count);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(colour, ChatFormatting.BOLD));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) lines.add(Component.literal(l).withStyle(ChatFormatting.GRAY));
        s.set(DataComponents.LORE, new ItemLore(lines));
        return s;
    }

    private void open(ServerPlayer p, String title, SimpleContainer items, IntConsumer onClick) {
        p.openMenu(new SimpleMenuProvider((id, inv, who) -> new ShopMenu(id, inv, items, onClick),
                Component.literal(title).withStyle(ChatFormatting.DARK_PURPLE)));
    }

    private static Item kitIcon(String id) {
        return switch (id) {
            case "archer" -> Items.BOW;
            case "warrior" -> Items.WOODEN_SWORD;
            case "scout" -> Items.ENDER_PEARL;
            case "medic" -> Items.GOLDEN_APPLE;
            case "hunter" -> Items.FISHING_ROD;
            case "builder" -> Items.WOODEN_PICKAXE;
            default -> Items.PAPER;
        };
    }

    private void openKits(ServerPlayer p) {
        SimpleContainer items = new SimpleContainer(27);
        List<String> ids = new ArrayList<>();
        int slot = 10;
        for (Kits.Kit k : Kits.all()) {
            if (slot == 17) slot = 19;
            if (slot > 25) break;
            String name = k.id().substring(0, 1).toUpperCase(Locale.ROOT) + k.id().substring(1);
            items.setItem(slot, button(kitIcon(k.id()), 1, name, ChatFormatting.AQUA, k.description(), "Click to take this kit into the arena"));
            while (ids.size() < slot) ids.add(null);
            ids.add(k.id());
            slot++;
        }
        open(p, "The Outfitter", items, s -> {
            if (s < ids.size() && ids.get(s) != null) {
                game.lobbyAction(p, "kit:" + ids.get(s));
                Msg.sound(p, SoundEvents.ARMOR_EQUIP_IRON.value(), 1f, 1f);
                nextTick.add(p::closeContainer);
            }
        });
    }

    private record Treat(Item item, int count, String name) {}

    private static final Treat[] TREATS = {
            new Treat(Items.FIREWORK_ROCKET, 3, "Celebration Rockets"),
            new Treat(Items.COOKIE, 4, "Capitol Cookies"),
            new Treat(Items.PUMPKIN_PIE, 2, "Pumpkin Pie"),
            new Treat(Items.HONEY_BOTTLE, 1, "Sparkling Honey"),
            new Treat(Items.GLOW_BERRIES, 4, "Glow Berries"),
            new Treat(Items.CAKE, 1, "Victory Cake")};

    private void openTreats(ServerPlayer p) {
        SimpleContainer items = new SimpleContainer(27);
        for (int k = 0; k < TREATS.length; k++) {
            Treat t = TREATS[k];
            items.setItem(10 + k, button(t.item(), t.count(), t.name(), ChatFormatting.LIGHT_PURPLE, "Free for citizens!", "One treat every 15 seconds"));
        }
        open(p, "Capitol Treats", items, s -> {
            int k = s - 10;
            if (k < 0 || k >= TREATS.length) return;
            if (game.isRunning() && game.isAlive(p.getUUID())) {
                p.sendSystemMessage(Msg.bad("No treats for tributes in the arena!"));
                return;
            }
            long now = p.level().getGameTime();
            Long last = treatTime.get(p.getUUID());
            if (last != null && now - last < 300) {
                p.sendSystemMessage(Msg.info("Patience, darling! Another treat in " + (300 - (now - last)) / 20 + "s."));
                return;
            }
            treatTime.put(p.getUUID(), now);
            p.getInventory().placeItemBackInInventory(new ItemStack(TREATS[k].item(), TREATS[k].count()));
            Msg.sound(p, SoundEvents.PLAYER_BURP, 1f, 1.3f);
            p.sendSystemMessage(Msg.good("Enjoy your " + TREATS[k].name() + "!"));
        });
    }

    private void openSponsor(ServerPlayer p) {
        SimpleContainer items = new SimpleContainer(27);
        int pts = game.sponsors().points(p.getUUID());
        items.setItem(4, button(Items.SUNFLOWER, 1, "You have " + pts + " sponsor points", ChatFormatting.GOLD,
                "Spectators earn points while a match runs.", "Pick a gift, then pick a tribute."));
        List<Sponsors.Gift> gifts = new ArrayList<>();
        int slot = 10;
        for (Sponsors.Gift g : Sponsors.gifts()) {
            if (slot == 17) slot = 19;
            if (slot > 25) break;
            ItemStack icon = g.stack().get().copy();
            icon.set(DataComponents.CUSTOM_NAME, Component.literal(g.description()).withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
            icon.set(DataComponents.LORE, new ItemLore(List.of(
                    Component.literal(g.cost() + " points").withStyle(ChatFormatting.GOLD),
                    Component.literal("Click, then choose a tribute").withStyle(ChatFormatting.GRAY))));
            items.setItem(slot, icon);
            while (gifts.size() < slot) gifts.add(null);
            gifts.add(g);
            slot++;
        }
        open(p, "Sponsor Office", items, s -> {
            if (s >= gifts.size() || gifts.get(s) == null) return;
            Sponsors.Gift g = gifts.get(s);
            if (!game.isRunning()) { p.sendSystemMessage(Msg.bad("There's no match running. Come back during the Games!")); return; }
            if (game.isAlive(p.getUUID())) { p.sendSystemMessage(Msg.bad("Tributes can't sponsor. Survive first!")); return; }
            nextTick.add(() -> openTributes(p, g));
        });
    }

    private void openTributes(ServerPlayer p, Sponsors.Gift gift) {
        SimpleContainer items = new SimpleContainer(27);
        List<ServerPlayer> tributes = game.aliveTributes();
        List<UUID> ids = new ArrayList<>();
        for (int k = 0; k < tributes.size() && k < 27; k++) {
            ServerPlayer t = tributes.get(k);
            int cost = game.giftCost(t.getUUID(), gift.cost());
            items.setItem(k, button(Items.NAME_TAG, 1, t.getScoreboardName(), ChatFormatting.YELLOW,
                    "Send " + gift.description(), "Costs " + cost + " points"));
            ids.add(t.getUUID());
        }
        if (ids.isEmpty()) { p.sendSystemMessage(Msg.bad("Nobody is left to sponsor.")); return; }
        open(p, "Send " + gift.description() + " to...", items, s -> {
            if (s >= ids.size()) return;
            ServerPlayer target = ((ServerLevel) p.level()).getServer().getPlayerList().getPlayer(ids.get(s));
            String err = target == null ? "That tribute has gone." : game.sponsor(p, target, gift);
            if (err != null) p.sendSystemMessage(Msg.bad(err));
            else p.sendSystemMessage(Msg.good("Sent " + gift.description() + " to " + target.getScoreboardName() + ". "
                    + game.sponsors().points(p.getUUID()) + " points left."));
            nextTick.add(p::closeContainer);
        });
    }
}
