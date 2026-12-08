package dev.lumenmc.graves;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Every grave of the server, saved with the overworld (data/lumengraves/graves.dat). */
public final class GraveData extends SavedData {
    public static final Codec<GraveData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Grave.CODEC.listOf().fieldOf("graves").forGetter(d -> d.graves)
    ).apply(i, GraveData::new));
    public static final SavedDataType<GraveData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(LumenGraves.MODID, "graves"), GraveData::new, CODEC, null);

    public final List<Grave> graves;

    public GraveData() {
        this.graves = new ArrayList<>();
    }

    public GraveData(List<Grave> graves) {
        this.graves = new ArrayList<>(graves);
    }

    public Grave at(ResourceKey<Level> dim, BlockPos pos) {
        for (Grave g : graves) if (g.dimension.equals(dim) && g.pos.equals(pos)) return g;
        return null;
    }

    public List<Grave> of(UUID owner) {
        List<Grave> out = new ArrayList<>();
        for (Grave g : graves) if (g.owner.equals(owner)) out.add(g);
        return out;
    }

    public void add(Grave g) {
        graves.add(g);
        setDirty();
    }

    public void remove(Grave g) {
        graves.remove(g);
        if (!g.lostItems.isEmpty() || g.lostWorn != null) {
            System.err.println("[LumenGraves] a grave is removed with " + (g.lostItems.size() + (g.lostWorn != null ? 1 : 0)) + " stored item(s) that could not be read; they are discarded");
        }
        setDirty();
    }
}
