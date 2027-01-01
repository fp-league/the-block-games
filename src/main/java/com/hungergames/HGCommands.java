package com.hungergames;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * /hg join | leave | kit <name> | kits | gifts | points | sponsor <tribute> <gift> | status
 * /hg start | stop | setcenter | radius <blocks> | reload | arena ...   (operators only)
 */
public final class HGCommands {
    private HGCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, GameManager game) {
        registerEvent(dispatcher, game);
        LiteralCommandNode<CommandSourceStack> hg = dispatcher.register(Commands.literal("hg")
                .executes(ctx -> help(ctx.getSource()))

                // ---- players
                .then(Commands.literal("join").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    if (game.isRunning() && game.phase() != GameManager.Phase.VOTING) return fail(ctx, "A match is already running. You can still sponsor tributes.");
                    if (!game.join(p)) return fail(ctx, "You're already in the lobby.");
                    ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                            Msg.good(p.getScoreboardName() + " volunteered as tribute! (" + game.lobby().size() + " in lobby)"), false);
                    return 1;
                }))
                .then(Commands.literal("leave").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    if (!game.leave(p)) return fail(ctx, "You aren't in the lobby.");
                    return ok(ctx, "You left the lobby.");
                }))
                .then(Commands.literal("kits").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Msg.info("Kits (choose with /hg kit <name>):"), false);
                    for (Kits.Kit kit : Kits.all()) {
                        ctx.getSource().sendSuccess(() -> Component.literal(" - ").withStyle(ChatFormatting.DARK_GRAY)
                                .append(Component.literal(kit.id()).withStyle(ChatFormatting.GOLD))
                                .append(Component.literal(": " + kit.description()).withStyle(ChatFormatting.GRAY)), false);
                    }
                    return 1;
                }))
                .then(Commands.literal("kit")
                        .then(Commands.argument("kit", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Kits.ids(), builder))
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    Kits.Kit kit = Kits.get(StringArgumentType.getString(ctx, "kit"));
                                    if (kit == null) return fail(ctx, "Unknown kit. See /hg kits.");
                                    if (game.isRunning() && game.isAlive(p.getUUID())) return fail(ctx, "Too late, the games have begun.");
                                    game.chooseKit(p, kit.id());
                                    return ok(ctx, "Kit selected: " + kit.id() + " (" + kit.description() + ")");
                                })))
                .then(Commands.literal("gifts").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Msg.info("Sponsor gifts (send with /hg sponsor <tribute> <gift>):"), false);
                    for (Sponsors.Gift gift : Sponsors.gifts()) {
                        ctx.getSource().sendSuccess(() -> Component.literal(" - ").withStyle(ChatFormatting.DARK_GRAY)
                                .append(Component.literal(gift.id()).withStyle(ChatFormatting.LIGHT_PURPLE))
                                .append(Component.literal(" (" + gift.cost() + " pts): " + gift.description()).withStyle(ChatFormatting.GRAY)), false);
                    }
                    return 1;
                }))
                .then(Commands.literal("points").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    return ok(ctx, "You have " + game.sponsors().points(p.getUUID()) + " sponsor points.");
                }))
                .then(Commands.literal("sponsor")
                        .then(Commands.argument("tribute", EntityArgument.player())
                                .then(Commands.argument("gift", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Sponsors.giftIds(), builder))
                                        .executes(ctx -> sponsor(ctx, game)))))
                .then(Commands.literal("status").executes(ctx -> ok(ctx, game.status())))
                .then(Commands.literal("vote")
                        .then(Commands.argument("arena", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(game.config().arenas.keySet(), b))
                                .executes(ctx -> {
                                    String err = game.vote(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "arena"));
                                    return err == null ? 1 : fail(ctx, err);
                                })))
                .then(Commands.literal("train").executes(ctx -> {
                    String err = game.train(ctx.getSource().getPlayerOrException());
                    return err == null ? 1 : fail(ctx, err);
                }))
                .then(Commands.literal("stats")
                        .executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            return statsLine(ctx, game.stats().get(p.getUUID(), p.getScoreboardName()), game.trainingScore(p.getUUID()));
                        })
                        .then(Commands.argument("player", StringArgumentType.word()).executes(ctx -> {
                            Stats.Record r = game.stats().find(StringArgumentType.getString(ctx, "player"));
                            return r == null ? fail(ctx, "No stats for that player yet.") : statsLine(ctx, r, null);
                        })))
                .then(Commands.literal("top")
                        .executes(ctx -> top(ctx, game, "wins"))
                        .then(Commands.argument("by", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(java.util.List.of("wins", "kills", "games"), b))
                                .executes(ctx -> top(ctx, game, StringArgumentType.getString(ctx, "by")))))
                .then(Commands.literal("district")
                        .then(Commands.argument("number", IntegerArgumentType.integer(1, 24)).executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            if (game.isRunning()) return fail(ctx, "Pick your district before the match starts.");
                            int d = IntegerArgumentType.getInteger(ctx, "number");
                            game.chooseDistrict(p, d);
                            String note = game.config().quarterQuell ? "" : " (Quarter Quell is off: turn it on with /hg set quell true)";
                            return ok(ctx, "You'll fight for District " + d + " if there's room." + note);
                        })
                                // operators: put someone else in a district
                                .then(Commands.argument("player", EntityArgument.players())
                                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                        .executes(ctx -> {
                                            if (game.isRunning()) return fail(ctx, "Set districts before the match starts.");
                                            int d = IntegerArgumentType.getInteger(ctx, "number");
                                            int n = 0;
                                            for (ServerPlayer target : EntityArgument.getPlayers(ctx, "player")) {
                                                game.chooseDistrict(target, d);
                                                target.sendSystemMessage(Msg.with(Component.literal("You've been placed in District " + d + "!")
                                                        .withStyle(Districts.colour(d), ChatFormatting.BOLD)));
                                                n++;
                                            }
                                            String note = game.config().quarterQuell ? "" : " Quarter Quell is off: turn it on with /hg set quell true";
                                            final int count = n;
                                            return ok(ctx, (count == 1 ? "Player" : count + " players") + " placed in District " + d + "." + note);
                                        })))
                        .then(Commands.literal("list").executes(ctx -> {
                            var choices = game.districtChoices();
                            if (choices.isEmpty()) return ok(ctx, "Nobody has a district yet: everyone gets one at random when the match starts.");
                            ctx.getSource().sendSuccess(() -> Msg.info("District picks (anyone not listed is placed at random):"), false);
                            java.util.Map<Integer, java.util.List<String>> by = new java.util.TreeMap<>();
                            for (var e : choices.entrySet()) {
                                ServerPlayer pl = ctx.getSource().getServer().getPlayerList().getPlayer(e.getKey());
                                if (pl != null) by.computeIfAbsent(e.getValue(), k -> new java.util.ArrayList<>()).add(pl.getName().getString());
                            }
                            by.forEach((d, names) -> ctx.getSource().sendSuccess(() -> Component.literal("  District " + d + ": " + String.join(", ", names))
                                    .withStyle(Districts.colour(d)), false));
                            return 1;
                        })))

                // ---- settings (operators)
                .then(Commands.literal("settings")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(() -> Msg.info("Settings (change with /hg set <name> <value>):"), false);
                            for (String key : HGConfig.settingNames()) {
                                String line = game.config().get(key);
                                ctx.getSource().sendSuccess(() -> Component.literal(" " + line).withStyle(ChatFormatting.GRAY), false);
                            }
                            ctx.getSource().sendSuccess(() -> Component.literal(" Short names: " + String.join(", ", HGConfig.ALIASES.keySet()))
                                    .withStyle(ChatFormatting.DARK_GRAY), false);
                            return 1;
                        }))
                .then(Commands.literal("set")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("setting", StringArgumentType.word())
                                .suggests((ctx, builder) -> {
                                    java.util.List<String> all = new java.util.ArrayList<>(HGConfig.ALIASES.keySet());
                                    all.addAll(HGConfig.settingNames());
                                    return SharedSuggestionProvider.suggest(all, builder);
                                })
                                .executes(ctx -> {
                                    String line = game.config().get(StringArgumentType.getString(ctx, "setting"));
                                    return line == null ? fail(ctx, "Unknown setting. See /hg settings.") : ok(ctx, line);
                                })
                                .then(Commands.argument("value", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(java.util.List.of("true", "false", "30", "60"), builder))
                                        .executes(ctx -> {
                                            try {
                                                String line = game.config().set(StringArgumentType.getString(ctx, "setting"),
                                                        StringArgumentType.getString(ctx, "value"));
                                                return ok(ctx, "Set " + line + (game.isRunning() ? " (takes effect next match)" : ""));
                                            } catch (IllegalArgumentException e) {
                                                return fail(ctx, e.getMessage());
                                            }
                                        }))))

                // ---- operators
                .then(Commands.literal("start")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            String error = game.start(ctx.getSource());
                            return error == null ? 1 : fail(ctx, error);
                        }))
                .then(Commands.literal("stop")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            if (!game.isRunning()) return fail(ctx, "No match is running.");
                            game.stop();
                            return 1;
                        }))
                .then(Commands.literal("setcenter")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            Vec3 pos = ctx.getSource().getPosition();
                            game.setCenter(pos.x, pos.z);
                            return ok(ctx, "Arena centre set to " + (int) pos.x + ", " + (int) pos.z + ".");
                        }))
                .then(Commands.literal("picture")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> fail(ctx, "Look at a wall and run /hg picture <name> <width> <height>. Pictures go in config/hungergames/pictures."))
                        .then(Commands.literal("list").executes(ctx -> {
                            java.util.List<String> names = Pictures.list();
                            if (names.isEmpty()) return fail(ctx, "No pictures yet. Put PNG or JPG files in config/hungergames/pictures (the folder is there now).");
                            return ok(ctx, "Pictures: " + String.join(", ", names));
                        }))
                        .then(Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.string())
                                .suggests((ctx, b) -> { for (String n : Pictures.list()) b.suggest(n.contains(" ") ? "\"" + n + "\"" : n); return b.buildFuture(); })
                                .then(Commands.argument("width", IntegerArgumentType.integer(1, 16))
                                        .then(Commands.argument("height", IntegerArgumentType.integer(1, 16))
                                                .executes(ctx -> {
                                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                                    String err = Pictures.hang(p, com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name"),
                                                            IntegerArgumentType.getInteger(ctx, "width"), IntegerArgumentType.getInteger(ctx, "height"));
                                                    return err == null ? ok(ctx, "Picture hung! (Break the frames in creative to take it down.)") : fail(ctx, err);
                                                })))))
                .then(Commands.literal("npcs")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            if (!game.config().lobbyBuilt) return fail(ctx, "Build the Capitol first (/hg lobby build).");
                            int n = game.npcs().spawn(ctx.getSource().getServer());
                            return ok(ctx, "Placed " + n + " Capitol NPCs: peacekeepers, crowds, citizens, talkers and shops.");
                        })
                        .then(Commands.literal("remove").executes(ctx -> {
                            game.npcs().remove(ctx.getSource().getServer());
                            return ok(ctx, "All Capitol NPCs removed. /hg npcs brings them back.");
                        })))
                .then(Commands.literal("launchroom")
                        .executes(ctx -> {
                            String err = game.visitLaunchComplex(ctx.getSource().getPlayerOrException(), 0);
                            return err != null ? fail(ctx, err) : ok(ctx, "Welcome to the launch complex.");
                        })
                        .then(Commands.literal("build")
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .executes(ctx -> {
                                    String err = game.buildLaunchComplex(ctx.getSource().getServer());
                                    return err != null ? fail(ctx, err) : ok(ctx, "Building the launch complex under the Dome: 24 launch rooms and a corridor. It takes a minute or two.");
                                }))
                        .then(Commands.argument("room", IntegerArgumentType.integer(1, LaunchComplex.SLOTS)).executes(ctx -> {
                            int n = IntegerArgumentType.getInteger(ctx, "room");
                            String err = game.visitLaunchComplex(ctx.getSource().getPlayerOrException(), n);
                            return err != null ? fail(ctx, err) : ok(ctx, "Launch room " + n + ".");
                        })))
                .then(Commands.literal("president")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name").trim();
                            if (name.isEmpty() || name.length() > 32) return fail(ctx, "Pick a name of 1 to 32 letters.");
                            game.config().presidentName = name;
                            game.config().save();
                            if (game.config().lobbyBuilt && game.config().npcs) game.npcs().spawn(ctx.getSource().getServer());
                            return ok(ctx, "The President is now called " + name + ".");
                        })))
                        .then(Commands.literal("say").then(Commands.argument("speech", StringArgumentType.greedyString()).executes(ctx -> {
                            int n = game.npcs().speech(ctx.getSource().getServer(), StringArgumentType.getString(ctx, "speech"));
                            return ok(ctx, "The President addressed " + n + " player" + (n == 1 ? "" : "s") + " in the Capitol.");
                        }))))
                .then(Commands.literal("watch").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    String err = game.watch(p);
                    return err == null ? ok(ctx, "Welcome to the gallery. Enjoy the show!") : fail(ctx, err);
                }))
                .then(Commands.literal("eventpreset")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            if (game.isRunning()) return fail(ctx, "Stop the match first.");
                            ctx.getSource().sendSuccess(() -> Msg.info("Event settings for 24 players:"), false);
                            for (String line : game.eventPreset()) ctx.getSource().sendSuccess(() -> Component.literal("  - " + line).withStyle(ChatFormatting.GRAY), false);
                            return ok(ctx, "Saved. Now stand where you want the middle and run /hg arena build dome confirm (it takes a while).");
                        }))
                .then(Commands.literal("radius")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("blocks", IntegerArgumentType.integer(30, 2000))
                                .executes(ctx -> {
                                    int radius = IntegerArgumentType.getInteger(ctx, "blocks");
                                    game.setRadius(radius);
                                    return ok(ctx, "Arena radius set to " + radius + " (border " + radius * 2 + ").");
                                })))
                .then(Commands.literal("arena")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            for (String line : game.arenaInfo()) ctx.getSource().sendSuccess(() -> Msg.info(line), false);
                            return 1;
                        })
                        .then(Commands.literal("build")
                                .executes(ctx -> buildWarning(ctx, game, "paradise"))
                                .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.PARADISE)))
                                .then(Commands.literal("paradise")
                                        .executes(ctx -> buildWarning(ctx, game, "paradise"))
                                        .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.PARADISE))))
                                .then(Commands.literal("classic")
                                        .executes(ctx -> buildWarning(ctx, game, "classic"))
                                        .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.CLASSIC))))
                                .then(Commands.literal("first")
                                        .executes(ctx -> buildWarning(ctx, game, "first"))
                                        .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.FIRST))))
                                .then(Commands.literal("tenth")
                                        .executes(ctx -> buildWarning(ctx, game, "tenth"))
                                        .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.TENTH))))
                                .then(Commands.literal("clock")
                                        .executes(ctx -> buildWarning(ctx, game, "clock"))
                                        .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.CLOCK))))
                                .then(Commands.literal("dome")
                                        .executes(ctx -> buildWarning(ctx, game, "dome"))
                                        .then(Commands.literal("confirm").executes(ctx -> build(ctx, game, ArenaLayout.DOME)))))
                        .then(Commands.literal("use")
                                .then(Commands.argument("arena", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(game.config().arenas.keySet(), b))
                                        .executes(ctx -> {
                                            String a = StringArgumentType.getString(ctx, "arena");
                                            return game.useArena(a) ? ok(ctx, "Matches will use the " + a + " arena when there's no vote.")
                                                    : fail(ctx, "No " + a + " arena is built.");
                                        })))
                        .then(Commands.literal("voting")
                                .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                        .executes(ctx -> {
                                            boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on");
                                            game.config().arenaVoting = on;
                                            game.config().save();
                                            return ok(ctx, "Arena voting " + (on ? "on." : "off."));
                                        })))
                        .then(Commands.literal("cornucopia").executes(ctx -> {
                            String error = game.rebuildCornucopia(ctx.getSource());
                            return error == null ? ok(ctx, "The cornucopia has been rebuilt.") : fail(ctx, error);
                        }))
                        .then(Commands.literal("hazards")
                                .then(Commands.argument("on", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                        .executes(ctx -> {
                                            boolean on = com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "on");
                                            game.config().arenaHazards = on;
                                            game.config().save();
                                            return ok(ctx, "Arena hazards " + (on ? "on." : "off."));
                                        })))
                        .then(Commands.literal("forget")
                                .then(Commands.argument("arena", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(game.config().arenas.keySet(), b))
                                        .executes(ctx -> {
                                            if (game.isRunning()) return fail(ctx, "Stop the match first.");
                                            String a = StringArgumentType.getString(ctx, "arena");
                                            return game.forgetArena(a) ? ok(ctx, "Forgot the " + a + " arena (the terrain is left as it is).")
                                                    : fail(ctx, "No " + a + " arena is built.");
                                        }))))
                .then(Commands.literal("lobby")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("build")
                                .executes(ctx -> fail(ctx, "This builds the Capitol hub here, reshaping the land within "
                                        + CapitolPlan.RADIUS + " blocks of you. Run /hg lobby build confirm to go ahead."))
                                .then(Commands.literal("confirm").executes(ctx -> {
                                    String err = game.buildCapitol(ctx.getSource());
                                    return err == null ? 1 : fail(ctx, err);
                                })))
                        .then(Commands.literal("tp").executes(ctx -> {
                            if (!game.config().lobbyBuilt) return fail(ctx, "No lobby built yet: /hg lobby build");
                            game.sendToLobby(ctx.getSource().getPlayerOrException());
                            return 1;
                        })))
                .then(Commands.literal("reload")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> {
                            if (game.isRunning()) return fail(ctx, "Stop the match before reloading the config.");
                            game.reload();
                            return ok(ctx, "Config reloaded.");
                        }))
        );
        // /bg works exactly like /hg
        dispatcher.register(Commands.literal("bg").executes(ctx -> help(ctx.getSource())).redirect(hg));
    }

    private static void registerEvent(CommandDispatcher<CommandSourceStack> dispatcher, GameManager game) {
        dispatcher.register(Commands.literal("event")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> ok(ctx, "Events: " + String.join(", ", GameManager.EVENTS) + ". Use /event <name>."))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(GameManager.EVENTS, builder))
                        .executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name").toLowerCase();
                            String error = game.runEvent(name);
                            return error == null ? ok(ctx, "Event triggered: " + name) : fail(ctx, error);
                        })));
    }

    private static int sponsor(CommandContext<CommandSourceStack> ctx, GameManager game) throws CommandSyntaxException {
        ServerPlayer sender = ctx.getSource().getPlayerOrException();
        ServerPlayer target = EntityArgument.getPlayer(ctx, "tribute");
        Sponsors.Gift gift = Sponsors.gift(StringArgumentType.getString(ctx, "gift"));

        String err = game.sponsor(sender, target, gift);
        if (err != null) return fail(ctx, err);
        return ok(ctx, "Sent " + gift.description() + " to " + target.getScoreboardName() + ". "
                + game.sponsors().points(sender.getUUID()) + " points left.");
    }

    private static int statsLine(CommandContext<CommandSourceStack> ctx, Stats.Record r, Integer score) {
        String best = r.bestPlace == 0 ? "-" : "#" + r.bestPlace;
        ctx.getSource().sendSuccess(() -> Msg.info(r.name + ": " + r.wins + " wins, " + r.kills + " kills, " + r.deaths + " deaths, "
                + r.games + " games, best place " + best + (score != null ? ", training score " + score : "")), false);
        return 1;
    }

    private static int top(CommandContext<CommandSourceStack> ctx, GameManager game, String by) {
        if (!java.util.List.of("wins", "kills", "games").contains(by)) return fail(ctx, "Sort by wins, kills or games.");
        java.util.List<Stats.Record> list = game.stats().top(by, 10);
        if (list.isEmpty()) return fail(ctx, "No stats yet: play a match!");
        ctx.getSource().sendSuccess(() -> Msg.info("Top tributes by " + by + ":"), false);
        int i = 1;
        for (Stats.Record r : list) {
            String line = " #" + (i++) + " " + r.name + ": " + r.wins + " wins, " + r.kills + " kills, " + r.games + " games";
            ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int buildWarning(CommandContext<CommandSourceStack> ctx, GameManager game, String style) {
        return fail(ctx, "This permanently reshapes the land within " + game.config().arenaRadius
                + " blocks of you (set with /hg radius). Best in a fresh world. Run /hg arena build "
                + style + " confirm to go ahead. You can have one of each arena; each needs its own space.");
    }

    private static int build(CommandContext<CommandSourceStack> ctx, GameManager game, String style) {
        String error = game.buildArena(ctx.getSource(), style);
        return error == null ? 1 : fail(ctx, error);
    }

    private static int help(CommandSourceStack source) {
        String[] lines = {
                "/hg join, /hg leave - enter or leave the lobby",
                "/hg kits, /hg kit <name> - choose a starting kit",
                "/hg gifts, /hg points, /hg sponsor <tribute> <gift> - sponsor a tribute",
                "/hg status - match info, /hg district <n> - pick a district (Quarter Quell), /hg district list",
                "Ops: /hg district <n> <player> - put someone in a district",
                "/hg vote <arena> - vote for the arena, /hg train - training for a score",
                "/hg stats [player], /hg top [wins|kills|games] - stats and leaderboard",
                "Ops: /hg start, /hg stop, /hg setcenter, /hg radius <n>, /hg reload, /hg eventpreset",
                "/hg watch - spectators: go to the Dome's viewing gallery",
                "Ops: /hg picture <name> <width> <height> - hang a picture on the wall you're looking at (/hg picture list)",
                "Ops: /hg settings, /hg set <setting> <value>",
                "Ops: /hg lobby build confirm (the Capitol hub), /hg arena use <arena>, /hg arena voting <true/false>",
                "Ops: /hg arena build <first|tenth|paradise|classic|clock> confirm, /hg arena cornucopia, /hg arena hazards <true/false>, /hg arena forget",
                "Ops: /event <volcano|butterflies|squirrels|feast|refill|border|deathmatch|birds|trackerjackers|firewall|hounds|bombs|snakes|...> (Tab shows all)"
        };
        source.sendSuccess(() -> Msg.info("The Block Games commands (/hg or /bg):"), false);
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(" " + line).withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendSuccess(() -> Msg.good(message), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendFailure(Component.literal(message));
        return 0;
    }
}
