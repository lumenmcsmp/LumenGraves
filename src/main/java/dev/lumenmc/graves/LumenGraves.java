package dev.lumenmc.graves;

import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

import java.util.List;

public final class LumenGraves implements ModInitializer {
    public static final String MODID = "lumengraves";
    private int ticks;

    @Override
    public void onInitialize() {
        Config.reload();

        // right click on a grave: the items go to the player's inventory
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (hand != InteractionHand.MAIN_HAND || !(world instanceof ServerLevel level) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (sp.isSpectator() || sp.isSecondaryUseActive()) return InteractionResult.PASS; // sneak = build next to it as usual
            BlockPos pos = hit.getBlockPos();
            if (!Graves.isGraveBlock(level.getBlockState(pos))) return InteractionResult.PASS;
            GraveData data = Graves.data(level.getServer());
            Grave g = data.at(level.dimension(), pos);
            if (g == null) return InteractionResult.PASS;
            Graves.claim(sp, level, data, g);
            return InteractionResult.SUCCESS;
        });

        // breaking a grave drops its items in place (and not a player head)
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, be) -> {
            if (!(world instanceof ServerLevel level) || !Graves.isGraveBlock(state)) return true;
            GraveData data = Graves.data(level.getServer());
            Grave g = data.at(level.dimension(), pos);
            if (g == null) return true;
            Graves.release(level, data, g, false);
            return false;
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % 20 == 0) Graves.tick(server);
        });

        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> Graves.notifyPending(newPlayer));

        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
                dispatcher.register(Commands.literal("lumengraves").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    String lang = p.clientInformation().language();
                    List<Grave> mine = Graves.data(ctx.getSource().getServer()).of(p.getUUID());
                    if (mine.isEmpty()) {
                        ctx.getSource().sendSuccess(() -> Component.literal(Lang.tr(lang, "lumengraves.list.none")), false);
                        return 0;
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal(Lang.tr(lang, "lumengraves.list.header", mine.size())), false);
                    long now = System.currentTimeMillis();
                    for (Grave g : mine) {
                        String coords = Graves.coords(g.pos);
                        String line = Lang.tr(lang, "lumengraves.list.entry", coords, Graves.dimensionName(lang, g.dimension.identifier().toString()),
                                g.stacks(), Graves.remaining(g.expires - now));
                        ctx.getSource().sendSuccess(() -> Graves.clickable(line, coords, lang), false);
                    }
                    return Command.SINGLE_SUCCESS;
                })));
    }
}
