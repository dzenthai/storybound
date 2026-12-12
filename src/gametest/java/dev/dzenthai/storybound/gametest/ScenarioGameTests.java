package dev.dzenthai.storybound.gametest;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.event.DialogueEvent.EndReason;
import dev.dzenthai.storybound.core.logic.trigger.TriggerDispatcher;
import dev.dzenthai.storybound.module.dialogue.Dialogues;
import dev.dzenthai.storybound.module.dialogue.NpcBindings;
import dev.dzenthai.storybound.module.dialogue.NpcReactions;
import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.state.QuestStatus;
import dev.dzenthai.storybound.module.quest.Quests;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.common.MinecraftForge;
import dev.dzenthai.storybound.platform.Lists;

/**
 * The debug scenarios, loaded as if installed (the build copies them into the GameTest story folder):
 * {@code /storybound debug scenario <name>} fires {@code scenario:<name>}, and each sets its scene; Brann's story
 * pauses for a fight and goes on with "Where was I".
 */
@SuppressWarnings("removal")
@GameTestHolder(Storybound.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ScenarioGameTests {
    /** How each player's dialogues ended, for the failure messages. */
    private static final java.util.Map<java.util.UUID, String> ENDED = new java.util.concurrent.ConcurrentHashMap<>();

    static {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener((dev.dzenthai.storybound.core.event.DialogueEvent.Ended event) ->
                ENDED.merge(event.getPlayer().getUUID(), event.getDialogue().getPath() + "@" + event.getNode() + ":" + event.getReason(), (a, b) -> a + ", " + b));
    }

    private ScenarioGameTests() {}

    /**
     * A story bundled in the mod installs as a story of its own, every file as it is; again it leaves the one there, and
     * with replace that one goes to .deleted first.
     */
    @GameTest(template = "empty")
    public static void theVanillaStoryInstallsAsAStoryOfItsOwn(GameTestHelper helper) {
        try {
            java.nio.file.Path workspace = java.nio.file.Files.createTempDirectory("storybound-install");
            helper.assertTrue(dev.dzenthai.storybound.core.data.StoryFolder.bundledStories().contains("vanilla"), "the vanilla story is bundled");
            int written = dev.dzenthai.storybound.core.data.StoryFolder.installStory(workspace, "vanilla", false);
            helper.assertTrue(written > 0, "files written");
            var story = dev.dzenthai.storybound.core.data.StoryProjects.get(workspace, "vanilla");
            helper.assertTrue(story.title().equals("Storybound Story"), "its title: " + story.title());
            helper.assertTrue(story.title().equals(dev.dzenthai.storybound.core.data.StoryFolder.bundledTitle("vanilla")), "matches bundledTitle: " + story.title());
            helper.assertTrue(dev.dzenthai.storybound.core.data.ProjectSettings.load(story.root()).namespace().equals("vanilla"), "its namespace");
            java.nio.file.Path mark = story.root().resolve("mine.txt");
            java.nio.file.Files.writeString(mark, "the author's change");
            boolean refused = false;
            try {
                dev.dzenthai.storybound.core.data.StoryFolder.installStory(workspace, "vanilla", false);
            } catch (IllegalStateException e) {
                refused = true;
            }
            helper.assertTrue(refused && java.nio.file.Files.exists(mark), "installed again, the story there stays");
            dev.dzenthai.storybound.core.data.StoryFolder.installStory(workspace, "vanilla", true);
            helper.assertTrue(!java.nio.file.Files.exists(mark), "replaced: the mod's copy is there");
            try (var trashed = java.nio.file.Files.list(workspace.resolve(dev.dzenthai.storybound.core.data.StoryProjects.DELETED))) {
                helper.assertTrue(trashed.anyMatch(folder -> java.nio.file.Files.exists(folder.resolve("mine.txt"))), "the old one is in .deleted");
            }
        } catch (java.io.IOException e) {
            throw new GameTestAssertException(e.toString());
        }
        helper.succeed();
    }

    /**
     * The world's rule decides on the bundled story: off, it does not load (not even a copy in the story folder whose
     * project.json says enabled); on, it loads from the mod itself, or from the copy once one is installed.
     */
    @GameTest(template = "empty")
    public static void theVanillaStoryLoadsWhenTheWorldsRuleSaysSo(GameTestHelper helper) {
        net.minecraft.server.MinecraftServer server = helper.getLevel().getServer();
        boolean before = server.getGameRules().getBoolean(dev.dzenthai.storybound.core.data.WorldStory.rule());
        try {
            java.nio.file.Path workspace = java.nio.file.Files.createTempDirectory("storybound-world-story");
            java.util.function.Supplier<java.util.Optional<dev.dzenthai.storybound.core.data.StoryProjects.Project>> vanilla = () ->
                    dev.dzenthai.storybound.core.data.StoryProjects.loaded(workspace).stream().filter(project -> project.id().equals("vanilla")).findFirst();
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, false);
            helper.assertTrue(vanilla.get().isEmpty(), "off: the story is not in the game");
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, true);
            helper.assertTrue(vanilla.get().filter(project -> !project.root().startsWith(workspace.toAbsolutePath().normalize())).isPresent(),
                    "on: it loads from the mod, nothing installed");
            dev.dzenthai.storybound.core.data.StoryFolder.installStory(workspace, "vanilla", false);
            helper.assertTrue(vanilla.get().filter(project -> project.root().startsWith(workspace.toAbsolutePath().normalize())).isPresent(),
                    "on, installed: from the copy");
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, false);
            helper.assertTrue(vanilla.get().isEmpty(), "off: not the copy either, though its project.json says enabled");
        } catch (java.io.IOException e) {
            throw new GameTestAssertException(e.toString());
        } finally {
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, before);
        }
        helper.succeed();
    }

    /**
     * A world with the story, as it starts: the data load came before the server and left the story out, then the
     * definitions are read again with the rule on, and the story's quest is in the game at once, its events built. With
     * the rule off, the same reading takes it out.
     */
    @GameTest(template = "empty", batch = "world_story_start")
    public static void aWorldWithTheStoryLoadsItAsItStarts(GameTestHelper helper) {
        net.minecraft.server.MinecraftServer server = helper.getLevel().getServer();
        boolean before = server.getGameRules().getBoolean(dev.dzenthai.storybound.core.data.WorldStory.rule());
        ResourceLocation quest = new ResourceLocation("vanilla", "prologue/iron_heart");
        try {
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, true);
            dev.dzenthai.storybound.core.data.StoryboundDataEvents.reloadDefinitions(server);
            helper.assertTrue(dev.dzenthai.storybound.module.quest.QuestRegistries.QUESTS.serverStore().getOrNull(quest) != null,
                    "the rule on: the prologue's quest is loaded");
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, false);
            dev.dzenthai.storybound.core.data.StoryboundDataEvents.reloadDefinitions(server);
            helper.assertTrue(dev.dzenthai.storybound.module.quest.QuestRegistries.QUESTS.serverStore().getOrNull(quest) == null,
                    "the rule off: it is gone");
        } finally {
            dev.dzenthai.storybound.core.data.WorldStory.setQuietly(server, before);
            dev.dzenthai.storybound.core.data.StoryboundDataEvents.reloadDefinitions(server);
        }
        helper.succeed();
    }

    /**
     * The vanilla story, from the mod's own files as {@code /storybound story install vanilla} copies them, loaded here
     * alone (its NPCs are every villager): every file loads, and the validator has nothing to say of it.
     */
    @GameTest(template = "empty", batch = "vanilla_story")
    public static void theVanillaStoryLoadsCleanly(GameTestHelper helper) {
        java.nio.file.Path folder = net.minecraftforge.fml.ModList.get().getModFileById(Storybound.MOD_ID).getFile().findResource("storybound_stories", "vanilla");
        net.minecraft.resources.RegistryOps<com.google.gson.JsonElement> ops = net.minecraft.resources.RegistryOps.create(
                com.mojang.serialization.JsonOps.INSTANCE, helper.getLevel().registryAccess());
        java.util.Map<dev.dzenthai.storybound.core.data.DefinitionType<?>, java.util.Map<ResourceLocation, ?>> before = new java.util.LinkedHashMap<>();
        List<dev.dzenthai.storybound.core.data.ValidationIssue> loading = new java.util.ArrayList<>();
        dev.dzenthai.storybound.core.data.DefinitionTypes.all().forEach(type -> install(type, folder, ops, before, loading));
        NpcBindings.rebuild();
        try {
            expect(helper, loading.stream().map(Object::toString).toList(), List.of(), "every file of the vanilla story loads");
            List<String> said = dev.dzenthai.storybound.core.data.ValidationService.validate().issues().stream()
                    .filter(issue -> issue.entry() != null && issue.entry().getNamespace().equals("vanilla"))
                    .map(issue -> issue.entry() + ": " + issue.message()).toList();
            expect(helper, said, List.of(), "the validator has nothing to say of the vanilla story");
        } finally {
            before.forEach((type, definitions) -> restore(type, definitions));
            NpcBindings.rebuild();
        }
        helper.succeed();
    }

    @GameTest(template = "open", batch = "scenario_scenes", timeoutTicks = 200)
    public static void eachScenarioSetsItsScene(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "campfire");
                    fire(player, "last_stand");
                    expect(helper, tagged(helper, player, EntityType.IRON_GOLEM, "scenario_brann").size(), 1, "campfire: Brann the golem");
                    expect(helper, tagged(helper, player, EntityType.VILLAGER, "scenario_tikhon").size(), 1, "last_stand: Tikhon");
                    expect(helper, status(player, "campfire"), Optional.of(QuestStatus.ACTIVE), "campfire's quest");
                    expect(helper, status(player, "last_stand"), Optional.of(QuestStatus.ACTIVE), "last_stand's quest");
                    // His name is his node's now: put on as names are, always shown.
                    Entity brann = tagged(helper, player, EntityType.IRON_GOLEM, "scenario_brann").get(0);
                    dev.dzenthai.storybound.module.dialogue.NpcNames.apply(brann);
                    helper.assertTrue(brann.getCustomName() != null && brann.getCustomName().getContents()
                                    instanceof net.minecraft.network.chat.contents.TranslatableContents name && name.getKey().equals("scenario.campfire.brann"),
                            "Brann named by his node: " + brann.getCustomName());
                    helper.assertTrue(brann.isCustomNameVisible(), "his name always over his head");
                    fire(player, "campfire");
                    expect(helper, tagged(helper, player, EntityType.IRON_GOLEM, "scenario_brann").size(), 1, "run again: still one Brann");
                    fire(player, "ambush");
                    expect(helper, tagged(helper, player, EntityType.VILLAGER, "scenario_mira").size(), 1, "ambush: Mira");
                    expect(helper, tagged(helper, player, EntityType.HUSK, "scenario_ambush_husk").size(), 3, "and the husks");
                    // Gone at once: husks go for villagers and golems, a fight for the NPC of a test beside this one.
                    tagged(helper, player, EntityType.HUSK, "scenario_ambush_husk").forEach(Entity::discard);
                })
                .thenWaitUntil(() -> expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(id("ambush/story")),
                        "out of a fight (the mock player is not targeted), Mira's story starts"))
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    /**
     * The village scenario. Its NPCs are every villager, so it is left out of the GameTest story (they would be every
     * other test's villagers too) and loaded here alone, from the mod's own files as
     * {@code /storybound debug scenario village} copies them: they load and the validator has nothing to say of them;
     * each villager gets a name from the list, all different while it lasts; smiths have their node; a grown-up is a
     * guard exactly when the roll puts it in the 30%, a child never; the Elder is "one" and its waypoint follows him.
     * Taken out, the names go.
     */
    @GameTest(template = "open", batch = "scenario_village", timeoutTicks = 100)
    public static void theVillageGivesEveryVillagerItsLayers(GameTestHelper helper) {
        java.nio.file.Path folder = net.minecraftforge.fml.ModList.get().getModFileById(Storybound.MOD_ID).getFile().findResource("storybound_scenarios", "village");
        net.minecraft.resources.RegistryOps<com.google.gson.JsonElement> ops = net.minecraft.resources.RegistryOps.create(
                com.mojang.serialization.JsonOps.INSTANCE, helper.getLevel().registryAccess());
        java.util.Map<dev.dzenthai.storybound.core.data.DefinitionType<?>, java.util.Map<ResourceLocation, ?>> before = new java.util.LinkedHashMap<>();
        List<dev.dzenthai.storybound.core.data.ValidationIssue> loading = new java.util.ArrayList<>();
        dev.dzenthai.storybound.core.data.DefinitionTypes.all().forEach(type -> install(type, folder, ops, before, loading));
        NpcBindings.rebuild();
        List<net.minecraft.world.entity.npc.Villager> villagers = List.of(
                villager(helper, 1, net.minecraft.world.entity.npc.VillagerProfession.FARMER),
                villager(helper, 2, net.minecraft.world.entity.npc.VillagerProfession.ARMORER),
                villager(helper, 3, net.minecraft.world.entity.npc.VillagerProfession.WEAPONSMITH),
                villager(helper, 4, net.minecraft.world.entity.npc.VillagerProfession.NONE),
                villager(helper, 5, net.minecraft.world.entity.npc.VillagerProfession.NONE),
                villager(helper, 6, net.minecraft.world.entity.npc.VillagerProfession.NONE));
        Lists.last(villagers).setAge(-24000);
        ResourceLocation guards = id("village/guards");
        try {
            expect(helper, loading, List.of(), "every file of the village loads");
            List<String> said = dev.dzenthai.storybound.core.data.ValidationService.validate().issues().stream()
                    .filter(issue -> issue.entry() != null && issue.entry().getNamespace().equals("scenario") && issue.entry().getPath().startsWith("village/"))
                    .map(issue -> issue.entry() + ": " + issue.message()).toList();
            expect(helper, said, List.of(), "the validator has nothing to say of the village");

            java.util.Set<String> names = new java.util.HashSet<>();
            for (net.minecraft.world.entity.npc.Villager villager : villagers) {
                dev.dzenthai.storybound.module.dialogue.NpcNames.apply(villager);
                helper.assertTrue(villager.getCustomName() != null && villager.getCustomName().getContents()
                                instanceof net.minecraft.network.chat.contents.TranslatableContents name && name.getKey().startsWith("scenario.village.name."),
                        "a name from the list: " + villager.getCustomName());
                names.add(((net.minecraft.network.chat.contents.TranslatableContents) villager.getCustomName().getContents()).getKey());
                List<String> chain = NpcBindings.find(villager).map(found -> found.chain().stream().map(layer -> String.valueOf(layer.id())).toList()).orElse(List.of());
                helper.assertTrue(chain.contains("scenario:village/villagers"), "every villager is a Villager: " + chain);
                boolean smith = villager.getVillagerData().getProfession() != net.minecraft.world.entity.npc.VillagerProfession.FARMER
                        && villager.getVillagerData().getProfession() != net.minecraft.world.entity.npc.VillagerProfession.NONE;
                expect(helper, chain.contains("scenario:village/smiths"), smith, "a smith is a Smith: " + chain);
                boolean guard = !villager.isBaby() && dev.dzenthai.storybound.module.dialogue.NpcBinding.inShare(villager.getUUID(), guards, 30);
                expect(helper, chain.contains("scenario:village/guards"), guard, "a guard when grown and rolled into the 30%: " + chain);
            }
            expect(helper, names.size(), villagers.size(), "no two alike while the list lasts");
            helper.assertTrue(dev.dzenthai.storybound.module.dialogue.DialogueRegistries.NPC_BINDINGS.serverStore().all().get(id("village/elder")).isOne(),
                    "the Elder is one, picked by the mod");
            helper.assertTrue(dev.dzenthai.storybound.module.waypoint.WaypointRegistries.WAYPOINTS.serverStore().all().get(id("village/elder")).target()
                    instanceof dev.dzenthai.storybound.module.waypoint.WaypointTarget.Npc npc && npc.npc().equals(id("village/elder")), "the marker follows the Elder");
        } finally {
            before.forEach((type, definitions) -> restore(type, definitions));
            NpcBindings.rebuild();
        }
        villagers.forEach(dev.dzenthai.storybound.module.dialogue.NpcNames::apply);
        helper.assertTrue(villagers.stream().allMatch(villager -> villager.getCustomName() == null), "the village gone, the names it gave go");
        helper.succeed();
    }

    private static net.minecraft.world.entity.npc.Villager villager(GameTestHelper helper, int x, net.minecraft.world.entity.npc.VillagerProfession profession) {
        net.minecraft.world.entity.npc.Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, x, 1, 2);
        villager.setVillagerData(villager.getVillagerData().setProfession(profession));
        return villager;
    }

    /**
     * The raid scenario, loaded alone as the village is: it comes on every night, for every test's player. It loads with
     * nothing for the validator to say; the night brings three tagged raiders, a marker and the quest; a second night
     * within the cooldown brings none; the quest is done only once the last of them is down.
     */
    @GameTest(template = "open", batch = "scenario_raid", timeoutTicks = 100)
    public static void theRaidCoolsDownAndIsDoneWhenNoRaiderIsLeft(GameTestHelper helper) {
        java.nio.file.Path folder = net.minecraftforge.fml.ModList.get().getModFileById(Storybound.MOD_ID).getFile().findResource("storybound_scenarios", "raid");
        net.minecraft.resources.RegistryOps<com.google.gson.JsonElement> ops = net.minecraft.resources.RegistryOps.create(
                com.mojang.serialization.JsonOps.INSTANCE, helper.getLevel().registryAccess());
        java.util.Map<dev.dzenthai.storybound.core.data.DefinitionType<?>, java.util.Map<ResourceLocation, ?>> before = new java.util.LinkedHashMap<>();
        List<dev.dzenthai.storybound.core.data.ValidationIssue> loading = new java.util.ArrayList<>();
        dev.dzenthai.storybound.core.data.DefinitionTypes.all().forEach(type -> install(type, folder, ops, before, loading));
        dev.dzenthai.storybound.core.logic.StoryEvents.rebuild();
        dev.dzenthai.storybound.module.quest.QuestEvents.rebuild();
        ServerPlayer player = player(helper);
        Runnable night = () -> TriggerDispatcher.fire(dev.dzenthai.storybound.core.logic.trigger.BuiltinTriggers.TIME.get(),
                dev.dzenthai.storybound.core.logic.StoryContext.of(player), dev.dzenthai.storybound.core.logic.condition.WorldConditions.Time.Period.NIGHT);
        Runnable cleanUp = () -> {
            before.forEach((type, definitions) -> restore(type, definitions));
            dev.dzenthai.storybound.core.logic.StoryEvents.rebuild();
            dev.dzenthai.storybound.module.quest.QuestEvents.rebuild();
            tagged(helper, player, EntityType.PILLAGER, "scenario_raider").forEach(Entity::discard);
            try {
                dev.dzenthai.storybound.core.state.StoryState.clear(player, dev.dzenthai.storybound.core.state.StoryScope.WORLD,
                        dev.dzenthai.storybound.core.logic.StoryEvents.cooldownKey(id("raid/attack")));
            } catch (dev.dzenthai.storybound.core.StoryException e) {
                throw new GameTestAssertException("the cooldown could not be cleared: " + e.getMessage());
            }
            helper.getLevel().getServer().getPlayerList().remove(player);
        };
        try {
            expect(helper, loading, List.of(), "every file of the raid loads");
            List<String> said = dev.dzenthai.storybound.core.data.ValidationService.validate().issues().stream()
                    .filter(issue -> issue.entry() != null && issue.entry().getNamespace().equals("scenario") && issue.entry().getPath().startsWith("raid/"))
                    .map(issue -> issue.entry() + ": " + issue.message()).toList();
            expect(helper, said, List.of(), "the validator has nothing to say of the raid");
            fire(player, "raid");
            night.run();
            expect(helper, tagged(helper, player, EntityType.PILLAGER, "scenario_raider").size(), 3, "the night brings three raiders");
            expect(helper, status(player, "raid"), Optional.of(QuestStatus.ACTIVE), "and the quest");
            night.run();
            expect(helper, tagged(helper, player, EntityType.PILLAGER, "scenario_raider").size(), 3, "another night within the cooldown brings none");
            List<net.minecraft.world.entity.monster.Pillager> raiders = tagged(helper, player, EntityType.PILLAGER, "scenario_raider");
            for (int i = 0; i < 2; i++) {
                raiders.get(i).hurt(player.damageSources().playerAttack(player), 1000f);
            }
            expect(helper, status(player, "raid"), Optional.of(QuestStatus.ACTIVE), "one raider left: not yet");
            raiders.get(2).hurt(player.damageSources().playerAttack(player), 1000f);
            expect(helper, status(player, "raid"), Optional.of(QuestStatus.COMPLETED), "the last one down: the raid is driven off");
        } finally {
            cleanUp.run();
        }
        helper.succeed();
    }

    /** A type's files of the folder put into its store beside what is there; what was there kept to give back. */
    private static <T> void install(dev.dzenthai.storybound.core.data.DefinitionType<T> type, java.nio.file.Path folder,
                                    net.minecraft.resources.RegistryOps<com.google.gson.JsonElement> ops,
                                    java.util.Map<dev.dzenthai.storybound.core.data.DefinitionType<?>, java.util.Map<ResourceLocation, ?>> before,
                                    List<dev.dzenthai.storybound.core.data.ValidationIssue> issues) {
        java.util.Map<ResourceLocation, com.google.gson.JsonElement> files = new java.util.LinkedHashMap<>();
        dev.dzenthai.storybound.core.data.ConfigStorySource.scan(folder, type, files, issues);
        if (files.isEmpty()) {
            return;
        }
        dev.dzenthai.storybound.core.data.DefinitionLoader.ParseResult<T> parsed = dev.dzenthai.storybound.core.data.DefinitionLoader.parse(type, files, ops);
        issues.addAll(parsed.issues());
        before.put(type, new java.util.LinkedHashMap<>(type.serverStore().all()));
        java.util.Map<ResourceLocation, T> all = new java.util.LinkedHashMap<>(type.serverStore().all());
        all.putAll(parsed.definitions());
        type.serverStore().replace(all);
    }

    @SuppressWarnings("unchecked")
    private static <T> void restore(dev.dzenthai.storybound.core.data.DefinitionType<T> type, java.util.Map<ResourceLocation, ?> definitions) {
        type.serverStore().replace((java.util.Map<ResourceLocation, T>) definitions);
    }

    @GameTest(template = "open", batch = "scenario_brann", timeoutTicks = 400)
    public static void bransStoryPausesForTheFightAndGoesOn(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        // A batch of its own: Brann is unique in the level, and the other test's clean-up would take him away.
        Entity[] brann = new Entity[1];
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "campfire");
                    brann[0] = tagged(helper, player, EntityType.IRON_GOLEM, "scenario_brann").get(0);
                    helper.assertTrue(Dialogues.start(player, id("campfire/story"), brann[0]), "Brann starts his story");
                    advance(player);
                    advance(player);
                    expect(helper, node(player), "l3", "the husks come at the third line");
                    List<Husk> husks = tagged(helper, player, EntityType.HUSK, "scenario_campfire_husk");
                    expect(helper, husks.size(), 3, "three husks");
                    husks.get(0).hurt(player.damageSources().playerAttack(player), 1f);
                    // The fight is the hit alone (husks call others for help, as zombies do).
                    helper.getLevel().getEntitiesOfClass(Husk.class, player.getBoundingBox().inflate(32)).forEach(Entity::discard);
                    expect(helper, Dialogues.paused(player).map(Dialogues.Paused::node), Optional.of("l3"), "a hit: the story pauses");
                })
                .thenWaitUntil(() -> expect(helper, node(player), "where", "four quiet seconds later: \"So. Where was I...\""))
                .thenExecute(() -> {
                    advance(player);
                    expect(helper, node(player), "l3", "the line again");
                    advance(player);
                    expect(helper, node(player), "l4", "the story goes on");
                })
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    /**
     * A fight at Brann's question: the story pauses at the choice; after the fight the dialogue's resume plays ("So.
     * Where was I..."; a choice has none of its own), then the question itself again, then the choice waits.
     */
    @GameTest(template = "open", batch = "scenario_brann_ask", timeoutTicks = 400)
    public static void aFightAtAChoiceSaysTheQuestionAgain(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Entity[] brann = new Entity[1];
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "campfire");
                    brann[0] = tagged(helper, player, EntityType.IRON_GOLEM, "scenario_brann").get(0);
                    helper.assertTrue(Dialogues.start(player, id("campfire/story"), brann[0]), "Brann starts his story");
                    advance(player);
                    advance(player);
                    helper.getLevel().getEntitiesOfClass(Husk.class, player.getBoundingBox().inflate(32)).forEach(Entity::discard);
                    advance(player);
                    advance(player);
                    expect(helper, node(player), "l5", "the question");
                    advance(player);
                    expect(helper, node(player), "ask", "the answers wait");
                    brann[0].hurt(player.damageSources().playerAttack(player), 1f);
                })
                .thenWaitUntil(() -> expect(helper, Dialogues.paused(player).map(Dialogues.Paused::node), Optional.of("ask"), "a hit: paused at the choice"))
                .thenWaitUntil(() -> expect(helper, node(player), "where", "the fight over: the dialogue's resume"))
                .thenExecute(() -> {
                    advance(player);
                    expect(helper, node(player), "l5", "the question again");
                    advance(player);
                    expect(helper, node(player), "ask", "then the answers");
                    helper.assertTrue(Dialogues.state(player).orElseThrow().waitingForChoice(), "waiting for them");
                })
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    /**
     * The duel: Ataman Grom, met close by while he goes for the player, starts his taunts in subtitles, the player
     * answering (a hostile kind going for the player is not "angry" for talking: first it never started); the player's
     * hits do not stop it ({@code combat: continue}); killed, he is gone from the talk, the quest is done, and his last
     * words follow.
     */
    @GameTest(template = "open", batch = "scenario_duel", timeoutTicks = 300)
    public static void gromTalksThroughTheDuel(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Entity[] grom = new Entity[1];
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "duel");
                    expect(helper, status(player, "duel"), Optional.of(QuestStatus.ACTIVE), "the duel's quest");
                    grom[0] = tagged(helper, player, EntityType.VINDICATOR, "scenario_grom").get(0);
                    // Held still, the test checks the talk, not the vindicator's swing at the mock player; but going for the
                    // player, as in the game.
                    net.minecraft.world.entity.Mob mob = (net.minecraft.world.entity.Mob) grom[0];
                    mob.setNoAi(true);
                    mob.setTarget(player);
                    grom[0].teleportTo(player.getX() + 2, player.getY(), player.getZ());
                    helper.assertTrue(mob.getTarget() == player, "he is going for the player");
                    helper.assertFalse(NpcReactions.angryAt(grom[0], player), "by his nature, not anger: he talks");
                    approach(player);
                    expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(id("duel/taunts")), "close by: his taunts start");
                    grom[0].hurt(player.damageSources().playerAttack(player), 1f);
                    expect(helper, node(player), "l1", "hit: the talk goes on");
                    expect(helper, Dialogues.paused(player), Optional.empty(), "not paused");
                    advance(player);
                    expect(helper, node(player), "p1", "the player answers");
                    grom[0].hurt(player.damageSources().playerAttack(player), 1000f);
                })
                .thenWaitUntil(() -> expect(helper, status(player, "duel"), Optional.of(QuestStatus.COMPLETED), "beaten: the quest is done"))
                .thenWaitUntil(() -> expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(id("duel/fallen")), "his last words"))
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    /**
     * Shoulder to shoulder: Kamen the golem talks through the fight beside the player ({@code combat: continue}), a
     * second wave coming mid-talk; heard to the end, the quest is done. Run again and walked away from, the talk breaks
     * off and the quest fails.
     */
    @GameTest(template = "open", batch = "scenario_shoulder", timeoutTicks = 300)
    public static void kamenTalksThroughTheFightBesideThePlayer(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "shoulder");
                    Entity kamen = tagged(helper, player, EntityType.IRON_GOLEM, "scenario_kamen").get(0);
                    List<Husk> husks = tagged(helper, player, EntityType.HUSK, "scenario_shoulder_husk");
                    expect(helper, husks.size(), 3, "the first husks");
                    approach(player);
                    expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(id("shoulder/battle")), "Kamen starts talking");
                    husks.get(0).hurt(player.damageSources().playerAttack(player), 1f);
                    expect(helper, node(player), "l1", "a fight: the talk goes on");
                    husks.forEach(Entity::discard);
                    advance(player);
                    expect(helper, node(player), "p1", "the player answers");
                    advance(player);
                    advance(player);
                    expect(helper, node(player), "l3", "the second wave comes before Kamen's third line");
                    List<Husk> wave = tagged(helper, player, EntityType.HUSK, "scenario_shoulder_husk");
                    expect(helper, wave.size(), 3, "three more");
                    wave.forEach(Entity::discard);
                    for (int i = 0; i < 6; i++) {
                        advance(player);
                    }
                    expect(helper, node(player), "p4", "the player's last line");
                    advance(player);
                    expect(helper, status(player, "shoulder"), Optional.of(QuestStatus.COMPLETED), "heard to the end: the quest is done");

                    fire(player, "shoulder");
                    tagged(helper, player, EntityType.HUSK, "scenario_shoulder_husk").forEach(Entity::discard);
                    helper.assertTrue(Dialogues.start(player, id("shoulder/battle"), kamen), "again");
                    player.teleportTo(player.getX() + 20, player.getY(), player.getZ());
                })
                .thenWaitUntil(() -> expect(helper, status(player, "shoulder"), Optional.of(QuestStatus.FAILED), "walked away: the talk breaks off, the quest fails"))
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    /**
     * Comes close as a player in the game does: a player who just logged in is greeted by nobody (what an NPC would say
     * right then is not said), so one check from afar first, then one where they stand.
     */
    private static void approach(ServerPlayer player) {
        Vec3 at = player.position();
        player.teleportTo(at.x + 40, at.y, at.z);
        NpcBindings.checkProximity(player, player.server.getTickCount());
        player.teleportTo(at.x, at.y, at.z);
        NpcBindings.checkProximity(player, player.server.getTickCount());
    }

    /**
     * The rules scenario: the golden sword it gives is sealed (an item lock until its quest is done), another sword is
     * not; a zombie killed without it completes the quest, and the seal is gone.
     */
    @GameTest(template = "open", batch = "scenario_rules", timeoutTicks = 100)
    public static void rulesScenarioSealsTheSwordUntilAZombieDies(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        // A creative player passes every item lock.
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        net.minecraft.world.item.ItemStack golden = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_SWORD);
        net.minecraft.world.item.ItemStack iron = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD);
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "rules");
                    expect(helper, status(player, "rules"), Optional.of(QuestStatus.ACTIVE), "rules: the quest");
                    expect(helper, player.getInventory().countItem(net.minecraft.world.item.Items.GOLDEN_SWORD) > 0, true, "the golden sword is given");
                    for (var action : dev.dzenthai.storybound.module.world.WorldRules.ItemAction.values()) {
                        boolean sealed = dev.dzenthai.storybound.module.world.WorldRules.findItemLock(player, golden, action) != null;
                        boolean blockedByDefault = action != dev.dzenthai.storybound.module.world.WorldRules.ItemAction.CRAFT
                                && action != dev.dzenthai.storybound.module.world.WorldRules.ItemAction.PICKUP;
                        expect(helper, sealed, blockedByDefault, "the golden sword's " + action + " while sealed");
                    }
                    expect(helper, dev.dzenthai.storybound.module.world.WorldRules.findItemLock(player, iron,
                            dev.dzenthai.storybound.module.world.WorldRules.ItemAction.ATTACK), null, "another sword is free");
                    net.minecraft.world.entity.monster.Zombie zombie = helper.spawn(EntityType.ZOMBIE, new net.minecraft.core.BlockPos(3, 1, 3));
                    zombie.addTag("scenario_rules_zombie");
                    zombie.hurt(player.damageSources().playerAttack(player), 1000f);
                })
                .thenWaitUntil(() -> expect(helper, status(player, "rules"), Optional.of(QuestStatus.COMPLETED), "a zombie down: the quest is done"))
                .thenExecute(() -> expect(helper, dev.dzenthai.storybound.module.world.WorldRules.findItemLock(player, golden,
                        dev.dzenthai.storybound.module.world.WorldRules.ItemAction.ATTACK), null, "the seal is gone"))
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        player.moveTo(helper.absoluteVec(new Vec3(1.5, 1, 1.5)));
        return player;
    }

    private static void fire(ServerPlayer player, String scenario) {
        TriggerDispatcher.fireCustom(player, new ResourceLocation("scenario", scenario));
    }

    private static <T extends Entity> List<T> tagged(GameTestHelper helper, ServerPlayer player, EntityType<T> type, String tag) {
        return helper.getLevel().getEntities(type, new AABB(player.blockPosition()).inflate(32), entity -> entity.getTags().contains(tag));
    }

    private static Optional<QuestStatus> status(ServerPlayer player, String scenario) {
        return Quests.progress(player, id(scenario + "/quest")).map(QuestProgress::status);
    }

    /**
     * The council scenario: spawns three NPCs (Rowan bound, Vex by NPC binding, Iron Guard by entity selector),
     * runs through group_shot, NPC-to-NPC exchanges and two_shot, and cleanly skips the golem's line when removed.
     */
    @GameTest(template = "open", batch = "scenario_council", timeoutTicks = 200)
    public static void councilScenarioRunsMultiNpcDialogueAndSkipsMissingGolem(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Entity[] rowan = new Entity[1];
        Entity[] golem = new Entity[1];
        helper.startSequence()
                .thenExecute(() -> {
                    fire(player, "council");
                    List<net.minecraft.world.entity.npc.Villager> rowans = tagged(helper, player, EntityType.VILLAGER, "scenario_council_rowan");
                    List<net.minecraft.world.entity.npc.Villager> vexes = tagged(helper, player, EntityType.VILLAGER, "scenario_council_vex");
                    List<net.minecraft.world.entity.animal.IronGolem> golems = tagged(helper, player, EntityType.IRON_GOLEM, "scenario_council_golem");
                    expect(helper, rowans.size(), 1, "council: Captain Rowan");
                    expect(helper, vexes.size(), 1, "council: Scout Vex");
                    expect(helper, golems.size(), 1, "council: Iron Guard");
                    rowan[0] = rowans.get(0);
                    golem[0] = golems.get(0);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(Dialogues.start(player, id("council/meeting"), rowan[0]), "council meeting starts");
                    expect(helper, node(player), "open", "starts on group_shot opening");
                    expect(helper, Dialogues.state(player).orElseThrow().camera().shot(),
                            dev.dzenthai.storybound.module.dialogue.CameraCue.Shot.GROUP_SHOT, "opening uses group_shot");
                    expect(helper, Dialogues.state(player).orElseThrow().camera().cast().size(), 4, "all 4 participants in cast");
                    advance(player); // ask_vex
                    expect(helper, node(player), "ask_vex", "Rowan asks Vex");
                    advance(player); // vex_report
                    expect(helper, node(player), "vex_report", "Vex reports to Rowan");
                    advance(player); // golem_plan
                    expect(helper, node(player), "golem_plan", "Iron Guard speaks");
                    advance(player); // vex_to_player
                    expect(helper, node(player), "vex_to_player", "Vex addresses player");
                    Dialogues.interrupt(player, EndReason.STOPPED);

                    // Remove the Iron Guard and replay: golem_plan must be skipped cleanly.
                    golem[0].discard();
                    helper.assertTrue(Dialogues.start(player, id("council/meeting"), rowan[0]), "council restarts without golem");
                    advance(player); // ask_vex
                    advance(player); // vex_report
                    advance(player); // skips golem_plan -> vex_to_player
                    expect(helper, node(player), "vex_to_player", "golem line skipped when absent");
                })
                .thenExecute(() -> done(helper, player))
                .thenSucceed();
    }

    private static void done(GameTestHelper helper, ServerPlayer player) {
        Dialogues.interrupt(player, EndReason.STOPPED);
        for (String tag : List.of("scenario_brann", "scenario_tikhon", "scenario_mira", "scenario_ambush_husk", "scenario_campfire_husk",
                "scenario_grom", "scenario_kamen", "scenario_shoulder_husk",
                "scenario_council_rowan", "scenario_council_vex", "scenario_council_golem")) {
            helper.getLevel().getEntities((Entity) null, new AABB(player.blockPosition()).inflate(32), entity -> entity.getTags().contains(tag))
                    .forEach(Entity::discard);
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static String node(ServerPlayer player) {
        return Dialogues.state(player).map(Dialogues.State::node).orElse("(none; paused: " + Dialogues.paused(player) + "; ended: " + ENDED.get(player.getUUID()) + ")");
    }

    private static void advance(ServerPlayer player) {
        Dialogues.State state = Dialogues.state(player).orElseThrow(() -> new GameTestAssertException("no line to move past"));
        if (!Dialogues.advance(player, state.session(), state.step())) {
            throw new GameTestAssertException("advance was refused at " + state);
        }
    }

    private static ResourceLocation id(String path) {
        return new ResourceLocation("scenario", path);
    }

    private static void expect(GameTestHelper helper, Object actual, Object expected, String what) {
        helper.assertTrue(Objects.equals(actual, expected), what + ": expected " + expected + ", got " + actual);
    }
}
