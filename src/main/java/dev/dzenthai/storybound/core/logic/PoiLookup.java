package dev.dzenthai.storybound.core.logic;

import java.util.Comparator;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Shared point-of-interest lookup and safe adjacent landing used by conditions, actions, dialogues and waypoints. */
public final class PoiLookup {
    public static final int MAX_RANGE = 128;

    private PoiLookup() {}

    /** True when at least one matching POI exists within {@code radius} blocks of the player in their current level. */
    public static boolean hasInRange(ServerPlayer player, HolderSet<PoiType> poi, int radius) {
        return player.serverLevel().getPoiManager()
                .getInRange(poi::contains, player.blockPosition(), radius, PoiManager.Occupancy.ANY)
                .findAny()
                .isPresent();
    }

    /** Nearest matching POI within {@code radius} blocks of the player, deterministically breaking ties by block position. */
    public static Optional<BlockPos> nearest(ServerPlayer player, HolderSet<PoiType> poi, int radius) {
        BlockPos origin = player.blockPosition();
        return player.serverLevel().getPoiManager()
                .getInRange(poi::contains, origin, radius, PoiManager.Occupancy.ANY)
                .map(PoiRecord::getPos)
                .min(Comparator.comparingDouble((BlockPos pos) -> pos.distSqr(origin)).thenComparing(BlockPos::compareTo));
    }

    /**
     * Nearest safe standing spot beside {@code poi} (within 4 blocks horizontally and vertically) for {@code entity},
     * never landing directly on top of the POI block itself; null when no safe spot exists.
     */
    public static @Nullable Vec3 safeLanding(ServerLevel level, Entity entity, BlockPos poi) {
        Vec3 nearest = null;
        double distance = Double.MAX_VALUE;
        for (BlockPos feet : BlockPos.betweenClosed(poi.offset(-4, -4, -4), poi.offset(4, 4, 4))) {
            // A bell, bed or workstation is the marker's place, not a place to stand on top of.
            if ((feet.getX() == poi.getX() && feet.getZ() == poi.getZ()) || !level.hasChunkAt(feet)
                    || feet.getY() <= level.getMinBuildHeight() || feet.getY() + 2 > level.getMaxBuildHeight()) {
                continue;
            }
            BlockPos below = feet.below();
            BlockState floor = level.getBlockState(below);
            if (!floor.getFluidState().isEmpty() || landingHazard(floor) || floor.is(BlockTags.FENCES)
                    || floor.is(BlockTags.FENCE_GATES) || floor.is(BlockTags.WALLS) || floor.is(BlockTags.LEAVES)) {
                continue;
            }
            VoxelShape shape = floor.getCollisionShape(level, below);
            if (shape.isEmpty()) {
                continue;
            }
            double top = shape.max(Direction.Axis.Y);
            // Paths and slabs are valid floors too, provided the centre of the feet has support.
            if (top < 0.5 || !shape.toAabbs().stream().anyMatch(box -> box.maxY == top
                    && box.minX <= 0.5 && box.maxX >= 0.5 && box.minZ <= 0.5 && box.maxZ >= 0.5)) {
                continue;
            }
            Vec3 at = new Vec3(feet.getX() + 0.5, below.getY() + top, feet.getZ() + 0.5);
            AABB body = entity.getDimensions(Pose.STANDING).makeBoundingBox(at);
            if (!level.getWorldBorder().isWithinBounds(body) || !level.noCollision(entity, body) || level.containsAnyLiquid(body)
                    || level.getBlockStates(body).anyMatch(PoiLookup::landingHazard)) {
                continue;
            }
            double candidateDistance = at.distanceToSqr(Vec3.atBottomCenterOf(poi));
            if (candidateDistance < distance) {
                nearest = at;
                distance = candidateDistance;
            }
        }
        return nearest;
    }

    /** The same hazards avoided by companion teleports, including passable blocks that still hurt an entity. */
    private static boolean landingHazard(BlockState state) {
        return state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
                || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.WITHER_ROSE);
    }
}
