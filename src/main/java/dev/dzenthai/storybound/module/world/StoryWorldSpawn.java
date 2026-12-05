package dev.dzenthai.storybound.module.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.ConfigStorySource;
import dev.dzenthai.storybound.core.data.HeadlessValidation;
import dev.dzenthai.storybound.core.data.ProjectSettings;
import dev.dzenthai.storybound.core.data.StoryProjects;
import dev.dzenthai.storybound.core.logic.StructureRef;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.PlayerRespawnLogic;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Places a newly created Overworld's spawn point at a configured distance from a story's landmark structure
 * (for example {@code "spawn": { "structure": "#minecraft:village", "distance": 175 }} in {@code project.json}, a spawn
 * 150 to 200 blocks from the village).
 * Runs only on fresh world creation ({@link LevelEvent.CreateSpawnPosition}), never moving players in existing saves
 * and leaving vanilla spawn untouched when no enabled story configures a spawn or no matching structure is found.
 */
public final class StoryWorldSpawn {
    public static final int DEFAULT_DISTANCE = 300;
    public static final int MIN_DISTANCE = 0;
    public static final int MAX_DISTANCE = 2000;
    public static final int DEFAULT_SEARCH_RADIUS = StructureRef.DEFAULT_SEARCH_RADIUS;
    public static final int MIN_SEARCH_RADIUS = 8;
    public static final int MAX_SEARCH_RADIUS = 200;

    private static final int PRIMARY_ANGLES = 16;
    private static final int FALLBACK_ANGLES = 12;

    /** Parsed {@code spawn} setting from a story's {@code project.json}. */
    public record Config(StructureRef structure, int distance, int searchRadius) {}

    /** A horizontal (dx, dz) offset around a located structure to test for dry-land spawn placement. */
    record Offset(int dx, int dz) {}

    private StoryWorldSpawn() {}

    /** Parses a {@code project.json} {@code spawn} object; throws {@link IllegalArgumentException} on invalid values. */
    public static Config parse(JsonObject object) {
        JsonElement rawStructure = object.get("structure");
        if (!(rawStructure instanceof JsonPrimitive primitive) || !primitive.isString() || primitive.getAsString().isBlank()) {
            throw new IllegalArgumentException("spawn.structure must be a structure id or #tag");
        }
        StructureRef structure = StructureRef.of(primitive.getAsString().trim())
                .orElseThrow(() -> new IllegalArgumentException("invalid spawn.structure: " + primitive.getAsString()));
        int distance = readInt(object, "distance", DEFAULT_DISTANCE, MIN_DISTANCE, MAX_DISTANCE);
        int searchRadius = readInt(object, "search_radius", DEFAULT_SEARCH_RADIUS, MIN_SEARCH_RADIUS, MAX_SEARCH_RADIUS);
        return new Config(structure, distance, searchRadius);
    }

    private static int readInt(JsonObject object, String key, int fallback, int min, int max) {
        JsonElement element = object.get(key);
        if (element == null) {
            return fallback;
        }
        if (!(element instanceof JsonPrimitive primitive) || !primitive.isNumber()) {
            throw new IllegalArgumentException("spawn." + key + " must be a whole number");
        }
        double raw = primitive.getAsDouble();
        int value = primitive.getAsInt();
        if (raw != value || value < min || value > max) {
            throw new IllegalArgumentException("spawn." + key + " must be between " + min + " and " + max);
        }
        return value;
    }

    /**
     * Resolves the spawn configuration from the primary enabled story (or the first enabled non-scenarios story
     * declaring {@code spawn}). Disabled stories are ignored.
     */
    public static Optional<Config> resolveConfig(Path workspace) {
        Optional<StoryProjects.Project> primary = StoryProjects.primary(workspace);
        if (primary.isPresent() && primary.get().enabled() && !StoryProjects.SCENARIOS.equals(primary.get().id())) {
            Optional<Config> config = readFromRoot(primary.get().root());
            if (config.isPresent()) {
                return config;
            }
        }
        for (StoryProjects.Project project : StoryProjects.loaded(workspace)) {
            if (StoryProjects.SCENARIOS.equals(project.id())) {
                continue;
            }
            Optional<Config> config = readFromRoot(project.root());
            if (config.isPresent()) {
                return config;
            }
        }
        return Optional.empty();
    }

    private static Optional<Config> readFromRoot(Path root) {
        JsonObject raw = ProjectSettings.raw(root);
        JsonElement spawn = raw.get("spawn");
        if (!(spawn instanceof JsonObject object) || !object.has("structure")) {
            return Optional.empty();
        }
        try {
            return Optional.of(parse(object));
        } catch (IllegalArgumentException e) {
            Storybound.LOGGER.warn("Storybound: ignoring invalid spawn setting in {}: {}", root.resolve(ProjectSettings.FILE_NAME), e.getMessage());
            return Optional.empty();
        }
    }

    /** Hook for {@link LevelEvent.CreateSpawnPosition} on fresh Overworld creation. */
    static void onCreateSpawnPosition(LevelEvent.CreateSpawnPosition event) {
        if (System.getProperty(HeadlessValidation.PROPERTY) != null) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        Optional<Config> configOpt = resolveConfig(ConfigStorySource.root());
        if (configOpt.isEmpty()) {
            return;
        }
        Config config = configOpt.get();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        BlockPos climateOrigin = sampler.findSpawnPosition();
        Optional<BlockPos> foundOpt = config.structure().locate(level, climateOrigin, config.searchRadius());
        if (foundOpt.isEmpty()) {
            Storybound.LOGGER.info("Storybound: no {} found within {} chunks for story spawn; using default world spawn",
                    config.structure(), config.searchRadius());
            return;
        }
        BlockPos structurePos = foundOpt.get();
        double towardOrigin = Math.atan2(climateOrigin.getZ() - structurePos.getZ(), climateOrigin.getX() - structurePos.getX());
        List<Offset> candidates = candidateOffsets(config.distance(), towardOrigin);
        BlockPos safePos = findDryLandSpawn(level, structurePos, config.distance(), candidates, sampler, true);
        if (safePos == null) {
            safePos = findDryLandSpawn(level, structurePos, config.distance(), candidates, sampler, false);
        }
        if (safePos == null) {
            Storybound.LOGGER.info("Storybound: no safe dry-land spawn found near {} at {}; using default world spawn",
                    config.structure(), structurePos.toShortString());
            return;
        }
        float yaw = yawToward(safePos.getX(), safePos.getZ(), structurePos.getX(), structurePos.getZ());
        event.getSettings().setSpawn(safePos, yaw);
        event.setCanceled(true);
        long actualDist = Math.round(Math.hypot(safePos.getX() - structurePos.getX(), safePos.getZ() - structurePos.getZ()));
        Storybound.LOGGER.info("Storybound: placed world spawn at {} ({} blocks from {} at {})",
                safePos.toShortString(), actualDist, config.structure(), structurePos.toShortString());
    }

    /**
     * How far from {@code distance} a spawn may land: a seventh of it, at least 16 blocks ({@code 175} gives 150 to 200);
     * 64 around the structure itself when the distance is 0.
     */
    static int band(int distance) {
        return distance <= 0 ? 64 : Math.max(16, distance / 7);
    }

    /** Whether a spawn this far from the structure is within the distance's {@link #band}. */
    static boolean withinBand(int distance, double actual) {
        return Math.abs(actual - Math.max(0, distance)) <= band(distance);
    }

    /**
     * Generates concentric candidate offsets around a structure, starting at {@code distance} in the direction of
     * {@code baseAngleRad} and alternating clockwise/counter-clockwise, then on rings half the {@link #band} and the
     * whole band nearer and farther.
     */
    static List<Offset> candidateOffsets(int distance, double baseAngleRad) {
        List<Offset> out = new ArrayList<>();
        if (distance <= 0) {
            out.add(new Offset(0, 0));
            for (int r : new int[]{16, 32, 48}) {
                addRing(out, r, 8, baseAngleRad);
            }
            return out;
        }
        int band = band(distance);
        addRing(out, distance, PRIMARY_ANGLES, baseAngleRad);
        for (int[] ring : new int[][]{{band / 2, PRIMARY_ANGLES}, {band, FALLBACK_ANGLES}}) {
            if (distance - ring[0] >= 8) {
                addRing(out, distance - ring[0], ring[1], baseAngleRad);
            }
            addRing(out, distance + ring[0], ring[1], baseAngleRad);
        }
        return out;
    }

    private static void addRing(List<Offset> out, int radius, int steps, double baseAngleRad) {
        double stepAngle = (Math.PI * 2.0) / steps;
        out.add(new Offset((int) Math.round(Math.cos(baseAngleRad) * radius), (int) Math.round(Math.sin(baseAngleRad) * radius)));
        for (int i = 1; i <= steps / 2; i++) {
            double plus = baseAngleRad + stepAngle * i;
            out.add(new Offset((int) Math.round(Math.cos(plus) * radius), (int) Math.round(Math.sin(plus) * radius)));
            if (i * 2 < steps) {
                double minus = baseAngleRad - stepAngle * i;
                out.add(new Offset((int) Math.round(Math.cos(minus) * radius), (int) Math.round(Math.sin(minus) * radius)));
            }
        }
    }

    /** Minecraft Y-rotation (degrees) facing from {@code (fromX, fromZ)} toward {@code (toX, toZ)}. */
    static float yawToward(int fromX, int fromZ, int toX, int toZ) {
        int dx = toX - fromX;
        int dz = toZ - fromZ;
        if (dx == 0 && dz == 0) {
            return 0.0f;
        }
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static BlockPos findDryLandSpawn(ServerLevel level, BlockPos structurePos, int distance, List<Offset> candidates,
                                             Climate.Sampler sampler, boolean strictDryBiome) {
        BiomeSource biomeSource = level.getChunkSource().getGenerator().getBiomeSource();
        int seaY = level.getSeaLevel();
        for (Offset offset : candidates) {
            int cx = structurePos.getX() + offset.dx();
            int cz = structurePos.getZ() + offset.dz();
            // Cheap noise-biome check avoids generating ocean/river chunks entirely.
            Holder<Biome> biome = biomeSource.getNoiseBiome(
                    QuartPos.fromBlock(cx), QuartPos.fromBlock(seaY), QuartPos.fromBlock(cz), sampler);
            if (!isAcceptableBiome(biome, strictDryBiome)) {
                continue;
            }
            BlockPos found = PlayerRespawnLogic.getSpawnPosInChunk(level, new ChunkPos(cx >> 4, cz >> 4));
            // The chunk's own spawn spot may lie off the ring: kept only within the distance's band.
            if (found != null && isSafeSpawnSpot(level, found)
                    && withinBand(distance, Math.hypot(found.getX() - structurePos.getX(), found.getZ() - structurePos.getZ()))) {
                return found;
            }
        }
        return null;
    }

    private static boolean isAcceptableBiome(Holder<Biome> biome, boolean strictDry) {
        if (biome.is(BiomeTags.IS_DEEP_OCEAN) || biome.is(BiomeTags.IS_OCEAN)) {
            return false;
        }
        if (strictDry && (biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_BEACH))) {
            return false;
        }
        return true;
    }

    private static boolean isSafeSpawnSpot(ServerLevel level, BlockPos feet) {
        if (feet.getY() < level.getSeaLevel() - 1 || feet.getY() + 2 >= level.getMaxBuildHeight()) {
            return false;
        }
        BlockPos below = feet.below();
        BlockState floor = level.getBlockState(below);
        if (!floor.getFluidState().isEmpty() || floor.is(BlockTags.LEAVES) || isHazard(floor)
                || !floor.isFaceSturdy(level, below, Direction.UP)) {
            return false;
        }
        BlockState atFeet = level.getBlockState(feet);
        BlockState atHead = level.getBlockState(feet.above());
        return atFeet.getFluidState().isEmpty() && atHead.getFluidState().isEmpty()
                && atFeet.getCollisionShape(level, feet).isEmpty()
                && atHead.getCollisionShape(level, feet.above()).isEmpty()
                && !isHazard(atFeet) && !isHazard(atHead);
    }

    private static boolean isHazard(BlockState state) {
        return state.is(Blocks.LAVA) || state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE);
    }
}
