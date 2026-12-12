package dev.dzenthai.storybound.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.text.StoryText;
import dev.dzenthai.storybound.module.dialogue.CameraCue;
import dev.dzenthai.storybound.module.dialogue.LookAt;
import dev.dzenthai.storybound.module.waypoint.AreaLook;
import dev.dzenthai.storybound.module.waypoint.ClientWaypoint;
import dev.dzenthai.storybound.module.waypoint.WaypointData;
import dev.dzenthai.storybound.module.waypoint.WaypointDefinition;
import dev.dzenthai.storybound.module.waypoint.WaypointRegistries;
import dev.dzenthai.storybound.module.waypoint.WaypointTarget;
import dev.dzenthai.storybound.module.waypoint.Waypoints;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import dev.dzenthai.storybound.platform.Codecs;

/** POI waypoints through ordinary block updates and the registry-aware codecs used by files and saved data. */
@SuppressWarnings("removal")
@GameTestHolder(Storybound.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PoiWaypointGameTests {
    private static final ResourceLocation BELL = new ResourceLocation("gametest", "poi_lifecycle_bell");

    private PoiWaypointGameTests() {}

    /** Vanilla queues POI changes, so these checks allow server tasks to run after placing or breaking a block. */
    @GameTest(template = "open", batch = "poi_waypoint_lifecycle", timeoutTicks = 40)
    public static void aBellAppearsDisappearsAndReturnsThroughBlockUpdates(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        BlockPos bell = helper.absolutePos(new BlockPos(8, 2, 8));
        BlockPos near = bell.offset(-2, 0, 0);
        BlockPos far = bell.offset(-7, 0, 0);
        BlockState originalBell = helper.getLevel().getBlockState(bell);
        BlockState originalSupport = helper.getLevel().getBlockState(bell.below());
        Map<ResourceLocation, WaypointDefinition> previous = WaypointRegistries.WAYPOINTS.serverStore().all();
        AtomicBoolean cleaned = new AtomicBoolean();
        Runnable cleanup = () -> {
            if (!cleaned.compareAndSet(false, true)) {
                return;
            }
            WaypointRegistries.WAYPOINTS.serverStore().replace(previous);
            helper.getLevel().setBlockAndUpdate(bell, originalBell);
            helper.getLevel().setBlockAndUpdate(bell.below(), originalSupport);
            helper.getLevel().getServer().getPlayerList().remove(player);
            Waypoints.rebuild();
        };
        guarded(cleanup, () -> {
            WaypointDefinition definition = WaypointDefinition.CODEC.parse(ops(helper), JsonParser.parseString("""
                    { "name": { "literal": "Bell" }, "target": { "poi": "minecraft:meeting", "range": 4 } }
                    """)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            Map<ResourceLocation, WaypointDefinition> installed = new LinkedHashMap<>(previous);
            installed.put(BELL, definition);
            WaypointRegistries.WAYPOINTS.serverStore().replace(installed);
            Waypoints.rebuild();
            player.setNoGravity(true);
            move(player, near);
            helper.getLevel().setBlockAndUpdate(bell, Blocks.AIR.defaultBlockState());
            helper.getLevel().setBlockAndUpdate(bell.below(), Blocks.STONE.defaultBlockState());

            helper.runAfterDelay(2, () -> guarded(cleanup, () -> {
                move(player, near);
                helper.assertFalse(Waypoints.visible(player).containsKey(BELL.toString()), "no marker before the bell exists");
                helper.getLevel().setBlockAndUpdate(bell, Blocks.BELL.defaultBlockState());
            }));
            helper.runAfterDelay(4, () -> guarded(cleanup, () -> {
                move(player, near);
                assertBell(helper, player, bell, "placing the bell creates its marker");
                move(player, far);
                helper.assertFalse(Waypoints.visible(player).containsKey(BELL.toString()), "a bell outside range is not marked");
                move(player, near);
                assertBell(helper, player, bell, "returning into range restores the marker");
                helper.getLevel().destroyBlock(bell, false);
            }));
            helper.runAfterDelay(6, () -> guarded(cleanup, () -> {
                move(player, near);
                helper.assertFalse(Waypoints.visible(player).containsKey(BELL.toString()), "breaking the block removes the marker");
                helper.getLevel().setBlockAndUpdate(bell, Blocks.BELL.defaultBlockState());
            }));
            helper.runAfterDelay(8, () -> guarded(cleanup, () -> {
                move(player, near);
                assertBell(helper, player, bell, "replacing the bell restores a previously absent marker");
                cleanup.run();
                helper.succeed();
            }));
        });
    }

    @GameTest(template = "empty", batch = "poi_waypoint_codec")
    public static void poiTargetsRoundTripThroughDefinitionsAndSavedData(GameTestHelper helper) {
        RegistryOps<JsonElement> jsonOps = ops(helper);
        RegistryOps<Tag> nbtOps = RegistryOps.create(NbtOps.INSTANCE, helper.getLevel().registryAccess());
        for (String selection : List.of("\"minecraft:meeting\"", "[\"minecraft:meeting\",\"minecraft:home\"]", "\"#minecraft:village\"")) {
            WaypointDefinition definition = WaypointDefinition.CODEC.parse(jsonOps, JsonParser.parseString(
                    "{\"name\":{\"literal\":\"POI\"},\"target\":{\"poi\":" + selection + ",\"range\":17}}")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            JsonElement written = WaypointDefinition.CODEC.encodeStart(jsonOps, definition).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            WaypointDefinition decoded = WaypointDefinition.CODEC.parse(jsonOps, written).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            assertSameTarget(helper, definition.target(), decoded.target(), "definition JSON: " + selection);
            if (selection.startsWith("\"#")) {
                helper.assertTrue(written.getAsJsonObject().getAsJsonObject("target").get("poi").getAsString().equals("#minecraft:village"),
                        "a tag remains a tag when the editor exports its definition");
            }
            WaypointData.Added added = new WaypointData.Added(BELL, new StoryText.Literal("POI"), definition.target(),
                    WaypointDefinition.DEFAULT_COLOR, 0f, AreaLook.DEFAULT, StoryScope.WORLD, Optional.empty());
            Tag saved = WaypointData.Added.CODEC.encodeStart(nbtOps, added).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            WaypointData.Added loaded = WaypointData.Added.CODEC.parse(nbtOps, saved).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            assertSameTarget(helper, added.target(), loaded.target(), "saved NBT: " + selection);
            helper.assertTrue(loaded.id().equals(BELL) && loaded.scope() == StoryScope.WORLD, "the saved waypoint keeps its id and visibility");
        }
        WaypointTarget defaultRange = WaypointTarget.CODEC.parse(jsonOps,
                JsonParser.parseString("{\"poi\":\"minecraft:meeting\"}")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        helper.assertTrue(defaultRange instanceof WaypointTarget.Poi poi && poi.range() == 64, "the default search range is 64 blocks");
        for (int range : new int[] {0, -1, 129}) {
            helper.assertTrue(WaypointTarget.CODEC.parse(jsonOps,
                    JsonParser.parseString("{\"poi\":\"minecraft:meeting\",\"range\":" + range + "}")).error().isPresent(),
                    "an invalid POI range is refused: " + range);
        }
        helper.succeed();
    }

    @GameTest(template = "open", batch = "poi_logic_nodes", timeoutTicks = 40)
    public static void poiWorksInLocationAddWaypointActionsAndDialogueLookAt(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        var level = helper.getLevel();
        var pois = level.getPoiManager();
        BlockPos bell = helper.absolutePos(new BlockPos(8, 2, 8));
        BlockPos near = bell.offset(-3, 0, 0);
        BlockPos far = bell.offset(-9, 0, 0);
        ResourceLocation addedId = new ResourceLocation("gametest", "added_poi_bell");
        for (BlockPos pos : BlockPos.betweenClosed(bell.offset(-2, -1, -2), bell.offset(2, 2, 2))) {
            level.setBlockAndUpdate(pos, pos.getY() < bell.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(bell, Blocks.BELL.defaultBlockState());
        var meeting = net.minecraft.core.registries.BuiltInRegistries.POINT_OF_INTEREST_TYPE
                .getHolderOrThrow(net.minecraft.world.entity.ai.village.poi.PoiTypes.MEETING);
        if (!pois.existsAtPosition(net.minecraft.world.entity.ai.village.poi.PoiTypes.MEETING, bell)) {
            pois.add(bell, meeting);
        }
        try {
            RegistryOps<JsonElement> jsonOps = ops(helper);
            // 1. location condition with poi + poi_radius
            Condition loc = LogicCodecs.CONDITION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"location\",\"poi\":\"minecraft:meeting\",\"poi_radius\":5}")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            move(player, near);
            helper.assertTrue(loc.test(StoryContext.of(player)), "location.poi holds within poi_radius");
            move(player, far);
            helper.assertFalse(loc.test(StoryContext.of(player)), "location.poi fails outside poi_radius");

            // 2. add_waypoint action with poi
            move(player, near);
            Action addWp = LogicCodecs.ACTION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"add_waypoint\",\"id\":\"gametest:added_poi_bell\",\"name\":{\"literal\":\"Bell\"},\"poi\":\"minecraft:meeting\",\"range\":16}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            addWp.run(StoryContext.of(player));
            ClientWaypoint added = Waypoints.visible(player).get("player/" + addedId);
            helper.assertTrue(added != null && added.pos().distanceToSqr(Vec3.atCenterOf(bell)) < 0.001, "add_waypoint with poi marks the bell");

            // 3. spawn_entity + entities condition with at: { poi }
            Action spawn = LogicCodecs.ACTION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"spawn_entity\",\"entity\":\"minecraft:villager\",\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":16},\"tag\":\"poi_spawn_test\"}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            spawn.run(StoryContext.of(player));
            Condition nearBell = LogicCodecs.CONDITION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"entities\",\"entity\":{\"tag\":\"poi_spawn_test\"},\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":16},\"radius\":6,\"min\":1}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            helper.assertTrue(nearBell.test(StoryContext.of(player)), "spawn_entity and entities condition both resolve at.poi");

            // 4. teleport action with at: { poi } lands safely beside the bell
            move(player, far);
            Action tp = LogicCodecs.ACTION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"teleport\",\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":16}}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            tp.run(StoryContext.of(player));
            helper.assertTrue(player.blockPosition().distManhattan(bell) <= 2 && !player.blockPosition().equals(bell),
                    "teleport at poi lands safely beside the bell");
            helper.assertTrue(level.noCollision(player), "teleported player has room");

            // 5. dialogue look_at with poi
            LookAt look = LookAt.CODEC.parse(jsonOps, JsonParser.parseString(
                    "{\"poi\":\"minecraft:meeting\",\"radius\":6}")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            CameraCue.Look resolved = look.resolve(player, null);
            helper.assertTrue(resolved.pos().isPresent() && resolved.pos().get().distanceToSqr(Vec3.atCenterOf(bell)) < 0.001,
                    "dialogue look_at with poi targets the bell");
            move(player, far);
            helper.assertTrue(look.resolve(player, null).equals(CameraCue.Look.NONE), "dialogue look_at with poi returns NONE out of range");
        } catch (Exception e) {
            throw new GameTestAssertException("POI logic node test failed: " + e.getMessage());
        } finally {
            level.getEntities(net.minecraft.world.entity.EntityType.VILLAGER, e -> e.getTags().contains("poi_spawn_test"))
                    .forEach(net.minecraft.world.entity.Entity::discard);
            Waypoints.remove(level.getServer(), addedId, StoryScope.PLAYER, player.getUUID());
            if (pois.existsAtPosition(net.minecraft.world.entity.ai.village.poi.PoiTypes.MEETING, bell)) {
                pois.remove(bell);
            }
            level.setBlockAndUpdate(bell, Blocks.AIR.defaultBlockState());
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "open", batch = "poi_logic_fallback", timeoutTicks = 40)
    public static void poiActionFallbackRunsWhenPoiIsAbsent(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        var level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(8, 2, 8));
        ResourceLocation scriptId = new ResourceLocation("gametest", "poi_fallback_script");
        Map<ResourceLocation, dev.dzenthai.storybound.core.data.VanillaScriptDefinition> previousScripts =
                dev.dzenthai.storybound.core.CoreDefinitions.VANILLA_SCRIPTS.serverStore().all();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-2, -1, -2), origin.offset(4, 2, 2))) {
            level.setBlockAndUpdate(pos, pos.getY() < origin.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        try {
            Map<ResourceLocation, dev.dzenthai.storybound.core.data.VanillaScriptDefinition> installedScripts = new LinkedHashMap<>(previousScripts);
            installedScripts.put(scriptId, new dev.dzenthai.storybound.core.data.VanillaScriptDefinition(
                    Optional.empty(), Optional.empty(), List.of("summon minecraft:armor_stand ~ ~ ~ {Tags:[\"poi_fallback_script\"]}")));
            dev.dzenthai.storybound.core.CoreDefinitions.VANILLA_SCRIPTS.serverStore().replace(installedScripts);

            RegistryOps<JsonElement> jsonOps = ops(helper);
            move(player, origin);

            // 1. spawn_entity falls back to player when POI is missing
            Action spawn = LogicCodecs.ACTION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"spawn_entity\",\"entity\":\"minecraft:villager\",\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":8},\"fallback\":\"player\",\"tag\":\"poi_fallback_spawn\"}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            spawn.run(StoryContext.of(player));

            // 2. entities condition falls back to player when POI is missing
            Condition nearFallback = LogicCodecs.CONDITION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"entities\",\"entity\":{\"tag\":\"poi_fallback_spawn\"},\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":8},\"fallback\":\"player\",\"radius\":6,\"min\":1}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            helper.assertTrue(nearFallback.test(StoryContext.of(player)), "spawn_entity and entities condition fall back to player when POI is absent");

            // 3. run_script falls back to player when POI is missing
            Action runScript = LogicCodecs.ACTION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"run_script\",\"script\":\"gametest:poi_fallback_script\",\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":8},\"fallback\":\"player\"}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            runScript.run(StoryContext.of(player));
            helper.assertFalse(level.getEntities(net.minecraft.world.entity.EntityType.ARMOR_STAND,
                    e -> e.getTags().contains("poi_fallback_script")).isEmpty(),
                    "run_script runs at fallback anchor when POI is absent");

            // 4. teleport falls back to player + offset when POI is missing
            Action tp = LogicCodecs.ACTION.parse(jsonOps, JsonParser.parseString(
                    "{\"type\":\"teleport\",\"at\":{\"poi\":\"minecraft:meeting\",\"radius\":8},\"fallback\":\"player\",\"offset\":[2,0,0]}"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            tp.run(StoryContext.of(player));
            helper.assertTrue(player.blockPosition().equals(origin.offset(2, 0, 0)),
                    "teleport falls back to player + offset when POI is absent");
        } catch (Exception e) {
            throw new GameTestAssertException("POI fallback test failed: " + e.getMessage());
        } finally {
            dev.dzenthai.storybound.core.CoreDefinitions.VANILLA_SCRIPTS.serverStore().replace(previousScripts);
            level.getEntities(net.minecraft.world.entity.EntityType.VILLAGER, e -> e.getTags().contains("poi_fallback_spawn"))
                    .forEach(net.minecraft.world.entity.Entity::discard);
            level.getEntities(net.minecraft.world.entity.EntityType.ARMOR_STAND, e -> e.getTags().contains("poi_fallback_script"))
                    .forEach(net.minecraft.world.entity.Entity::discard);
            level.getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void assertSameTarget(GameTestHelper helper, WaypointTarget before, WaypointTarget after, String what) {
        helper.assertTrue(before instanceof WaypointTarget.Poi && after instanceof WaypointTarget.Poi, what + ": both targets are POI");
        WaypointTarget.Poi expected = (WaypointTarget.Poi) before;
        WaypointTarget.Poi actual = (WaypointTarget.Poi) after;
        helper.assertTrue(expected.range() == actual.range(), what + ": the range survives");
        helper.assertTrue(expected.poi().stream().map(holder -> holder.unwrapKey().orElseThrow()).toList()
                        .equals(actual.poi().stream().map(holder -> holder.unwrapKey().orElseThrow()).toList()),
                what + ": the same POI types match");
    }

    private static void assertBell(GameTestHelper helper, ServerPlayer player, BlockPos bell, String what) {
        ClientWaypoint waypoint = Waypoints.visible(player).get(BELL.toString());
        helper.assertTrue(waypoint != null, what + ": no waypoint");
        helper.assertTrue(waypoint.pos().distanceToSqr(Vec3.atCenterOf(bell)) < 0.0001, what + ": the marker is at the bell's center");
        helper.assertTrue(waypoint.dimension().equals(helper.getLevel().dimension().location())
                && waypoint.entity() == ClientWaypoint.NO_ENTITY && waypoint.placed(), what + ": a placed block target in this dimension");
    }

    private static void move(ServerPlayer player, BlockPos pos) {
        player.moveTo(pos, 0, 0);
    }

    private static RegistryOps<JsonElement> ops(GameTestHelper helper) {
        return RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
    }

    /** Every scheduled assertion restores the shared store and removes its mock player even if it fails. */
    private static void guarded(Runnable cleanup, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
    }
}
