package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Quarter Quell districts: tributes are paired up (two per district by default). Partners share a
 * coloured name and a [D#] tag, can't hurt each other, start on neighbouring pedestals, and win
 * together if their district is the last one standing.
 */
public class Districts {
    private static final ChatFormatting[] COLOURS = {
            ChatFormatting.RED, ChatFormatting.BLUE, ChatFormatting.GREEN, ChatFormatting.GOLD,
            ChatFormatting.LIGHT_PURPLE, ChatFormatting.AQUA, ChatFormatting.YELLOW, ChatFormatting.DARK_GREEN,
            ChatFormatting.DARK_AQUA, ChatFormatting.DARK_PURPLE, ChatFormatting.DARK_RED, ChatFormatting.DARK_BLUE
    };

    private final Map<UUID, Integer> choice = new HashMap<>();
    private final Map<UUID, Integer> district = new HashMap<>();
    private final Set<Integer> teamsMade = new HashSet<>();

    public static ChatFormatting colour(int d) {
        return COLOURS[(Math.max(1, d) - 1) % COLOURS.length];
    }

    public void choose(UUID id, int d) {
        choice.put(id, d);
    }

    public Integer chosen(UUID id) {
        return choice.get(id);
    }

    public int of(UUID id) {
        return district.getOrDefault(id, 0);
    }

    public boolean same(UUID a, UUID b) {
        int da = of(a);
        return da != 0 && da == of(b);
    }

    public int count() {
        return new HashSet<>(district.values()).size();
    }

    /**
     * Puts every tribute into a district of the given size. Choices (their own, or set by an operator) are kept
     * whatever the number, as long as that district isn't full. Everyone else first tops up districts that have
     * someone in them already, so nobody is left without a partner, then fills the lowest free numbers.
     */
    public void assign(List<ServerPlayer> tributes, int size, Random rnd) {
        district.clear();
        Map<Integer, Integer> filled = new HashMap<>();

        List<ServerPlayer> rest = new ArrayList<>();
        for (ServerPlayer p : tributes) {
            Integer want = choice.get(p.getUUID());
            if (want != null && want >= 1 && filled.getOrDefault(want, 0) < size) {
                district.put(p.getUUID(), want);
                filled.merge(want, 1, Integer::sum);
            } else {
                rest.add(p);
            }
        }
        Collections.shuffle(rest, rnd);
        List<Integer> partFull = new ArrayList<>(filled.keySet());
        Collections.sort(partFull);
        for (ServerPlayer p : rest) {
            int d = -1;
            for (int k : partFull) if (filled.get(k) < size) { d = k; break; }
            if (d < 0) {
                d = 1;
                while (filled.containsKey(d)) d++;
                partFull.add(d);
                Collections.sort(partFull);
            }
            district.put(p.getUUID(), d);
            filled.merge(d, 1, Integer::sum);
        }
        // Order tributes by district so partners get neighbouring pedestals
        tributes.sort((a, b) -> Integer.compare(of(a.getUUID()), of(b.getUUID())));
    }

    public Map<UUID, Integer> choices() {
        return choice;
    }

    /** Coloured vanilla teams: names show in the district colour with a [D#] tag, and no friendly fire. */
    public void createTeams(MinecraftServer server, Map<UUID, String> names) {
        Scoreboard board = server.getScoreboard();
        for (Map.Entry<UUID, Integer> e : district.entrySet()) {
            int d = e.getValue();
            String teamName = "hg_d" + d;
            PlayerTeam team = board.getPlayerTeam(teamName);
            if (team == null) team = board.addPlayerTeam(teamName);
            team.setColor(colour(d));
            team.setAllowFriendlyFire(false);
            team.setPlayerPrefix(Component.literal("[D" + d + "] ").withStyle(colour(d)));
            String name = names.get(e.getKey());
            if (name != null) board.addPlayerToTeam(name, team);
            teamsMade.add(d);
        }
    }

    public void removeTeams(MinecraftServer server) {
        if (server == null) return;
        Scoreboard board = server.getScoreboard();
        for (int d : teamsMade) {
            PlayerTeam team = board.getPlayerTeam("hg_d" + d);
            if (team != null) board.removePlayerTeam(team);
        }
        teamsMade.clear();
        district.clear();
    }
}
