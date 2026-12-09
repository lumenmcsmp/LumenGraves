package dev.lumenmc.graves.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Optional LumenBackpacks support. Without the mod every method is a no-op and BackpackBridge is never loaded. */
public final class Backpacks {
    private Backpacks() {}

    public static boolean loaded() {
        return FabricLoader.getInstance().isModLoaded("lumenbackpacks");
    }

    /** Removes and returns the worn backpack (EMPTY if none or the mod is absent). */
    public static ItemStack takeWorn(ServerPlayer p) {
        return loaded() ? BackpackBridge.take(p) : ItemStack.EMPTY;
    }

    public static boolean isBackpack(ItemStack s) {
        return loaded() && BackpackBridge.isBackpack(s);
    }

    /** False only for a backpack the player may not receive because they already have one. */
    public static boolean mayAcquire(ServerPlayer p, ItemStack s) {
        return !loaded() || BackpackBridge.mayAcquire(p, s);
    }

    /** Equips the backpack when the slot is free; false means the caller must put it somewhere else. */
    public static boolean tryWear(ServerPlayer p, ItemStack s) {
        if (!loaded() || !BackpackBridge.canWear(p, s)) return false;
        BackpackBridge.wear(p, s);
        return true;
    }
}
