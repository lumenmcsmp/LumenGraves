package dev.lumenmc.graves;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import com.mojang.datafixers.util.Pair;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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
            Stored.LIST.fieldOf("items").forGetter(g -> new Stored(g.items, g.lostItems, g.slots)),
            Stored.SINGLE.optionalFieldOf("worn", Stored.NONE).forGetter(g -> g.worn.isEmpty() && g.lostWorn == null ? Stored.NONE
                    : new Stored(g.worn.isEmpty() ? List.of() : List.of(g.worn), g.lostWorn == null ? List.of() : List.of(g.lostWorn))),
            Codec.INT.optionalFieldOf("xp", 0).forGetter(g -> g.xp)
    ).apply(i, Grave::fromStored));

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Items as saved: the ones that decode, plus the raw data of the ones that do not (a mod was removed, a component changed). Those are kept as they are
     * so they are written back untouched, and one bad item never makes the whole saved data fail to load.
     */
    public record Stored(List<ItemStack> items, List<Dynamic<?>> lost, Map<ItemStack, Integer> slots) {
        /** Extra key inside an item's own entry: the inventory slot it was in when the player died. */
        private static final String SLOT = "lumengraves_slot";

        public Stored(List<ItemStack> items, List<Dynamic<?>> lost) {
            this(items, lost, Map.of());
        }

        public static final Stored NONE = new Stored(List.of(), List.of());

        public static final Codec<Stored> LIST = new Codec<>() {
            @Override
            public <T> DataResult<Pair<Stored, T>> decode(DynamicOps<T> ops, T input) {
                return ops.getList(input).map(consumer -> {
                    List<ItemStack> ok = new ArrayList<>();
                    List<Dynamic<?>> bad = new ArrayList<>();
                    Map<ItemStack, Integer> slots = new IdentityHashMap<>();
                    consumer.accept(e -> {
                        DataResult<ItemStack> r = ItemStack.CODEC.parse(ops, e);
                        if (r.result().isPresent()) {
                            ok.add(r.result().get());
                            ops.get(e, SLOT).flatMap(ops::getNumberValue).result().ifPresent(n -> slots.put(r.result().get(), n.intValue()));
                        }
                        else bad.add(lose(ops, e, r.error().map(DataResult.Error::message).orElse("?")));
                    });
                    return Pair.of(new Stored(ok, bad, slots), input);
                });
            }

            @Override
            public <T> DataResult<T> encode(Stored s, DynamicOps<T> ops, T prefix) {
                var b = ops.listBuilder();
                for (ItemStack st : s.items) {
                    DataResult<T> entry = ItemStack.CODEC.encodeStart(ops, st);
                    Integer slot = s.slots.get(st);
                    b.add(slot == null ? entry : entry.flatMap(t -> ops.mergeToMap(t, ops.createString(SLOT), ops.createInt(slot))));
                }
                for (Dynamic<?> d : s.lost) b.add(d.convert(ops).getValue());
                return b.build(prefix);
            }
        };

        public static final Codec<Stored> SINGLE = new Codec<>() {
            @Override
            public <T> DataResult<Pair<Stored, T>> decode(DynamicOps<T> ops, T input) {
                DataResult<ItemStack> r = ItemStack.OPTIONAL_CODEC.parse(ops, input);
                if (r.result().isPresent()) return DataResult.success(Pair.of(new Stored(r.result().get().isEmpty() ? List.of() : List.of(r.result().get()), List.of()), input));
                return DataResult.success(Pair.of(new Stored(List.of(), List.of(lose(ops, input, r.error().map(DataResult.Error::message).orElse("?")))), input));
            }

            @Override
            public <T> DataResult<T> encode(Stored s, DynamicOps<T> ops, T prefix) {
                if (!s.lost.isEmpty()) return DataResult.success(s.lost.get(0).convert(ops).getValue());
                if (!s.items.isEmpty()) return ItemStack.CODEC.encodeStart(ops, s.items.get(0));
                return ItemStack.OPTIONAL_CODEC.encodeStart(ops, ItemStack.EMPTY);
            }
        };

        private static <T> Dynamic<?> lose(DynamicOps<T> ops, T raw, String why) {
            Dynamic<T> d = new Dynamic<>(ops, raw);
            LOGGER.warn("[LumenGraves] a stored item cannot be read and is kept as it is (id={}, count={}): {}",
                    d.get("id").asString("?"), d.get("count").asNumber().result().map(String::valueOf).orElse("?"), why);
            return d;
        }
    }

    private static Grave fromStored(UUID id, UUID owner, String ownerName, ResourceKey<Level> dim, BlockPos pos, long created, long expires, boolean placed,
                                    boolean notify, int rotation, Stored items, Stored worn, int xp) {
        Grave g = new Grave(id, owner, ownerName, dim, pos, created, expires, placed, notify, rotation, items.items(), worn.items().isEmpty() ? ItemStack.EMPTY : worn.items().get(0));
        g.lostItems.addAll(items.lost());
        g.slots.putAll(items.slots());
        g.xp = xp;
        if (!worn.lost().isEmpty()) g.lostWorn = worn.lost().get(0);
        return g;
    }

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
    /** Original inventory slot of the stacks in {@link #items} (by instance); stacks without one go anywhere. */
    public final Map<ItemStack, Integer> slots = new IdentityHashMap<>();
    /** Experience points the player had; given on opening, dropped as orbs when the grave is broken or expires. */
    public int xp;
    /** The equipped LumenBackpacks backpack with its contents (EMPTY if none). */
    public ItemStack worn;
    /** Raw data of saved items that could not be decoded (kept so they are not lost when the world is saved again). */
    public final List<Dynamic<?>> lostItems = new ArrayList<>();
    public Dynamic<?> lostWorn;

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
