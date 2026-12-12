package dev.dzenthai.storybound.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.compat.cutscene.Cutscenes;
import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.StoryException;
import dev.dzenthai.storybound.core.logic.Actions;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.OnFail;
import dev.dzenthai.storybound.core.logic.ScheduledActions;
import dev.dzenthai.storybound.core.logic.ScriptHooks;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.StoryEvent;
import dev.dzenthai.storybound.core.logic.StoryEvents;
import dev.dzenthai.storybound.core.logic.StoryTrace;
import dev.dzenthai.storybound.core.logic.condition.LogicConditions;
import dev.dzenthai.storybound.core.logic.condition.StateConditions;
import dev.dzenthai.storybound.core.logic.trigger.BuiltinTriggers;
import dev.dzenthai.storybound.core.logic.trigger.CoreTriggers;
import dev.dzenthai.storybound.core.logic.trigger.ProgressTriggers;
import dev.dzenthai.storybound.core.logic.trigger.TriggerDispatcher;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.state.StoryState;
import dev.dzenthai.storybound.core.state.StoryValue;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.nbt.NbtOps;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import dev.dzenthai.storybound.platform.Codecs;
import dev.dzenthai.storybound.platform.Lists;

/** The logic language end to end: JSON parsing, story events, trigger chains, actions and the world conditions and place triggers. */
@SuppressWarnings("removal")
@GameTestHolder(Storybound.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LogicGameTests {
    private LogicGameTests() {}

    /**
     * A script of vanilla commands runs at the entity a selector finds (its ~ ~ ~), skips notes, and nothing runs when no
     * such entity is near; the validator parses every command (a typo, a bad wait, an empty script, an unknown script).
     */
    @GameTest(template = "empty")
    public static void aVanillaScriptRunsAtAnEntityAndIsChecked(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        net.minecraft.world.entity.LivingEntity pig = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.PIG, 2, 2, 2);
        pig.addTag("gametest_camp");
        // Near the pig: the selector looks within 64 blocks of the player, and test plots are far apart.
        player.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 1.5)));
        RegistryOps<com.google.gson.JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        var store = CoreDefinitions.VANILLA_SCRIPTS.serverStore();
        var previous = store.all();
        Map<ResourceLocation, dev.dzenthai.storybound.core.data.VanillaScriptDefinition> installed = new LinkedHashMap<>(previous);
        java.util.function.BiConsumer<String, String> install = (path, json) -> installed.put(key(path), dev.dzenthai.storybound.core.data.VanillaScriptDefinition.CODEC
                .parse(ops, JsonParser.parseString(json)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new)));
        install.accept("camp", "{ \"lines\": [ \"# the merchant's camp\", \"\", \"setblock ~1 ~ ~ minecraft:campfire keep\" ] }");
        install.accept("typo", "{ \"lines\": [ \"weathr thunder\", \"wait soon\" ] }");
        install.accept("empty", "{ \"lines\": [ \"# nothing yet\" ] }");
        store.replace(installed);
        try {
            BlockPos fire = pig.blockPosition().east();
            helper.getLevel().setBlockAndUpdate(fire, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            Actions.runAll(LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(
                    "{ \"type\": \"run_script\", \"script\": \"gametest:camp\", \"at\": { \"type\": \"minecraft:pig\", \"tag\": \"gametest_camp\" } }"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new)), StoryContext.of(player), "gametest", OnFail.ABORT);
            helper.assertTrue(helper.getLevel().getBlockState(fire).is(net.minecraft.world.level.block.Blocks.CAMPFIRE),
                    "a campfire a block east of the pig, at " + fire);
            helper.getLevel().setBlockAndUpdate(fire, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            Actions.runAll(LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(
                    "{ \"type\": \"run_script\", \"script\": \"gametest:camp\", \"at\": { \"type\": \"minecraft:pig\", \"tag\": \"gametest_nobody\" } }"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new)), StoryContext.of(player), "gametest", OnFail.ABORT);
            helper.assertTrue(helper.getLevel().getBlockState(fire).isAir(), "nobody with that tag near: nothing runs");

            List<String> typo = dev.dzenthai.storybound.core.logic.VanillaScripts.problems(helper.getLevel().getServer(), installed.get(key("typo")).lines());
            helper.assertTrue(typo.size() == 2 && typo.get(0).startsWith("line 1:") && typo.get(1).startsWith("line 2: wait"),
                    "a typo and a wait without seconds, each by its line: " + typo);
            List<dev.dzenthai.storybound.core.data.ValidationIssue> issues = dev.dzenthai.storybound.core.data.ValidationService.validate().issues();
            helper.assertTrue(issues.stream().anyMatch(issue -> key("empty").equals(issue.entry()) && !issue.isError()), "an empty script is a warning");
            helper.assertTrue(issues.stream().anyMatch(issue -> key("typo").equals(issue.entry()) && issue.isError()), "the typo is an error");
        } finally {
            store.replace(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void parsesStoryEventJson(GameTestHelper helper) {
        StoryEvent event = parse(helper, """
                {
                  "trigger": { "type": "custom", "id": "gametest:bell" },
                  "conditions": [
                    { "type": "storybound:flag", "key": "gametest:met_elder" },
                    { "type": "var", "key": "gametest:gold", "op": ">=", "value": 5 }
                  ],
                  "actions": { "type": "set_var", "key": "gametest:road", "value": "north" },
                  "once": "party"
                }
                """).getOrThrow(false, Codecs.throwing(message -> new GameTestAssertException("Parse failed: " + message)));

        helper.assertTrue(event.trigger() instanceof CoreTriggers.Custom custom && custom.id().equals(key("bell")), "custom trigger");
        helper.assertTrue(event.conditions() instanceof LogicConditions.All all && all.conditions().size() == 2, "array of conditions means all");
        helper.assertTrue(event.actions().size() == 1, "a single action object is a list of one");
        expect(helper, event.once(), Optional.of(StoryScope.PARTY), "once scope");

        helper.assertTrue(parse(helper, "{ \"trigger\": { \"type\": \"no_such_trigger\" }, \"actions\": [] }").error().isPresent(), "unknown trigger type must fail");
        helper.assertTrue(parse(helper, "{ \"trigger\": { \"type\": \"custom\", \"id\": \"a:b\" }, \"actions\": [ { \"type\": \"var\" } ] }").error().isPresent(),
                "a condition type used as an action must fail");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void varConditionComparesLooseValues(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        ok(() -> StoryState.set(player, StoryScope.PLAYER, key("gold"), new StoryValue.Int(7)));
        ok(() -> StoryState.set(player, StoryScope.PLAYER, key("road"), new StoryValue.Str("north")));
        StoryContext context = StoryContext.of(player);

        expect(helper, condition(helper, "{ \"type\": \"var\", \"key\": \"gametest:gold\", \"op\": \">=\", \"value\": 7 }").test(context), true, "7 >= 7");
        expect(helper, condition(helper, "{ \"type\": \"var\", \"key\": \"gametest:gold\", \"op\": \"<\", \"value\": 7 }").test(context), false, "7 < 7");
        expect(helper, condition(helper, "{ \"type\": \"var\", \"key\": \"gametest:road\", \"value\": \"north\" }").test(context), true, "string equality");
        expect(helper, condition(helper, "{ \"type\": \"var\", \"key\": \"gametest:unset\", \"value\": 0 }").test(context), true, "unset number reads as 0");
        expect(helper, condition(helper, "{ \"type\": \"flag\", \"key\": \"gametest:unset\", \"value\": false }").test(context), true, "unset flag reads as false");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void storyEventRespectsConditionsAndOnce(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withEvents(helper, Map.of(key("bell_event"), """
                {
                  "trigger": { "type": "custom", "id": "gametest:bell" },
                  "conditions": { "type": "var", "key": "gametest:bell_gold", "op": ">=", "value": 5 },
                  "actions": { "type": "add_var", "key": "gametest:bell_count", "amount": 1 },
                  "once": "player"
                }
                """), () -> {
            fireCustom(player, "bell");
            expect(helper, stored(player, "bell_count"), Optional.empty(), "conditions not met yet");

            ok(() -> StoryState.set(player, StoryScope.PLAYER, key("bell_gold"), new StoryValue.Int(5)));
            fireCustom(player, "bell");
            fireCustom(player, "bell");
            expect(helper, stored(player, "bell_count"), Optional.of(new StoryValue.Int(1)), "runs once");
            helper.assertTrue(StoryState.getStored(player, StoryScope.PLAYER, StoryEvents.onceKey(key("bell_event"))).isPresent(), "once flag stored");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void flagChangedChainsEvents(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withEvents(helper, Map.of(key("chain"), """
                {
                  "trigger": { "type": "flag_changed", "key": "gametest:chain_a", "value": true },
                  "actions": { "type": "set_flag", "key": "gametest:chain_b" }
                }
                """), () -> {
            ok(() -> StoryState.set(player, StoryScope.PLAYER, key("chain_a"), new StoryValue.Bool(true)));
            expect(helper, stored(player, "chain_b"), Optional.of(new StoryValue.Bool(true)), "chained flag");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void selfTriggeringEventStops(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withEvents(helper, Map.of(key("loop"), """
                {
                  "trigger": { "type": "flag_changed", "key": "gametest:loop" },
                  "actions": { "type": "add_var", "key": "gametest:loop", "amount": 1 }
                }
                """), () -> {
            ok(() -> StoryState.set(player, StoryScope.PLAYER, key("loop"), new StoryValue.Int(0)));
            int value = stored(player, "loop").map(v -> ((StoryValue.Int) v).value()).orElse(-1);
            helper.assertTrue(value > 0 && value <= 16, "loop must stop at the depth limit, got " + value);
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void itemActionsAndCondition(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        StoryEvent event = parse(helper, """
                {
                  "trigger": { "type": "custom", "id": "gametest:unused" },
                  "actions": [
                    { "type": "give_item", "item": "minecraft:emerald", "count": 70 },
                    { "type": "take_item", "item": "minecraft:emerald", "count": 65 }
                  ]
                }
                """).getOrThrow(false, Codecs.throwing(message -> new GameTestAssertException("Parse failed: " + message)));

        Actions.runAll(event.actions().subList(0, 1), context, "gametest", OnFail.ABORT);
        expect(helper, condition(helper, "{ \"type\": \"has_item\", \"item\": \"minecraft:emerald\", \"count\": 70 }").test(context), true, "70 emeralds given");
        Actions.runAll(event.actions().subList(1, 2), context, "gametest", OnFail.ABORT);
        expect(helper, player.getInventory().countItem(Items.EMERALD), 5, "emeralds left after take_item");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void rewardIsNotPaidWithoutPrice(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withEvents(helper, Map.of(key("trade"), """
                {
                  "trigger": { "type": "custom", "id": "gametest:trade" },
                  "actions": [
                    { "type": "take_item", "item": "minecraft:leather", "count": 10 },
                    { "type": "give_item", "item": "minecraft:diamond_sword" }
                  ],
                  "once": "player"
                }
                """), () -> {
            player.getInventory().add(new ItemStack(Items.LEATHER, 4));
            fireCustom(player, "trade");
            expect(helper, player.getInventory().countItem(Items.DIAMOND_SWORD), 0, "no sword without 10 leather");
            expect(helper, player.getInventory().countItem(Items.LEATHER), 4, "failed take_item takes nothing");

            player.getInventory().add(new ItemStack(Items.LEATHER, 6));
            fireCustom(player, "trade");
            expect(helper, player.getInventory().countItem(Items.DIAMOND_SWORD), 1, "aborted once-event can be retried");
            expect(helper, player.getInventory().countItem(Items.LEATHER), 0, "price taken");

            player.getInventory().add(new ItemStack(Items.LEATHER, 10));
            fireCustom(player, "trade");
            expect(helper, player.getInventory().countItem(Items.DIAMOND_SWORD), 1, "completed once-event does not repeat");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void onFailContinueRunsTheRest(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withEvents(helper, Map.of(key("lenient"), """
                {
                  "trigger": { "type": "custom", "id": "gametest:lenient" },
                  "actions": [
                    { "type": "take_item", "item": "minecraft:leather", "count": 1 },
                    { "type": "set_flag", "key": "gametest:lenient_done" }
                  ],
                  "on_fail": "continue"
                }
                """), () -> {
            fireCustom(player, "lenient");
            expect(helper, stored(player, "lenient_done"), Optional.of(new StoryValue.Bool(true)), "later actions still run");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void areaEnteredFiresOnLoginOnlyWhenAsked(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        Vec3 spawn = player.position();
        String area = "\"area\": { \"center\": [" + spawn.x + ", " + spawn.y + ", " + spawn.z + "], \"radius\": 3 }";
        withEvents(helper, Map.of(
                key("cursed_zone"), "{ \"trigger\": { \"type\": \"area_entered\", " + area + ", \"fire_on_login\": true },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:cursed_count\", \"amount\": 1 } }",
                key("plain_zone"), "{ \"trigger\": { \"type\": \"area_entered\", " + area + " },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:plain_count\", \"amount\": 1 } }"
        ), () -> {
            TriggerDispatcher.tickAreas(helper.getLevel().getServer());
            expect(helper, stored(player, "cursed_count"), Optional.of(new StoryValue.Int(1)), "fire_on_login fires right after login");
            expect(helper, stored(player, "plain_count"), Optional.empty(), "default area does not fire on login");

            player.setPos(spawn.x + 100, spawn.y, spawn.z);
            TriggerDispatcher.tickAreas(helper.getLevel().getServer());
            player.setPos(spawn.x, spawn.y, spawn.z);
            TriggerDispatcher.tickAreas(helper.getLevel().getServer());
            expect(helper, stored(player, "cursed_count"), Optional.of(new StoryValue.Int(2)), "walking back in fires again");
            expect(helper, stored(player, "plain_count"), Optional.of(new StoryValue.Int(1)), "default area fires on walking in");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void timeAndWeatherConditions(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        ServerLevel level = helper.getLevel();
        long dayTime = level.getDayTime();
        float rain = level.getRainLevel(1f);
        float thunder = level.getThunderLevel(1f) / Math.max(rain, 1e-6f);
        Condition day = condition(helper, "{ \"type\": \"time\", \"period\": \"day\" }");
        Condition night = condition(helper, "{ \"type\": \"time\", \"period\": \"night\" }");
        Condition aroundMidnight = condition(helper, "{ \"type\": \"time\", \"min\": 23000, \"max\": 1000 }");
        Condition clear = condition(helper, "{ \"type\": \"weather\", \"weather\": \"clear\" }");
        Condition raining = condition(helper, "{ \"type\": \"weather\", \"weather\": \"rain\" }");
        Condition thundering = condition(helper, "{ \"type\": \"weather\", \"weather\": \"thunder\" }");
        try {
            level.setDayTime(24000L * 3 + 6000);
            expect(helper, List.of(day.test(context), night.test(context), aroundMidnight.test(context)), List.of(true, false, false), "noon on day 4");
            level.setDayTime(18000);
            expect(helper, List.of(day.test(context), night.test(context), aroundMidnight.test(context)), List.of(false, true, false), "midnight");
            level.setDayTime(500);
            expect(helper, aroundMidnight.test(context), true, "a range over the day's end wraps");

            level.setRainLevel(0f);
            level.setThunderLevel(0f);
            expect(helper, List.of(clear.test(context), raining.test(context), thundering.test(context)), List.of(true, false, false), "clear sky");
            level.setRainLevel(1f);
            expect(helper, List.of(clear.test(context), raining.test(context), thundering.test(context)), List.of(false, true, false), "rain");
            level.setThunderLevel(1f);
            expect(helper, List.of(clear.test(context), raining.test(context), thundering.test(context)), List.of(false, true, true), "thunderstorm");
        } finally {
            level.setDayTime(dayTime);
            level.setRainLevel(rain);
            level.setThunderLevel(thunder);
        }
        helper.assertTrue(LogicCodecs.CONDITION.parse(RegistryOps.create(JsonOps.INSTANCE, level.registryAccess()),
                JsonParser.parseString("{ \"type\": \"time\" }")).error().isPresent(), "time without period, min or max must fail");
        level.getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void biomeEnteredFiresWhereThePlayerStands(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        String here = helper.getLevel().getBiome(player.blockPosition()).unwrapKey().orElseThrow().location().toString();
        String elsewhere = here.equals("minecraft:desert") ? "minecraft:jungle" : "minecraft:desert";
        withEvents(helper, Map.of(
                key("biome_login"), "{ \"trigger\": { \"type\": \"biome_entered\", \"biome\": \"" + here + "\", \"fire_on_login\": true },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:biome_login\", \"amount\": 1 } }",
                key("biome_plain"), "{ \"trigger\": { \"type\": \"biome_entered\", \"biome\": [\"" + here + "\"] },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:biome_plain\", \"amount\": 1 } }",
                key("biome_other"), "{ \"trigger\": { \"type\": \"biome_entered\", \"biome\": \"" + elsewhere + "\", \"fire_on_login\": true },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:biome_other\", \"amount\": 1 } }"
        ), () -> {
            TriggerDispatcher.tickAreas(helper.getLevel().getServer());
            TriggerDispatcher.tickAreas(helper.getLevel().getServer());
            expect(helper, stored(player, "biome_login"), Optional.of(new StoryValue.Int(1)), "fire_on_login fires once after login, in " + here);
            expect(helper, stored(player, "biome_plain"), Optional.empty(), "a biome the player was already in on login does not fire");
            expect(helper, stored(player, "biome_other"), Optional.empty(), "another biome does not fire");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void poiEnteredFiresNearAPointOfInterest(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        PoiManager pois = helper.getLevel().getPoiManager();
        BlockPos bell = player.blockPosition().offset(3, 0, 0);
        Holder<PoiType> meeting = BuiltInRegistries.POINT_OF_INTEREST_TYPE.getHolderOrThrow(PoiTypes.MEETING);
        withEvents(helper, Map.of(
                key("village_square"), "{ \"trigger\": { \"type\": \"poi_entered\", \"poi\": \"minecraft:meeting\", \"radius\": 4 },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:square_visits\", \"amount\": 1 } }",
                key("far_square"), "{ \"trigger\": { \"type\": \"poi_entered\", \"poi\": \"minecraft:meeting\", \"radius\": 2 },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:far_visits\", \"amount\": 1 } }"
        ), () -> {
            MinecraftServer server = helper.getLevel().getServer();
            TriggerDispatcher.tickAreas(server);
            try {
                pois.add(bell, meeting);
                TriggerDispatcher.tickAreas(server);
                TriggerDispatcher.tickAreas(server);
                expect(helper, stored(player, "square_visits"), Optional.of(new StoryValue.Int(1)), "coming within the radius fires once");
                expect(helper, stored(player, "far_visits"), Optional.empty(), "a point of interest beyond the radius does not fire");
                pois.remove(bell);
                TriggerDispatcher.tickAreas(server);
                pois.add(bell, meeting);
                TriggerDispatcher.tickAreas(server);
                expect(helper, stored(player, "square_visits"), Optional.of(new StoryValue.Int(2)), "coming back fires again");
            } finally {
                if (pois.existsAtPosition(PoiTypes.MEETING, bell)) {
                    pois.remove(bell);
                }
            }
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cutscenesWorkWithAndWithoutTheMod(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        var play = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("{ \"type\": \"play_cutscene\", \"cutscene\": \"gametest:no_such_cutscene\" }"))
                .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        // Without the mod: not installed; with it: no such cutscene. Either way the action fails and says why.
        helper.assertFalse(Actions.runAll(play, context, "gametest cutscene", OnFail.ABORT), "an unknown or impossible cutscene fails");
        expect(helper, condition(helper, "{ \"type\": \"in_cutscene\" }").test(context), false, "watching nothing");
        withEvents(helper, Map.of(key("after_cutscene"), """
                { "trigger": { "type": "cutscene_finished", "cutscene": "gametest:prologue", "reason": "finish" },
                  "actions": { "type": "add_var", "key": "gametest:after_cutscene", "amount": 1 } }
                """), () -> {
            TriggerDispatcher.fire(Cutscenes.CUTSCENE_FINISHED.get(), context, new Cutscenes.Finished(key("prologue"), Cutscenes.Reason.INTERRUPT));
            TriggerDispatcher.fire(Cutscenes.CUTSCENE_FINISHED.get(), context, new Cutscenes.Finished(key("other"), Cutscenes.Reason.FINISH));
            TriggerDispatcher.fire(Cutscenes.CUTSCENE_FINISHED.get(), context, new Cutscenes.Finished(key("prologue"), Cutscenes.Reason.FINISH));
            expect(helper, stored(player, "after_cutscene"), Optional.of(new StoryValue.Int(1)), "only that cutscene played to the end");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loggedInFiresOnJoiningAndFirstTimeOnlyOnTheFirstVisit(GameTestHelper helper) {
        withEvents(helper, Map.of(
                key("on_login"), "{ \"trigger\": { \"type\": \"logged_in\" }, \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:logins\", \"amount\": 1 } }",
                key("on_first"), "{ \"trigger\": { \"type\": \"logged_in\", \"first_time\": true }, \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:first_logins\", \"amount\": 1 } }"), () -> {
            ServerPlayer player = MockPlayers.inLevel(helper);
            expect(helper, stored(player, "logins"), Optional.of(new StoryValue.Int(1)), "joining fires it");
            expect(helper, stored(player, "first_logins"), Optional.of(new StoryValue.Int(1)), "a player who never left is here for the first time");
            player.awardStat(Stats.LEAVE_GAME);
            MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(player));
            expect(helper, stored(player, "logins"), Optional.of(new StoryValue.Int(2)), "every time");
            expect(helper, stored(player, "first_logins"), Optional.of(new StoryValue.Int(1)), "not after leaving once");
            helper.getLevel().getServer().getPlayerList().remove(player);
        });
        helper.succeed();
    }

    /**
     * A once story event whose trigger's state already holds runs, once; an event without once stays an event; an
     * aborted one is not retried while its state keeps holding.
     */
    @GameTest(template = "empty")
    public static void onceEventsRunWhenTheirStateAlreadyHolds(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        ok(() -> StoryState.set(player, StoryScope.PLAYER, key("lit_beacon"), new StoryValue.Bool(true)));
        String trigger = "{ \"type\": \"flag_changed\", \"key\": \"gametest:lit_beacon\", \"value\": true }";
        withEvents(helper, Map.of(
                key("beacon_once"), "{ \"trigger\": " + trigger + ", \"once\": \"player\","
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:beacon_once\", \"amount\": 1 } }",
                key("beacon_every"), "{ \"trigger\": " + trigger + ","
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:beacon_every\", \"amount\": 1 } }",
                key("beacon_paid"), "{ \"trigger\": " + trigger + ", \"once\": \"player\","
                        + " \"actions\": [ { \"type\": \"add_var\", \"key\": \"gametest:beacon_tries\", \"amount\": 1 },"
                        + " { \"type\": \"take_item\", \"item\": \"minecraft:diamond\" } ] }"), () -> {
            StoryEvents.checkStates(player);
            StoryEvents.checkStates(player);
            expect(helper, stored(player, "beacon_once"), Optional.of(new StoryValue.Int(1)), "the once event ran, once");
            expect(helper, stored(player, "beacon_every"), Optional.empty(), "an event without once waits for a change");
            expect(helper, stored(player, "beacon_tries"), Optional.of(new StoryValue.Int(1)), "an aborted one is not retried every second");
            ok(() -> StoryState.set(player, StoryScope.PLAYER, key("lit_beacon"), new StoryValue.Bool(false)));
            StoryEvents.checkStates(player);
            ok(() -> StoryState.set(player, StoryScope.PLAYER, key("lit_beacon"), new StoryValue.Bool(true)));
            StoryEvents.checkStates(player);
            expect(helper, stored(player, "beacon_tries"), Optional.of(new StoryValue.Int(2)), "but again once its state came back"
                    + " (by the change itself, and not a second time by its state)");
        });
        StoryEvents.forget(player.getUUID());
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void progressTriggersAndConditions(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        MinecraftServer server = helper.getLevel().getServer();
        StoryContext context = StoryContext.of(player);
        player.experienceLevel = 0;
        withEvents(helper, Map.of(
                key("on_level"), "{ \"trigger\": { \"type\": \"level_reached\", \"level\": 5 }, \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:levels\", \"amount\": 1 } }",
                key("on_jumps"), "{ \"trigger\": { \"type\": \"stat_reached\", \"stat\": \"minecraft:jump\", \"value\": 2 }, \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:jumps\", \"amount\": 1 } }",
                key("on_travel"), "{ \"trigger\": { \"type\": \"dimension_changed\", \"to\": \"minecraft:the_nether\" }, \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:travels\", \"amount\": 1 } }",
                key("on_stone"), "{ \"trigger\": { \"type\": \"advancement_earned\", \"advancement\": \"minecraft:story/mine_stone\" }, \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:stone\", \"amount\": 1 } }"), () -> {
            ProgressTriggers.checkValues(server);
            player.experienceLevel = 6;
            player.awardStat(Stats.JUMP);
            ProgressTriggers.checkValues(server);
            expect(helper, stored(player, "levels"), Optional.of(new StoryValue.Int(1)), "level 5 reached");
            expect(helper, stored(player, "jumps"), Optional.empty(), "one jump of two");
            player.awardStat(Stats.JUMP);
            player.experienceLevel = 7;
            ProgressTriggers.checkValues(server);
            expect(helper, stored(player, "jumps"), Optional.of(new StoryValue.Int(1)), "two jumps");
            expect(helper, stored(player, "levels"), Optional.of(new StoryValue.Int(1)), "not again past the level");

            TriggerDispatcher.fire(BuiltinTriggers.DIMENSION_CHANGED.get(), context, new ProgressTriggers.Travel(Level.OVERWORLD, Level.END));
            TriggerDispatcher.fire(BuiltinTriggers.DIMENSION_CHANGED.get(), context, new ProgressTriggers.Travel(Level.OVERWORLD, Level.NETHER));
            expect(helper, stored(player, "travels"), Optional.of(new StoryValue.Int(1)), "only into the Nether");
            var stone = server.getAdvancements().getAdvancement(new ResourceLocation("story/mine_stone"));
            helper.assertTrue(stone != null, "the vanilla advancement is loaded");
            TriggerDispatcher.fire(BuiltinTriggers.ADVANCEMENT_EARNED.get(), context, stone);
            expect(helper, stored(player, "stone"), Optional.of(new StoryValue.Int(1)), "the advancement");
        });
        expect(helper, condition(helper, "{ \"type\": \"level\", \"min\": 7, \"max\": 10 }").test(context), true, "level in range");
        expect(helper, condition(helper, "{ \"type\": \"stat\", \"stat\": \"minecraft:jump\", \"min\": 3 }").test(context), false, "two jumps of three");
        expect(helper, condition(helper, "{ \"type\": \"advancement\", \"advancement\": \"minecraft:story/mine_stone\", \"done\": false }").test(context), true,
                "not earned (the trigger was fired by hand)");
        expect(helper, condition(helper, "{ \"type\": \"advancement\", \"advancement\": \"gametest:no_such\" }").test(context), false, "unknown: never done");
        server.getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void waitAndScheduleRunTheRestLater(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        var actions = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("""
                [ { "type": "add_var", "key": "gametest:waited", "amount": 1 },
                  { "type": "schedule", "seconds": 0.25, "actions": { "type": "add_var", "key": "gametest:scheduled", "amount": 1 } },
                  { "type": "add_var", "key": "gametest:scheduled", "amount": 10 },
                  { "type": "wait", "seconds": 0.5 },
                  { "type": "add_var", "key": "gametest:waited", "amount": 1 } ]
                """)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        // Other tasks may wait for the player (a story event of the test story), so only this list's are counted.
        int before = ScheduledActions.pending(helper.getLevel().getServer(), player.getUUID());
        helper.assertTrue(Actions.runAll(actions, context, "gametest wait", OnFail.ABORT), "the list is done at once");
        expect(helper, stored(player, "waited"), Optional.of(new StoryValue.Int(1)), "before the wait, at once");
        expect(helper, stored(player, "scheduled"), Optional.of(new StoryValue.Int(10)), "schedule lets the list go on");
        helper.assertTrue(ScheduledActions.pending(helper.getLevel().getServer(), player.getUUID()) == before + 2, "two tasks wait");
        helper.runAfterDelay(30, () -> {
            expect(helper, stored(player, "waited"), Optional.of(new StoryValue.Int(2)), "after the wait");
            expect(helper, stored(player, "scheduled"), Optional.of(new StoryValue.Int(11)), "the scheduled actions ran");
            helper.assertTrue(ScheduledActions.pending(helper.getLevel().getServer(), player.getUUID()) == before, "nothing of the list waits");
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }

    /** A mob spawned by an offset into a hill comes out on top of it, not stuck in it. */
    @GameTest(template = "open")
    public static void aSpawnInBlocksMovesToRoom(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        player.moveTo(helper.absoluteVec(new Vec3(1.5, 1, 1.5)));
        // A hill two blocks high where the offset lands.
        helper.setBlock(new BlockPos(3, 1, 1), Blocks.STONE);
        helper.setBlock(new BlockPos(3, 2, 1), Blocks.STONE);
        var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        var actions = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("""
                [ { "type": "spawn_entity", "entity": "minecraft:zombie", "offset": [2, 0, 0], "tag": "gametest_hill", "nbt": { "NoAI": true } },
                  { "type": "spawn_entity", "entity": "minecraft:zombie", "offset": [0, 0, 2], "tag": "gametest_flat", "nbt": { "NoAI": true } } ]
                """)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        helper.assertTrue(Actions.runAll(actions, StoryContext.of(player), "gametest spawn", OnFail.ABORT), "both spawn");
        Zombie hill = helper.getLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(8), zombie -> zombie.getTags().contains("gametest_hill")).get(0);
        Zombie flat = helper.getLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(8), zombie -> zombie.getTags().contains("gametest_flat")).get(0);
        helper.assertTrue(helper.getLevel().noCollision(hill), "the one in the hill is in no block");
        helper.assertTrue(Math.abs(hill.getY() - (player.getY() + 2)) < 0.01 && Math.abs(hill.getX() - (player.getX() + 2)) < 0.01,
                "right on top of the hill: " + hill.position() + " from " + player.position());
        helper.assertTrue(Math.abs(flat.getY() - player.getY()) < 0.01 && Math.abs(flat.getZ() - (player.getZ() + 2)) < 0.01, "one with room stays where it was asked");
        hill.discard();
        flat.discard();
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sceneActionsStageAScene(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        player.moveTo(origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + 0.5);
        StoryContext context = StoryContext.of(player);
        var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        String json = """
                [ { "type": "spawn_entity", "entity": "minecraft:zombie", "count": 2, "offset": [2, 0, 0],
                    "tag": ["gametest_kairen", "gametest_boss"], "name": { "literal": "Kairen" }, "nbt": { "NoAI": true } },
                  { "type": "effect", "effect": "minecraft:slowness", "duration": 5, "amplifier": 1 },
                  { "type": "title", "title": { "literal": "Chapter II" }, "subtitle": { "literal": "The ash" } },
                  { "type": "sound_at", "sound": "minecraft:entity.wither.spawn", "offset": [0, 2, 0] },
                  { "type": "teleport", "pos": [%d, %d, %d], "yaw": 90 } ]
                """.formatted(origin.getX() + 3, origin.getY() + 1, origin.getZ() + 3);
        var actions = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(json)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        helper.assertTrue(Actions.runAll(actions, context, "gametest scene", OnFail.ABORT), "every scene action runs");

        var spawned = helper.getLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(16), zombie -> zombie.getTags().contains("gametest_kairen"));
        helper.assertTrue(spawned.size() == 2, "two zombies: " + spawned.size());
        Zombie kairen = spawned.get(0);
        helper.assertTrue(kairen.getTags().contains("gametest_boss") && kairen.isNoAi() && kairen.isPersistenceRequired()
                && kairen.getCustomName() != null && kairen.getCustomName().getString().equals("Kairen"), "tags, NBT, name, kept from despawning");
        helper.assertTrue(player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && player.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier() == 1
                && player.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getDuration() <= 100, "the effect for 5 seconds at level II");
        helper.assertTrue(Math.abs(player.getX() - (origin.getX() + 3)) < 0.01 && Math.abs(player.getYRot() - 90) < 0.01, "teleported and turned");

        var clear = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("{ \"type\": \"effect\", \"effect\": \"minecraft:slowness\", \"clear\": true }"))
                .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        Actions.runAll(clear, context, "gametest scene", OnFail.ABORT);
        helper.assertFalse(player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "clear takes it away");

        var onEntity = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("{ \"type\": \"effect\", \"effect\": \"minecraft:glowing\", \"target\": \"entity\" }"))
                .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        helper.assertFalse(Actions.runAll(onEntity, context, "gametest scene", OnFail.ABORT), "\"entity\" without one fails");
        helper.assertTrue(Actions.runAll(onEntity, new StoryContext(player, kairen), "gametest scene", OnFail.ABORT) && kairen.hasEffect(MobEffects.GLOWING),
                "and works on the context entity");

        // "unique": a second player reaching the same scene does not get a second NPC.
        var unique = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(
                        "[ { \"type\": \"spawn_entity\", \"entity\": \"minecraft:zombie\", \"tag\": [\"gametest_kairen\", \"gametest_boss\"], \"unique\": true },"
                                + " { \"type\": \"add_var\", \"key\": \"gametest:after_unique\", \"amount\": 1 } ]"))
                .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        helper.assertTrue(Actions.runAll(unique, context, "gametest scene", OnFail.ABORT), "a unique spawn of one already there is not a failure");
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(64), zombie -> zombie.getTags().contains("gametest_kairen")).size() == 2,
                "and spawns nothing");
        spawned.forEach(Entity::discard);
        Actions.runAll(unique, context, "gametest scene", OnFail.ABORT);
        var alone = helper.getLevel().getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(64), zombie -> zombie.getTags().contains("gametest_kairen"));
        helper.assertTrue(alone.size() == 1, "with none there it spawns one: " + alone.size());
        alone.forEach(Entity::discard);
        helper.assertTrue(LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("{ \"type\": \"spawn_entity\", \"entity\": \"minecraft:zombie\", \"unique\": true }")).error().isPresent(),
                "unique without a tag is refused");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void scriptArgsReachTheHandlerAndSurviveEncoding(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        List<JsonObject> received = new ArrayList<>();
        ScriptHooks.registerAction(key("spawn"), (ctx, args) -> {
            received.add(args.deepCopy());
            // A handler changing its arguments must not change the next run's.
            args.addProperty("boss", "changed");
        });
        ScriptHooks.registerCondition(key("near"), (ctx, args) -> args.has("radius") && args.get("radius").getAsInt() == 8);
        String json = "{ \"type\": \"kubejs\", \"id\": \"gametest:spawn\", \"args\": { \"boss\": \"gametest:wraith\", \"at\": [1, 64, 2] } }";
        var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        var actions = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(json)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        Actions.runAll(actions, context, "gametest", OnFail.ABORT);
        Actions.runAll(actions, context, "gametest", OnFail.ABORT);
        helper.assertTrue(received.size() == 2 && received.get(1).get("boss").getAsString().equals("gametest:wraith")
                && received.get(1).getAsJsonArray("at").size() == 3, "the handler got the args, unchanged by the run before: " + received);
        expect(helper, condition(helper, "{ \"type\": \"kubejs\", \"id\": \"gametest:near\", \"args\": { \"radius\": 8 } }").test(context), true, "condition args");
        expect(helper, condition(helper, "{ \"type\": \"kubejs\", \"id\": \"gametest:near\" }").test(context), false, "no args: an empty object");
        // Written back as read (files, the dev mode), and through NBT as definitions are synced.
        JsonObject written = LogicCodecs.ACTION.encodeStart(ops, actions.get(0)).getOrThrow(false, Codecs.THROW).getAsJsonObject();
        expect(helper, written.get("args"), JsonParser.parseString(json).getAsJsonObject().get("args"), "JSON round trip");
        var nbtOps = RegistryOps.create(NbtOps.INSTANCE, helper.getLevel().registryAccess());
        var nbt = LogicCodecs.ACTION.encodeStart(nbtOps, actions.get(0)).getOrThrow(false, Codecs.THROW);
        expect(helper, LogicCodecs.ACTION.parse(nbtOps, nbt).getOrThrow(false, Codecs.THROW), actions.get(0), "NBT round trip");
        ScriptHooks.clear();
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void scriptHooksAreUsedById(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        Condition hooked = condition(helper, "{ \"type\": \"kubejs\", \"id\": \"gametest:always\" }");

        expect(helper, hooked.test(context), false, "missing hook fails closed");
        ScriptHooks.registerCondition(key("always"), ctx -> ctx.player() == player);
        expect(helper, hooked.test(context), true, "registered hook");
        helper.assertTrue(hooked instanceof LogicConditions.Script, "kubejs type");
        helper.assertTrue(!(hooked instanceof StateConditions.Flag), "sanity");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    private static ResourceLocation key(String path) {
        return new ResourceLocation("gametest", path);
    }

    private static Optional<StoryValue> stored(ServerPlayer player, String path) {
        return StoryState.getStored(player, StoryScope.PLAYER, key(path));
    }

    @GameTest(template = "empty")
    public static void traceSaysWhichConditionFailedAndWhatRan(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        MinecraftServer server = helper.getLevel().getServer();
        Path file = StoryTrace.file(server);
        long start = io(() -> Files.exists(file) ? Files.size(file) : 0L);
        StoryTrace.enable(server, Set.of(player.getUUID()), List.of(player.getGameProfile().getName()));
        try {
            withEvents(helper, Map.of(key("traced_event"), """
                    {
                      "trigger": { "type": "custom", "id": "gametest:traced" },
                      "conditions": [
                        { "type": "flag", "key": "gametest:trace_gate" },
                        { "type": "any", "conditions": [
                          { "type": "var", "key": "gametest:trace_gold", "op": ">=", "value": 5 },
                          { "type": "has_item", "item": "minecraft:diamond" } ] } ],
                      "actions": [
                        { "type": "add_var", "key": "gametest:trace_count", "amount": 1 },
                        { "type": "kubejs", "id": "gametest:no_such_script" } ]
                    }
                    """), () -> {
                fireCustom(player, "traced");
                ok(() -> StoryState.set(player, StoryScope.PLAYER, key("trace_gate"), new StoryValue.Bool(true)));
                fireCustom(player, "traced");
                ok(() -> StoryState.set(player, StoryScope.PLAYER, key("trace_gold"), new StoryValue.Int(5)));
                fireCustom(player, "traced");
            });
        } finally {
            StoryTrace.disable();
        }
        List<JsonObject> lines = io(() -> {
            List<JsonObject> read = new ArrayList<>();
            try (var in = Files.newInputStream(file)) {
                in.skipNBytes(start);
                for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                    if (!line.isBlank()) {
                        read.add(JsonParser.parseString(line).getAsJsonObject());
                    }
                }
            }
            return read;
        });
        List<JsonObject> checks = lines.stream().filter(line -> line.get("kind").getAsString().equals("conditions")).toList();
        helper.assertTrue(lines.stream().filter(line -> line.get("kind").getAsString().equals("trigger")
                && line.get("source").getAsString().equals("story event gametest:traced_event")).count() == 3, "three triggers traced: " + lines);
        helper.assertTrue(checks.size() == 3, "three checks traced: " + checks);
        JsonObject first = checks.get(0).getAsJsonArray("failed").get(0).getAsJsonObject();
        helper.assertTrue(first.get("path").getAsString().equals("[0]") && first.get("why").getAsString().contains("gametest:trace_gate"),
                "the flag is the reason first: " + first);
        var second = checks.get(1).getAsJsonArray("failed");
        helper.assertTrue(second.size() == 2 && second.get(0).getAsJsonObject().get("path").getAsString().equals("[1].conditions[0]")
                && second.get(0).getAsJsonObject().get("why").getAsString().contains("is unset, wanted >= 5")
                && second.get(1).getAsJsonObject().get("why").getAsString().equals("has 0, wanted 1"), "both alternatives of any: " + second);
        helper.assertTrue(checks.get(2).get("passed").getAsBoolean(), "then it passes");
        helper.assertTrue(lines.stream().anyMatch(line -> line.get("kind").getAsString().equals("action") && line.get("result").getAsString().equals("ok")
                && line.get("type").getAsString().equals("storybound:add_var")), "the action that ran");
        helper.assertTrue(lines.stream().anyMatch(line -> line.get("kind").getAsString().equals("note")
                && line.get("message").getAsString().contains("no script registers the action")), "the missing script");
        helper.assertTrue(Lists.last(lines).get("kind").getAsString().equals("trace_off"), "the end is marked");
        server.getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * A story event with a cooldown runs, is skipped while it cools down (its conditions are not even asked), and runs
     * again once the time has passed; a run whose actions aborted starts no cooldown.
     */
    @GameTest(template = "empty")
    public static void storyEventCooldownWaitsAndAnAbortedRunDoesNotCount(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        ResourceLocation id = key("raid_cooldown");
        withEvents(helper, Map.of(id, """
                {
                  "trigger": { "type": "custom", "id": "gametest:raid" },
                  "actions": [
                    { "type": "take_item", "item": "minecraft:leather", "count": 1 },
                    { "type": "add_var", "key": "gametest:raids", "amount": 1 }
                  ],
                  "cooldown": { "seconds": 600 }
                }
                """), () -> {
            fireCustom(player, "raid");
            expect(helper, stored(player, "raids"), Optional.empty(), "without leather the run aborts");
            expect(helper, StoryState.getStored(player, StoryScope.PLAYER, StoryEvents.cooldownKey(id)), Optional.empty(),
                    "and an aborted run starts no cooldown");

            player.getInventory().add(new ItemStack(Items.LEATHER, 3));
            fireCustom(player, "raid");
            expect(helper, stored(player, "raids"), Optional.of(new StoryValue.Int(1)), "with leather it runs");
            int now = (int) (helper.getLevel().getServer().overworld().getGameTime() / 20);
            expect(helper, StoryState.getStored(player, StoryScope.PLAYER, StoryEvents.cooldownKey(id)), Optional.of(new StoryValue.Int(now + 600)),
                    "and may run again 600 s of game time later");
            fireCustom(player, "raid");
            expect(helper, stored(player, "raids"), Optional.of(new StoryValue.Int(1)), "skipped while cooling down");
            expect(helper, player.getInventory().countItem(Items.LEATHER), 2, "its actions did not run");

            // The 600 seconds have passed.
            ok(() -> StoryState.set(player, StoryScope.PLAYER, StoryEvents.cooldownKey(id), new StoryValue.Int(now)));
            fireCustom(player, "raid");
            expect(helper, stored(player, "raids"), Optional.of(new StoryValue.Int(2)), "runs again after the cooldown");
        });
        helper.assertTrue(parse(helper, "{ \"trigger\": { \"type\": \"custom\", \"id\": \"gametest:raid\" }, \"actions\": [],"
                + " \"cooldown\": { \"seconds\": 0 } }").error().isPresent(), "a cooldown of 0 seconds is refused");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * The entities condition counts living entities that match within the radius: by a selector's tag or by type, the
     * far, the dead and the untagged left out; "max": 0 holds once none are left; min above max is refused.
     */
    @GameTest(template = "empty")
    public static void entitiesConditionCountsWhatIsNear(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        player.moveTo(origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + 0.5);
        StoryContext context = StoryContext.of(player);
        List<Zombie> zombies = new ArrayList<>();
        for (double[] at : new double[][] { { 3, 0 }, { -3, 2 }, { 20, 0 }, { 0, -4 } }) {
            Zombie zombie = new Zombie(helper.getLevel());
            zombie.moveTo(player.getX() + at[0], player.getY(), player.getZ() + at[1]);
            zombie.setNoAi(true);
            if (zombies.size() < 3) {
                zombie.addTag("gametest_raider");
            }
            helper.getLevel().addFreshEntity(zombie);
            zombies.add(zombie);
        }
        try {
            Condition any = condition(helper, "{ \"type\": \"entities\", \"entity\": { \"tag\": \"gametest_raider\" }, \"radius\": 8 }");
            Condition two = condition(helper, "{ \"type\": \"entities\", \"entity\": { \"tag\": \"gametest_raider\" }, \"radius\": 8, \"min\": 2, \"max\": 2 }");
            Condition three = condition(helper, "{ \"type\": \"entities\", \"entity\": { \"tag\": \"gametest_raider\" }, \"radius\": 8, \"min\": 3 }");
            Condition none = condition(helper, "{ \"type\": \"entities\", \"entity\": { \"tag\": \"gametest_raider\" }, \"radius\": 8, \"max\": 0 }");
            Condition wide = condition(helper, "{ \"type\": \"entities\", \"entity\": { \"tag\": \"gametest_raider\" }, \"radius\": 32, \"min\": 3 }");
            Condition byType = condition(helper, "{ \"type\": \"entities\", \"entity\": \"minecraft:zombie\", \"radius\": 8, \"min\": 3 }");
            expect(helper, List.of(any.test(context), two.test(context), three.test(context), none.test(context)), List.of(true, true, false, false),
                    "two tagged zombies within 8 blocks, the third 20 away");
            expect(helper, wide.test(context), true, "within 32 blocks the far one counts too");
            expect(helper, byType.test(context), true, "by type, the untagged one counts as well");

            zombies.get(0).kill();
            expect(helper, List.of(any.test(context), two.test(context)), List.of(true, false), "a dead one does not count");
            zombies.get(1).discard();
            expect(helper, List.of(any.test(context), none.test(context)), List.of(false, true), "none left near");
        } finally {
            zombies.forEach(Entity::discard);
        }
        helper.assertTrue(LogicCodecs.CONDITION.parse(RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess()),
                JsonParser.parseString("{ \"type\": \"entities\", \"entity\": \"minecraft:zombie\", \"min\": 3, \"max\": 1 }")).error().isPresent(),
                "min above max is refused");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /** entity_killed takes a selector: only the tagged zombies count for it; a type alone still counts every zombie. */
    @GameTest(template = "empty")
    public static void entityKilledTakesASelector(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withEvents(helper, Map.of(key("raider_killed"), """
                {
                  "trigger": { "type": "entity_killed", "entity": { "type": "minecraft:zombie", "tag": "gametest_raider" } },
                  "actions": { "type": "add_var", "key": "gametest:raiders_killed", "amount": 1 }
                }
                """, key("zombie_killed"), """
                {
                  "trigger": { "type": "entity_killed", "entity": "minecraft:zombie" },
                  "actions": { "type": "add_var", "key": "gametest:zombies_killed", "amount": 1 }
                }
                """), () -> {
            Zombie raider = new Zombie(helper.getLevel());
            raider.addTag("gametest_raider");
            Zombie stranger = new Zombie(helper.getLevel());
            for (Zombie victim : List.of(raider, stranger)) {
                TriggerDispatcher.fire(BuiltinTriggers.ENTITY_KILLED.get(), new StoryContext(player, victim), new CoreTriggers.Kill(victim, true, false));
            }
            expect(helper, stored(player, "raiders_killed"), Optional.of(new StoryValue.Int(1)), "only the tagged one is a raider");
            expect(helper, stored(player, "zombies_killed"), Optional.of(new StoryValue.Int(2)), "a type counts both");
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * A place's "at" takes a selector: the spawn lands by the nearest matching entity (a village's Elder, found by his
     * tag), and fails when none is near; "leashed_to" puts each spawned llama on a lead held by the trader, and spawns
     * it loose when no holder is near.
     */
    @GameTest(template = "empty")
    public static void aPlaceFindsAnNpcAndLlamasFollowTheirTrader(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        player.moveTo(origin.getX() + 0.5, origin.getY() + 1, origin.getZ() + 0.5);
        StoryContext context = StoryContext.of(player);
        var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
        net.minecraft.world.entity.npc.Villager elder = new net.minecraft.world.entity.npc.Villager(net.minecraft.world.entity.EntityType.VILLAGER, helper.getLevel());
        elder.moveTo(player.getX() + 20, player.getY(), player.getZ());
        elder.setNoAi(true);
        elder.addTag("gametest_elder");
        helper.getLevel().addFreshEntity(elder);
        // A tick or two later: in a batch of many tests the elder's chunk may still be loading, and a search does not see him yet.
        helper.runAfterDelay(2, () -> placeAndLeash(helper, player, context, ops, elder));
    }

    private static void placeAndLeash(GameTestHelper helper, ServerPlayer player, StoryContext context,
                                      RegistryOps<com.google.gson.JsonElement> ops, net.minecraft.world.entity.npc.Villager elder) {
        List<Entity> spawned = new ArrayList<>();
        try {
            var atElder = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(
                    "{ \"type\": \"spawn_entity\", \"entity\": \"minecraft:pillager\", \"at\": { \"tag\": \"gametest_elder\" }, \"offset\": [2, 0, 0],"
                            + " \"tag\": \"gametest_near_elder\", \"nbt\": { \"NoAI\": true } }")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            helper.assertTrue(Actions.runAll(atElder, context, "gametest place", OnFail.ABORT), "spawned by the elder");
            spawned.addAll(helper.getLevel().getEntities((Entity) null, player.getBoundingBox().inflate(64), entity -> entity.getTags().contains("gametest_near_elder")));
            helper.assertTrue(spawned.size() == 1 && spawned.get(0).distanceTo(elder) < 3, "two blocks from the elder, 20 from the player: " + spawned);

            elder.discard();
            helper.assertFalse(Actions.runAll(atElder, context, "gametest place", OnFail.ABORT), "no elder near: the spawn fails");

            var trader = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(
                    "[ { \"type\": \"spawn_entity\", \"entity\": \"minecraft:wandering_trader\", \"offset\": [3, 0, 0], \"tag\": \"gametest_trader\", \"nbt\": { \"NoAI\": true } },"
                            + " { \"type\": \"spawn_entity\", \"entity\": \"minecraft:trader_llama\", \"count\": 2, \"offset\": [5, 0, 0], \"tag\": \"gametest_llama\","
                            + " \"leashed_to\": { \"tag\": \"gametest_trader\" } } ]")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            helper.assertTrue(Actions.runAll(trader, context, "gametest leash", OnFail.ABORT), "the trader and his llamas");
            List<Entity> traders = helper.getLevel().getEntities((Entity) null, player.getBoundingBox().inflate(16), entity -> entity.getTags().contains("gametest_trader"));
            List<Entity> llamas = helper.getLevel().getEntities((Entity) null, player.getBoundingBox().inflate(16), entity -> entity.getTags().contains("gametest_llama"));
            spawned.addAll(traders);
            spawned.addAll(llamas);
            helper.assertTrue(traders.size() == 1 && llamas.size() == 2, "one trader, two llamas: " + traders + " " + llamas);
            helper.assertTrue(llamas.stream().allMatch(llama -> llama instanceof net.minecraft.world.entity.Mob leashable && leashable.getLeashHolder() == traders.get(0)),
                    "both on his leads");

            traders.get(0).discard();
            var loose = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString(
                    "{ \"type\": \"spawn_entity\", \"entity\": \"minecraft:trader_llama\", \"offset\": [5, 0, 0], \"tag\": \"gametest_loose\","
                            + " \"leashed_to\": { \"tag\": \"gametest_trader\" } }")).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            helper.assertTrue(Actions.runAll(loose, context, "gametest leash", OnFail.ABORT), "no holder is not a failure");
            List<Entity> looseOnes = helper.getLevel().getEntities((Entity) null, player.getBoundingBox().inflate(16), entity -> entity.getTags().contains("gametest_loose"));
            spawned.addAll(looseOnes);
            helper.assertTrue(looseOnes.size() == 1 && looseOnes.get(0) instanceof net.minecraft.world.entity.Mob leashable && !leashable.isLeashed(),
                    "spawned loose");
        } finally {
            spawned.forEach(Entity::discard);
            elder.discard();
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /** has_item counts the armour slots too; with "worn" only what is on, so armour in the bag does not count. */
    @GameTest(template = "empty")
    public static void hasItemTellsWornArmourFromCarried(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        StoryContext context = StoryContext.of(player);
        Condition carried = condition(helper, "{ \"type\": \"has_item\", \"item\": \"minecraft:leather_chestplate\" }");
        Condition worn = condition(helper, "{ \"type\": \"has_item\", \"item\": \"minecraft:leather_chestplate\", \"worn\": true }");
        Condition sword = condition(helper, "{ \"type\": \"has_item\", \"tag\": \"minecraft:swords\" }");
        expect(helper, List.of(carried.test(context), worn.test(context), sword.test(context)), List.of(false, false, false), "nothing yet");
        player.getInventory().add(new ItemStack(Items.LEATHER_CHESTPLATE));
        player.getInventory().add(new ItemStack(Items.WOODEN_SWORD));
        expect(helper, List.of(carried.test(context), worn.test(context), sword.test(context)), List.of(true, false, true), "in the bag: carried, not worn; any sword");
        player.getInventory().clearOrCountMatchingItems(stack -> stack.is(Items.LEATHER_CHESTPLATE), -1, player.inventoryMenu.getCraftSlots());
        player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
        expect(helper, List.of(carried.test(context), worn.test(context)), List.of(true, true), "put on: both");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    private static void fireCustom(ServerPlayer player, String id) {
        TriggerDispatcher.fire(BuiltinTriggers.CUSTOM.get(), StoryContext.of(player), key(id));
    }

    private static DataResult<StoryEvent> parse(GameTestHelper helper, String json) {
        return StoryEvent.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess()), JsonParser.parseString(json));
    }

    private static Condition condition(GameTestHelper helper, String json) {
        return LogicCodecs.CONDITION.parse(RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess()), JsonParser.parseString(json))
                .getOrThrow(false, Codecs.throwing(message -> new GameTestAssertException("Condition parse failed: " + message)));
    }

    /** Installs story events for the duration of {@code body}, then restores the loaded ones. */
    private static void withEvents(GameTestHelper helper, Map<ResourceLocation, String> events, Runnable body) {
        Map<ResourceLocation, StoryEvent> previous = CoreDefinitions.EVENTS.serverStore().all();
        Map<ResourceLocation, StoryEvent> installed = new LinkedHashMap<>(previous);
        events.forEach((id, json) -> installed.put(id, parse(helper, json).getOrThrow(false, Codecs.throwing(message -> new GameTestAssertException("Parse failed: " + message)))));
        CoreDefinitions.EVENTS.serverStore().replace(installed);
        StoryEvents.rebuild();
        try {
            body.run();
        } finally {
            CoreDefinitions.EVENTS.serverStore().replace(previous);
            StoryEvents.rebuild();
        }
    }

    private static void ok(StoryAction action) {
        try {
            action.run();
        } catch (StoryException e) {
            throw new GameTestAssertException("Unexpected failure: " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface IoSupplier<T> {
        T get() throws IOException;
    }

    private static <T> T io(IoSupplier<T> supplier) {
        try {
            return supplier.get();
        } catch (IOException e) {
            throw new GameTestAssertException("Unexpected I/O failure: " + e.getMessage());
        }
    }

    private static void expect(GameTestHelper helper, Object actual, Object expected, String what) {
        helper.assertTrue(Objects.equals(actual, expected), what + ": expected " + expected + ", got " + actual);
    }

    @FunctionalInterface
    private interface StoryAction {
        void run() throws StoryException;
    }
}
