package dev.lumenmc.graves;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla chest window (no client mod needed) listing your graves: one item per grave with its place, stacks and time left. Clicking one
 * closes the window and prints the place in chat with the coordinates ready to copy. Every click is cancelled.
 */
public final class GravesMenu extends ChestMenu {
    static final int SLOTS = 27;

    private final ServerPlayer owner;
    private final List<Grave> shown = new ArrayList<>();

    private GravesMenu(int id, Inventory inv, Container c, ServerPlayer owner) {
        super(MenuType.GENERIC_9x3, id, inv, c, 3);
        this.owner = owner;
        fill();
    }

    /** The menu without opening it (tests drive clicks on it directly). */
    public static GravesMenu create(int id, Inventory inv, ServerPlayer p) {
        return new GravesMenu(id, inv, new SimpleContainer(SLOTS), p);
    }

    public static int open(ServerPlayer p) {
        String lang = p.clientInformation().language();
        SimpleContainer c = new SimpleContainer(SLOTS);
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new GravesMenu(id, inv, c, p), Component.literal(Lang.tr(lang, "lumengraves.menu.title"))));
        return 1;
    }

    private static Component plain(String text) {
        return Component.literal(text).withStyle(s -> s.withItalic(false));
    }

    private void fill() {
        String lang = owner.clientInformation().language();
        Container c = getContainer();
        c.clearContent();
        shown.clear();
        long now = System.currentTimeMillis();
        for (Grave g : Graves.data(owner.level().getServer()).of(owner.getUUID())) {
            if (shown.size() >= SLOTS) break;
            ItemStack s = new ItemStack(Items.PLAYER_HEAD);
            s.set(DataComponents.CUSTOM_NAME, plain("§f" + Graves.coords(g.pos)));
            s.set(DataComponents.LORE, new ItemLore(List.of(
                    plain("§7" + Graves.dimensionName(lang, g.dimension.identifier().toString())),
                    plain("§7" + Lang.tr(lang, "lumengraves.menu.stacks", g.stacks())),
                    plain("§7" + Lang.tr(lang, "lumengraves.menu.expires", Graves.remaining(g.expires - now))),
                    plain("§a" + Lang.tr(lang, "lumengraves.menu.hint")))));
            c.setItem(shown.size(), s);
            shown.add(g);
        }
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        if (player == owner && slot >= 0 && slot < shown.size() && input == ContainerInput.PICKUP) {
            Grave g = shown.get(slot);
            String lang = owner.clientInformation().language();
            owner.closeContainer();
            owner.sendSystemMessage(Graves.located(lang, "lumengraves.menu.located", g.dimension.identifier().toString(), g.pos,
                    Graves.remaining(g.expires - System.currentTimeMillis())));
            return;
        }
        broadcastFullState();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack carried, net.minecraft.world.inventory.Slot slot) {
        return false;
    }
}
