package dev.lumenmc.graves;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One grave: where it is, whose it was, when it expires and the items it keeps. Saved with the world. */
public final class Grave {
    public static final Codec<Grave> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(g -> g.id),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(g -> g.owner),
            Codec.STRING.fieldOf("ownerName").forGetter(g -> g.ownerName),
            Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(g -> g.dimension),
            BlockPos.CODEC.fieldOf("pos").forGetter(g -> g.pos),
            Codec.LONG.fieldOf("created").forGetter(g -> g.created),
            Codec.LONG.fieldOf("expires").forGetter(g -> g.expires),
            Codec.BOOL.fieldOf("placed").forGetter(g -> g.placed),
            Codec.BOOL.fieldOf("notify").forGetter(g -> g.notify),
            Codec.INT.fieldOf("rotation").forGetter(g -> g.rotation),
            ItemStack.CODEC.listOf().fieldOf("items").forGetter(g -> g.items),
            ItemStack.OPTIONAL_CODEC.optionalFieldOf("worn", ItemStack.EMPTY).forGetter(g -> g.worn)
    ).apply(i, Grave::new));

    public final UUID id;
    public final UUID owner;
    public final String ownerName;
    public final ResourceKey<Level> dimension;
    public BlockPos pos;
    public final long created;
    /** Wall-clock milliseconds. */
    public long expires;
    /** False while the chunk was not loaded and the head block has not been placed yet. */
    public boolean placed;
    /** The owner has not been told yet where the grave is. */
    public boolean notify;
    public int rotation;
    public final List<ItemStack> items;
    /** The equipped LumenBackpacks backpack with its contents (EMPTY if none). */
    public ItemStack worn;

    public Grave(UUID id, UUID owner, String ownerName, ResourceKey<Level> dimension, BlockPos pos, long created, long expires, boolean placed,
                 boolean notify, int rotation, List<ItemStack> items) {
        this(id, owner, ownerName, dimension, pos, created, expires, placed, notify, rotation, items, ItemStack.EMPTY);
    }

    public Grave(UUID id, UUID owner, String ownerName, ResourceKey<Level> dimension, BlockPos pos, long created, long expires, boolean placed,
                 boolean notify, int rotation, List<ItemStack> items, ItemStack worn) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName;
        this.dimension = dimension;
        this.pos = pos;
        this.created = created;
        this.expires = expires;
        this.placed = placed;
        this.notify = notify;
        this.rotation = rotation;
        this.items = new ArrayList<>(items);
        this.worn = worn;
    }

    public int stacks() {
        return items.size() + (worn.isEmpty() ? 0 : 1);
    }
}
