package dev.lumenmc.graves.gametest;

import dev.lumenmc.graves.Config;
import dev.lumenmc.graves.Grave;
import dev.lumenmc.graves.GraveData;
import dev.lumenmc.graves.Graves;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;

import java.util.List;

/** Headless server test (gradle runServerTest): death, open, break, expiry, keepInventory, void, persistence, deferred placement. */
public class ServerTest implements ModInitializer {
    private int ticks;
    private boolean failed;

    @Override
    public void onInitialize() {
        if (!Boolean.getBoolean("lumengraves.servertest")) return;
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void check(boolean ok, String what) {
        System.out.println("[ServerTest] " + (ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed = true;
    }

    private void tick(MinecraftServer server) {
        if (++ticks < 40) return;
        try {
            run(server);
        } catch (Throwable t) {
            t.printStackTrace();
            failed = true;
        }
        System.out.println("[ServerTest] " + (failed ? "FAILED" : "ALL OK"));
        server.halt(false);
        Runtime.getRuntime().halt(failed ? 1 : 0);
    }

    private static void fill(ServerPlayer p) {
        p.getInventory().clearContent();
        p.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        p.getInventory().add(new ItemStack(Items.COBBLESTONE, 64));
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
    }

    private static int count(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (!p.getInventory().getItem(i).isEmpty()) n++;
        return n;
    }

    private static List<ItemEntity> itemsNear(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(6));
    }

    private static void clearItems(ServerLevel level) {
        level.getEntitiesOfClass(ItemEntity.class, new AABB(-50, -70, -50, 50, 300, 50)).forEach(ItemEntity::discard);
    }

    private void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        ServerPlayer p = FakePlayer.get(level);
        p.setGameMode(GameType.SURVIVAL);
        Config c = Config.INSTANCE;
        c.enabled = true; c.hours = 6; c.maxGraves = 5; c.notify = true; c.searchRadius = 3; c.searchUp = 32; c.dropsNeverDespawn = true;
        GraveData data = Graves.data(server);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, false, server);
        BlockPos base = new BlockPos(0, -60, 0);
        // the test world has no layers: build a stone floor (y=-64..-61) around the origin so the surface is y=-60
        for (int cx = -2; cx <= 3; cx++) for (int cz = -2; cz <= 3; cz++) level.getChunk(cx, cz);
        for (int x = -24; x <= 24; x++) for (int z = -24; z <= 24; z++) for (int y = -64; y <= -61; y++) level.setBlock(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState(), 2);

        // 1) death with items -> grave, nothing on the ground
        clearItems(level);
        fill(p);
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1, "death with items creates one grave");
        Grave g = data.graves.get(0);
        check(g.items.size() == 4, "grave keeps 4 stacks (inventory, armor, offhand): " + g.items.size());
        check(level.getBlockState(g.pos).is(Blocks.PLAYER_HEAD) && g.placed, "grave block is a player head at " + g.pos + " state=" + level.getBlockState(g.pos) + " placed=" + g.placed + " loaded=" + level.isLoaded(g.pos));
        check(itemsNear(level, base).isEmpty(), "no items dropped on the ground");
        check(count(p) == 0, "inventory is empty after death");
        check(g.expires - g.created == 6 * 3_600_000L, "expires in 6 hours");

        // 2) right click recovers everything
        ServerPlayer q = FakePlayer.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Other"));
        q.setGameMode(GameType.SURVIVAL);
        q.getInventory().clearContent();
        q.setPos(2.5, -60, 2.5);
        BlockPos gp = g.pos;
        var hit = new BlockHitResult(Vec3.atCenterOf(gp), Direction.UP, gp, false);
        InteractionResult r = UseBlockCallback.EVENT.invoker().interact(q, level, InteractionHand.MAIN_HAND, hit);
        check(r == InteractionResult.SUCCESS, "another player can open the grave (no protection)");
        check(q.getInventory().contains(s -> s.is(Items.DIAMOND) && s.getCount() == 5) && count(q) == 4, "items are in the inventory");
        check(data.graves.isEmpty() && level.getBlockState(gp).isAir(), "grave and block are gone after opening");

        // 3) full inventory: the rest drops
        clearItems(level);
        for (int i = 0; i < 36; i++) q.getInventory().setItem(i, new ItemStack(Items.DIRT));
        Grave g2 = Graves.create(level, base, q.getUUID(), "Other", List.of(new ItemStack(Items.EMERALD, 3)), null, 0f);
        UseBlockCallback.EVENT.invoker().interact(q, level, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(g2.pos), Direction.UP, g2.pos, false));
        check(itemsNear(level, g2.pos).stream().anyMatch(e -> e.getItem().is(Items.EMERALD)), "what does not fit drops on the ground");
        q.getInventory().clearContent();
        clearItems(level);

        // 4) expiry drops the items, block removed
        Grave g3 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.GOLD_INGOT, 7)), null, 0f);
        BlockPos p3 = g3.pos;
        Graves.tick(server);
        check(data.graves.contains(g3), "a young grave stays");
        g3.expires = System.currentTimeMillis() - 1;
        Graves.tick(server);
        check(!data.graves.contains(g3) && level.getBlockState(p3).isAir(), "expired grave is removed with its block");
        List<ItemEntity> dropped = itemsNear(level, p3);
        check(dropped.size() == 1 && dropped.get(0).getItem().getCount() == 7, "expired grave dropped its items");

        // 5) breaking drops in place and no head item
        clearItems(level);
        Grave g4 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.IRON_INGOT, 2)), null, 0f);
        BlockPos p4 = g4.pos;
        boolean allowed = PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(level, q, p4, level.getBlockState(p4), level.getBlockEntity(p4));
        check(!allowed, "vanilla break is cancelled");
        List<ItemEntity> d4 = itemsNear(level, p4);
        check(d4.size() == 1 && d4.get(0).getItem().is(Items.IRON_INGOT) && data.graves.isEmpty() && level.getBlockState(p4).isAir(), "breaking a grave drops its items only");

        // 6) block removed by something else -> items fall, grave cleaned
        clearItems(level);
        Grave g5 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.COAL, 4)), null, 0f);
        level.setBlock(g5.pos, Blocks.AIR.defaultBlockState(), 3);
        Graves.tick(server);
        check(data.graves.isEmpty() && itemsNear(level, g5.pos).size() == 1, "vanished block releases the items and cleans the grave");

        // 7) keepInventory: no grave
        clearItems(level);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, true, server);
        fill(p);
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.isEmpty() && count(p) == 4, "keepInventory: no grave, items stay");
        level.getGameRules().set(GameRules.KEEP_INVENTORY, false, server);
        p.getInventory().clearContent();

        // 8) no items: no grave
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.isEmpty(), "dying with nothing creates no grave");

        // 9) void death: placed at the nearest valid spot above, inside the world
        fill(p);
        p.setPos(0.5, -200, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1, "void death creates a grave");
        Grave gv = data.graves.get(0);
        check(gv.pos.getY() >= level.getMinY() && level.getBlockState(gv.pos).is(Blocks.PLAYER_HEAD), "void grave is a head inside the world at " + gv.pos);
        check(gv.pos.getY() == -60, "void grave sits on the surface above (y=-60): " + gv.pos.getY());
        Graves.release(level, data, gv, false);
        clearItems(level);

        // 10) enabled=false: vanilla drops
        c.enabled = false;
        fill(p);
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.isEmpty() && !itemsNear(level, base).isEmpty(), "enabled=false: vanilla drop");
        c.enabled = true;
        clearItems(level);

        // 11) maxGraves: the oldest one drops when the limit is reached
        c.maxGraves = 2;
        Grave a = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.STICK)), null, 0f);
        a.expires += 0;
        Grave b = Graves.create(level, base.east(8), p.getUUID(), "P", List.of(new ItemStack(Items.STICK)), null, 0f);
        Graves.create(level, base.east(16), p.getUUID(), "P", List.of(new ItemStack(Items.STICK)), null, 0f);
        check(data.of(p.getUUID()).size() == 2 && !data.graves.contains(a), "maxGraves=2 expires the oldest grave");
        c.maxGraves = 5;
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);

        // 12) persistence: the saved data codec round-trips
        Grave gs = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.APPLE, 12)), null, 90f);
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var tag = GraveData.CODEC.encodeStart(ops, data).getOrThrow();
        GraveData back = GraveData.CODEC.parse(ops, tag).getOrThrow();
        Grave gb = back.at(level.dimension(), gs.pos);
        check(gb != null && gb.owner.equals(p.getUUID()) && gb.expires == gs.expires && gb.placed && gb.rotation == gs.rotation, "grave fields survive save/load");
        check(gb != null && gb.items.size() == 2 && ItemStack.isSameItemSameComponents(gb.items.get(1), new ItemStack(Items.APPLE)) && gb.items.get(1).getCount() == 12, "items survive save/load");
        check(Graves.data(server) == data, "saved data is the same instance for the server");
        Graves.release(level, data, gs, false);
        clearItems(level);

        // 13) chunk not loaded: stored, block placed when the chunk loads
        BlockPos far = new BlockPos(100000, -60, 100000);
        check(!level.isLoaded(far), "far chunk is not loaded");
        Grave gd = Graves.create(level, far, p.getUUID(), "P", List.of(new ItemStack(Items.BREAD, 2)), null, 0f);
        check(gd != null && !gd.placed && data.graves.contains(gd), "grave in an unloaded chunk waits in the saved data");
        Graves.tick(server);
        check(!gd.placed, "tick does not touch unloaded chunks");
        level.getChunk(far.getX() >> 4, far.getZ() >> 4);
        check(level.isLoaded(far), "chunk loaded now");
        Graves.tick(server);
        check(gd.placed && level.getBlockState(gd.pos).is(Blocks.PLAYER_HEAD), "block is created once the chunk is loaded");
        Graves.release(level, data, gd, false);
        clearItems(level);
    }
}
