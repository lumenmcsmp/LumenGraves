package dev.lumenmc.graves.gametest;

import dev.lumenmc.graves.Config;
import dev.lumenmc.graves.Grave;
import dev.lumenmc.graves.GraveData;
import dev.lumenmc.graves.Graves;
import dev.lumenmc.graves.GravesMenu;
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
        check(c.hours == 12.0, "a fresh server runs with 12 hours");
        c.enabled = true; c.maxGraves = 5; c.notify = true; c.searchRadius = 3; c.searchUp = 32; c.dropsNeverDespawn = true;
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
        check(g.expires - g.created == 12 * 3_600_000L, "expires in 12 hours");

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

        // 11b) the chest menu lists my graves only, nothing can be taken out
        {
            Grave m1 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.STICK)), null, 0f);
            Grave m2 = Graves.create(level, base.east(8), q.getUUID(), "Other", List.of(new ItemStack(Items.STICK)), null, 0f);
            GravesMenu menu = GravesMenu.create(1, p.getInventory(), p);
            check(!menu.getContainer().getItem(0).isEmpty() && menu.getContainer().getItem(1).isEmpty(), "menu: one item for my grave, none for someone else's");
            menu.clicked(0, 0, net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, p);
            check(menu.getCarried().isEmpty() && p.getInventory().isEmpty() && data.graves.contains(m1), "menu: nothing can be taken out and the grave stays");
            Graves.release(level, data, m1, false);
            Graves.release(level, data, m2, false);
            clearItems(level);
        }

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

        slotAndXpTests(server, level, p, q, data, base);

        // 26) vanishing curse: the cursed item is destroyed, never kept in the grave nor dropped; the rest is kept
        clearItems(level);
        fill(p);
        ItemStack cursed = new ItemStack(Items.DIAMOND_SWORD);
        cursed.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.VANISHING_CURSE), 1);
        p.getInventory().add(cursed);
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1 && data.graves.get(0).items.stream().noneMatch(s -> s.is(Items.DIAMOND_SWORD)), "vanishing curse item is not kept in the grave");
        check(data.graves.size() == 1 && data.graves.get(0).items.size() == 4, "the other 4 stacks are kept");
        check(itemsNear(level, base).isEmpty(), "vanishing curse item is not dropped either");
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);

        // 27) two graves at the same death spot: different blocks, each opens on its own, a second click does nothing
        Grave s1 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.STICK, 1)), null, 0f);
        Grave s2 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.COAL, 2)), null, 0f);
        check(!s1.pos.equals(s2.pos) && data.at(level.dimension(), s1.pos) == s1 && data.at(level.dimension(), s2.pos) == s2, "two graves from the same death spot get different blocks");
        q.getInventory().clearContent();
        BlockPos s1p = s1.pos;
        var hit1 = new BlockHitResult(Vec3.atCenterOf(s1p), Direction.UP, s1p, false);
        UseBlockCallback.EVENT.invoker().interact(q, level, InteractionHand.MAIN_HAND, hit1);
        InteractionResult again = UseBlockCallback.EVENT.invoker().interact(q, level, InteractionHand.MAIN_HAND, hit1);
        check(again != InteractionResult.SUCCESS && q.getInventory().countItem(Items.STICK) == 1 && data.graves.contains(s2) && level.getBlockState(s2.pos).is(Blocks.PLAYER_HEAD),
                "double click gives the items once and leaves the other grave alone");
        Graves.release(level, data, s2, false);
        clearItems(level);

        // 28) lava at the death spot: the grave is never placed in lava
        level.setBlock(base, Blocks.LAVA.defaultBlockState(), 3);
        Grave lv = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.STICK)), null, 0f);
        check(lv != null && !lv.pos.equals(base) && !level.getBlockState(lv.pos).is(Blocks.LAVA) && level.getBlockState(lv.pos).is(Blocks.PLAYER_HEAD), "grave next to the lava, not in it");
        Graves.release(level, data, lv, false);
        level.setBlock(base, Blocks.AIR.defaultBlockState(), 3);
        clearItems(level);

        // 29) saved data tolerates an item it cannot decode (removed mod): the other graves and items load, the raw item is kept on re-save
        clearItems(level);
        Grave ga = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.APPLE, 2), new ItemStack(Items.COAL, 4)), null, 0f);
        Grave gb2 = Graves.create(level, base.east(8), p.getUUID(), "P", List.of(new ItemStack(Items.EMERALD, 9)), null, 0f);
        var ops2 = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var tag2 = (net.minecraft.nbt.CompoundTag) GraveData.CODEC.encodeStart(ops2, data).getOrThrow();
        var glist = tag2.getListOrEmpty("graves");
        for (int gi = 0; gi < glist.size(); gi++) {
            var gt = glist.getCompoundOrEmpty(gi);
            if (!gt.getListOrEmpty("items").getCompoundOrEmpty(0).getStringOr("id", "").equals("minecraft:diamond")) continue;
            gt.getListOrEmpty("items").getCompoundOrEmpty(1).putString("id", "gonemod:vanished_item");
            gt.getListOrEmpty("items").getCompoundOrEmpty(2).putString("count", "not a number");
        }
        GraveData loaded = GraveData.CODEC.parse(ops2, tag2).getOrThrow();
        Grave la = loaded.at(level.dimension(), ga.pos);
        Grave lb = loaded.at(level.dimension(), gb2.pos);
        check(loaded.graves.size() == 2 && lb != null && lb.items.size() == 1, "an unreadable item does not stop the other graves from loading");
        check(la != null && la.items.size() == 1 && la.items.get(0).is(Items.DIAMOND) && la.items.get(0).getCount() == 3, "the readable items of that grave load");
        check(la != null && la.lostItems.size() == 2, "the unreadable items are kept raw: " + (la == null ? -1 : la.lostItems.size()));
        var again2 = (net.minecraft.nbt.CompoundTag) GraveData.CODEC.encodeStart(ops2, loaded).getOrThrow();
        boolean kept = false;
        var gl2 = again2.getListOrEmpty("graves");
        for (int gi = 0; gi < gl2.size(); gi++) {
            var its = gl2.getCompoundOrEmpty(gi).getListOrEmpty("items");
            for (int k = 0; k < its.size(); k++) if (its.getCompoundOrEmpty(k).getStringOr("id", "").equals("gonemod:vanished_item")) kept = true;
        }
        check(kept, "re-saving writes the unreadable item back untouched");
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);

        // 30) a failure after the grave was added to the data: no saved grave AND dropped items
        fill(p);
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        Graves.afterAddHook = () -> { throw new IllegalStateException("injected"); };
        p.die(level.damageSources().generic());
        Graves.afterAddHook = null;
        check(data.graves.isEmpty(), "failed grave creation leaves nothing in the saved data");
        check(itemsNear(level, base).size() == 4 && count(p) == 0, "items are dropped once instead: " + itemsNear(level, base).size());
        clearItems(level);

        backpackTests(server, level, p, data, base);
    }

    // ---- LumenBackpacks integration (both mods installed) ----

    private static ItemStack bag() {
        ItemStack b = dev.lumenmc.backpacks.ModItems.backpack();
        java.util.ArrayList<ItemStack> in = new java.util.ArrayList<>();
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(net.minecraft.core.component.DataComponents.CONTAINER,
                net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(new ItemStack(Items.EMERALD, 7))));
        in.add(shulker);
        in.add(new ItemStack(Items.GOLD_INGOT, 33));
        dev.lumenmc.backpacks.BackpackData.write(b, in);
        return b;
    }

    /** Total of one item inside a backpack, looking into its shulkers. */
    private static int inside(ItemStack bag, net.minecraft.world.item.Item what) {
        int n = 0;
        for (ItemStack s : dev.lumenmc.backpacks.BackpackData.read(bag)) {
            if (s.is(what)) n += s.getCount();
            var c = s.get(net.minecraft.core.component.DataComponents.CONTAINER);
            if (c != null) for (ItemStack t : c.nonEmptyItemCopyStream().toList()) if (t.is(what)) n += t.getCount();
        }
        return n;
    }

    private static int bagsOnGround(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item what) {
        int n = 0;
        for (ItemEntity e : itemsNear(level, pos)) if (dev.lumenmc.backpacks.BackpackData.isBackpack(e.getItem())) n += inside(e.getItem(), what);
        return n;
    }


    /** Per-item totals inside a backpack (all slots, looking into shulkers). */
    private static java.util.Map<net.minecraft.world.item.Item, Integer> totals(ItemStack bag) {
        java.util.Map<net.minecraft.world.item.Item, Integer> m = new java.util.HashMap<>();
        for (ItemStack s : dev.lumenmc.backpacks.BackpackData.read(bag)) {
            if (s.isEmpty()) continue;
            m.merge(s.getItem(), s.getCount(), Integer::sum);
            var c = s.get(net.minecraft.core.component.DataComponents.CONTAINER);
            if (c != null) for (ItemStack t : c.nonEmptyItemCopyStream().toList()) m.merge(t.getItem(), t.getCount(), Integer::sum);
        }
        return m;
    }

    /** A 108-slot backpack with items in high slots (&gt;54), a shulker at 100 and tool/power items. */
    private static ItemStack bigBag() {
        ItemStack b = dev.lumenmc.backpacks.ModItems.backpack();
        java.util.ArrayList<ItemStack> in = new java.util.ArrayList<>();
        for (int i = 0; i < dev.lumenmc.backpacks.BackpackLayout.TOTAL; i++) in.add(ItemStack.EMPTY);
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(net.minecraft.core.component.DataComponents.CONTAINER,
                net.minecraft.world.item.component.ItemContainerContents.fromItems(List.of(new ItemStack(Items.EMERALD, 7), new ItemStack(Items.DIAMOND, 3))));
        in.set(100, shulker);
        in.set(107, new ItemStack(Items.GOLD_INGOT, 33));
        in.set(60, new ItemStack(Items.IRON_INGOT, 64));
        in.set(55, new ItemStack(Items.COAL, 12));
        in.set(2, new ItemStack(Items.STICK, 5));
        in.set(dev.lumenmc.backpacks.BackpackLayout.TOOL_SLOT, new ItemStack(Items.DIAMOND_PICKAXE));
        in.set(dev.lumenmc.backpacks.BackpackLayout.POWER_SLOT, new ItemStack(Items.NETHER_STAR));
        dev.lumenmc.backpacks.BackpackData.write(b, in);
        return b;
    }

    private void backpackTests(MinecraftServer server, ServerLevel level, ServerPlayer p, GraveData data, BlockPos base) {
        Config c = Config.INSTANCE;
        check(dev.lumenmc.graves.compat.Backpacks.loaded(), "lumenbackpacks is loaded for the integration tests");
        clearItems(level);
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);

        // 14) death with a worn backpack: it goes in the grave, not on the ground, once
        fill(p);
        dev.lumenmc.backpacks.WornBackpack.set(p, bag());
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1, "death with a worn backpack creates one grave");
        Grave g = data.graves.get(0);
        check(!g.worn.isEmpty() && inside(g.worn, Items.EMERALD) == 7 && inside(g.worn, Items.GOLD_INGOT) == 33, "grave holds the backpack with its shulker contents");
        check(g.items.size() == 4 && g.stacks() == 5, "the other 4 stacks are still there, backpack counted apart");
        check(dev.lumenmc.backpacks.WornBackpack.get(p).isEmpty(), "nothing is worn after death");
        check(bagsOnGround(level, base, Items.GOLD_INGOT) == 0 && itemsNear(level, base).isEmpty(), "LumenBackpacks did not also drop the backpack (no duplication)");

        // 15) persistence of the worn backpack
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var tag = GraveData.CODEC.encodeStart(ops, data).getOrThrow();
        GraveData back = GraveData.CODEC.parse(ops, tag).getOrThrow();
        Grave gb = back.at(level.dimension(), g.pos);
        check(gb != null && inside(gb.worn, Items.EMERALD) == 7 && inside(gb.worn, Items.GOLD_INGOT) == 33, "the backpack survives save/load with its contents");

        // 16) recover: free worn slot + reequipBackpack -> worn again, intact
        ServerPlayer q = FakePlayer.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Other"));
        q.setGameMode(GameType.SURVIVAL);
        q.getInventory().clearContent();
        dev.lumenmc.backpacks.WornBackpack.take(q);
        q.setPos(2.5, -60, 2.5);
        BlockPos gp = g.pos;
        var hit = new BlockHitResult(Vec3.atCenterOf(gp), Direction.UP, gp, false);
        UseBlockCallback.EVENT.invoker().interact(q, level, InteractionHand.MAIN_HAND, hit);
        ItemStack worn = dev.lumenmc.backpacks.WornBackpack.get(q);
        check(inside(worn, Items.EMERALD) == 7 && inside(worn, Items.GOLD_INGOT) == 33, "recovering re-equips the backpack with its contents");
        check(count(q) == 4 && !q.getInventory().contains(s -> dev.lumenmc.backpacks.BackpackData.isBackpack(s)), "backpack not duplicated into the inventory");
        check(data.graves.isEmpty() && bagsOnGround(level, base, Items.GOLD_INGOT) == 0, "grave is gone, nothing on the ground");

        // 17) recover with reequipBackpack=false -> inventory
        dev.lumenmc.backpacks.WornBackpack.take(q);
        q.getInventory().clearContent();
        Grave g2 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.COAL)), bag(), null, 0f);
        c.reequipBackpack = false;
        Graves.claim(q, level, data, g2);
        c.reequipBackpack = true;
        check(dev.lumenmc.backpacks.WornBackpack.get(q).isEmpty() && q.getInventory().contains(s -> dev.lumenmc.backpacks.BackpackData.isBackpack(s) && inside(s, Items.EMERALD) == 7),
                "reequipBackpack=false: the backpack goes to the inventory intact");

        // 18) recover while already wearing one -> the grave keeps its backpack, the worn one is untouched
        q.getInventory().clearContent();
        ItemStack mine = bag();
        dev.lumenmc.backpacks.WornBackpack.set(q, mine);
        Grave g3 = Graves.create(level, base, p.getUUID(), "P", List.of(), bag(), null, 0f);
        Graves.claim(q, level, data, g3);
        check(dev.lumenmc.backpacks.WornBackpack.get(q) == mine && bagCount(q) == 1 && data.graves.contains(g3) && inside(g3.worn, Items.GOLD_INGOT) == 33,
                "already wearing one: the grave keeps the backpack");
        Graves.release(level, data, g3, false);
        clearItems(level);

        // 19) full inventory, no backpack, no re-equip -> falls at the feet
        dev.lumenmc.backpacks.WornBackpack.take(q);
        for (int i = 0; i < q.getInventory().getContainerSize(); i++) q.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
        Grave g4 = Graves.create(level, base, p.getUUID(), "P", List.of(), bag(), null, 0f);
        c.reequipBackpack = false;
        Graves.claim(q, level, data, g4);
        c.reequipBackpack = true;
        check(bagsOnGround(level, q.blockPosition(), Items.GOLD_INGOT) == 33 && data.graves.isEmpty(), "full inventory: the backpack drops at the feet with its contents");
        q.getInventory().clearContent();
        dev.lumenmc.backpacks.WornBackpack.take(q);
        clearItems(level);

        // 20) expiry and breaking drop the backpack as an item
        Grave g5 = Graves.create(level, base, p.getUUID(), "P", List.of(), bag(), null, 0f);
        g5.expires = 0;
        Graves.tick(server);
        check(data.graves.isEmpty() && bagsOnGround(level, base, Items.GOLD_INGOT) == 33 && bagsOnGround(level, base, Items.EMERALD) == 7, "expiry drops the backpack once, intact");
        clearItems(level);
        Grave g6 = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.COAL)), bag(), null, 0f);
        boolean allowed = PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(level, q, g6.pos, level.getBlockState(g6.pos), null);
        check(!allowed && data.graves.isEmpty() && bagsOnGround(level, base, Items.GOLD_INGOT) == 33, "breaking drops the backpack once, intact");
        clearItems(level);

        // 21) a backpack-only death (empty inventory) still makes a grave
        p.getInventory().clearContent();
        dev.lumenmc.backpacks.WornBackpack.set(p, bag());
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1 && data.graves.get(0).items.isEmpty() && !data.graves.get(0).worn.isEmpty(), "only a backpack: still a grave");
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);

        // 22) keepInventory: no grave, backpack stays worn
        ItemStack kept = bag();
        dev.lumenmc.backpacks.WornBackpack.set(p, kept);
        fill(p);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, true, server);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        level.getGameRules().set(GameRules.KEEP_INVENTORY, false, server);
        check(data.graves.isEmpty() && dev.lumenmc.backpacks.WornBackpack.get(p) == kept && itemsNear(level, base).isEmpty(), "keepInventory: no grave, backpack stays worn");
        dev.lumenmc.backpacks.WornBackpack.take(p);
        p.getInventory().clearContent();

        // 23) graves disabled: LumenBackpacks drops its own backpack as before
        c.enabled = false;
        dev.lumenmc.backpacks.WornBackpack.set(p, bag());
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.isEmpty() && bagsOnGround(level, base, Items.GOLD_INGOT) == 33, "enabled=false: backpack dropped by LumenBackpacks, once");
        c.enabled = true;
        clearItems(level);

        // 24) a backpack item in the normal inventory (chest with custom_data) is a plain item: kept intact in the grave, not duplicated
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);
        p.getInventory().clearContent();
        dev.lumenmc.backpacks.WornBackpack.take(p);
        p.getInventory().setItem(3, bag());
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1, "death with a backpack in the inventory creates one grave");
        Grave gi = data.graves.get(0);
        check(gi.worn.isEmpty() && gi.items.stream().filter(dev.lumenmc.backpacks.BackpackData::isBackpack).count() == 1
                && gi.items.stream().filter(dev.lumenmc.backpacks.BackpackData::isBackpack).allMatch(s -> inside(s, Items.EMERALD) == 7 && inside(s, Items.GOLD_INGOT) == 33),
                "inventory backpack is saved in the grave intact, once");
        check(bagsOnGround(level, base, Items.GOLD_INGOT) == 0 && itemsNear(level, base).isEmpty() && !p.getInventory().contains(dev.lumenmc.backpacks.BackpackData::isBackpack),
                "inventory backpack not duplicated on the ground or in the dead player's inventory");
        q.getInventory().clearContent();
        Graves.claim(q, level, data, gi);
        int mine2 = 0;
        for (int i = 0; i < q.getInventory().getContainerSize(); i++) if (dev.lumenmc.backpacks.BackpackData.isBackpack(q.getInventory().getItem(i))) mine2 += inside(q.getInventory().getItem(i), Items.EMERALD);
        check(mine2 == 7 && dev.lumenmc.backpacks.WornBackpack.get(q).isEmpty(), "recovering gives the inventory backpack back once, intact, not worn");
        q.getInventory().clearContent();
        clearItems(level);

        // 25) 0.4.0: a worn 108-slot backpack (items above slot 54, shulker inside, tool + power) survives death and recovery exactly
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        clearItems(level);
        p.getInventory().clearContent();
        q.getInventory().clearContent();
        dev.lumenmc.backpacks.WornBackpack.take(p);
        dev.lumenmc.backpacks.WornBackpack.take(q);
        ItemStack big = bigBag();
        var before = totals(big);
        check(before.get(Items.GOLD_INGOT) == 33 && before.get(Items.EMERALD) == 7 && before.get(Items.NETHER_STAR) == 1, "108-slot fixture is what we think it is");
        dev.lumenmc.backpacks.WornBackpack.set(p, big);
        p.setPos(0.5, -60, 0.5);
        p.setHealth(20);
        p.die(level.damageSources().generic());
        check(data.graves.size() == 1 && !data.graves.get(0).worn.isEmpty(), "108-slot backpack: one grave holding it");
        Grave gBig = data.graves.get(0);
        check(totals(gBig.worn).equals(before), "108-slot backpack in the grave: exact per-item totals " + totals(gBig.worn));
        check(dev.lumenmc.backpacks.BackpackData.read(gBig.worn).get(107).is(Items.GOLD_INGOT) && dev.lumenmc.backpacks.BackpackData.read(gBig.worn).get(100).is(Items.SHULKER_BOX),
                "high slots keep their index in the grave");
        check(bagsOnGround(level, base, Items.GOLD_INGOT) == 0 && itemsNear(level, base).isEmpty(), "108-slot backpack not duplicated on the ground");
        var ops5 = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        GraveData back5 = GraveData.CODEC.parse(ops5, GraveData.CODEC.encodeStart(ops5, data).getOrThrow()).getOrThrow();
        Grave gb5 = back5.at(level.dimension(), gBig.pos);
        check(gb5 != null && totals(gb5.worn).equals(before), "108-slot backpack survives save/load exactly");
        Graves.claim(q, level, data, gBig);
        ItemStack w5 = dev.lumenmc.backpacks.WornBackpack.get(q);
        check(!w5.isEmpty() && totals(w5).equals(before), "recovering re-equips the 108-slot backpack with exact totals");
        check(dev.lumenmc.backpacks.BackpackData.read(w5).get(107).is(Items.GOLD_INGOT) && dev.lumenmc.backpacks.BackpackData.read(w5).get(100).is(Items.SHULKER_BOX)
                && dev.lumenmc.backpacks.BackpackData.read(w5).get(dev.lumenmc.backpacks.BackpackLayout.TOOL_SLOT).is(Items.DIAMOND_PICKAXE),
                "recovered backpack keeps slot positions (storage 107, shulker 100, tool slot)");
        dev.lumenmc.backpacks.WornBackpack.take(q);
        q.getInventory().clearContent();
        clearItems(level);

        oneBackpackTests(server, level, p, q, data, base);
    }

    private static int bagCount(ServerPlayer p) {
        return dev.lumenmc.backpacks.api.Backpacks.count(p);
    }

    private static int orbXp(ServerLevel level, BlockPos pos) {
        int n = 0;
        for (var o : level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new AABB(pos).inflate(8))) {
            var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess());
            o.saveWithoutId(out);
            var tag = out.buildResult();
            n += tag.getIntOr("Value", 0) * tag.getIntOr("Count", 1);
        }
        return n;
    }

    private static void clearOrbs(ServerLevel level) {
        level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new AABB(-50, -70, -50, 50, 300, 50)).forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static void noXp(ServerPlayer who) {
        who.experienceLevel = 0;
        who.experienceProgress = 0;
        who.totalExperience = 0;
    }

    private static void open(ServerPlayer who, ServerLevel level, Grave g) {
        UseBlockCallback.EVENT.invoker().interact(who, level, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(g.pos), Direction.UP, g.pos, false));
    }

    private static void die(ServerPlayer who, ServerLevel level) {
        who.setPos(0.5, -60, 0.5);
        who.setHealth(20);
        who.die(level.damageSources().generic());
    }

    /** 0.4.0: every stack back to its slot, all the experience kept. */
    private void slotAndXpTests(MinecraftServer server, ServerLevel level, ServerPlayer p, ServerPlayer q, GraveData data, BlockPos base) {
        clearItems(level);
        clearOrbs(level);
        p.getInventory().clearContent();
        q.getInventory().clearContent();
        noXp(p);
        noXp(q);
        int[] slots = {3, 8, 20, 35, 36, 39, 40};
        net.minecraft.world.item.Item[] kinds = {Items.STICK, Items.APPLE, Items.COAL, Items.BREAD, Items.IRON_BOOTS, Items.IRON_HELMET, Items.SHIELD};
        for (int i = 0; i < slots.length; i++) p.getInventory().setItem(slots[i], new ItemStack(kinds[i]));
        p.giveExperiencePoints(5000);
        int lvl = p.experienceLevel;
        float progress = p.experienceProgress;
        die(p, level);
        Grave g = data.graves.get(0);
        check(g.xp == 5000 && p.experienceLevel == 0 && orbXp(level, base) == 0, "xp: all of it in the grave, no vanilla orbs (" + g.xp + ", orbs " + orbXp(level, base) + ")");
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var tag = GraveData.CODEC.encodeStart(ops, data).getOrThrow();
        Grave back = GraveData.CODEC.parse(ops, tag).getOrThrow().at(level.dimension(), g.pos);
        check(back.xp == 5000 && back.items.stream().map(back.slots::get).toList().equals(g.items.stream().map(g.slots::get).toList()) && back.slots.size() == 7,
                "slots and xp survive save/load");
        data.graves.set(0, back);
        open(p, level, back);
        boolean placed = true;
        for (int i = 0; i < slots.length; i++) placed &= p.getInventory().getItem(slots[i]).is(kinds[i]);
        check(placed && count(p) == 7, "every stack is back in its own slot (hotbar, inventory, armor, offhand)");
        check(p.experienceLevel == lvl && Math.abs(p.experienceProgress - progress) < 0.01f && data.graves.isEmpty(), "xp given back: level " + p.experienceLevel);

        // occupied slot: goes elsewhere, without taking another stack's slot
        p.getInventory().clearContent();
        noXp(p);
        p.getInventory().setItem(0, new ItemStack(Items.STICK));
        p.getInventory().setItem(1, new ItemStack(Items.APPLE));
        die(p, level);
        g = data.graves.get(0);
        p.getInventory().setItem(0, new ItemStack(Items.DIRT));
        open(p, level, g);
        check(p.getInventory().getItem(0).is(Items.DIRT) && p.getInventory().getItem(1).is(Items.APPLE) && p.getInventory().getItem(2).is(Items.STICK),
                "an occupied slot sends the stack to a free one");

        // curse of binding: back on its owner, only in the inventory for anyone else
        ItemStack bound = new ItemStack(Items.IRON_HELMET);
        bound.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.BINDING_CURSE), 1);
        for (ServerPlayer who : new ServerPlayer[]{p, q}) {
            p.getInventory().clearContent();
            q.getInventory().clearContent();
            p.setItemSlot(EquipmentSlot.HEAD, bound.copy());
            die(p, level);
            open(who, level, data.graves.get(0));
            check(who.getItemBySlot(EquipmentSlot.HEAD).isEmpty() != (who == p) && who.getInventory().countItem(Items.IRON_HELMET) == 1,
                    who == p ? "binding: back on the owner's head" : "binding: someone else only carries it");
        }

        // only experience: still a grave; breaking it drops orbs
        p.getInventory().clearContent();
        noXp(p);
        p.giveExperiencePoints(700);
        die(p, level);
        check(data.graves.size() == 1 && data.graves.get(0).items.isEmpty() && data.graves.get(0).xp == 700 && orbXp(level, base) == 0, "xp alone makes a grave");
        g = data.graves.get(0);
        PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(level, q, g.pos, level.getBlockState(g.pos), level.getBlockEntity(g.pos));
        check(data.graves.isEmpty() && orbXp(level, base) == 700, "breaking drops the experience as orbs: " + orbXp(level, base));
        clearOrbs(level);
        p.giveExperiencePoints(300);
        die(p, level);
        data.graves.get(0).expires = 0;
        Graves.tick(server);
        check(data.graves.isEmpty() && orbXp(level, base) == 300, "expiry drops the experience: " + orbXp(level, base));
        clearOrbs(level);

        // keepInventory and graves off leave experience to vanilla
        noXp(p);
        p.giveExperiencePoints(500);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, true, server);
        die(p, level);
        level.getGameRules().set(GameRules.KEEP_INVENTORY, false, server);
        check(data.graves.isEmpty() && p.totalExperience == 500 && orbXp(level, base) == 0, "keepInventory: experience stays with the player");
        Config.INSTANCE.enabled = false;
        die(p, level);
        Config.INSTANCE.enabled = true;
        check(data.graves.isEmpty() && orbXp(level, base) > 0, "graves off: vanilla orbs");
        clearOrbs(level);
        clearItems(level);
        noXp(p);
        p.getInventory().clearContent();
        q.getInventory().clearContent();
    }

    private static void reset(ServerLevel level, GraveData data, ServerPlayer q) {
        for (Grave x : new java.util.ArrayList<>(data.graves)) Graves.release(level, data, x, false);
        q.getInventory().clearContent();
        dev.lumenmc.backpacks.WornBackpack.take(q);
        clearItems(level);
    }

    private static InteractionResult open(ServerLevel level, ServerPlayer q, Grave g) {
        return UseBlockCallback.EVENT.invoker().interact(q, level, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(g.pos), Direction.UP, g.pos, false));
    }

    // ---- one backpack per player (LumenBackpacks 0.5.0) ----
    private void oneBackpackTests(MinecraftServer server, ServerLevel level, ServerPlayer p, ServerPlayer q, GraveData data, BlockPos base) {
        // 31) a backpack in the inventory (nothing worn): the grave's worn one stays in the grave, the rest is delivered
        reset(level, data, q);
        ItemStack own = dev.lumenmc.backpacks.ModItems.backpack();
        q.getInventory().setItem(10, own);
        Grave g = Graves.create(level, base, p.getUUID(), "P", List.of(new ItemStack(Items.DIAMOND, 5)), bag(), null, 0f);
        open(level, q, g);
        check(dev.lumenmc.backpacks.WornBackpack.get(q).isEmpty() && bagCount(q) == 1, "holding a backpack: the grave one is not equipped");
        check(q.getInventory().countItem(Items.DIAMOND) == 5 && g.items.isEmpty(), "the other items are delivered");
        check(data.graves.contains(g) && level.getBlockState(g.pos).is(Blocks.PLAYER_HEAD) && inside(g.worn, Items.GOLD_INGOT) == 33, "grave and block stay with the backpack");
        open(level, q, g);
        open(level, q, g);
        check(q.getInventory().countItem(Items.DIAMOND) == 5 && bagCount(q) == 1 && inside(g.worn, Items.GOLD_INGOT) == 33 && itemsNear(level, base).isEmpty(),
                "retrying neither loses nor duplicates");
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Grave saved = GraveData.CODEC.parse(ops, GraveData.CODEC.encodeStart(ops, data).getOrThrow()).getOrThrow().at(level.dimension(), g.pos);
        check(saved != null && saved.items.isEmpty() && inside(saved.worn, Items.GOLD_INGOT) == 33, "the kept backpack is saved");
        q.getInventory().setItem(10, ItemStack.EMPTY);
        open(level, q, g);
        check(inside(dev.lumenmc.backpacks.WornBackpack.get(q), Items.GOLD_INGOT) == 33 && bagCount(q) == 1 && !data.graves.contains(g) && itemsNear(level, base).isEmpty(),
                "after putting the other away the backpack is recovered and the grave is gone");

        // 32) wearing one: a backpack among the grave items stays too
        reset(level, data, q);
        dev.lumenmc.backpacks.WornBackpack.set(q, dev.lumenmc.backpacks.ModItems.backpack());
        Grave g2 = Graves.create(level, base, p.getUUID(), "P", List.of(bag(), new ItemStack(Items.COAL, 4)), null, 0f);
        open(level, q, g2);
        check(bagCount(q) == 1 && q.getInventory().countItem(Items.COAL) == 4 && data.graves.contains(g2) && g2.items.size() == 1
                && inside(g2.items.get(0), Items.GOLD_INGOT) == 33 && itemsNear(level, base).isEmpty(), "backpack in the grave items stays when the player wears one");
        // 33) expiry of that grave drops it once
        g2.expires = 0;
        Graves.tick(server);
        check(data.graves.isEmpty() && itemsNear(level, base).size() == 1 && bagsOnGround(level, base, Items.GOLD_INGOT) == 33, "expiry drops the kept backpack once");

        // 34) grave with two backpacks, player with none: the worn one is recovered first, the other waits
        reset(level, data, q);
        Grave g3 = Graves.create(level, base, p.getUUID(), "P", List.of(bigBag()), bag(), null, 0f);
        open(level, q, g3);
        check(bagCount(q) == 1 && inside(dev.lumenmc.backpacks.WornBackpack.get(q), Items.GOLD_INGOT) == 33 && inside(dev.lumenmc.backpacks.WornBackpack.get(q), Items.COAL) == 0
                && data.graves.contains(g3) && g3.worn.isEmpty() && g3.items.size() == 1 && inside(g3.items.get(0), Items.COAL) == 12, "two backpacks: one is delivered, one stays");
        dev.lumenmc.backpacks.WornBackpack.take(q);
        open(level, q, g3);
        check(bagCount(q) == 1 && q.getInventory().contains(s -> dev.lumenmc.backpacks.BackpackData.isBackpack(s) && inside(s, Items.COAL) == 12) && data.graves.isEmpty()
                && itemsNear(level, base).isEmpty(), "the second one is recovered later");

        // 35) full inventory and two backpacks: only one drops at the feet, the other stays in the grave
        reset(level, data, q);
        for (int i = 0; i < 36; i++) q.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
        Grave g4 = Graves.create(level, base, p.getUUID(), "P", List.of(bag()), bag(), null, 0f);
        Config.INSTANCE.reequipBackpack = false;
        Graves.claim(q, level, data, g4);
        Config.INSTANCE.reequipBackpack = true;
        check(bagsOnGround(level, q.blockPosition(), Items.GOLD_INGOT) == 33 && data.graves.contains(g4) && g4.stacks() == 1, "full inventory: never two backpacks dropped on one claim");
        reset(level, data, q);
    }
}
