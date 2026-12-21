package com.hungergames;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HungerGamesMod implements ModInitializer {
    public static final String MOD_ID = "hungergames";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        Pictures.folder(); // make config/hungergames/pictures so it's easy to find
        GameManager game = new GameManager(HGConfig.load());

        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess, environment) -> HGCommands.register(dispatcher, game));

        ServerTickEvents.END_SERVER_TICK.register(game::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(game::allowDamage);
        ServerLivingEntityEvents.ALLOW_DEATH.register(game::allowDeath);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> game.onJoin(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> game.onDisconnect(handler.player));
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> game.onUseBlock(player, hand, hit));
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> game.npcs().onUse(player, entity, hand));
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> game.npcs().onEntityLoad(entity));
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> game.allowBreak(player, pos));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> game.shutdown());

        LOGGER.info("The Block Games loaded. May the odds be ever in your favour.");
    }
}
