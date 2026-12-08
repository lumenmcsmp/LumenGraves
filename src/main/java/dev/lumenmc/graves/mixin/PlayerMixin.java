package dev.lumenmc.graves.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.lumenmc.graves.Graves;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
public abstract class PlayerMixin {
    /** The death drop of the inventory (vanilla skips this call with keepInventory): keep it in a grave instead. */
    @WrapOperation(method = "dropEquipment", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Inventory;dropAll()V"))
    private void lumengraves$grave(Inventory inventory, Operation<Void> original) {
        if ((Object) this instanceof ServerPlayer player && Graves.capture(player)) return;
        original.call(inventory);
    }
}
