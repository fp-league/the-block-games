package com.hungergames;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** Sidebar listing the tributes still alive, with their kill counts. */
public class Sidebar {
    private static final String NAME = "hg_tributes";
    private Objective objective;

    public void create(MinecraftServer server) {
        Scoreboard board = server.getScoreboard();
        Objective old = board.getObjective(NAME);
        if (old != null) board.removeObjective(old);
        objective = board.addObjective(
                NAME,
                ObjectiveCriteria.DUMMY,
                Component.literal("THE BLOCK GAMES").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                ObjectiveCriteria.RenderType.INTEGER,
                false,
                null);
        board.setDisplayObjective(DisplaySlot.SIDEBAR, objective);
    }

    public void setKills(MinecraftServer server, String name, int kills) {
        if (objective == null) return;
        server.getScoreboard().getOrCreatePlayerScore(ScoreHolder.forNameOnly(name), objective).set(kills);
    }

    public void remove(MinecraftServer server, String name) {
        if (objective == null) return;
        server.getScoreboard().resetSinglePlayerScore(ScoreHolder.forNameOnly(name), objective);
    }

    public void destroy(MinecraftServer server) {
        if (objective == null) return;
        Scoreboard board = server.getScoreboard();
        if (board.getObjective(NAME) != null) board.removeObjective(objective);
        objective = null;
    }
}
