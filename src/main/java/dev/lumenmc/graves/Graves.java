package dev.lumenmc.graves;

import com.mojang.authlib.GameProfile;
import dev.lumenmc.graves.compat.Backpacks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.ChatFormatting;

import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** The grave logic: create on death, open, break, expire, place when the chunk loads. */
public final class Graves {
    private Graves() {}

    /** Test only: runs right after a new grave is added to the saved data. */
    public static volatile Runnable afterAddHook;

    public static GraveData data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(GraveData.TYPE);
    }

    public static boolean isGraveBlock(BlockState s) {
        return s.is(Blocks.PLAYER_HEAD);
    }

    // ---------------------------------------------------------------- death

    /**
     * Called instead of Inventory.dropAll when a player dies without keepInventory. Takes everything the player carries, and their experience, into a
     * grave and returns true, or returns false (nothing is touched) when graves are off or there is nothing to keep.
     */
    public static boolean capture(ServerPlayer p) {
        if (!Config.INSTANCE.enabled) return false;
        Inventory inv = p.getInventory();
        ItemStack worn = Backpacks.takeWorn(p); // LumenBackpacks drops it in its own death hook, which runs after this one: nothing is left to drop twice
        List<ItemStack> items = new ArrayList<>();
        Map<ItemStack, Integer> slots = new IdentityHashMap<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            ItemStack copy = s.copy();
            items.add(copy);
            slots.put(copy, i);
        }
        int xp = p.isSpectator() ? 0 : totalXp(p.experienceLevel, p.experienceProgress, p.getXpNeededForNextLevel());
        if (items.isEmpty() && worn.isEmpty() && xp == 0) return false;
        inv.clearContent();
        ServerLevel level = (ServerLevel) p.level();
        try {
            Grave g = create(level, p.blockPosition(), p.getUUID(), p.getGameProfile().name(), items, worn, p, p.getYRot());
            if (g != null) {
                g.slots.putAll(slots);
                g.xp = xp;
                data(level.getServer()).setDirty();
                // vanilla drops the death orbs right after this, from the level: with none left there is nothing to drop twice
                p.experienceLevel = 0;
                p.experienceProgress = 0;
                p.totalExperience = 0;
                if (!data(level.getServer()).graves.contains(g)) dropXp(level, g); // it could not be placed and was released at once
            }
        } catch (Throwable t) {
            // never lose a player's items: fall back to the vanilla drop
            System.err.println("[LumenGraves] could not create the grave, dropping the items: " + t);
            t.printStackTrace();
            dropItems(level, p.blockPosition(), items);
            dropItems(level, p.blockPosition(), List.of(worn));
        }
        return true;
    }

    /** All the experience points behind a level and the progress to the next one ({@code totalExperience} is not reliable: enchanting and commands). */
    static int totalXp(int level, float progress, int neededForNext) {
        long l = Math.max(0, level);
        double base = l <= 16 ? l * l + 6 * l : l <= 31 ? 2.5 * l * l - 40.5 * l + 360 : 4.5 * l * l - 162.5 * l + 2220;
        return (int) Math.min(Integer.MAX_VALUE, (long) base + Math.round((double) Math.max(0, progress) * neededForNext));
    }

    private static void dropXp(ServerLevel level, Grave g) {
        if (g.xp <= 0) return;
        int y = SpotFinder.clampY(g.pos.getY(), level.getMinY(), level.getMaxY());
        ExperienceOrb.award(level, new Vec3(g.pos.getX() + 0.5, y + 0.3, g.pos.getZ() + 0.5), g.xp);
        g.xp = 0;
    }

    /** Creates a grave (or drops the items when there is no usable spot). Returns the grave, or null when the items were dropped. */
    public static Grave create(ServerLevel level, BlockPos death, UUID owner, String ownerName, List<ItemStack> items, ServerPlayer online, float yaw) {
        return create(level, death, owner, ownerName, items, ItemStack.EMPTY, online, yaw);
    }

    public static Grave create(ServerLevel level, BlockPos death, UUID owner, String ownerName, List<ItemStack> items, ItemStack worn, ServerPlayer online, float yaw) {
        Config c = Config.INSTANCE;
        MinecraftServer server = level.getServer();
        GraveData data = data(server);
        enforceLimit(server, data, owner, c.maxGraves);
        BlockPos spot = SpotFinder.find(level, death, c.searchRadius, c.searchUp);
        if (spot == null) {
            dropItems(level, death, items);
            dropItems(level, death, List.of(worn));
            return null;
        }
        long now = System.currentTimeMillis();
        int rotation = Mth.floor(yaw * 16.0F / 360.0F + 0.5F) & 15;
        Grave g = new Grave(UUID.randomUUID(), owner, ownerName, level.dimension(), spot, now, now + c.durationMillis(), false, c.notify, rotation, items, worn);
        data.add(g);
        try {
            if (afterAddHook != null) afterAddHook.run();
            if (level.isLoaded(spot)) place(level, data, g, online);
        } catch (RuntimeException | Error e) {
            // undo: the caller drops the items, so the grave must not stay saved with them too
            g.items.clear();
            g.worn = ItemStack.EMPTY;
            g.xp = 0;
            try {
                if (isGraveBlock(level.getBlockState(g.pos)) && data.at(level.dimension(), g.pos) == g) level.setBlock(g.pos, Blocks.AIR.defaultBlockState(), 3);
            } catch (Throwable ignored) {
                // best effort
            }
            data.graves.remove(g);
            data.setDirty();
            throw e;
        }
        return g;
    }

    /** Frees a slot for a new grave: the oldest ones of that owner are expired. */
    private static void enforceLimit(MinecraftServer server, GraveData data, UUID owner, int max) {
        if (max <= 0) return;
        List<Grave> mine = data.of(owner);
        mine.sort(Comparator.comparingLong(g -> g.created));
        while (mine.size() >= max) {
            expire(server, data, mine.remove(0));
        }
    }

    /** Drops the grave now when its chunk is loaded, otherwise marks it expired so it drops as soon as the chunk loads. */
    private static void expire(MinecraftServer server, GraveData data, Grave g) {
        ServerLevel level = server.getLevel(g.dimension);
        if (level != null && level.isLoaded(g.pos)) {
            release(level, data, g, false);
        } else {
            g.expires = 0;
            data.setDirty();
        }
    }

    /** Puts the head block of a grave in the world (chunk must be loaded). Drops the items if there is no room at all. */
    static void place(ServerLevel level, GraveData data, Grave g, ServerPlayer online) {
        Config c = Config.INSTANCE;
        BlockPos spot = SpotFinder.find(level, g.pos, c.searchRadius, c.searchUp);
        if (spot == null || !level.isLoaded(spot)) {
            if (spot == null) release(level, data, g, false);
            return;
        }
        g.pos = spot;
        BlockState state = Blocks.PLAYER_HEAD.defaultBlockState().setValue(SkullBlock.ROTATION, g.rotation);
        level.setBlock(spot, state, 3);
        BlockEntity be = level.getBlockEntity(spot);
        if (be != null) {
            ResolvableProfile profile = online != null && online.getUUID().equals(g.owner)
                    ? ResolvableProfile.createResolved(online.getGameProfile())
                    : ResolvableProfile.createUnresolved(g.owner);
            be.applyComponents(DataComponentMap.builder().set(DataComponents.PROFILE, profile).build(), DataComponentPatch.EMPTY);
            be.setChanged();
            level.sendBlockUpdated(spot, state, state, 3);
        }
        g.placed = true;
        data.setDirty();
    }

    // ---------------------------------------------------------------- opening, breaking, expiring

    /**
     * Gives the items to the player; what does not fit drops at their feet. A backpack the player may not have (one per player) stays in the
     * grave, which then stays too; otherwise the grave is removed.
     */
    public static void claim(ServerPlayer player, ServerLevel level, GraveData data, Grave g) {
        int before = g.stacks();
        int xp = g.xp;
        g.xp = 0;
        if (xp > 0) player.giveExperiencePoints(xp);
        // one backpack per claim, even if it fell at the feet: a second one on the ground could not be picked up
        boolean gaveBackpack = false;
        // the worn backpack goes first, so it is the one recovered when the grave has several
        ItemStack bag = g.worn;
        List<ItemStack> rest = new ArrayList<>(); // what does not go back to its own slot
        if (!bag.isEmpty() && Backpacks.mayAcquire(player, bag)) {
            g.worn = ItemStack.EMPTY;
            gaveBackpack = true;
            if (!(Config.INSTANCE.reequipBackpack && Backpacks.tryWear(player, bag))) rest.add(bag);
        }
        // every stack that can goes to its own slot first, so the others do not take those slots
        for (var it = g.items.iterator(); it.hasNext(); ) {
            ItemStack s = it.next();
            if (Backpacks.isBackpack(s)) {
                if (gaveBackpack || !Backpacks.mayAcquire(player, s)) continue;
                gaveBackpack = true;
            }
            it.remove();
            Integer slot = g.slots.remove(s);
            if (slot == null || !restore(player, g, slot, s)) rest.add(s.copy());
        }
        int dropped = 0;
        for (ItemStack s : rest) dropped += give(player, level, s);
        int kept = g.stacks();
        if (kept == 0) {
            removeBlock(level, g);
            data.remove(g);
        } else {
            data.setDirty();
        }
        player.containerMenu.broadcastChanges();
        String lang = player.clientInformation().language();
        if (kept > 0) {
            // always told, in chat: without it the grave looks broken
            player.sendSystemMessage(Component.literal(Lang.tr(lang, "lumengraves.backpack_kept", before - kept, dropped)));
        } else if (Config.INSTANCE.notify) {
            String key = before == 0 && xp > 0 ? "lumengraves.opened_xp" : dropped == 0 ? "lumengraves.opened" : "lumengraves.opened_full";
            player.sendSystemMessage(Component.literal(Lang.tr(lang, key, before, dropped)), true);
        }
    }

    /**
     * Puts a stack back in the slot it had, when that slot is free. Someone else opening the grave is never dressed in a piece with the curse of
     * binding.
     */
    private static boolean restore(ServerPlayer player, Grave g, int slot, ItemStack stack) {
        Inventory inv = player.getInventory();
        if (slot < 0 || slot >= inv.getContainerSize() || !inv.getItem(slot).isEmpty()) return false;
        if (slot >= Inventory.INVENTORY_SIZE && !player.getUUID().equals(g.owner)
                && EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) return false;
        inv.setItem(slot, stack.copy());
        return true;
    }

    /** Puts a stack in the inventory, the rest at the player's feet. Returns 1 if something was dropped. */
    private static int give(ServerPlayer player, ServerLevel level, ItemStack stack) {
        player.getInventory().add(stack);
        if (stack.isEmpty()) return 0;
        dropItem(level, player.position().x, player.position().y + 0.5, player.position().z, stack);
        return 1;
    }

    /** Drops every item of the grave at its place and removes the grave and its block. */
    public static void release(ServerLevel level, GraveData data, Grave g, boolean expired) {
        dropItems(level, g.pos, g.items);
        dropItems(level, g.pos, List.of(g.worn));
        g.items.clear();
        g.slots.clear();
        g.worn = ItemStack.EMPTY;
        dropXp(level, g);
        removeBlock(level, g);
        data.remove(g);
        if (expired && Config.INSTANCE.notify) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(g.owner);
            if (owner != null) {
                owner.sendSystemMessage(located(owner.clientInformation().language(), "lumengraves.expired", g.dimension.identifier().toString(), g.pos));
            }
        }
    }

    private static void removeBlock(ServerLevel level, Grave g) {
        if (g.placed && level.isLoaded(g.pos) && isGraveBlock(level.getBlockState(g.pos))) level.destroyBlock(g.pos, false);
    }

    public static void dropItems(ServerLevel level, BlockPos pos, List<ItemStack> items) {
        int y = SpotFinder.clampY(pos.getY(), level.getMinY(), level.getMaxY());
        for (ItemStack s : items) {
            if (!s.isEmpty()) dropItem(level, pos.getX() + 0.5, y + 0.3, pos.getZ() + 0.5, s.copy());
        }
    }

    private static void dropItem(ServerLevel level, double x, double y, double z, ItemStack stack) {
        ItemEntity e = new ItemEntity(level, x, y, z, stack);
        e.setDefaultPickUpDelay();
        if (Config.INSTANCE.dropsNeverDespawn) e.setUnlimitedLifetime();
        level.addFreshEntity(e);
    }

    // ---------------------------------------------------------------- tick

    /** Once a second: places pending graves, expires old ones, cleans graves whose block is gone. Only touches loaded chunks. */
    public static void tick(MinecraftServer server) {
        GraveData data = data(server);
        if (data.graves.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Grave g : new ArrayList<>(data.graves)) {
            ServerLevel level = server.getLevel(g.dimension);
            if (level == null || !level.isLoaded(g.pos)) continue;
            boolean expired = now >= g.expires;
            if (!g.placed) {
                if (expired) release(level, data, g, true);
                else place(level, data, g, server.getPlayerList().getPlayer(g.owner));
            } else if (expired) {
                release(level, data, g, true);
            } else if (!isGraveBlock(level.getBlockState(g.pos))) {
                release(level, data, g, false); // blown up, pushed away or replaced: the items fall where the grave was
            }
        }
    }

    // ---------------------------------------------------------------- messages

    /** Tells the player about graves they have not been told about yet (called when they respawn). */
    public static void notifyPending(ServerPlayer player) {
        GraveData data = data(player.level().getServer());
        String lang = player.clientInformation().language();
        for (Grave g : data.of(player.getUUID())) {
            if (!g.notify) continue;
            g.notify = false;
            data.setDirty();
            player.sendSystemMessage(located(lang, "lumengraves.created", g.dimension.identifier().toString(), g.pos, hoursText(Config.INSTANCE.hours)));
        }
    }

    public static String coords(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    public static String hoursText(double h) {
        return h == Math.floor(h) ? Long.toString((long) h) : String.format(Locale.ROOT, "%.1f", h);
    }

    /** "1 h 05 min" style remaining time. */
    public static String remaining(long millis) {
        long min = Math.max(0, millis) / 60_000L;
        return (min / 60) + " h " + String.format(Locale.ROOT, "%02d", min % 60) + " min";
    }

    public static String dimensionName(String lang, String dim) {
        return switch (dim) {
            case "minecraft:overworld" -> Lang.tr(lang, "lumengraves.dim.overworld");
            case "minecraft:the_nether" -> Lang.tr(lang, "lumengraves.dim.nether");
            case "minecraft:the_end" -> Lang.tr(lang, "lumengraves.dim.end");
            default -> dim;
        };
    }

    /** A message that mentions coordinates (%1$s) and dimension (%2$s) with the coordinates clickable (click copies them). */
    public static Component located(String lang, String key, String dim, BlockPos pos, Object... extra) {
        String coords = coords(pos);
        Object[] args = new Object[2 + extra.length];
        args[0] = coords;
        args[1] = dimensionName(lang, dim);
        System.arraycopy(extra, 0, args, 2, extra.length);
        return clickable(Lang.tr(lang, key, args), coords, lang);
    }

    public static Component clickable(String text, String coords, String lang) {
        int i = text.indexOf(coords);
        if (i < 0) return Component.literal(text);
        Style style = Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent.CopyToClipboard(coords))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(Lang.tr(lang, "lumengraves.copy"))));
        MutableComponent out = Component.literal(text.substring(0, i));
        out.append(Component.literal(coords).withStyle(style));
        out.append(Component.literal(text.substring(i + coords.length())));
        return out;
    }
}
