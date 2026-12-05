package dev.dzenthai.storybound.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.StoryException;
import dev.dzenthai.storybound.core.data.DefinitionStore;
import dev.dzenthai.storybound.core.data.StoryFolder;
import java.util.List;
import dev.dzenthai.storybound.module.dialogue.DialogueRegistries;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.logic.Actions;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.OnFail;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.StoryEvent;
import dev.dzenthai.storybound.core.logic.StoryEvents;
import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.core.state.QuestStatus;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.state.StoryState;
import dev.dzenthai.storybound.core.state.StoryValue;
import dev.dzenthai.storybound.core.text.ConfigTexts;
import dev.dzenthai.storybound.module.document.DocumentDefinition;
import dev.dzenthai.storybound.module.document.DocumentKind;
import dev.dzenthai.storybound.module.document.DocumentLootModifier;
import dev.dzenthai.storybound.module.document.DocumentRef;
import dev.dzenthai.storybound.module.document.DocumentRegistries;
import dev.dzenthai.storybound.module.document.Documents;
import dev.dzenthai.storybound.module.journal.Journal;
import dev.dzenthai.storybound.module.journal.JournalNote;
import dev.dzenthai.storybound.module.quest.QuestDefinition;
import dev.dzenthai.storybound.module.quest.QuestRegistries;
import dev.dzenthai.storybound.module.quest.Quests;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import dev.dzenthai.storybound.module.document.DocumentEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Reading, archiving and issuing documents, and Journal notes, on a real server. */
@SuppressWarnings("removal")
@GameTestHolder(Storybound.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DocumentGameTests {
    private static final ResourceLocation LETTER = key("letter");

    private DocumentGameTests() {}

    /** The story folder is created when the mod starts, so its blank documents are there with no datapack at all. */
    @GameTest(template = "empty")
    public static void storyFolderBlankDocumentsLoadWithTheirTexts(GameTestHelper helper) {
        for (String kind : new String[] {"book", "scroll", "note", "letter"}) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("storybound", kind);
            DocumentDefinition definition = DocumentRegistries.DOCUMENTS.serverStore().getOrNull(id);
            helper.assertTrue(definition != null, "the blank " + kind + " is loaded from config/storybound/documents");
            expect(helper, definition.kind().getSerializedName(), kind, "of its kind");
            ConfigTexts.Texts texts = ConfigTexts.current();
            helper.assertTrue(texts.documents().getOrDefault("en_us", Map.of()).containsKey(id) && texts.documents().getOrDefault("ru_ru", Map.of()).containsKey(id),
                    "its text in English and Russian comes from config/storybound/texts");
            helper.assertTrue(texts.translations().getOrDefault("en_us", Map.of()).containsKey("starter.document." + kind + ".title"),
                    "its title from config/storybound/lang");
        }
        helper.succeed();
    }

    /**
     * The story the GameTests play (the former demo, kept as a test fixture in src/gametest/story) and every debug
     * scenario (copied in by the build) load, in English and Russian, and the validator says nothing about them.
     */
    @GameTest(template = "empty")
    public static void theTestStoryAndTheScenariosLoadWithoutIssues(GameTestHelper helper) {
        helper.assertTrue(QuestRegistries.QUESTS.serverStore().getOrNull(ResourceLocation.fromNamespaceAndPath("demo", "night_watch")) != null,
                "the test story's quests are loaded");
        helper.assertTrue(DialogueRegistries.DIALOGUES.serverStore().getOrNull(ResourceLocation.fromNamespaceAndPath("demo", "elder")) != null,
                "and its dialogues");
        for (String scenario : StoryFolder.scenarios()) {
            // The village and the raid are left out of the test story (every villager is an NPC; a raid comes for every
            // player at night) and checked alone in ScenarioGameTests.
            helper.assertTrue(scenario.equals("village") || scenario.equals("raid")
                            || QuestRegistries.QUESTS.serverStore().getOrNull(ResourceLocation.fromNamespaceAndPath(StoryFolder.SCENARIO, scenario + "/quest")) != null,
                    "scenario " + scenario + " has its quest");
            // The server knows the mod's English only; both languages' keys are compared by the lang check.
            helper.assertTrue(net.minecraft.locale.Language.getInstance().has(StoryFolder.SCENARIO + "." + scenario + ".hint"),
                    "scenario " + scenario + " has its hint");
        }
        List<String> issues = ValidationService.validate().issues().stream()
                .filter(issue -> issue.entry() != null && (issue.entry().getNamespace().equals("demo") || issue.entry().getNamespace().equals(StoryFolder.SCENARIO)))
                .map(ValidationIssue::describe)
                .toList();
        helper.assertTrue(issues.isEmpty(), "no issues about them: " + issues);
        ConfigTexts.Texts texts = ConfigTexts.current();
        for (String language : new String[] {"en_us", "ru_ru"}) {
            helper.assertTrue(texts.translations().getOrDefault(language, Map.of()).containsKey("demo.quest.night_watch.title"), "its titles in " + language);
            helper.assertTrue(texts.documents().getOrDefault(language, Map.of()).containsKey(ResourceLocation.fromNamespaceAndPath("demo", "watchman_journal")),
                    "its book in " + language);
        }
        helper.succeed();
    }

    /** Into a folder of its own: the installed scenario must not reach the data the other tests run with. */
    @GameTest(template = "empty")
    public static void aScenarioInstallsBesideTheAuthorsOwnFilesAndClears(GameTestHelper helper) {
        try {
            Path root = Files.createTempDirectory("storybound-scenario");
            Files.createDirectories(root.resolve("lang"));
            Files.writeString(root.resolve("lang/en_us.json"), "{ \"mypack.quest.hunt.title\": \"Hunt\" }");
            Files.createDirectories(root.resolve("quests/mypack"));
            Files.writeString(root.resolve("quests/mypack/hunt.json"), "{}");
            helper.assertTrue(StoryFolder.scenarios().containsAll(List.of("campfire", "council", "dimensions", "duel", "places", "raid", "reputation", "rules", "scene", "tips", "village")), "the scenarios are bundled: " + StoryFolder.scenarios());
            int written = StoryFolder.installScenario(root, "campfire");
            helper.assertTrue(written == 8, "the scenario's eight files are written, got " + written);
            helper.assertTrue(Files.isRegularFile(root.resolve("dialogues/scenario/campfire/story.json")), "a dialogue under dialogues/scenario/");
            helper.assertTrue(Files.readString(root.resolve("lang/en_us.json")).contains("mypack.quest.hunt.title"), "the author's translations stay");
            StoryFolder.installScenario(root, "campfire");
            helper.assertTrue(StoryFolder.clearScenarios(root) == 8, "installing twice replaced the files; clear removes the eight");
            helper.assertFalse(Files.exists(root.resolve("dialogues/scenario")), "and their folders");
            helper.assertTrue(Files.isRegularFile(root.resolve("quests/mypack/hunt.json")), "the author's quest stays");
        } catch (IOException e) {
            throw new GameTestAssertException("Install failed: " + e);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void readingRecordsArchivesAndRunsOnReadOnce(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        with(helper, DocumentRegistries.DOCUMENTS.serverStore(), DocumentDefinition.CODEC, Map.of(LETTER, """
                { "kind": "letter", "title": "gametest.letter.title",
                  "on_read": { "type": "add_var", "key": "gametest:on_read_runs", "amount": 1 } }
                """), () -> with(helper, CoreDefinitions.EVENTS.serverStore(), StoryEvent.CODEC, Map.of(
                key("first_read"), "{ \"trigger\": { \"type\": \"document_read\", \"document\": \"gametest:letter\", \"first_time\": true },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:first_reads\", \"amount\": 1 } }",
                key("any_read"), "{ \"trigger\": { \"type\": \"document_read\" },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:reads\", \"amount\": 1 } }"
        ), () -> {
            StoryEvents.rebuild();
            helper.assertTrue(Documents.read(player, LETTER, false), "known document");
            helper.assertTrue(Documents.read(player, LETTER, false), "read again");

            helper.assertTrue(Journal.of(player).hasRead(LETTER), "marked as read");
            helper.assertTrue(Journal.of(player).documents().contains(LETTER), "archived in the Journal");
            expect(helper, stored(player, "on_read_runs"), Optional.of(new StoryValue.Int(1)), "on_read runs on the first read only");
            expect(helper, stored(player, "first_reads"), Optional.of(new StoryValue.Int(1)), "first_time trigger");
            expect(helper, stored(player, "reads"), Optional.of(new StoryValue.Int(2)), "document_read fires on every read");
            helper.assertTrue(condition(helper, "{ \"type\": \"document_read\", \"document\": \"gametest:letter\" }").test(StoryContext.of(player)),
                    "document_read condition");
        }));
        StoryEvents.rebuild();
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void contractStartsItsQuestOnTheFirstRead(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ResourceLocation contract = key("wolf_contract");
        ResourceLocation hunt = key("contract_hunt");
        with(helper, QuestRegistries.QUESTS.serverStore(), QuestDefinition.CODEC, Map.of(hunt, "{ \"title\": \"gametest.contract_hunt\" }"),
                () -> with(helper, DocumentRegistries.DOCUMENTS.serverStore(), DocumentDefinition.CODEC, Map.of(contract, """
                        { "kind": "contract", "title": "gametest.wolf_contract",
                          "contract": { "quest": "gametest:contract_hunt", "reward": { "literal": "50 crowns" },
                                        "hint": { "literal": "Wolves fear fire" } } }
                        """), () -> {
                    DocumentDefinition definition = DocumentRegistries.DOCUMENTS.serverStore().getOrNull(contract);
                    expect(helper, definition.kind(), DocumentKind.CONTRACT, "the contract kind");
                    expect(helper, definition.contract().flatMap(DocumentDefinition.Contract::quest), Optional.of(hunt), "the contract names its quest");
                    expect(helper, Quests.progress(player, hunt), Optional.empty(), "the quest is unknown before reading");

                    helper.assertTrue(Documents.read(player, contract, false), "known document");
                    expect(helper, Quests.progress(player, hunt).map(QuestProgress::status), Optional.of(QuestStatus.ACTIVE), "the first read takes the contract");

                    Quests.setStatus(player, hunt, null);
                    helper.assertTrue(Documents.read(player, contract, false), "read again");
                    expect(helper, Quests.progress(player, hunt), Optional.empty(), "reading it again does not take it again");
                }));
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void documentsCanStayOutOfTheJournal(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        with(helper, DocumentRegistries.DOCUMENTS.serverStore(), DocumentDefinition.CODEC, Map.of(LETTER, """
                { "kind": "note", "title": "gametest.note.title", "journal": { "add_on_read": false } }
                """), () -> {
            Documents.read(player, LETTER, false);
            helper.assertTrue(Journal.of(player).hasRead(LETTER), "still marked as read");
            helper.assertTrue(!Journal.of(player).documents().contains(LETTER), "not archived");
            helper.assertTrue(!Documents.read(player, key("missing"), false), "unknown document is refused");
        });
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void giveDocumentSetsComponentModelAndName(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        with(helper, DocumentRegistries.DOCUMENTS.serverStore(), DocumentDefinition.CODEC, Map.of(LETTER, """
                { "kind": "book", "title": "gametest.book.title", "custom_model_data": 7 }
                """), () -> {
            run(helper, player, "{ \"type\": \"give_document\", \"document\": \"gametest:letter\", \"count\": 2 }");
            ItemStack stack = player.getInventory().items.stream()
                    .filter(item -> item.is(DocumentRegistries.DOCUMENT_ITEM.get())).findFirst().orElse(ItemStack.EMPTY);

            expect(helper, stack.getCount(), 2, "count");
            expect(helper, stack.get(DocumentRegistries.DOCUMENT_COMPONENT.get()), new DocumentRef(LETTER), "document component");
            expect(helper, Optional.ofNullable(stack.get(DataComponents.CUSTOM_MODEL_DATA)).map(data -> data.value()), Optional.of(7), "custom model data");
            expect(helper, stack.getHoverName(), Component.translatable("gametest.book.title"), "item name is the document title");
        });
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void journalEntryResolvesArgumentsWhenWritten(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            StoryState.set(player, StoryScope.PLAYER, key("gold"), new StoryValue.Int(12));
            StoryState.set(player, StoryScope.PLAYER, key("gender"), new StoryValue.Str("f"));
        } catch (StoryException e) {
            throw new GameTestAssertException(e.getMessage());
        }
        run(helper, player, """
                { "type": "journal_entry", "id": "gametest:wolves", "title": "gametest.note.title",
                  "text": { "key": "gametest.note.text", "args": ["{player}", "{var:gametest:gold}"], "variant_by": "gametest:gender" } }
                """);

        JournalNote note = Journal.of(player).notes().stream().findFirst().orElseThrow(() -> new GameTestAssertException("note written"));
        expect(helper, note.category(), Storybound.id("notes"), "default category");
        expect(helper, note.text().args().get(1), Component.literal("12"), "variable resolved at write time");
        expect(helper, note.text().variant(), Optional.of("f"), "variant value");
        remove(helper, player);
        helper.succeed();
    }

    private static ResourceLocation key(String path) {
        return ResourceLocation.fromNamespaceAndPath("gametest", path);
    }

    /** "Take Book" under a book read from a lectern: the book goes into the player's inventory and the lectern empties. */
    @GameTest(template = "empty")
    public static void takeBookMovesItFromTheLecternToTheInventory(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        BlockPos lectern = lecternWith(helper, player, LETTER);
        helper.assertTrue(DocumentEvents.takeFromLectern(player, lectern, LETTER), "taken");
        helper.assertTrue(!helper.getLevel().getBlockState(lectern).getValue(LecternBlock.HAS_BOOK), "the lectern is empty");
        helper.assertTrue(player.getInventory().items.stream().anyMatch(stack -> new DocumentRef(LETTER).equals(stack.get(DocumentRegistries.DOCUMENT_COMPONENT.get()))),
                "the book is in the inventory");
        helper.assertTrue(!DocumentEvents.takeFromLectern(player, lectern, LETTER), "an empty lectern gives nothing");
        remove(helper, player);
        helper.succeed();
    }

    /**
     * The server refuses "Take Book" when the book on the lectern is another one (swapped while reading), the player
     * may not build (adventure mode, as vanilla's lectern) or stands too far; the book stays on the lectern.
     */
    @GameTest(template = "empty")
    public static void takeBookIsRefusedForAnotherBookAdventureOrDistance(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        BlockPos lectern = lecternWith(helper, player, LETTER);
        helper.assertTrue(!DocumentEvents.takeFromLectern(player, lectern, key("other")), "another book on the lectern");
        player.setGameMode(GameType.ADVENTURE);
        helper.assertTrue(!DocumentEvents.takeFromLectern(player, lectern, LETTER), "adventure mode");
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(lectern.getX() + 40.5, lectern.getY(), lectern.getZ() + 0.5);
        helper.assertTrue(!DocumentEvents.takeFromLectern(player, lectern, LETTER), "too far");
        helper.assertTrue(helper.getLevel().getBlockState(lectern).getValue(LecternBlock.HAS_BOOK), "the book stays");
        remove(helper, player);
        helper.succeed();
    }

    /**
     * A book goes onto an empty lectern with a plain right click, as vanilla's written book does, and with a sneaking
     * one; a scroll is not a book and stays in the hand.
     */
    @GameTest(template = "empty")
    public static void rightClickPutsABookOnALectern(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        for (boolean sneaking : new boolean[] {false, true}) {
            BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
            helper.getLevel().setBlockAndUpdate(pos, Blocks.LECTERN.defaultBlockState());
            player.teleportTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + 0.5);
            player.setShiftKeyDown(sneaking);
            ItemStack book = Documents.createStack(ResourceLocation.fromNamespaceAndPath("storybound", "book"), null);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, book);
            player.gameMode.useItemOn(player, helper.getLevel(), book, net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false));
            helper.assertTrue(helper.getLevel().getBlockState(pos).getValue(LecternBlock.HAS_BOOK),
                    "the book is on the lectern (" + (sneaking ? "sneaking" : "plain right click") + ")");
        }
        player.setShiftKeyDown(false);
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(pos, Blocks.LECTERN.defaultBlockState());
        ItemStack scroll = Documents.createStack(ResourceLocation.fromNamespaceAndPath("storybound", "scroll"), null);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, scroll);
        player.gameMode.useItemOn(player, helper.getLevel(), scroll, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false));
        helper.assertTrue(!helper.getLevel().getBlockState(pos).getValue(LecternBlock.HAS_BOOK), "a scroll is not put on a lectern");
        remove(helper, player);
        helper.succeed();
    }

    /**
     * Global loot modifier injects documents according to each document's loot rules: empty tables match chests only,
     * explicit tables match only those tables, and dimension filters reject other dimensions.
     */
    @GameTest(template = "empty")
    public static void documentLootModifierFiltersChestsTablesAndDimensions(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ResourceLocation anyChest = key("loot_any_chest");
        ResourceLocation mineshaft = key("loot_mineshaft");
        ResourceLocation netherOnly = key("loot_nether_only");
        with(helper, DocumentRegistries.DOCUMENTS.serverStore(), DocumentDefinition.CODEC, Map.of(
                anyChest, """
                        { "kind": "note", "title": "gametest.note.title", "loot": [{}] }
                        """,
                mineshaft, """
                        { "kind": "letter", "title": "gametest.letter.title",
                          "loot": [{ "tables": "minecraft:chests/abandoned_mineshaft" }] }
                        """,
                netherOnly, """
                        { "kind": "scroll", "title": "gametest.scroll.title",
                          "loot": [{ "dimension": "minecraft:the_nether" }] }
                        """
        ), () -> {
            List<ItemStack> mineshaftLoot = rollChestLoot(helper, player, BuiltInLootTables.ABANDONED_MINESHAFT);
            helper.assertTrue(containsDocument(mineshaftLoot, anyChest), "default chest rule drops in abandoned mineshaft");
            helper.assertTrue(containsDocument(mineshaftLoot, mineshaft), "explicit table rule drops in matching mineshaft chest");
            helper.assertTrue(!containsDocument(mineshaftLoot, netherOnly), "nether rule does not drop in overworld");

            List<ItemStack> dungeonLoot = rollChestLoot(helper, player, BuiltInLootTables.SIMPLE_DUNGEON);
            helper.assertTrue(containsDocument(dungeonLoot, anyChest), "default chest rule drops in dungeon chest");
            helper.assertTrue(!containsDocument(dungeonLoot, mineshaft), "explicit mineshaft rule does not drop in dungeon chest");

            List<ItemStack> zombieLoot = rollEntityLoot(helper, player, EntityType.ZOMBIE.getDefaultLootTable());
            helper.assertTrue(!containsDocument(zombieLoot, anyChest), "default chest rule does not drop from mobs");
            helper.assertTrue(!containsDocument(zombieLoot, mineshaft), "chest table rule does not drop from mobs");
        });
        remove(helper, player);
        helper.succeed();
    }

    /**
     * Global loot modifier enforces once: player, once: world, and story conditions on the looting player.
     */
    @GameTest(template = "empty")
    public static void documentLootModifierRespectsOnceAndConditions(GameTestHelper helper) {
        ServerPlayer playerA = helper.makeMockServerPlayerInLevel();
        ServerPlayer playerB = helper.makeMockServerPlayerInLevel();
        ResourceLocation oncePlayer = key("loot_once_player");
        ResourceLocation onceWorld = key("loot_once_world");
        ResourceLocation conditional = key("loot_conditional");
        try {
            with(helper, DocumentRegistries.DOCUMENTS.serverStore(), DocumentDefinition.CODEC, Map.of(
                    oncePlayer, """
                            { "kind": "note", "title": "gametest.note.title",
                              "loot": [{ "tables": "minecraft:chests/simple_dungeon", "once": "player" }] }
                            """,
                    onceWorld, """
                            { "kind": "book", "title": "gametest.book.title",
                              "loot": [{ "tables": "minecraft:chests/simple_dungeon", "once": "world" }] }
                            """,
                    conditional, """
                            { "kind": "letter", "title": "gametest.letter.title",
                              "loot": [{ "tables": "minecraft:chests/simple_dungeon",
                                         "conditions": { "type": "flag", "key": "gametest:loot_ready" } }] }
                            """
            ), () -> {
                List<ItemStack> firstA = rollChestLoot(helper, playerA, BuiltInLootTables.SIMPLE_DUNGEON);
                helper.assertTrue(containsDocument(firstA, oncePlayer), "once:player spawns on first roll for player A");
                helper.assertTrue(containsDocument(firstA, onceWorld), "once:world spawns on first roll");
                helper.assertTrue(!containsDocument(firstA, conditional), "conditional rule skips when flag is false");

                List<ItemStack> secondA = rollChestLoot(helper, playerA, BuiltInLootTables.SIMPLE_DUNGEON);
                helper.assertTrue(!containsDocument(secondA, oncePlayer), "once:player does not repeat for player A");
                helper.assertTrue(!containsDocument(secondA, onceWorld), "once:world does not repeat for player A");

                try {
                    StoryState.set(playerA, StoryScope.PLAYER, key("loot_ready"), new StoryValue.Bool(true));
                } catch (StoryException e) {
                    throw new GameTestAssertException(e.getMessage());
                }
                List<ItemStack> flaggedA = rollChestLoot(helper, playerA, BuiltInLootTables.SIMPLE_DUNGEON);
                helper.assertTrue(containsDocument(flaggedA, conditional), "conditional rule drops once flag is true");

                List<ItemStack> firstB = rollChestLoot(helper, playerB, BuiltInLootTables.SIMPLE_DUNGEON);
                helper.assertTrue(containsDocument(firstB, oncePlayer), "once:player still spawns once for player B");
                helper.assertTrue(!containsDocument(firstB, onceWorld), "once:world stays exhausted for player B");
            });
        } finally {
            StoryState.clearWorld(helper.getLevel().getServer(), DocumentLootModifier.onceKey(onceWorld));
            remove(helper, playerA);
            remove(helper, playerB);
        }
        helper.succeed();
    }

    private static List<ItemStack> rollChestLoot(GameTestHelper helper, ServerPlayer player, ResourceKey<LootTable> tableKey) {
        LootTable table = helper.getLevel().getServer().reloadableRegistries().getLootTable(tableKey);
        LootParams params = new LootParams.Builder(helper.getLevel())
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))))
                .withParameter(LootContextParams.THIS_ENTITY, player)
                .create(LootContextParamSets.CHEST);
        return table.getRandomItems(params);
    }

    private static List<ItemStack> rollEntityLoot(GameTestHelper helper, ServerPlayer player, ResourceKey<LootTable> tableKey) {
        LootTable table = helper.getLevel().getServer().reloadableRegistries().getLootTable(tableKey);
        LootParams params = new LootParams.Builder(helper.getLevel())
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))))
                .withParameter(LootContextParams.THIS_ENTITY, player)
                .withParameter(LootContextParams.DAMAGE_SOURCE, helper.getLevel().damageSources().playerAttack(player))
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, player)
                .create(LootContextParamSets.ENTITY);
        return table.getRandomItems(params);
    }

    private static boolean containsDocument(List<ItemStack> loot, ResourceLocation documentId) {
        DocumentRef expected = new DocumentRef(documentId);
        return loot.stream().anyMatch(stack -> stack.is(DocumentRegistries.DOCUMENT_ITEM.get())
                && expected.equals(stack.get(DocumentRegistries.DOCUMENT_COMPONENT.get())));
    }

    /** A lectern next to the player, holding the document {@code id}; its absolute position. */
    private static BlockPos lecternWith(GameTestHelper helper, ServerPlayer player, ResourceLocation id) {
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(pos, Blocks.LECTERN.defaultBlockState());
        player.teleportTo(pos.getX() + 1.5, pos.getY(), pos.getZ() + 0.5);
        helper.assertTrue(LecternBlock.tryPlaceBook(player, helper.getLevel(), pos, helper.getLevel().getBlockState(pos), Documents.createStack(id, null)),
                "the book is placed on the lectern");
        return pos;
    }

    private static Optional<StoryValue> stored(ServerPlayer player, String path) {
        return StoryState.getStored(player, StoryScope.PLAYER, key(path));
    }

    private static RegistryOps<JsonElement> ops(GameTestHelper helper) {
        return RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
    }

    private static Condition condition(GameTestHelper helper, String json) {
        return LogicCodecs.CONDITION.parse(ops(helper), JsonParser.parseString(json)).getOrThrow(GameTestAssertException::new);
    }

    private static void run(GameTestHelper helper, ServerPlayer player, String json) {
        Actions.runAll(LogicCodecs.ACTIONS.parse(ops(helper), JsonParser.parseString(json)).getOrThrow(GameTestAssertException::new),
                StoryContext.of(player), "gametest", OnFail.ABORT);
    }

    /** Adds definitions to a store for the duration of {@code body}, then restores what was loaded. */
    private static <T> void with(GameTestHelper helper, DefinitionStore<T> store, Codec<T> codec, Map<ResourceLocation, String> definitions, Runnable body) {
        Map<ResourceLocation, T> previous = store.all();
        Map<ResourceLocation, T> installed = new LinkedHashMap<>(previous);
        definitions.forEach((id, json) -> installed.put(id, codec.parse(ops(helper), JsonParser.parseString(json)).getOrThrow(GameTestAssertException::new)));
        store.replace(installed);
        try {
            body.run();
        } finally {
            store.replace(previous);
        }
    }

    private static void expect(GameTestHelper helper, Object actual, Object expected, String what) {
        helper.assertTrue(Objects.equals(actual, expected), what + ": expected " + expected + ", got " + actual);
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }
}
