package com.hungergames;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * All tunable numbers live here. Saved to config/hungergames.json; edit it and run /hg reload.
 * Times are in seconds, counted from the moment the grace period starts.
 */
public class HGConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // Arena
    public int arenaRadius = 120;          // world border starts at 2x this
    public int pedestalRadius = 12;        // how far from the centre tributes start
    public int lootChests = 35;            // chests scattered across the arena
    public int cornucopiaChests = 4;       // high-tier chests in the middle
    public int feastChests = 6;

    // Timeline
    public int countdownSeconds = 10;      // frozen on pedestals
    public int gracePeriodSeconds = 30;    // no PvP
    public int chestRefillAtSeconds = 300;
    public int feastAtSeconds = 480;
    public int feastWarningSeconds = 60;
    public int borderShrinkAtSeconds = 600;
    public int borderShrinkDurationSeconds = 300;
    public int borderFinalSize = 60;

    // Deathmatch: whichever comes first
    public int deathmatchAtSeconds = 900;
    public int deathmatchPlayers = 3;
    public int deathmatchRadius = 10;
    public int deathmatchBorderSize = 40;
    public int deathmatchFinalBorderSize = 10;
    public int deathmatchShrinkSeconds = 120;
    public int deathmatchCountdownSeconds = 5;

    // Start
    public boolean lifts = true;           // tributes rise into the arena on launch lifts under their pedestals
    public int liftSeconds = 6;            // how long the ride up takes
    public boolean pedestalMines = true;   // step off your pedestal before the countdown ends and it explodes

    // Quarter Quell: tributes are paired into districts that fight together
    public boolean quarterQuell = false;
    public int districtSize = 2;

    // The fallen: names of the dead shown in the sky (0 = only with /event fallen)
    public int fallenIntervalSeconds = 300;

    // Players
    public int minPlayers = 2;             // set to 1 to test alone
    public boolean nonParticipantsSpectate = true;
    public int endDelaySeconds = 10;

    // Sponsors
    public int sponsorStartPoints = 3;
    public int sponsorPointIntervalSeconds = 30;

    // Poisoned-paradise arena (built with /hg arena build confirm). Filled in by the builder.
    public boolean arenaBuilt = false;
    public String arenaStyle = "paradise";  // paradise, classic, first or tenth
    public int arenaX = 0;
    public int arenaZ = 0;
    public int arenaBaseY = 64;
    public int arenaBuiltRadius = 120;

    // Arena hazards (only in the built arena)
    public boolean arenaHazards = true;
    /** Low-lag mode for small or free servers: slower, gentler building and fewer mutts at once. */
    public boolean lowLag = false;
    // Capitol NPCs (peacekeepers, crowds, citizens, talkers and shops)
    public boolean npcs = true;
    public int npcCrowd = 48;               // cheering people along the parade avenue
    public int npcWalkers = 18;             // citizens strolling the streets
    public int npcGen = 0;                  // which set of NPCs is current (internal)
    public boolean launchRooms = true;      // tributes start in an underground launch room before their lift
    public int launchRoomSeconds = 30;      // how long they get in the launch room
    public int npcLayout = 0;               // which version of the NPC line-up was placed (internal)
    public String presidentName = "President"; // change with /hg president name <name>
    public int muttFirstAtSeconds = 120;     // 0 = no mutts
    public int muttIntervalSeconds = 130;    // alternates butterflies / squirrels
    public int muttLifetimeSeconds = 45;
    public int eruptionAtSeconds = 420;      // 0 = no eruption
    public int eruptionDurationSeconds = 30;
    public int sabotageGlitchSeconds = 60;
    // Arena hazards, per arena (seconds after the match starts; 0 = never)
    public int trackerJackersAtSeconds = 150;  // 74th: tracker jacker swarms
    public int trackerJackersIntervalSeconds = 180;
    public int fireWallAtSeconds = 330;        // 74th: a wall of fire sweeps the forest
    public int fireWallDurationSeconds = 45;
    public int houndsAtSeconds = 200;          // 1st: Capitol hounds come in through the gates
    public int houndsIntervalSeconds = 200;
    public int bombardAtSeconds = 150;         // 10th: rebel bombs
    public int bombardIntervalSeconds = 150;
    public int snakesAtSeconds = 360;         // 10th Games arena: when the rainbow snakes are released (0 = never)
    public int domeStormSeconds = 90;         // the Dome: a storm sweeps one biome this often
    public int domeStormLengthSeconds = 20;   // ...and lasts this long
    public int clockHourSeconds = 30;         // 75th Games arena: how long each "hour" of the clock lasts
    public int clockHazardSeconds = 20;       // 75th Games arena: how long each hour's hazard runs in its wedge

    // Built arenas: one of each style can exist at once (filled in by /hg arena build)
    public static class ArenaRecord {
        public String style = "paradise";
        public int x, z, baseY = 64, radius = 120;
    }
    public java.util.Map<String, ArenaRecord> arenas = new java.util.LinkedHashMap<>();

    /** An arena build that hasn't finished yet, so it can carry on after a restart. */
    public static class BuildProgress {
        public String style;
        public int x, z, baseY, radius, stage, index;
    }
    public BuildProgress building = null;

    /** The launch complex under the Dome (built with /hg launchroom build). */
    public static class ComplexInfo {
        public int x, z, y, pedestalRadius, gen;
    }
    public ComplexInfo launchComplex = null;
    public String activeArena = "";           // used when voting is off (or only one arena is built)
    public boolean arenaVoting = true;        // with 2+ arenas built, players vote before each match
    public int voteSeconds = 20;

    // Before the match
    public boolean reaping = true;            // the reaping ceremony: tributes' names are drawn one by one
    public int trainingSeconds = 30;          // /hg train: time to hit the 6 training dummies

    // Lobby (built with /hg lobby build)
    public boolean lobbyBuilt = false;
    public int lobbyX = 0, lobbyY = 64, lobbyZ = 0;
    public boolean lobbyOnJoin = true;        // players who join between matches are sent to the lobby

    // Saved arena centre (set with /hg setcenter)
    public boolean hasCenter = false;
    public double centerX = 0;
    public double centerZ = 0;

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("hungergames.json");
    }

    public static HGConfig load() {
        Path path = path();
        HGConfig config = null;
        if (Files.exists(path)) {
            try (Reader reader = Files.newBufferedReader(path)) {
                config = GSON.fromJson(reader, HGConfig.class);
            } catch (Exception e) {
                HungerGamesMod.LOGGER.error("Could not read {}, using defaults", path, e);
            }
        }
        if (config == null) config = new HGConfig();
        // Older configs kept a single arena in arenaX/arenaZ/...: move it into the arenas list
        if (config.arenaBuilt && (config.arenas == null || config.arenas.isEmpty())) {
            ArenaRecord r = new ArenaRecord();
            r.style = config.arenaStyle; r.x = config.arenaX; r.z = config.arenaZ;
            r.baseY = config.arenaBaseY; r.radius = config.arenaBuiltRadius;
            if (config.arenas == null) config.arenas = new java.util.LinkedHashMap<>();
            config.arenas.put(r.style, r);
            config.activeArena = r.style;
        }
        config.arenaBuilt = false;
        config.sanitize();
        config.save(); // writes any new fields back out
        return config;
    }

    public void save() {
        try {
            Files.createDirectories(path().getParent());
            try (Writer writer = Files.newBufferedWriter(path())) {
                GSON.toJson(this, writer);
            }
        } catch (Exception e) {
            HungerGamesMod.LOGGER.error("Could not save config", e);
        }
    }

    // ------------------------------------------------------------ built arenas

    public java.util.List<ArenaLayout> layouts() {
        java.util.List<ArenaLayout> list = new java.util.ArrayList<>();
        for (ArenaRecord r : arenas.values()) list.add(new ArenaLayout(r.x, r.z, r.baseY, r.radius, r.style));
        return list;
    }

    public ArenaLayout layout(String style) {
        ArenaRecord r = arenas.get(style);
        return r == null ? null : new ArenaLayout(r.x, r.z, r.baseY, r.radius, r.style);
    }

    /** The arena used when there's no vote: the one set with /hg arena use, else the last one built. */
    public ArenaLayout activeLayout() {
        if (arenas.containsKey(activeArena)) return layout(activeArena);
        ArenaLayout last = null;
        for (ArenaLayout a : layouts()) last = a;
        return last;
    }

    // ------------------------------------------------------------ in-game settings (/hg set)

    /** Internal fields that /hg set must not touch. */
    private static final java.util.Set<String> HIDDEN = java.util.Set.of("building", "npcGen", "npcLayout",
            "arenaBuilt", "arenaX", "arenaZ", "arenaBaseY", "arenaBuiltRadius", "arenaStyle",
            "lobbyBuilt", "lobbyX", "lobbyY", "lobbyZ",
            "hasCenter", "centerX", "centerZ");

    /** Short names for the most used settings. */
    public static final java.util.Map<String, String> ALIASES = java.util.Map.ofEntries(
            java.util.Map.entry("grace", "gracePeriodSeconds"),
            java.util.Map.entry("countdown", "countdownSeconds"),
            java.util.Map.entry("radius", "arenaRadius"),
            java.util.Map.entry("minplayers", "minPlayers"),
            java.util.Map.entry("quell", "quarterQuell"),
            java.util.Map.entry("mines", "pedestalMines"),
            java.util.Map.entry("chests", "lootChests"),
            java.util.Map.entry("cornucopia", "cornucopiaChests"),
            java.util.Map.entry("hazards", "arenaHazards"),
            java.util.Map.entry("fallen", "fallenIntervalSeconds"),
            java.util.Map.entry("storms", "domeStormSeconds"),
            java.util.Map.entry("lift", "lifts"),
            java.util.Map.entry("lite", "lowLag"),
            java.util.Map.entry("lowlag", "lowLag"),
            java.util.Map.entry("lag", "lowLag"),
            java.util.Map.entry("crowd", "npcCrowd"),
            java.util.Map.entry("rooms", "launchRooms"),
            java.util.Map.entry("roomtime", "launchRoomSeconds"),
            java.util.Map.entry("walkers", "npcWalkers"));

    /** Every setting /hg set can change, in file order. */
    public static java.util.List<String> settingNames() {
        java.util.List<String> list = new java.util.ArrayList<>();
        for (java.lang.reflect.Field f : HGConfig.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || HIDDEN.contains(f.getName())) continue;
            if (f.getType() == int.class || f.getType() == boolean.class) list.add(f.getName());
        }
        return list;
    }

    private static java.lang.reflect.Field field(String key) {
        String name = ALIASES.getOrDefault(key.toLowerCase(), key);
        for (java.lang.reflect.Field f : HGConfig.class.getFields()) {
            if (f.getName().equalsIgnoreCase(name) && !HIDDEN.contains(f.getName())
                    && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) return f;
        }
        return null;
    }

    /** Current value of a setting, or null if there's no such setting. */
    public String get(String key) {
        java.lang.reflect.Field f = field(key);
        if (f == null) return null;
        try {
            return f.getName() + " = " + f.get(this);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    /** Changes and saves a setting. Returns a message for the player; throws on bad input. */
    public String set(String key, String value) {
        java.lang.reflect.Field f = field(key);
        if (f == null) throw new IllegalArgumentException("Unknown setting '" + key + "'. See /hg settings.");
        try {
            if (f.getType() == int.class) {
                f.setInt(this, Integer.parseInt(value.trim()));
            } else if (f.getType() == boolean.class) {
                String v = value.trim().toLowerCase();
                boolean b;
                if (v.equals("true") || v.equals("on") || v.equals("yes")) b = true;
                else if (v.equals("false") || v.equals("off") || v.equals("no")) b = false;
                else throw new IllegalArgumentException(f.getName() + " needs true or false.");
                f.setBoolean(this, b);
            } else {
                throw new IllegalArgumentException("That setting can't be changed here.");
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(f.getName() + " needs a whole number.");
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("That setting can't be changed.");
        }
        sanitize();
        save();
        return get(f.getName());
    }

    void sanitize() {
        arenaRadius = Math.max(30, arenaRadius);
        pedestalRadius = Math.max(4, Math.min(pedestalRadius, arenaRadius - 10));
        countdownSeconds = Math.max(1, countdownSeconds);
        deathmatchCountdownSeconds = Math.max(1, deathmatchCountdownSeconds);
        borderShrinkDurationSeconds = Math.max(1, borderShrinkDurationSeconds);
        deathmatchShrinkSeconds = Math.max(1, deathmatchShrinkSeconds);
        sponsorPointIntervalSeconds = Math.max(1, sponsorPointIntervalSeconds);
        minPlayers = Math.max(1, minPlayers);
        districtSize = Math.max(2, districtSize);
        fallenIntervalSeconds = Math.max(0, fallenIntervalSeconds);
        if (!java.util.Set.of("classic", "first", "tenth", "clock", "dome").contains(arenaStyle)) arenaStyle = "paradise";
        if (arenas == null) arenas = new java.util.LinkedHashMap<>();
        if (activeArena == null) activeArena = "";
        voteSeconds = Math.max(5, voteSeconds);
        clockHourSeconds = Math.max(10, clockHourSeconds);
        clockHazardSeconds = Math.max(5, Math.min(clockHazardSeconds, clockHourSeconds));
        trainingSeconds = Math.max(10, trainingSeconds);
    }
}
