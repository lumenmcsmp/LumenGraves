package dev.lumenmc.graves;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Picks the block where a grave goes: the death spot, or the nearest free one (up first), never in lava. */
public final class SpotFinder {
    private SpotFinder() {}

    /** Horizontal offsets within a square of the given radius, nearest first, (0,0) first. */
    public static List<int[]> offsets(int radius) {
        List<int[]> out = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) out.add(new int[]{dx, dz});
        }
        out.sort(Comparator.comparingInt((int[] o) -> o[0] * o[0] + o[1] * o[1]).thenComparingInt(o -> Math.abs(o[0])).thenComparingInt(o -> o[0]));
        return out;
    }

    /** Lowest y a grave may use. */
    public static int clampY(int y, int minY, int maxY) {
        return Math.max(minY, Math.min(y, maxY - 1));
    }

    static boolean free(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        if (pos.getY() < level.getMinY() || pos.getY() >= level.getMaxY()) return false;
        BlockState s = level.getBlockState(pos);
        if (s.getFluidState().is(FluidTags.LAVA)) return false;
        return s.isAir() || (s.canBeReplaced() && !s.hasBlockEntity());
    }

    /**
     * The start position itself (clamped into the world) when its chunk is not loaded, so the grave can wait for the chunk; otherwise the nearest free
     * block, or null when there is nothing usable (the caller drops the items).
     */
    public static BlockPos find(ServerLevel level, BlockPos from, int radius, int up) {
        int y = clampY(from.getY(), level.getMinY(), level.getMaxY());
        BlockPos start = new BlockPos(from.getX(), y, from.getZ());
        if (!level.isLoaded(start)) return start;
        for (int[] o : offsets(radius)) {
            for (int dy = 0; dy <= up; dy++) {
                BlockPos p = new BlockPos(start.getX() + o[0], y + dy, start.getZ() + o[1]);
                if (p.getY() >= level.getMaxY()) break;
                if (!level.isLoaded(p)) break;
                if (free(level, p)) return p;
            }
        }
        // Nothing free around: replace the death block if that is harmless (never bedrock or a container).
        if (level.getWorldBorder().isWithinBounds(start)) {
            BlockState s = level.getBlockState(start);
            if (!s.hasBlockEntity() && s.getDestroySpeed(level, start) >= 0 && !s.getFluidState().is(FluidTags.LAVA)) return start;
        }
        return null;
    }
}
