package dev.dzenthai.storybound.module.waypoint;

import dev.dzenthai.storybound.core.logic.trigger.ObservationTracker;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import dev.dzenthai.storybound.platform.Lists;

/**
 * The real tracks of creatures that trails follow ({@code "trace": { }} with a creature target): where each one has
 * stepped on the ground lately, kept on the server, in memory only. A creature is followed while a player's waypoint
 * asks for it; its steps are taken every {@link #SAMPLE_INTERVAL} ticks once it has moved a stride, at most
 * {@link #MAX_STEPS} and for {@link #LIFETIME} ticks, so a trail cools off behind it. A creature nobody has asked for in
 * {@link #FORGET_AFTER} ticks is forgotten. An unloaded creature keeps the steps it had, which stay until they cool.
 * <p>
 * When the trail asks for an origin ({@code "from": "observed"} or {@code "from": "player"}), the trail is anchored for
 * that player at the observed block/entity (or the player's spot) when the waypoint activates, routed over walkable
 * ground to the creature once found, and extended with the creature's live steps from there.
 */
public final class WaypointTracks {
    private static final int SAMPLE_INTERVAL = 2;
    private static final long LIFETIME = 6000;
    private static final int MAX_STEPS = 256;
    private static final long FORGET_AFTER = 1200;
    /** How recent a completed observation must be (ticks) to anchor an {@code observed} trail. */
    private static final int OBSERVED_MAX_AGE = 200;
    /** Node expansion budget for surface pathfinding from an anchor to a creature. */
    private static final int MAX_PATH_EXPANSIONS = 768;
    /** Maximum horizontal distance (blocks) to run A* before falling back to a surface-snapped bridge. */
    private static final double MAX_ASTAR_DISTANCE = 96;
    private static final double MAX_STEP_UP = 1.25;
    private static final double MAX_STEP_DOWN = 2.25;
    private static final double BRIDGE_STEP = 1.25;
    /** The width of a walker whose size is not known: a player's. */
    public static final float DEFAULT_WIDTH = 0.6f;

    private record Step(Vec3 pos, long time) {}

    private static final class Track {
        WeakReference<Entity> entity;
        float width;
        final ArrayDeque<Step> steps = new ArrayDeque<>();
        long asked;

        Track(Entity entity) {
            this.entity = new WeakReference<>(entity);
            this.width = entity.getBbWidth();
        }
    }

    /** A player's locked trail origin for one anchored waypoint key, plus the computed path to the current creature. */
    private static final class Anchor {
        final ResourceLocation dimension;
        final Vec3 origin;
        @Nullable UUID entityId;
        List<Vec3> lead = List.of();
        float width = DEFAULT_WIDTH;
        long leadBuiltAt;
        long asked;

        Anchor(ResourceLocation dimension, Vec3 origin, long asked) {
            this.dimension = dimension;
            this.origin = origin;
            this.asked = asked;
        }
    }

    /** What a client gets: the steps, oldest first, and the walker's width, which sets its stride. */
    public record Steps(List<Vec3> points, float width) {
        static final Steps NONE = new Steps(List.of(), DEFAULT_WIDTH);
    }

    /** Looks up a walkable ground surface top Y near {@code refY} at column {@code (x, z)}, or {@link Double#NaN}. */
    @FunctionalInterface
    interface SurfaceLookup {
        double groundY(int x, int refY, int z);
    }

    private static final Map<UUID, Track> TRACKS = new HashMap<>();
    /** The creature a player's waypoint followed last, so its steps are still shown while it is not loaded. */
    private static final Map<String, UUID> LAST = new HashMap<>();
    /** Player -> waypoint key -> locked origin & path for {@code observed} / {@code player} trails. */
    private static final Map<UUID, Map<String, Anchor>> ANCHORS = new HashMap<>();

    private WaypointTracks() {}

    /**
     * Locks the trail's origin for this player and waypoint key if not yet locked (or if they changed dimensions).
     * Called as soon as the waypoint becomes active — even before the target entity spawns — so an {@code observed}
     * trail captures the exact observed spot on the transition tick.
     */
    static Anchor anchor(ServerPlayer player, String key, WaypointTrace.Origin from) {
        long now = player.server.getTickCount();
        ResourceLocation dimension = player.level().dimension().location();
        Map<String, Anchor> byKey = ANCHORS.computeIfAbsent(player.getUUID(), id -> new HashMap<>());
        Anchor existing = byKey.get(key);
        if (existing != null && existing.dimension.equals(dimension)) {
            existing.asked = now;
            return existing;
        }
        Vec3 origin = resolveOrigin(player, from, dimension, (int) now);
        Anchor created = new Anchor(dimension, origin, now);
        byKey.put(key, created);
        return created;
    }

    private static Vec3 resolveOrigin(ServerPlayer player, WaypointTrace.Origin from, ResourceLocation dimension, int now) {
        if (from == WaypointTrace.Origin.OBSERVED) {
            ObservationTracker.LastObserved last = ObservationTracker.lastObserved(player);
            if (last != null && last.dimension().equals(dimension) && Math.abs(now - last.tick()) <= OBSERVED_MAX_AGE) {
                return last.pos();
            }
        }
        return player.position();
    }

    /** The steps of the creature a player's waypoint finds now ({@code entity}, null while it is not loaded). */
    static Steps of(MinecraftServer server, ServerPlayer player, String key, @Nullable Entity entity, WaypointTrace.Origin from) {
        if (from == WaypointTrace.Origin.TRACKS) {
            return ofTracks(server, player, key, entity);
        }
        long now = server.getTickCount();
        Anchor anchor = anchor(player, key, from);
        if (entity != null) {
            if (!entity.level().dimension().location().equals(anchor.dimension)) {
                return Steps.NONE;
            }
            Track track = touchTrack(entity, now);
            boolean needLead = anchor.entityId == null || !anchor.entityId.equals(entity.getUUID()) || anchor.lead.size() < 2;
            if (needLead && entity.level() instanceof ServerLevel level) {
                anchor.lead = buildPath(level, anchor.origin, entity.position());
                anchor.entityId = entity.getUUID();
                anchor.width = entity.getBbWidth();
                anchor.leadBuiltAt = now;
            }
            return new Steps(combine(anchor.lead, track, anchor.leadBuiltAt), anchor.width);
        }
        if (anchor.lead.size() < 2) {
            return Steps.NONE;
        }
        Track track = anchor.entityId == null ? null : TRACKS.get(anchor.entityId);
        if (track != null) {
            track.asked = now;
        }
        return new Steps(combine(anchor.lead, track, anchor.leadBuiltAt), anchor.width);
    }

    private static Steps ofTracks(MinecraftServer server, ServerPlayer player, String key, @Nullable Entity entity) {
        long now = server.getTickCount();
        String asker = player.getUUID() + "|" + key;
        Track track;
        if (entity != null) {
            LAST.put(asker, entity.getUUID());
            track = touchTrack(entity, now);
        } else {
            UUID last = LAST.get(asker);
            track = last == null ? null : TRACKS.get(last);
        }
        if (track == null) {
            return Steps.NONE;
        }
        track.asked = now;
        return new Steps(track.steps.stream().map(Step::pos).toList(), track.width);
    }

    private static Track touchTrack(Entity entity, long now) {
        Track track = TRACKS.computeIfAbsent(entity.getUUID(), id -> new Track(entity));
        track.entity = new WeakReference<>(entity);
        track.width = entity.getBbWidth();
        track.asked = now;
        return track;
    }

    private static List<Vec3> combine(List<Vec3> lead, @Nullable Track track, long afterTick) {
        if (track == null || track.steps.isEmpty()) {
            return capPoints(lead, lead.size());
        }
        List<Vec3> combined = new ArrayList<>(Math.min(WaypointTrace.MAX_POINTS, lead.size() + track.steps.size()));
        combined.addAll(lead);
        for (Step step : track.steps) {
            if (step.time() <= afterTick) {
                continue;
            }
            if (!combined.isEmpty() && Lists.last(combined).distanceToSqr(step.pos()) < 0.25) {
                continue;
            }
            combined.add(step.pos());
        }
        return capPoints(combined, lead.size());
    }

    private static List<Vec3> capPoints(List<Vec3> points, int leadSize) {
        if (points.size() <= WaypointTrace.MAX_POINTS) {
            return List.copyOf(points);
        }
        // Keep the anchored start of the trail and the freshest tail near the creature.
        int keepLead = Math.min(leadSize, WaypointTrace.MAX_POINTS / 2);
        int keepTail = WaypointTrace.MAX_POINTS - keepLead;
        List<Vec3> trimmed = new ArrayList<>(WaypointTrace.MAX_POINTS);
        trimmed.addAll(points.subList(0, keepLead));
        trimmed.addAll(points.subList(points.size() - keepTail, points.size()));
        return List.copyOf(trimmed);
    }

    /** Drops anchored trails whose waypoints are no longer active for this player. */
    static void prune(UUID playerId, Set<String> activeKeys) {
        Map<String, Anchor> byKey = ANCHORS.get(playerId);
        if (byKey != null) {
            if (activeKeys.isEmpty()) {
                ANCHORS.remove(playerId);
            } else {
                byKey.keySet().retainAll(activeKeys);
                if (byKey.isEmpty()) {
                    ANCHORS.remove(playerId);
                }
            }
        }
    }

    static void forget(UUID playerId) {
        ANCHORS.remove(playerId);
        String prefix = playerId + "|";
        LAST.keySet().removeIf(asker -> asker.startsWith(prefix));
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % SAMPLE_INTERVAL != 0 || TRACKS.isEmpty()) {
            return;
        }
        for (Iterator<Track> it = TRACKS.values().iterator(); it.hasNext(); ) {
            Track track = it.next();
            if (now - track.asked > FORGET_AFTER) {
                it.remove();
                continue;
            }
            while (!track.steps.isEmpty() && now - track.steps.peekFirst().time() > LIFETIME) {
                track.steps.pollFirst();
            }
            Entity entity = track.entity.get();
            if (entity == null || entity.isRemoved() || !entity.onGround()) {
                continue;
            }
            Vec3 pos = entity.position();
            // A step at least a block apart, more for a big creature: its prints are drawn along these.
            double stride = Math.max(1, entity.getBbWidth());
            if (track.steps.isEmpty() || track.steps.peekLast().pos().distanceTo(pos) >= stride) {
                track.steps.addLast(new Step(pos, now));
                if (track.steps.size() > MAX_STEPS) {
                    track.steps.pollFirst();
                }
            }
        }
        LAST.values().removeIf(id -> !TRACKS.containsKey(id));
    }

    static void clearAnchors() {
        ANCHORS.clear();
    }

    static void reset() {
        TRACKS.clear();
        LAST.clear();
        ANCHORS.clear();
    }

    /**
     * Computes a grounded, obstacle-aware trail from {@code from} to {@code to} over walkable blocks in {@code level}.
     * Always returns at least two points with short segments (well below {@code TraceTrails.GAP}).
     */
    static List<Vec3> buildPath(ServerLevel level, Vec3 from, Vec3 to) {
        return buildPath(from, to, (x, refY, z) -> surfaceY(level, x, refY, z));
    }

    /** Pure surface A* + bridge fallback, package-private for unit testing without a live Minecraft server. */
    static List<Vec3> buildPath(Vec3 from, Vec3 to, SurfaceLookup surface) {
        if (from.distanceToSqr(to) < 0.25) {
            return List.of(from, to);
        }
        int sx = Mth.floor(from.x);
        int sz = Mth.floor(from.z);
        int gx = Mth.floor(to.x);
        int gz = Mth.floor(to.z);
        double startTop = snapY(surface, sx, Mth.floor(from.y), sz, from.y);
        double goalTop = snapY(surface, gx, Mth.floor(to.y), gz, to.y);
        Vec3 startPos = new Vec3(from.x, startTop, from.z);
        Vec3 goalPos = new Vec3(to.x, goalTop, to.z);

        double flatDist = Math.hypot(to.x - from.x, to.z - from.z);
        if ((sx == gx && sz == gz) || flatDist > MAX_ASTAR_DISTANCE) {
            List<Vec3> direct = new ArrayList<>();
            direct.add(startPos);
            appendBridge(direct, startPos, goalPos, surface);
            if (direct.size() < 2) {
                direct.add(goalPos);
            }
            return List.copyOf(direct);
        }

        int sy = Mth.floor(startTop + 0.1);
        int gy = Mth.floor(goalTop + 0.1);

        record Node(int x, int y, int z, double topY, double g, double f) {}

        Map<Long, Double> gScore = new HashMap<>();
        Map<Long, Long> cameFrom = new HashMap<>();
        Map<Long, Double> topByKey = new HashMap<>();
        Set<Long> closed = new HashSet<>();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::f));

        long startKey = BlockPos.asLong(sx, sy, sz);
        gScore.put(startKey, 0.0);
        topByKey.put(startKey, startTop);
        double startH = heuristic(sx, sy, sz, gx, gy, gz);
        Node startNode = new Node(sx, sy, sz, startTop, 0.0, startH);
        open.add(startNode);

        Node bestNode = startNode;
        double bestH = startH;
        Node reached = null;
        int expansions = 0;

        while (!open.isEmpty() && expansions < MAX_PATH_EXPANSIONS) {
            Node cur = open.poll();
            long curKey = BlockPos.asLong(cur.x, cur.y, cur.z);
            if (!closed.add(curKey)) {
                continue;
            }
            expansions++;
            if (cur.x == gx && cur.z == gz && Math.abs(cur.y - gy) <= 1) {
                reached = cur;
                break;
            }
            double curH = heuristic(cur.x, cur.y, cur.z, gx, gy, gz);
            if (curH < bestH) {
                bestH = curH;
                bestNode = cur;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    int nx = cur.x + dx;
                    int nz = cur.z + dz;
                    double nTop = surface.groundY(nx, cur.y, nz);
                    if (Double.isNaN(nTop) || nTop - cur.topY > MAX_STEP_UP || cur.topY - nTop > MAX_STEP_DOWN) {
                        continue;
                    }
                    // Prevent cutting diagonally across solid walls or fence corners.
                    if (dx != 0 && dz != 0) {
                        double sideA = surface.groundY(cur.x + dx, cur.y, cur.z);
                        double sideB = surface.groundY(cur.x, cur.y, cur.z + dz);
                        if (Double.isNaN(sideA) || Double.isNaN(sideB)
                                || sideA - cur.topY > MAX_STEP_UP || sideB - cur.topY > MAX_STEP_UP) {
                            continue;
                        }
                    }
                    int ny = Mth.floor(nTop + 0.1);
                    long nKey = BlockPos.asLong(nx, ny, nz);
                    if (closed.contains(nKey)) {
                        continue;
                    }
                    double stepCost = (dx != 0 && dz != 0) ? 1.41421356 : 1.0;
                    double tentativeG = cur.g + stepCost + Math.abs(nTop - cur.topY) * 0.15;
                    Double prevG = gScore.get(nKey);
                    if (prevG == null || tentativeG < prevG) {
                        gScore.put(nKey, tentativeG);
                        cameFrom.put(nKey, curKey);
                        topByKey.put(nKey, nTop);
                        open.add(new Node(nx, ny, nz, nTop, tentativeG, tentativeG + heuristic(nx, ny, nz, gx, gy, gz)));
                    }
                }
            }
        }

        Node endNode = reached != null ? reached : bestNode;
        List<Long> chain = new ArrayList<>();
        long cursor = BlockPos.asLong(endNode.x, endNode.y, endNode.z);
        while (cursor != startKey) {
            chain.add(cursor);
            Long parent = cameFrom.get(cursor);
            if (parent == null) {
                break;
            }
            cursor = parent;
        }
        Collections.reverse(chain);

        List<Vec3> path = new ArrayList<>(chain.size() + 8);
        path.add(startPos);
        for (long key : chain) {
            BlockPos bp = BlockPos.of(key);
            double top = topByKey.getOrDefault(key, (double) bp.getY());
            Vec3 point = new Vec3(bp.getX() + 0.5, top, bp.getZ() + 0.5);
            if (Lists.last(path).distanceToSqr(point) >= 0.25) {
                path.add(point);
            }
        }
        if (Lists.last(path).distanceToSqr(goalPos) >= 0.25) {
            appendBridge(path, Lists.last(path), goalPos, surface);
        }
        if (path.size() < 2) {
            path.add(goalPos);
        }
        return List.copyOf(path);
    }

    private static double heuristic(int x, int y, int z, int gx, int gy, int gz) {
        int dx = Math.abs(x - gx);
        int dz = Math.abs(z - gz);
        return Math.max(dx, dz) + 0.41421356 * Math.min(dx, dz) + Math.abs(y - gy) * 0.5;
    }

    private static double snapY(SurfaceLookup surface, int x, int refY, int z, double fallback) {
        double found = surface.groundY(x, refY, z);
        if (!Double.isNaN(found)) {
            return found;
        }
        double up = surface.groundY(x, refY + 2, z);
        return Double.isNaN(up) ? fallback : up;
    }

    /** Connects two points in short terrain-snapped increments so client trails never break on {@code GAP}. */
    private static void appendBridge(List<Vec3> out, Vec3 a, Vec3 b, SurfaceLookup surface) {
        double distance = a.distanceTo(b);
        int budget = Math.max(1, WaypointTrace.MAX_POINTS - out.size());
        int pieces = Math.min(budget, Math.max(1, (int) Math.ceil(distance / BRIDGE_STEP)));
        for (int k = 1; k <= pieces; k++) {
            Vec3 p = a.lerp(b, k / (double) pieces);
            if (k < pieces) {
                double ground = surface.groundY(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z));
                if (!Double.isNaN(ground)) {
                    p = new Vec3(p.x, ground, p.z);
                }
            }
            if (out.isEmpty() || Lists.last(out).distanceToSqr(p) >= 0.16) {
                out.add(p);
            }
        }
    }

    /** Walkable surface top Y for a 2-block-tall follower near {@code refY}, or {@link Double#NaN} if blocked. */
    private static double surfaceY(ServerLevel level, int x, int refY, int z) {
        int[] offsets = {0, 1, -1, -2};
        for (int dy : offsets) {
            int y = refY + dy;
            BlockPos feet = new BlockPos(x, y, z);
            if (y <= level.getMinBuildHeight() || y + 1 >= level.getMaxBuildHeight() || !level.isLoaded(feet)) {
                continue;
            }
            BlockPos below = feet.below();
            BlockState floor = level.getBlockState(below);
            if (!floor.getFluidState().isEmpty() || isHazard(floor)
                    || floor.is(BlockTags.FENCES) || floor.is(BlockTags.FENCE_GATES) || floor.is(BlockTags.WALLS)) {
                continue;
            }
            VoxelShape floorShape = floor.getCollisionShape(level, below);
            if (floorShape.isEmpty()) {
                continue;
            }
            double floorHeight = floorShape.max(Direction.Axis.Y);
            if (floorHeight < 0.4) {
                continue;
            }
            BlockState feetState = level.getBlockState(feet);
            if (!feetState.getFluidState().isEmpty() || isHazard(feetState)) {
                continue;
            }
            VoxelShape feetShape = feetState.getCollisionShape(level, feet);
            if (!feetShape.isEmpty() && feetShape.max(Direction.Axis.Y) > 0.2) {
                continue;
            }
            BlockState headState = level.getBlockState(feet.above());
            if (!headState.getFluidState().isEmpty() || !headState.getCollisionShape(level, feet.above()).isEmpty()) {
                continue;
            }
            return below.getY() + floorHeight;
        }
        return Double.NaN;
    }

    private static boolean isHazard(BlockState state) {
        return state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE)
                || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.WITHER_ROSE);
    }
}
