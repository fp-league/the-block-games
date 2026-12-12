package com.hungergames;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Career stats for every player, saved to config/hungergames-stats.json. */
public class Stats {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static class Record {
        public String name = "?";
        public int games, wins, kills, deaths;
        public int bestPlace; // 0 = none yet

        public double kd() {
            return deaths == 0 ? kills : kills / (double) deaths;
        }
    }

    private final Map<String, Record> records = new HashMap<>();

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("hungergames-stats.json");
    }

    public void load() {
        records.clear();
        if (!Files.exists(path())) return;
        try (Reader r = Files.newBufferedReader(path())) {
            Map<String, Record> loaded = GSON.fromJson(r, new TypeToken<Map<String, Record>>() {}.getType());
            if (loaded != null) records.putAll(loaded);
        } catch (Exception e) {
            HungerGamesMod.LOGGER.error("Could not read stats", e);
        }
    }

    public void save() {
        try {
            Files.createDirectories(path().getParent());
            try (Writer w = Files.newBufferedWriter(path())) {
                GSON.toJson(records, w);
            }
        } catch (Exception e) {
            HungerGamesMod.LOGGER.error("Could not save stats", e);
        }
    }

    public Record get(UUID id, String name) {
        Record r = records.computeIfAbsent(id.toString(), k -> new Record());
        if (name != null) r.name = name;
        return r;
    }

    public Record find(String name) {
        for (Record r : records.values()) if (r.name.equalsIgnoreCase(name)) return r;
        return null;
    }

    public void played(UUID id, String name) { get(id, name).games++; }
    public void kill(UUID id, String name) { get(id, name).kills++; }

    public void died(UUID id, String name, int place) {
        Record r = get(id, name);
        r.deaths++;
        if (r.bestPlace == 0 || place < r.bestPlace) r.bestPlace = place;
    }

    public void won(UUID id, String name) {
        Record r = get(id, name);
        r.wins++;
        r.bestPlace = 1;
    }

    /** Top players by "wins", "kills" or "games". */
    public List<Record> top(String by, int limit) {
        List<Record> list = new ArrayList<>(records.values());
        Comparator<Record> c = switch (by) {
            case "kills" -> Comparator.comparingInt((Record r) -> r.kills);
            case "games" -> Comparator.comparingInt((Record r) -> r.games);
            default -> Comparator.comparingInt((Record r) -> r.wins).thenComparingInt(r -> r.kills);
        };
        list.sort(c.reversed());
        return list.subList(0, Math.min(limit, list.size()));
    }
}
