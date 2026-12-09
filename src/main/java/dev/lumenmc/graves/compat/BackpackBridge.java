package dev.lumenmc.graves.compat;

import dev.lumenmc.backpacks.BackpackData;
import dev.lumenmc.backpacks.WornBackpack;
import dev.lumenmc.backpacks.power.PowerTicker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Every reference to LumenBackpacks lives here. Only loaded through {@link Backpacks} when the mod is installed. */
final class BackpackBridge {
    private BackpackBridge() {}

    /** Takes the worn backpack off the player (same instance, contents intact), or EMPTY. */
    static ItemStack take(ServerPlayer p) {
        if (!WornBackpack.has(p)) return ItemStack.EMPTY;
        PowerTicker.stop(p); // deactivate the power while the backpack is still worn
        return WornBackpack.take(p);
    }

    static boolean isBackpack(ItemStack s) {
        return BackpackData.isBackpack(s);
    }

    /** False for a backpack when the player already has another one (one per player). True for anything else. */
    static boolean mayAcquire(ServerPlayer p, ItemStack s) {
        return dev.lumenmc.backpacks.api.Backpacks.mayAcquire(p, s);
    }

    static boolean canWear(ServerPlayer p, ItemStack s) {
        return isBackpack(s) && !WornBackpack.has(p) && mayAcquire(p, s);
    }

    static void wear(ServerPlayer p, ItemStack s) {
        WornBackpack.set(p, s);
    }
}
