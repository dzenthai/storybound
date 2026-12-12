package dev.dzenthai.storybound.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.config.StoryboundConfig;
import dev.dzenthai.storybound.core.CoreDefinitions;
import dev.dzenthai.storybound.core.StoryException;
import dev.dzenthai.storybound.core.data.DefinitionStore;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.event.DialogueEvent.EndReason;
import dev.dzenthai.storybound.core.logic.Actions;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.OnFail;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.StoryEvent;
import dev.dzenthai.storybound.core.logic.StoryEvents;
import dev.dzenthai.storybound.core.state.FlagDeclaration;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.state.StoryState;
import dev.dzenthai.storybound.core.state.StoryValue;
import dev.dzenthai.storybound.core.state.WorldStoryData;
import dev.dzenthai.storybound.module.dialogue.CameraCue;
import dev.dzenthai.storybound.module.dialogue.DialogueDefinition;
import dev.dzenthai.storybound.module.dialogue.DialogueLogic;
import dev.dzenthai.storybound.module.dialogue.DialogueRegistries;
import dev.dzenthai.storybound.module.dialogue.Dialogues;
import dev.dzenthai.storybound.module.dialogue.NpcBinding;
import dev.dzenthai.storybound.module.dialogue.NpcBindings;
import dev.dzenthai.storybound.module.quest.QuestDefinition;
import dev.dzenthai.storybound.module.quest.QuestRegistries;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import dev.dzenthai.storybound.platform.Attachments;
import dev.dzenthai.storybound.platform.Codecs;

/** Dialogues on a real server: the node graph, reply checks, parallel sessions, interruptions, timers, NPC bindings, validation. */
@SuppressWarnings("removal")
@GameTestHolder(Storybound.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DialogueGameTests {
    private static final ResourceLocation TALK = key("talk");
    private static final ResourceLocation ASIDE = key("aside");

    /** Every node type; %1$s prefixes the world counters so parallel tests do not share them. */
    private static final String TALK_JSON = """
            { "on_abort": { "type": "add_var", "key": "gametest:%1$s_aborts", "scope": "world", "amount": 1 },
              "closable": %2$s,
              "start": "hello",
              "nodes": {
                "hello": { "type": "line", "speaker": "npc", "text": "gametest.hello", "next": "ask" },
                "ask": { "type": "choice", "options": [
                  { "id": "hidden", "text": "gametest.hidden", "conditions": { "type": "flag", "key": "gametest:never" }, "next": "@end" },
                  { "id": "locked", "text": "gametest.locked", "conditions": { "type": "flag", "key": "gametest:never" },
                    "locked": "show", "locked_text": "gametest.locked.hint", "next": "@end" },
                  { "id": "gift", "text": "gametest.gift", "once": true,
                    "actions": { "type": "add_var", "key": "gametest:%1$s_gifts", "scope": "world", "amount": 1 }, "next": "branch" },
                  { "id": "bye", "text": "gametest.bye", "next": "bye" } ] },
                "branch": { "type": "condition", "conditions": { "type": "var", "key": "gametest:%1$s_gifts", "scope": "world", "op": ">=", "value": 1 },
                            "then": "act", "else": "@end" },
                "act": { "type": "action", "actions": { "type": "add_var", "key": "gametest:%1$s_acts", "scope": "world", "amount": 1 }, "next": "dice" },
                "dice": { "type": "random", "options": [ { "weight": 3, "next": "hop" } ] },
                "hop": { "type": "jump", "node": "sub" },
                "sub": { "type": "call", "dialogue": "gametest:aside", "next": "ask" },
                "bye": { "type": "end", "actions": { "type": "add_var", "key": "gametest:%1$s_byes", "scope": "world", "amount": 1 } }
              } }
            """;
    private static final String ASIDE_JSON = """
            { "start": "a", "nodes": { "a": { "type": "line", "speaker": "npc", "text": "gametest.aside" } } }
            """;

    private DialogueGameTests() {}

    @GameTest(template = "empty")
    public static void dialogueWalksEveryNodeType(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withDialogues(helper, "walk", true, () -> with(helper, CoreDefinitions.EVENTS.serverStore(), StoryEvent.CODEC, Map.of(key("walk_ended"),
                "{ \"trigger\": { \"type\": \"dialogue_ended\", \"dialogue\": \"gametest:talk\", \"node\": \"bye\" },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:walk_ended\", \"scope\": \"world\", \"amount\": 1 } }"), () -> {
            StoryEvents.rebuild();
            helper.assertTrue(Dialogues.start(player, TALK, null), "starts");
            helper.assertFalse(Dialogues.start(player, TALK, null), "a player has one dialogue at a time");
            expect(helper, state(player).node(), "hello", "first line");

            advance(player);
            Dialogues.State choice = state(player);
            helper.assertTrue(choice.waitingForChoice(), "choice after the line");
            expect(helper, choice.shownOptions(), 3, "hidden option not shown, locked one shown");
            helper.assertFalse(Dialogues.choose(player, choice.session(), choice.step(), 0), "a locked option cannot be chosen");

            choose(player, 1);
            expect(helper, world(helper, "walk_gifts"), 1, "option actions ran");
            expect(helper, world(helper, "walk_acts"), 1, "condition took 'then', action node ran");
            expect(helper, state(player).dialogue(), ASIDE, "random, jump and call led into the called dialogue");

            advance(player);
            expect(helper, state(player).node(), "ask", "the call returned to its next");
            expect(helper, state(player).shownOptions(), 2, "a once option is gone after being chosen");

            choose(player, 1);
            expect(helper, Dialogues.state(player), Optional.empty(), "end node finished the dialogue");
            expect(helper, world(helper, "walk_byes"), 1, "end node actions ran");
            expect(helper, world(helper, "walk_ended"), 1, "dialogue_ended fired with the last node");

            Dialogues.start(player, TALK, null);
            advance(player);
            expect(helper, state(player).shownOptions(), 2, "once is remembered for the player");
            helper.assertTrue(Dialogues.leave(player, state(player).session()), "ESC leaves a closable dialogue");
            expect(helper, world(helper, "walk_aborts"), 1, "on_abort ran");
            expect(helper, world(helper, "walk_ended"), 1, "an interrupted dialogue does not fire dialogue_ended");
        }));
        StoryEvents.rebuild();
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void forgedRepliesAreRejected(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        ServerPlayer other = MockPlayers.inLevel(helper);
        withDialogues(helper, "forged", false, () -> {
            Dialogues.start(player, TALK, null);
            Dialogues.State line = state(player);
            helper.assertFalse(Dialogues.advance(player, line.session(), line.step() + 1000), "unknown step");
            helper.assertFalse(Dialogues.advance(player, line.session() + 1000, line.step()), "unknown session");
            helper.assertFalse(Dialogues.choose(player, line.session(), line.step(), 0), "no choice is shown");
            helper.assertFalse(Dialogues.advance(other, line.session(), line.step()), "another player's session");
            helper.assertFalse(Dialogues.leave(player, line.session()), "a dialogue that is not closable cannot be left");
            expect(helper, state(player).node(), "hello", "nothing moved");

            advance(player);
            Dialogues.State choice = state(player);
            helper.assertFalse(Dialogues.choose(player, choice.session(), choice.step(), 99), "index beyond the shown options");
            helper.assertFalse(Dialogues.choose(player, choice.session(), choice.step(), -5), "negative index");
            helper.assertFalse(Dialogues.advance(player, choice.session(), choice.step()), "advance while a choice waits");
            helper.assertFalse(Dialogues.choose(player, choice.session(), line.step(), 2), "a stale step");
            helper.assertTrue(state(player).waitingForChoice(), "still waiting for a real choice");
            expect(helper, world(helper, "forged_gifts"), 0, "no forged reply ran an option");
            Dialogues.interrupt(player, EndReason.STOPPED);
        });
        remove(helper, player);
        remove(helper, other);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void playersTalkToOneNpcInParallel(GameTestHelper helper) {
        Villager npc = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        ServerPlayer first = near(helper, MockPlayers.inLevel(helper), 2, 2, 1);
        ServerPlayer second = near(helper, MockPlayers.inLevel(helper), 1, 2, 2);
        ServerPlayer watcher = near(helper, MockPlayers.inLevel(helper), 3, 2, 3);
        ServerPlayer far = near(helper, MockPlayers.inLevel(helper), 1, 2, 40);
        withDialogues(helper, "parallel", true, () -> {
            helper.assertTrue(Dialogues.start(first, TALK, npc), "first player starts");
            helper.assertTrue(Dialogues.start(second, TALK, npc), "second player talks to the same NPC");
            advance(first);
            helper.assertTrue(state(first).waitingForChoice(), "first moved on");
            expect(helper, state(second).node(), "hello", "second is still at the first line");
            helper.assertTrue(state(first).session() != state(second).session(), "separate sessions");

            List<ServerPlayer> viewers = Dialogues.bubbleViewers(npc, first);
            helper.assertTrue(viewers.contains(watcher) && viewers.contains(second), "nearby players see the lines");
            helper.assertFalse(viewers.contains(first), "the speaking player gets the dialogue, not a bubble");
            helper.assertFalse(viewers.contains(far), "players far away see nothing");

            Dialogues.interrupt(first, EndReason.STOPPED);
            expect(helper, state(second).node(), "hello", "ending one session leaves the other");
            Dialogues.interrupt(second, EndReason.STOPPED);
        });
        List.of(first, second, watcher, far).forEach(player -> remove(helper, player));
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void walkingAwayInterrupts(GameTestHelper helper) {
        Villager npc = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 2, 2, 1);
        Map<ResourceLocation, DialogueDefinition> previous = install(helper, "walk_away", true);
        Dialogues.start(player, TALK, npc);
        player.moveTo(helper.absoluteVec(new Vec3(1, 2, 30)));
        helper.succeedWhen(() -> {
            expect(helper, Dialogues.state(player), Optional.empty(), "interrupted when too far");
            expect(helper, world(helper, "walk_away_aborts"), 1, "on_abort ran");
            DialogueRegistries.DIALOGUES.serverStore().replace(previous);
            remove(helper, player);
        });
    }

    /**
     * One dialogue, one presentation: another presentation is another dialogue, reached by a jump. A bubble call-out
     * ("Hey, traveller!") jumping to a conversation on the screen: the bubble keeps the player's view and the screen
     * free; after the jump the screen is held and the camera frames the NPC; the conversation is the same session, and
     * leaving the screen part ends it.
     */
    @GameTest(template = "empty")
    public static void aJumpToAnotherDialogueTakesItsPresentation(GameTestHelper helper) {
        Villager npc = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 0, 2, 0);
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 0.5, 2, 0.5);
        ResourceLocation callOut = key("call_out");
        ResourceLocation talk = key("call_out_talk");
        with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(
                callOut, """
                        { "presentation": "bubble", "camera": "off", "start": "a", "nodes": {
                            "a": { "type": "line", "speaker": "npc", "text": "gametest.a", "next": "go" },
                            "go": { "type": "jump", "dialogue": "%s" } } }
                        """.formatted(talk),
                talk, """
                        { "presentation": "screen", "start": "b", "nodes": {
                            "b": { "type": "line", "speaker": "npc", "text": "gametest.b", "next": "c" },
                            "c": { "type": "choice", "options": [ { "text": "gametest.c" } ] } } }
                        """
        ), () -> {
            helper.assertTrue(Dialogues.start(player, callOut, npc), "the call-out starts");
            int session = state(player).session();
            expect(helper, state(player).camera(), CameraCue.OFF, "a bubble keeps the player's view");
            helper.assertFalse(Dialogues.holdsTheScreen(player), "and the screen free");
            advance(player);
            expect(helper, state(player).dialogue(), talk, "the jump goes on in the other dialogue");
            expect(helper, state(player).session(), session, "the same conversation");
            helper.assertTrue(Dialogues.holdsTheScreen(player), "now on the screen");
            expect(helper, state(player).camera(), new CameraCue(true, CameraCue.Shot.AUTO, CameraCue.Transition.CUT,
                    npc.getId(), player.getId(), List.of(player.getId(), npc.getId()), CameraCue.Look.NONE), "the camera frames the NPC");
            advance(player);
            helper.assertTrue(state(player).waitingForChoice(), "its answers");
            Dialogues.interrupt(player, EndReason.STOPPED);
            expect(helper, Dialogues.state(player), Optional.empty(), "ended");
        });
        helper.succeed();
    }

    /**
     * A line's look_at: the nearest entity the selector matches (by its id, for the client to follow), nothing when none
     * is near, a point beside the speaker turned with where it faces; the next line without it, the speakers again.
     */
    @GameTest(template = "empty")
    public static void aLineLooksAtATaggedEntityOrAPointAndBack(GameTestHelper helper) {
        Villager npc = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 0, 2, 0);
        npc.setYRot(0);
        net.minecraft.world.entity.LivingEntity pig = helper.spawnWithNoFreeWill(EntityType.PIG, 4, 2, 4);
        pig.addTag("gametest_look");
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 0.5, 2, 1.5);
        ResourceLocation scene = key("look_scene");
        // A few ticks later: in a batch of many tests the pig's chunk may still be loading, and a search does not see it yet.
        helper.runAfterDelay(5, () -> lookAround(helper, npc, pig, player, scene));
    }

    private static void lookAround(GameTestHelper helper, Villager npc, net.minecraft.world.entity.LivingEntity pig, ServerPlayer player, ResourceLocation scene) {
        with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(scene, """
                { "start": "a", "nodes": {
                    "a": { "type": "line", "speaker": "npc", "text": "gametest.a", "look_at": { "entity": { "type": "minecraft:pig", "tag": "gametest_look" } }, "next": "b" },
                    "b": { "type": "line", "speaker": "npc", "text": "gametest.b", "look_at": { "entity": { "type": "minecraft:pig", "tag": "gametest_nobody" } }, "next": "c" },
                    "c": { "type": "line", "speaker": "npc", "text": "gametest.c", "look_at": { "offset": [0, 1, 2] }, "next": "d" },
                    "d": { "type": "line", "speaker": "npc", "text": "gametest.d" } } }
                """), () -> {
            Dialogues.start(player, scene, npc);
            expect(helper, state(player).camera().look(), new CameraCue.Look(pig.getId(), Optional.empty()), "the tagged pig, followed by its id");
            advance(player);
            expect(helper, state(player).camera().look(), CameraCue.Look.NONE, "nobody with that tag near: the usual shot");
            advance(player);
            net.minecraft.world.phys.Vec3 point = state(player).camera().look().pos().orElseThrow(() -> new GameTestAssertException("a point"));
            net.minecraft.world.phys.Vec3 expected = npc.position().add(0, 1, 2);
            helper.assertTrue(point.distanceTo(expected) < 0.01, "two blocks in front of the speaker facing south, one up: " + point + " for " + expected);
            advance(player);
            expect(helper, state(player).camera().look(), CameraCue.Look.NONE, "a line without it: the speakers again");
            Dialogues.interrupt(player, EndReason.STOPPED);
        });
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cameraCuesFollowTheDialogue(GameTestHelper helper) {
        Villager npc = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 0, 2, 0);
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 0.5, 2, 0.5);
        ResourceLocation scene = key("camera_scene");
        ResourceLocation off = key("camera_off");
        ResourceLocation hud = key("camera_hud");
        with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(
                scene, """
                        { "start": "a", "nodes": {
                            "a": { "type": "line", "speaker": "npc", "text": "gametest.a", "shot": "close_up", "transition": "ease", "next": "b" },
                            "b": { "type": "line", "speaker": "player", "text": "gametest.b", "next": "c" },
                            "c": { "type": "choice", "options": [ { "text": "gametest.c" } ] } } }
                        """,
                off, "{ \"camera\": \"off\", \"start\": \"a\", \"nodes\": { \"a\": { \"type\": \"line\", \"speaker\": \"npc\", \"text\": \"gametest.a\" } } }",
                hud, "{ \"presentation\": \"hud\", \"start\": \"a\", \"nodes\": { \"a\": { \"type\": \"line\", \"speaker\": \"npc\", \"text\": \"gametest.a\" } } }"
        ), () -> {
            Dialogues.start(player, scene, npc);
            expect(helper, state(player).camera(), new CameraCue(true, CameraCue.Shot.CLOSE_UP, CameraCue.Transition.EASE,
                    npc.getId(), player.getId(), List.of(player.getId(), npc.getId()), CameraCue.Look.NONE), "the line's own shot");
            advance(player);
            expect(helper, state(player).camera(), new CameraCue(true, CameraCue.Shot.AUTO, CameraCue.Transition.CUT,
                    npc.getId(), npc.getId(), List.of(player.getId(), npc.getId()), CameraCue.Look.NONE), "defaults");
            advance(player);
            helper.assertTrue(state(player).waitingForChoice() && state(player).camera().enabled(), "a choice is framed too");
            Dialogues.interrupt(player, EndReason.STOPPED);

            Dialogues.start(player, scene, null);
            expect(helper, state(player).camera(), CameraCue.OFF, "nobody to frame without an NPC");
            Dialogues.interrupt(player, EndReason.STOPPED);
            Dialogues.start(player, off, npc);
            expect(helper, state(player).camera(), CameraCue.OFF, "\"camera\": \"off\"");
            Dialogues.interrupt(player, EndReason.STOPPED);
            Dialogues.start(player, hud, npc);
            expect(helper, state(player).camera(), CameraCue.OFF, "HUD subtitles keep the player's view");
            Dialogues.interrupt(player, EndReason.STOPPED);

            StoryboundConfig.COMMON.cameraAllowed.set(false);
            try {
                Dialogues.start(player, scene, npc);
                expect(helper, state(player).camera(), CameraCue.OFF, "the server config forbids it");
                Dialogues.interrupt(player, EndReason.STOPPED);
            } finally {
                StoryboundConfig.COMMON.cameraAllowed.set(true);
            }
        });
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void damageInterrupts(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withDialogues(helper, "damage", true, () -> {
            Dialogues.start(player, TALK, null);
            player.hurt(player.damageSources().fellOutOfWorld(), 1f);
            expect(helper, Dialogues.state(player), Optional.empty(), "damage interrupts");
            expect(helper, world(helper, "damage_aborts"), 1, "on_abort ran");
        });
        remove(helper, player);
        helper.succeed();
    }

    /**
     * A monologue in subtitles lets the player fight and talk: damage does not stop it, a kill that starts it does not
     * make the dead mob its speaker, talking to an NPC takes over from it. A dialogue an action asks for while the
     * player talks waits its turn. An NPC greets a player standing near once it has something to say.
     */
    @GameTest(template = "empty")
    public static void monologuesQueuesAndGreetingsGiveWayAsTheyShould(GameTestHelper helper) {
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 2, 2, 2);
        Villager talker = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        talker.addTag("gametest_talker");
        Villager greeter = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 3);
        greeter.addTag("gametest_greeter");
        ResourceLocation mono = key("mono");
        withDialogues(helper, "giveway", true, () -> with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(mono, """
                { "participants": { "voice": { "type": "virtual", "name": "gametest.voice" } }, "presentation": "hud",
                  "on_abort": { "type": "add_var", "key": "gametest:mono_aborts", "scope": "world", "amount": 1 },
                  "start": "a", "nodes": {
                    "a": { "type": "line", "speaker": "voice", "text": "gametest.mono.a", "next": "b" },
                    "b": { "type": "line", "speaker": "voice", "text": "gametest.mono.b" } } }
                """), () -> with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(
                key("talker"), "{ \"entity\": { \"type\": \"minecraft:villager\", \"tag\": \"gametest_talker\" }, \"dialogues\": [ { \"dialogue\": \"" + TALK + "\" } ] }",
                key("greeter"), "{ \"entity\": { \"type\": \"minecraft:villager\", \"tag\": \"gametest_greeter\" }, \"interact\": false,"
                        + " \"dialogues\": [ { \"dialogue\": \"" + ASIDE + "\", \"conditions\": { \"type\": \"flag\", \"key\": \"gametest:greet_ready\", \"scope\": \"world\" } } ],"
                        + " \"proximity\": { \"radius\": 4, \"cooldown\": 0, \"line_of_sight\": false } }"), () -> {
            NpcBindings.rebuild();
            MinecraftServer server = helper.getLevel().getServer();
            var ops = ops(helper);
            var startMono = LogicCodecs.ACTIONS.parse(ops, JsonParser.parseString("{ \"type\": \"start_dialogue\", \"dialogue\": \"gametest:mono\" }"))
                    .getOrThrow(false, Codecs.throwing(GameTestAssertException::new));

            // Damage does not stop a monologue in subtitles; it still stops a dialogue on the screen (damageInterrupts).
            Dialogues.start(player, mono, null);
            player.hurt(player.damageSources().fellOutOfWorld(), 1f);
            expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(mono), "a monologue goes on while the player is hit");
            Dialogues.interrupt(player, EndReason.STOPPED);

            // Started by a kill: the dead mob is no speaker of a monologue.
            Pig victim = helper.spawnWithNoFreeWill(EntityType.PIG, 4, 2, 4);
            victim.kill();
            Actions.runAll(startMono, new StoryContext(player, victim), "gametest", OnFail.ABORT);
            Dialogues.tick(server);
            expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(mono), "the monologue runs, not stopped as 'speaker gone'");
            victim.discard();

            // Talking to an NPC takes over from the monologue.
            int aborts = world(helper, "mono_aborts");
            NpcBindings.talk(player, talker);
            expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(TALK), "the NPC's dialogue started");
            expect(helper, world(helper, "mono_aborts"), aborts + 1, "the monologue gave way (its on_abort ran)");

            // An action's dialogue while the player talks waits, then starts.
            Actions.runAll(startMono, StoryContext.of(player), "gametest", OnFail.ABORT);
            expect(helper, Dialogues.queued(player), List.of(mono), "waits its turn");
            NpcBindings.talk(player, talker);
            expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(TALK), "a dialogue on the screen is not left for another NPC");
            Dialogues.end(player);
            Dialogues.tick(server);
            expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(mono), "started once the player was free");
            expect(helper, Dialogues.queued(player), List.of(), "and no longer waits");
            Dialogues.interrupt(player, EndReason.STOPPED);

            // Standing near an NPC with nothing to say yet: it greets once it has.
            NpcBindings.checkProximity(player, server.getTickCount());
            expect(helper, Dialogues.state(player), Optional.empty(), "nothing to say yet");
            ok(() -> StoryState.set(player, StoryScope.WORLD, key("greet_ready"), new StoryValue.Bool(true)));
            NpcBindings.checkProximity(player, server.getTickCount());
            expect(helper, Dialogues.state(player).map(Dialogues.State::dialogue), Optional.of(ASIDE), "greets the player already standing near");
            Dialogues.interrupt(player, EndReason.STOPPED);
            NpcBindings.checkProximity(player, server.getTickCount());
            expect(helper, Dialogues.state(player), Optional.empty(), "once per stay near");
            ok(() -> StoryState.clear(player, StoryScope.WORLD, key("greet_ready")));
        })));
        NpcBindings.rebuild();
        talker.discard();
        greeter.discard();
        remove(helper, player);
        helper.succeed();
    }

    /** A dialogue the game stopped in the middle of (a crash: no logout) has its on_abort run when the player joins again. */
    @GameTest(template = "empty")
    public static void aDialogueCutShortByACrashAbortsOnJoining(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withDialogues(helper, "crash", true, () -> {
            Dialogues.start(player, TALK, null);
            expect(helper, Attachments.getData(player, DialogueRegistries.OPEN_DIALOGUE), TALK.toString(), "kept with the player while it runs");
            Dialogues.end(player);
            expect(helper, Attachments.getData(player, DialogueRegistries.OPEN_DIALOGUE), "", "and gone when it ends");

            // As the player's data is after a crash in the middle of it: open, and no session (the server restarted).
            Attachments.setData(player, DialogueRegistries.OPEN_DIALOGUE, TALK.toString());
            int aborts = world(helper, "crash_aborts");
            Dialogues.recoverOpen(player);
            expect(helper, world(helper, "crash_aborts"), aborts + 1, "its on_abort runs on joining");
            expect(helper, Attachments.getData(player, DialogueRegistries.OPEN_DIALOGUE), "", "once");
            Dialogues.recoverOpen(player);
            expect(helper, world(helper, "crash_aborts"), aborts + 1, "not again");
        });
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void timedLinesAndChoiceTimeoutsMoveOn(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        DefinitionStore<DialogueDefinition> store = DialogueRegistries.DIALOGUES.serverStore();
        Map<ResourceLocation, DialogueDefinition> previous = store.all();
        ResourceLocation timed = key("timed");
        installAll(helper, store, DialogueDefinition.CODEC, Map.of(timed, """
                { "participants": {}, "start": "intro", "nodes": {
                    "intro": { "type": "line", "speaker": "player", "text": "gametest.intro", "duration": 0.1, "next": "pick" },
                    "pick": { "type": "choice", "timeout": { "seconds": 1, "next": "late" },
                              "options": [ { "text": "gametest.never_chosen", "next": "@end" } ] },
                    "late": { "type": "line", "speaker": "player", "text": "gametest.late" } } }
                """));
        Dialogues.start(player, timed, null);
        helper.succeedWhen(() -> {
            expect(helper, Dialogues.state(player).map(Dialogues.State::node), Optional.of("late"), "timed line, then the choice timer, moved on");
            Dialogues.interrupt(player, EndReason.STOPPED);
            store.replace(previous);
            remove(helper, player);
        });
    }

    @GameTest(template = "empty")
    public static void npcBindingsStartDialogues(GameTestHelper helper) {
        Villager tagged = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        tagged.addTag("gametest_talker");
        Villager plain = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 2, 2, 2);
        ServerPlayer walker = near(helper, MockPlayers.inLevel(helper), 1, 2, 20);
        withDialogues(helper, "bindings", true, () -> with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(key("talker"), """
                { "entity": { "type": "minecraft:villager", "tag": "gametest_talker" },
                  "dialogues": [
                    { "dialogue": "gametest:talk" },
                    { "dialogue": "gametest:aside", "priority": 5, "conditions": { "type": "flag", "key": "gametest:bindings_aside" } } ],
                  "proximity": { "radius": 3, "cooldown": 0, "line_of_sight": false } }
                """), () -> {
            NpcBindings.rebuild();
            helper.assertTrue(NpcBindings.canTalk(player, tagged.getId()), "the talk hint shows for a bound NPC within reach");
            helper.assertFalse(NpcBindings.canTalk(player, plain.getId()), "but not for an unbound villager");
            helper.assertFalse(NpcBindings.canTalk(walker, tagged.getId()), "nor out of reach");
            helper.assertFalse(interact(player, tagged), "right-click keeps trading: talking has its own key");
            expect(helper, Dialogues.state(player), Optional.empty(), "no dialogue from a right-click by default");
            NpcBindings.talkRequested(player, tagged.getId());
            expect(helper, state(player).dialogue(), TALK, "the talk key started the binding's dialogue with the NPC");
            helper.assertFalse(NpcBindings.canTalk(player, tagged.getId()), "no talk hint while already talking");
            Dialogues.interrupt(player, EndReason.STOPPED);

            ok(() -> StoryState.set(player, StoryScope.PLAYER, key("bindings_aside"), new StoryValue.Bool(true)));
            NpcBindings.talkRequested(player, tagged.getId());
            expect(helper, state(player).dialogue(), ASIDE, "a higher priority entry whose conditions pass wins");
            Dialogues.interrupt(player, EndReason.STOPPED);

            NpcBindings.talkRequested(walker, tagged.getId());
            expect(helper, Dialogues.state(walker), Optional.empty(), "the talk key does nothing out of reach");
            NpcBindings.talkRequested(player, player.getId());
            NpcBindings.talkRequested(player, -1);
            expect(helper, Dialogues.state(player), Optional.empty(), "nor for oneself or an unknown entity");

            NpcBindings.talkRequested(player, plain.getId());
            expect(helper, Dialogues.state(player), Optional.empty(), "no dialogue from an unbound villager");
            Attachments.setData(plain, DialogueRegistries.NPC_BINDING, new NpcBinding.Attached(ASIDE, true, false));
            NpcBindings.talkRequested(player, plain.getId());
            expect(helper, state(player).dialogue(), ASIDE, "a binding stored on the entity works");
            Dialogues.interrupt(player, EndReason.STOPPED);

            StoryboundConfig.COMMON.dialogueRightClickTalks.set(true);
            try {
                helper.assertTrue(interact(player, tagged), "with rightClickTalks, the click that starts a dialogue does not also open trades");
                expect(helper, state(player).dialogue(), ASIDE, "and right-click starts it");
                Dialogues.interrupt(player, EndReason.STOPPED);
            } finally {
                StoryboundConfig.COMMON.dialogueRightClickTalks.set(false);
            }

            long now = helper.getLevel().getServer().getTickCount();
            NpcBindings.checkProximity(walker, now);
            NpcBindings.checkProximity(walker, now);
            expect(helper, Dialogues.state(walker), Optional.empty(), "nothing while far away");
            walker.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 3)));
            NpcBindings.checkProximity(walker, now);
            expect(helper, state(walker).dialogue(), TALK, "coming close starts the dialogue");
            Dialogues.interrupt(walker, EndReason.STOPPED);
            NpcBindings.checkProximity(walker, now);
            expect(helper, Dialogues.state(walker), Optional.empty(), "staying close does not start it again");
        }));
        NpcBindings.rebuild();
        remove(helper, player);
        remove(helper, walker);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void overrideInteractTalksOnRightClick(GameTestHelper helper) {
        Villager smith = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        smith.addTag("gametest_smith");
        Villager closed = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        closed.addTag("gametest_closed");
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 2, 2, 2);
        withDialogues(helper, "override", true, () -> with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(
                key("smith"), """
                        { "entity": { "type": "minecraft:villager", "tag": "gametest_smith" },
                          "dialogues": [ { "dialogue": "gametest:talk" } ], "override_interact": true }
                        """,
                key("closed"), """
                        { "entity": { "type": "minecraft:villager", "tag": "gametest_closed" },
                          "dialogues": [ { "dialogue": "gametest:talk", "conditions": { "type": "flag", "key": "gametest:shop_open" } } ],
                          "override_interact": true }
                        """), () -> {
            NpcBindings.rebuild();
            helper.assertTrue(interact(player, smith), "override_interact consumes the right-click even with rightClickTalks off");
            expect(helper, state(player).dialogue(), TALK, "and starts the binding's dialogue instead of trading");
            Dialogues.interrupt(player, EndReason.STOPPED);

            helper.assertFalse(interact(player, closed), "when no dialogue passes its conditions, the click trades as usual");
            expect(helper, Dialogues.state(player), Optional.empty(), "and nothing starts");
        }));
        NpcBindings.rebuild();
        remove(helper, player);
        helper.succeed();
    }

    /**
     * An NPC whose binding says {@code respawn} comes back where it died or disappeared: the same one (uuid, name, tags),
     * unhurt, without dropping what it carried; an entity no such binding matches stays gone.
     */
    // A batch of its own: a test beside it restoring the bindings meanwhile took its binding away, and the NPC stayed gone.
    @GameTest(template = "empty", timeoutTicks = 600, batch = "npc_respawn")
    public static void respawningNpcsComeBackWhereTheyWereGone(GameTestHelper helper) {
        Map<ResourceLocation, NpcBinding> previous = DialogueRegistries.NPC_BINDINGS.serverStore().all();
        installAll(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(key("respawning"),
                "{ \"entity\": { \"tag\": \"gametest_respawn\" }, \"respawn\": true }"));
        NpcBindings.rebuild();
        Villager elder = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        elder.addTag("gametest_respawn");
        // Truly without AI, so a copy that comes back stays where it is put (spawnWithNoFreeWill only clears goals).
        elder.setNoAi(true);
        elder.setCustomName(Component.literal("Miron"));
        Vec3 diedAt = elder.position();
        Villager wanderer = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 3);
        wanderer.addTag("gametest_respawn");
        wanderer.setNoAi(true);
        Vec3 goneAt = wanderer.position();
        Zombie guard = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 3);
        guard.addTag("gametest_respawn");
        guard.setNoAi(true);
        guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        guard.setDropChance(EquipmentSlot.MAINHAND, 2.0f);
        Villager stranger = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        var level = helper.getLevel();
        var ids = List.of(elder.getUUID(), wanderer.getUUID(), guard.getUUID(), stranger.getUUID());

        // Each body is removed at once, as the end of the death animation does: GameTest chunks do not always tick
        // entities, and a body that is never ticked never leaves.
        for (var dying : List.of(elder, guard, stranger)) {
            dying.kill();
            dying.remove(net.minecraft.world.entity.Entity.RemovalReason.KILLED);
        }
        wanderer.discard();
        helper.succeedWhen(() -> {
            helper.assertTrue(level.getEntity(ids.get(0)) instanceof Villager back && back.isAlive() && back.getHealth() == back.getMaxHealth()
                            && back.getTags().contains("gametest_respawn") && "Miron".equals(back.getCustomName().getString())
                            && horizontally(back.position(), diedAt) < 0.5,
                    "the killed NPC is back where it died, whole, with its name and tags: " + describe(level.getEntity(ids.get(0))) + " vs " + diedAt);
            helper.assertTrue(level.getEntity(ids.get(1)) instanceof Villager back && horizontally(back.position(), goneAt) < 0.5,
                    "the discarded one is back where it disappeared: " + describe(level.getEntity(ids.get(1))) + " vs " + goneAt);
            helper.assertTrue(level.getEntity(ids.get(2)) instanceof Zombie back && back.getMainHandItem().is(Items.IRON_SWORD),
                    "the guard is back with its sword: " + describe(level.getEntity(ids.get(2))) + " holding " + (level.getEntity(ids.get(2)) instanceof Zombie z ? z.getMainHandItem() : "-"));
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8),
                    item -> item.getItem().is(Items.IRON_SWORD)).isEmpty(), "and dropped nothing when it died");
            helper.assertTrue(level.getEntity(ids.get(3)) == null, "an entity no respawning binding matches stays gone");
            DialogueRegistries.NPC_BINDINGS.serverStore().replace(previous);
            NpcBindings.rebuild();
            ids.forEach(id -> {
                if (level.getEntity(id) != null) {
                    level.getEntity(id).discard();
                }
            });
        });
    }

    @GameTest(template = "empty")
    public static void openTradeOpensTheMerchantScreen(GameTestHelper helper) {
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 2, 2, 2);
        ServerPlayer other = near(helper, MockPlayers.inLevel(helper), 2, 2, 3);
        WanderingTrader trader = helper.spawnWithNoFreeWill(EntityType.WANDERING_TRADER, 1, 2, 1);
        Villager farmer = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        farmer.setVillagerData(farmer.getVillagerData().setProfession(VillagerProfession.FARMER));
        Villager jobless = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 3);
        Villager child = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 3);
        child.setVillagerData(child.getVillagerData().setProfession(VillagerProfession.FARMER));
        child.setAge(-24000);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, 2, 2, 1);
        DialogueLogic.OpenTrade openTrade = new DialogueLogic.OpenTrade();
        try {
            ok(() -> openTrade.run(new StoryContext(player, trader)));
            helper.assertTrue(player.containerMenu instanceof MerchantMenu, "the wandering trader's screen is open");
            expect(helper, trader.getTradingPlayer(), player, "the trader trades with the player");
            fails(helper, () -> openTrade.run(new StoryContext(other, trader)), "merchant_busy", "a merchant busy with someone else");
            player.closeContainer();
            expect(helper, trader.getTradingPlayer(), null, "closing the screen frees the trader");

            ok(() -> openTrade.run(new StoryContext(player, farmer)));
            helper.assertTrue(player.containerMenu instanceof MerchantMenu, "a villager with a job opens its trades the vanilla way");
            expect(helper, farmer.getTradingPlayer(), player, "the farmer trades with the player");
            player.closeContainer();

            fails(helper, () -> openTrade.run(new StoryContext(player, jobless)), "no_offers", "a villager without a job");
            fails(helper, () -> openTrade.run(new StoryContext(player, child)), "trade_refused", "a baby villager");
            fails(helper, () -> openTrade.run(new StoryContext(player, pig)), "not_merchant", "a pig");
            fails(helper, () -> openTrade.run(StoryContext.of(player)), "not_merchant", "no entity at all");
            helper.assertFalse(player.containerMenu instanceof MerchantMenu, "failed trades open nothing");
        } finally {
            player.closeContainer();
            other.closeContainer();
        }
        remove(helper, player);
        remove(helper, other);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void storyEventStartsDialogueOnInteraction(GameTestHelper helper) {
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 2, 2, 2);
        var trader = helper.spawnWithNoFreeWill(EntityType.WANDERING_TRADER, 1, 2, 1);
        withDialogues(helper, "event", true, () -> with(helper, CoreDefinitions.EVENTS.serverStore(), StoryEvent.CODEC, Map.of(key("event_talk"),
                "{ \"trigger\": { \"type\": \"entity_interacted\", \"entity\": \"minecraft:wandering_trader\" },"
                        + " \"actions\": { \"type\": \"start_dialogue\", \"dialogue\": \"gametest:talk\" } }"), () -> {
            StoryEvents.rebuild();
            PlayerInteractEvent.EntityInteract event = new PlayerInteractEvent.EntityInteract(player, InteractionHand.MAIN_HAND, trader);
            MinecraftForge.EVENT_BUS.post(event);
            helper.assertTrue(event.isCanceled(), "the click that started the dialogue is consumed");
            expect(helper, state(player).dialogue(), TALK, "start_dialogue from a story event");
            helper.assertTrue(interact(player, trader), "clicking the NPC you talk to does nothing else");
            Dialogues.interrupt(player, EndReason.STOPPED);
        }));
        StoryEvents.rebuild();
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void validatorReportsBrokenDialogues(GameTestHelper helper) {
        ResourceLocation broken = key("broken");
        DefinitionStore<DialogueDefinition> store = DialogueRegistries.DIALOGUES.serverStore();
        with(helper, store, DialogueDefinition.CODEC, Map.of(broken, """
                { "start": "missing", "nodes": {
                    "a": { "type": "line", "speaker": "stranger", "text": "gametest.a", "next": "nowhere" },
                    "b": { "type": "jump", "dialogue": "gametest:no_such_dialogue" },
                    "c": { "type": "choice", "options": [] },
                    "loop1": { "type": "condition", "conditions": { "type": "flag", "key": "gametest:x" }, "then": "loop2", "else": "loop2" },
                    "loop2": { "type": "jump", "node": "loop1" } } }
                """), () -> with(helper, CoreDefinitions.EVENTS.serverStore(), StoryEvent.CODEC, Map.of(key("bad_start"),
                "{ \"trigger\": { \"type\": \"custom\", \"id\": \"gametest:x\" }, \"actions\": { \"type\": \"start_dialogue\", \"dialogue\": \"gametest:nope\" } }"), () -> {
            List<ValidationIssue> issues = ValidationService.validate().issues();
            List<String> errors = messages(issues, broken, true);
            for (String expected : List.of("Start node 'missing'", "unknown speaker 'stranger'", "unknown node 'nowhere'",
                    "unknown dialogue gametest:no_such_dialogue", "has no options")) {
                helper.assertTrue(errors.stream().anyMatch(message -> message.contains(expected)), "expected an error containing '" + expected + "', got " + errors);
            }
            List<String> warnings = messages(issues, broken, false);
            helper.assertTrue(warnings.stream().anyMatch(message -> message.contains("loop")), "silent loop warning, got " + warnings);
            helper.assertTrue(warnings.stream().anyMatch(message -> message.contains("never reached")), "unreachable warning, got " + warnings);
            helper.assertTrue(messages(issues, key("bad_start"), true).stream().anyMatch(message -> message.contains("Unknown dialogue gametest:nope")),
                    "start_dialogue with an unknown dialogue in a story event");
        }));
        helper.succeed();
    }

    /**
     * What repeats in multiplayer is told about: a story NPC spawned without {@code unique} where it may run for each
     * player or party (not in what runs once, not when {@code unique} is written either way, not for an entity no
     * binding talks through); a story event on a party change that repeats shared actions once per member (not
     * personal ones, not with {@code once: party}).
     */
    @GameTest(template = "empty")
    public static void validatorWarnsAboutWhatRepeatsInMultiplayer(GameTestHelper helper) {
        String spawn = "{ \"type\": \"spawn_entity\", \"entity\": \"minecraft:villager\", \"tag\": \"gt_villager\"%s }";
        String quest = "{ \"title\": \"gametest.q\", \"scope\": \"%s\", \"stages\": [ { \"id\": \"a\" } ], \"on_start\": %s }";
        Map<ResourceLocation, String> quests = Map.of(
                key("lint_personal"), quest.formatted("player", spawn.formatted("")),
                key("lint_party"), quest.formatted("party", spawn.formatted("")),
                key("lint_shared"), quest.formatted("player", spawn.formatted(", \"unique\": true")),
                key("lint_own"), quest.formatted("player", spawn.formatted(", \"unique\": false")),
                key("lint_world"), quest.formatted("world", spawn.formatted("")),
                key("lint_unbound"), quest.formatted("player", "{ \"type\": \"spawn_entity\", \"entity\": \"minecraft:zombie\", \"tag\": \"gt_boss\" }"),
                key("lint_rewards"), "{ \"title\": \"gametest.q\", \"scope\": \"world\", \"stages\": [ { \"id\": \"a\" } ], \"rewards\": " + spawn.formatted("") + " }");
        String partyStage = "{ \"type\": \"quest_stage_changed\", \"quest\": \"gametest:lint_party\" }";
        String shared = "[ { \"type\": \"title\", \"title\": \"gametest.t\" }, { \"type\": \"sound_at\", \"sound\": \"minecraft:block.bell.use\" } ]";
        Map<ResourceLocation, String> events = Map.of(
                key("lint_each_member"), "{ \"trigger\": " + partyStage + ", \"actions\": " + shared + " }",
                key("lint_once_party"), "{ \"trigger\": " + partyStage + ", \"once\": \"party\", \"actions\": " + shared + " }",
                key("lint_personal_only"), "{ \"trigger\": " + partyStage + ", \"actions\": { \"type\": \"title\", \"title\": \"gametest.t\" } }",
                key("lint_scheduled"), "{ \"trigger\": " + partyStage + ", \"actions\": { \"type\": \"schedule\", \"seconds\": 1,"
                        + " \"actions\": { \"type\": \"run_command\", \"command\": \"say hi\" } } }",
                key("lint_party_flag"), "{ \"trigger\": { \"type\": \"flag_changed\", \"key\": \"gametest:lint_party_flag\" },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:lint_count\", \"scope\": \"world\", \"amount\": 1 } }",
                key("lint_player_flag"), "{ \"trigger\": { \"type\": \"flag_changed\", \"key\": \"gametest:lint_player_flag\" },"
                        + " \"actions\": { \"type\": \"add_var\", \"key\": \"gametest:lint_count\", \"scope\": \"world\", \"amount\": 1 } }",
                key("lint_once_world"), "{ \"trigger\": { \"type\": \"custom\", \"id\": \"gametest:x\" }, \"once\": \"world\", \"actions\": " + spawn.formatted("") + " }",
                // A world quest's change reaches every player online: once per party still repeats it, once per world does not.
                key("lint_world_each"), "{ \"trigger\": { \"type\": \"quest_stage_changed\", \"quest\": \"gametest:lint_world\" }, \"once\": \"party\","
                        + " \"actions\": " + shared + " }",
                key("lint_world_once"), "{ \"trigger\": { \"type\": \"quest_stage_changed\", \"quest\": \"gametest:lint_world\" }, \"once\": \"world\","
                        + " \"actions\": " + shared + " }");
        with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(key("lint_villager"),
                "{ \"entity\": { \"tag\": \"gt_villager\" }, \"custom\": true }"),
                () -> with(helper, QuestRegistries.QUESTS.serverStore(), QuestDefinition.CODEC, quests,
                () -> with(helper, CoreDefinitions.FLAGS.serverStore(), FlagDeclaration.CODEC, Map.of(
                        key("lint_party_flag"), "{ \"type\": \"bool\", \"scope\": \"party\" }",
                        key("lint_player_flag"), "{ \"type\": \"bool\" }",
                        key("lint_count"), "{ \"type\": \"int\", \"scope\": \"world\" }"),
                () -> with(helper, CoreDefinitions.EVENTS.serverStore(), StoryEvent.CODEC, events, () -> {
            List<ValidationIssue> issues = ValidationService.validate().issues();
            for (String warned : List.of("lint_personal", "lint_party", "lint_rewards")) {
                helper.assertTrue(messages(issues, key(warned), false).stream().anyMatch(message -> message.contains("'gt_villager'")),
                        warned + ": a copy of the NPC each, got " + messages(issues, key(warned), false));
            }
            for (String quiet : List.of("lint_shared", "lint_own", "lint_world", "lint_unbound", "lint_once_world")) {
                helper.assertTrue(messages(issues, key(quiet), false).stream().noneMatch(message -> message.contains("spawn_entity")),
                        quiet + ": nothing to say, got " + messages(issues, key(quiet), false));
            }
            List<String> eachMember = messages(issues, key("lint_each_member"), false);
            helper.assertTrue(eachMember.stream().anyMatch(message -> message.contains("every party member") && message.contains("sound_at")
                    && !message.contains("title")), "the bell rings once per member, the title is personal: " + eachMember);
            helper.assertTrue(messages(issues, key("lint_scheduled"), false).stream().anyMatch(message -> message.contains("run_command")),
                    "a command inside a schedule");
            helper.assertTrue(messages(issues, key("lint_party_flag"), false).stream().anyMatch(message -> message.contains("add_var gametest:lint_count")),
                    "a world counter on a party flag's change");
            List<String> worldEach = messages(issues, key("lint_world_each"), false);
            helper.assertTrue(worldEach.stream().anyMatch(message -> message.contains("every player online") && message.contains("\"once\": \"world\"")),
                    "a world quest's change, once per party: " + worldEach);
            for (String quiet : List.of("lint_once_party", "lint_personal_only", "lint_player_flag", "lint_world_once")) {
                helper.assertTrue(messages(issues, key(quiet), false).stream().noneMatch(message -> message.contains("Runs for every")),
                        quiet + ": runs once or only for the player, got " + messages(issues, key(quiet), false));
            }
        }))));
        helper.succeed();
    }

    private static List<String> messages(List<ValidationIssue> issues, ResourceLocation entry, boolean errors) {
        return issues.stream().filter(issue -> entry.equals(issue.entry()) && issue.isError() == errors).map(ValidationIssue::message).toList();
    }

    /** Fires a main-hand right-click as the game would; returns whether something consumed it. */
    private static boolean interact(ServerPlayer player, net.minecraft.world.entity.Entity target) {
        return MinecraftForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(player, InteractionHand.MAIN_HAND, target));
    }

    /** The action must fail with a message whose translation key ends with {@code key}. */
    private static void fails(GameTestHelper helper, ThrowingRunnable action, String key, String what) {
        try {
            action.run();
        } catch (StoryException e) {
            String message = e.component().getContents() instanceof TranslatableContents translatable ? translatable.getKey() : e.getMessage();
            helper.assertTrue(message.endsWith(key), what + ": expected " + key + ", got " + message);
            return;
        }
        throw new GameTestAssertException(what + ": expected the action to fail with " + key);
    }

    private static Dialogues.State state(ServerPlayer player) {
        return Dialogues.state(player).orElseThrow(() -> new GameTestAssertException("the player should be in a dialogue"));
    }

    private static void advance(ServerPlayer player) {
        Dialogues.State state = state(player);
        if (!Dialogues.advance(player, state.session(), state.step())) {
            throw new GameTestAssertException("advance was refused at " + state);
        }
    }

    private static void choose(ServerPlayer player, int index) {
        Dialogues.State state = state(player);
        if (!Dialogues.choose(player, state.session(), state.step(), index)) {
            throw new GameTestAssertException("option " + index + " was refused at " + state);
        }
    }

    private static ServerPlayer near(GameTestHelper helper, ServerPlayer player, double x, double y, double z) {
        player.moveTo(helper.absoluteVec(new Vec3(x, y, z)));
        return player;
    }

    private static int world(GameTestHelper helper, String path) {
        return WorldStoryData.get(helper.getLevel().getServer()).container().get(key(path))
                .map(value -> value instanceof StoryValue.Int number ? number.value() : -1).orElse(0);
    }

    /** Installs {@code gametest:talk} and {@code gametest:aside}, runs the body, then restores the loaded dialogues. */
    @GameTest(template = "empty")
    public static void anExclusiveNpcTalksWithOnePlayerAtATime(GameTestHelper helper) {
        Villager npc = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        npc.addTag("gametest_exclusive");
        ServerPlayer first = near(helper, MockPlayers.inLevel(helper), 2, 2, 2);
        ServerPlayer second = near(helper, MockPlayers.inLevel(helper), 2, 2, 1);
        withDialogues(helper, "exclusive", true, () -> with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(
                key("exclusive"), """
                        { "entity": { "type": "minecraft:villager", "tag": "gametest_exclusive" }, "exclusive": true,
                          "busy": { "text": { "literal": "Wait, I am busy." } }, "dialogues": [ { "dialogue": "gametest:talk" } ] }
                        """), () -> {
            NpcBindings.rebuild();
            NpcBindings.talkRequested(first, npc.getId());
            expect(helper, state(first).dialogue(), TALK, "the first player talks");
            helper.assertTrue(NpcBindings.canTalk(second, npc.getId()), "the second sees the talk hint: there is a busy line");
            String busy = dev.dzenthai.storybound.module.dialogue.NpcPhrases.busyCounter(npc, second, key("exclusive"));
            expect(helper, dev.dzenthai.storybound.module.dialogue.NpcPhrases.position(busy), -1, "no busy line said yet");
            NpcBindings.talkRequested(second, npc.getId());
            expect(helper, Dialogues.state(second), Optional.empty(), "the second gets no dialogue (November 9, 2026: a busy NPC starts none)");
            helper.assertTrue(dev.dzenthai.storybound.module.dialogue.NpcPhrases.position(busy) >= 0, "but the busy line, in a bubble");
            expect(helper, state(first).dialogue(), TALK, "the first player's talk goes on");
            Dialogues.interrupt(first, EndReason.STOPPED);
            NpcBindings.talkRequested(second, npc.getId());
            expect(helper, state(second).dialogue(), TALK, "free again: the dialogue");
            Dialogues.interrupt(second, EndReason.STOPPED);
        }));
        withDialogues(helper, "exclusive_silent", true, () -> with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(
                key("exclusive"), """
                        { "entity": { "type": "minecraft:villager", "tag": "gametest_exclusive" }, "exclusive": true,
                          "dialogues": [ { "dialogue": "gametest:talk" } ] }
                        """), () -> {
            NpcBindings.rebuild();
            NpcBindings.talkRequested(first, npc.getId());
            helper.assertFalse(NpcBindings.canTalk(second, npc.getId()), "without a busy line, no talk hint");
            NpcBindings.talkRequested(second, npc.getId());
            expect(helper, Dialogues.state(second), Optional.empty(), "and nothing starts");
            Dialogues.interrupt(first, EndReason.STOPPED);
        }));
        NpcBindings.rebuild();
        helper.getLevel().getServer().getPlayerList().remove(first);
        helper.getLevel().getServer().getPlayerList().remove(second);
        String old = NpcBinding.CODEC.parse(ops(helper), JsonParser.parseString("""
                { "entity": { "tag": "gametest_exclusive" }, "exclusive": true, "busy_dialogue": "gametest:aside" }
                """)).error().map(error -> error.message()).orElse("");
        helper.assertTrue(old.contains("busy_dialogue is gone"), "a file still writing busy_dialogue fails, saying what to write: " + old);
        helper.succeed();
    }

    /**
     * A binding for several entities talks through any of them; one alone is written back as an object, as files had it
     * before lists, and an empty list is no binding at all.
     */
    /**
     * A name belongs to one NPC, names from a list to every entity of a kind. Expected: a warning for display_name on a
     * binding by kind (it names nobody), one for names on a binding by tag (not given); none for each in its place, and
     * a binding giving only names does something; "one" with a tag is not used (the tag decides), and display_name on
     * one picked by the mod is in its place.
     */
    @GameTest(template = "empty")
    public static void namesInTheWrongPlaceAreWarnedOf(GameTestHelper helper) {
        with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(
                key("name_kind"), "{ \"entity\": { \"type\": \"minecraft:villager\" }, \"display_name\": { \"literal\": \"Willy\" } }",
                key("name_list_tag"), "{ \"entity\": { \"tag\": \"gt_guard\" }, \"names\": [ { \"literal\": \"Agna\" } ] }",
                key("name_tag"), "{ \"entity\": { \"tag\": \"gt_miron\" }, \"display_name\": { \"literal\": \"Miron\" } }",
                key("name_list_kind"), "{ \"entity\": { \"type\": \"minecraft:villager\" }, \"names\": [ { \"literal\": \"Agna\" } ] }",
                key("name_one"), "{ \"entity\": { \"type\": \"minecraft:villager\" }, \"one\": true, \"display_name\": { \"literal\": \"Miron\" } }",
                key("name_one_tag"), "{ \"entity\": { \"tag\": \"gt_one\" }, \"one\": true, \"display_name\": { \"literal\": \"Miron\" } }"), () -> {
            List<ValidationIssue> issues = ValidationService.validate().issues();
            helper.assertTrue(messages(issues, key("name_kind"), false).stream().anyMatch(message -> message.contains("display_name names nobody")),
                    "display_name by kind: " + messages(issues, key("name_kind"), false));
            helper.assertTrue(messages(issues, key("name_list_tag"), false).stream().anyMatch(message -> message.contains("names are not given")),
                    "names by tag: " + messages(issues, key("name_list_tag"), false));
            expect(helper, messages(issues, key("name_tag"), false), List.of(), "display_name by tag: nothing to say");
            expect(helper, messages(issues, key("name_list_kind"), false), List.of(), "names by kind: nothing to say, it does something");
            expect(helper, messages(issues, key("name_one"), false), List.of(), "display_name on one picked by the mod: nothing to say");
            helper.assertTrue(messages(issues, key("name_one_tag"), false).stream().anyMatch(message -> message.contains("one is not used")),
                    "one with a tag: " + messages(issues, key("name_one_tag"), false));
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aBindingForSeveralEntitiesTalksThroughEach(GameTestHelper helper) {
        NpcBinding binding = NpcBinding.CODEC.parse(ops(helper), JsonParser.parseString("""
                { "entity": [ { "type": "minecraft:villager", "tag": "elder" }, { "type": "minecraft:cat", "name": "Murka" } ],
                  "dialogues": [ { "dialogue": "%s" } ] }
                """.formatted(TALK))).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        expect(helper, binding.tags(), Set.of("elder"), "the tags the validator knows the NPC by");
        Villager elder = helper.spawn(EntityType.VILLAGER, new BlockPos(1, 2, 1));
        Cat murka = helper.spawn(EntityType.CAT, new BlockPos(2, 2, 1));
        Villager stranger = helper.spawn(EntityType.VILLAGER, new BlockPos(3, 2, 1));
        elder.addTag("elder");
        murka.setCustomName(Component.literal("Murka"));
        helper.assertTrue(binding.matches(elder) && binding.matches(murka), "both entities of the list talk");
        helper.assertFalse(binding.matches(stranger), "a villager without the tag does not");
        String why = binding.mismatch(stranger);
        helper.assertTrue(why.contains("tag elder missing") && !why.contains("type is"), "the cat's selector is left out of a villager's reasons: " + why);
        NpcBinding single = NpcBinding.CODEC.parse(ops(helper), JsonParser.parseString("""
                { "entity": [ { "tag": "elder" } ] }
                """)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        JsonElement written = NpcBinding.CODEC.encodeStart(JsonOps.INSTANCE, single).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
        helper.assertTrue(written.getAsJsonObject().get("entity").isJsonObject(), "one entity is written as an object: " + written);
        helper.assertTrue(NpcBinding.CODEC.parse(ops(helper), JsonParser.parseString("{ \"entity\": [] }")).error().isPresent(), "an empty list is refused");
        elder.discard();
        murka.discard();
        stranger.discard();
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aGoneDialogueIsPassedOverAndMismatchesAreExplained(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        withDialogues(helper, "gone", true, () -> {
            NpcBinding binding = NpcBinding.CODEC.parse(ops(helper), JsonParser.parseString("""
                    { "entity": { "type": "minecraft:villager", "tag": "quest_man", "name": "Quest Man" },
                      "dialogues": [ { "dialogue": "gametest:deleted", "priority": 10 }, { "dialogue": "%s" } ] }
                    """.formatted(TALK))).getOrThrow(false, Codecs.throwing(GameTestAssertException::new));
            expect(helper, binding.pick(StoryContext.of(player)).flatMap(NpcBinding.Entry::dialogue), Optional.of(TALK), "the next entry talks when the first dialogue is gone");
            Villager villager = helper.spawn(EntityType.VILLAGER, new BlockPos(1, 2, 1));
            villager.addTag("npc_4");
            String why = binding.mismatch(villager);
            helper.assertTrue(why.contains("tag quest_man missing (has npc_4)") && why.contains("custom name is none, wanted Quest Man"),
                    "says what the villager lacks: " + why);
            villager.addTag("quest_man");
            villager.setCustomName(Component.literal("Quest Man"));
            expect(helper, binding.mismatch(villager), "", "nothing when it matches");
            villager.discard();
        });
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * A line's voice-over plays until the player moves on: the next line's replaces it, a line without one leaves
     * nothing playing, and closing the dialogue stops it.
     */
    @GameTest(template = "empty")
    public static void aVoiceOverStopsWhenThePlayerMovesOn(GameTestHelper helper) {
        ServerPlayer player = MockPlayers.inLevel(helper);
        ResourceLocation voiced = key("voiced");
        ResourceLocation first = new ResourceLocation("gametest", "voice_first");
        ResourceLocation second = new ResourceLocation("gametest", "voice_second");
        DefinitionStore<DialogueDefinition> store = DialogueRegistries.DIALOGUES.serverStore();
        Map<ResourceLocation, DialogueDefinition> previous = store.all();
        installAll(helper, store, DialogueDefinition.CODEC, Map.of(voiced, "{ \"start\": \"a\", \"participants\": {}, \"nodes\": {"
                + " \"a\": { \"type\": \"line\", \"speaker\": \"player\", \"text\": \"gametest.voice.a\", \"sound\": \"gametest:voice_first\", \"next\": \"b\" },"
                + " \"b\": { \"type\": \"line\", \"speaker\": \"player\", \"text\": \"gametest.voice.b\", \"sound\": \"gametest:voice_second\", \"next\": \"c\" },"
                + " \"c\": { \"type\": \"line\", \"speaker\": \"player\", \"text\": \"gametest.voice.c\" } } }"));
        try {
            Dialogues.start(player, voiced, null);
            helper.assertTrue(Dialogues.voiceOver(player).equals(Optional.of(first)), "the first line's voice-over plays");
            advance(player);
            helper.assertTrue(Dialogues.voiceOver(player).equals(Optional.of(second)), "the next line's replaces it");
            advance(player);
            helper.assertTrue(Dialogues.voiceOver(player).equals(Optional.empty()), "a line without one: nothing plays");
            Dialogues.interrupt(player, EndReason.STOPPED);
            Dialogues.start(player, voiced, null);
            helper.assertTrue(Dialogues.voiceOver(player).equals(Optional.of(first)), "it plays again");
            Dialogues.interrupt(player, EndReason.STOPPED);
            helper.assertTrue(Dialogues.voiceOver(player).equals(Optional.empty()), "closing the dialogue stops it");
        } finally {
            store.replace(previous);
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /**
     * Multi-NPC dialogues resolve extra live participants by NPC binding or entity selector, hold them still,
     * populate addressee/cast camera cues (including group_shot), support dialogues without a bound speaker,
     * and cleanly skip lines of absent entity participants.
     */
    @GameTest(template = "empty")
    public static void multiNpcDialogueResolvesExtraParticipantsAndSkipsAbsent(GameTestHelper helper) {
        Villager elder = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        Villager guard = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        guard.addTag("gametest_multi_guard");
        Villager scout = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 2, 2, 3);
        scout.addTag("gametest_multi_scout");
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 1.5, 2, 2.5);
        helper.runAfterDelay(2, () -> runMultiNpcTest(helper, elder, guard, scout, player));
    }

    private static void runMultiNpcTest(GameTestHelper helper, Villager elder, Villager guard, Villager scout, ServerPlayer player) {
        ResourceLocation guardNpcId = key("multi_guard");
        ResourceLocation trioId = key("multi_trio");
        ResourceLocation entityOnlyId = key("multi_entity_only");
        with(helper, DialogueRegistries.NPC_BINDINGS.serverStore(), NpcBinding.CODEC, Map.of(
                guardNpcId, """
                        { "entity": { "type": "minecraft:villager", "tag": "gametest_multi_guard" } }
                        """
        ), () -> {
            NpcBindings.rebuild();
            with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(
                    trioId, """
                            {
                              "start": "n1",
                              "participants": {
                                "elder": { "type": "bound" },
                                "guard": { "type": "entity", "npc": "%s", "radius": 24 },
                                "scout": { "type": "entity", "entity": { "type": "minecraft:villager", "tag": "gametest_multi_scout" }, "radius": 16 }
                              },
                              "nodes": {
                                "n1": { "type": "line", "speaker": "elder", "to": "guard", "text": { "literal": "Look over here." }, "next": "n2" },
                                "n2": { "type": "line", "speaker": "guard", "to": "elder", "shot": "two_shot", "text": { "literal": "I see it." }, "next": "n3" },
                                "n3": { "type": "line", "speaker": "scout", "shot": "group_shot", "text": { "literal": "All clear!" }, "next": "n4" },
                                "n4": { "type": "line", "speaker": "player", "to": "guard", "text": { "literal": "Lead on." }, "next": "@end" }
                              }
                            }
                            """.formatted(guardNpcId),
                    entityOnlyId, """
                            {
                              "start": "a",
                              "participants": {
                                "guard": { "type": "entity", "npc": "%s" }
                              },
                              "nodes": {
                                "a": { "type": "line", "speaker": "guard", "text": { "literal": "Over here!" }, "next": "@end" }
                              }
                            }
                            """.formatted(guardNpcId)
            ), () -> {
                helper.assertTrue(Dialogues.start(player, trioId, elder), "trio dialogue starts");
                helper.assertTrue(Dialogues.holdsStill(elder), "bound elder is held still");
                helper.assertTrue(Dialogues.holdsStill(guard), "extra guard NPC is held still");
                helper.assertTrue(Dialogues.holdsStill(scout), "extra scout entity is held still");
                helper.assertTrue(Dialogues.inDialogue(guard), "guard counts as inDialogue");
                CameraCue cue1 = state(player).camera();
                helper.assertTrue(cue1.enabled(), "camera enabled on n1");
                expect(helper, cue1.partner(), elder.getId(), "n1 frames elder");
                expect(helper, cue1.listener(), guard.getId(), "n1 addresses guard");
                helper.assertTrue(cue1.cast().containsAll(List.of(player.getId(), elder.getId(), guard.getId(), scout.getId())),
                        "cast contains all 4 live speakers: " + cue1.cast());

                advance(player);
                CameraCue cue2 = state(player).camera();
                expect(helper, state(player).node(), "n2", "moved to guard's line");
                expect(helper, cue2.partner(), guard.getId(), "n2 focuses guard");
                expect(helper, cue2.listener(), elder.getId(), "n2 addresses elder");
                expect(helper, cue2.shot(), CameraCue.Shot.TWO_SHOT, "n2 uses two_shot");

                advance(player);
                CameraCue cue3 = state(player).camera();
                expect(helper, state(player).node(), "n3", "moved to scout's line");
                expect(helper, cue3.partner(), scout.getId(), "n3 focuses scout");
                expect(helper, cue3.listener(), player.getId(), "n3 defaults listener to player");
                expect(helper, cue3.shot(), CameraCue.Shot.GROUP_SHOT, "n3 uses group_shot");
                expect(helper, cue3.cast().size(), 4, "group_shot has all 4 cast members");

                advance(player);
                CameraCue cue4 = state(player).camera();
                expect(helper, state(player).node(), "n4", "moved to player's line");
                expect(helper, cue4.partner(), guard.getId(), "player addressing guard frames guard as partner");
                expect(helper, cue4.listener(), guard.getId(), "player addressing guard sets listener to guard");

                advance(player);
                expect(helper, Dialogues.state(player), Optional.empty(), "dialogue ended cleanly");
                helper.assertFalse(Dialogues.inDialogue(guard), "guard released after dialogue end");

                // Remove the scout and replay: scout's line n3 must be skipped cleanly without aborting.
                scout.discard();
                helper.assertTrue(Dialogues.start(player, trioId, elder), "trio dialogue restarts without scout");
                advance(player); // n1 -> n2
                expect(helper, state(player).node(), "n2", "guard still speaks");
                advance(player); // n2 -> skips absent scout's n3 -> n4
                expect(helper, state(player).node(), "n4", "absent scout's line was skipped directly to n4");
                Dialogues.interrupt(player, EndReason.STOPPED);

                // Entity-only dialogue (no bound speaker) still starts and enables camera on the resolved NPC.
                helper.assertTrue(Dialogues.start(player, entityOnlyId, null), "entity-only dialogue starts with null bound");
                CameraCue entityCue = state(player).camera();
                helper.assertTrue(entityCue.enabled(), "camera enabled for entity-only dialogue");
                expect(helper, entityCue.partner(), guard.getId(), "camera frames resolved entity participant");
                Dialogues.interrupt(player, EndReason.STOPPED);
            });
        });
        NpcBindings.rebuild();
        elder.discard();
        guard.discard();
        remove(helper, player);
        helper.succeed();
    }

    /**
     * A villager another player is talking with is not taken as an extra participant: its lines are skipped, nobody
     * is told to look at it, and it keeps looking at the player it talks with.
     */
    @GameTest(template = "empty")
    public static void multiNpcSkipsAnNpcInAnotherPlayersTalk(GameTestHelper helper) {
        Villager elder = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        Villager guard = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        guard.addTag("gametest_busy_guard");
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 1.5, 2, 2.5);
        ServerPlayer other = near(helper, MockPlayers.inLevel(helper), 3.5, 2, 2.5);
        ResourceLocation soloId = key("busy_solo");
        ResourceLocation trioId = key("busy_trio");
        with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(
                soloId, """
                        { "start": "a", "nodes": { "a": { "type": "line", "speaker": "npc", "text": { "literal": "Busy." } } } }
                        """,
                trioId, """
                        {
                          "start": "n1",
                          "participants": {
                            "elder": { "type": "bound" },
                            "guard": { "type": "entity", "entity": { "type": "minecraft:villager", "tag": "gametest_busy_guard" } }
                          },
                          "nodes": {
                            "n1": { "type": "line", "speaker": "elder", "to": "guard", "text": { "literal": "Guard?" }, "next": "n2" },
                            "n2": { "type": "line", "speaker": "guard", "text": { "literal": "Here." }, "next": "n3" },
                            "n3": { "type": "line", "speaker": "elder", "text": { "literal": "Gone." } }
                          }
                        }
                        """
        ), () -> {
            helper.assertTrue(Dialogues.start(other, soloId, guard), "the other player talks with the guard");
            helper.assertTrue(Dialogues.start(player, trioId, elder), "the council starts");
            CameraCue cue = state(player).camera();
            expect(helper, cue.listener(), player.getId(), "the guard is busy: the elder speaks to the player");
            helper.assertFalse(cue.cast().contains(guard.getId()), "the busy guard is not in the cast: " + cue.cast());
            advance(player);
            expect(helper, state(player).node(), "n3", "the busy guard's line is skipped");
            Dialogues.interrupt(player, EndReason.STOPPED);
            expect(helper, state(other).node(), "a", "the other player's talk goes on");
            Dialogues.interrupt(other, EndReason.STOPPED);
        });
        elder.discard();
        guard.discard();
        remove(helper, player);
        remove(helper, other);
        helper.succeed();
    }

    /**
     * A jump into another dialogue keeps only the participants it names the same way: the same id with another
     * selector finds its own entity, and one the new dialogue does not name is let go.
     */
    @GameTest(template = "empty")
    public static void multiNpcJumpRefindsParticipants(GameTestHelper helper) {
        Villager first = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 1, 2, 1);
        first.addTag("gametest_jump_first");
        Villager second = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 3, 2, 1);
        second.addTag("gametest_jump_second");
        Villager extra = helper.spawnWithNoFreeWill(EntityType.VILLAGER, 2, 2, 3);
        extra.addTag("gametest_jump_extra");
        ServerPlayer player = near(helper, MockPlayers.inLevel(helper), 1.5, 2, 2.5);
        ResourceLocation fromId = key("jump_from");
        ResourceLocation toId = key("jump_to");
        with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(
                fromId, """
                        {
                          "start": "a",
                          "participants": {
                            "x": { "type": "entity", "entity": { "type": "minecraft:villager", "tag": "gametest_jump_first" } },
                            "y": { "type": "entity", "entity": { "type": "minecraft:villager", "tag": "gametest_jump_extra" } }
                          },
                          "nodes": {
                            "a": { "type": "line", "speaker": "x", "text": { "literal": "First." }, "next": "go" },
                            "go": { "type": "jump", "dialogue": "%s" }
                          }
                        }
                        """.formatted(toId),
                toId, """
                        {
                          "start": "b",
                          "participants": {
                            "x": { "type": "entity", "entity": { "type": "minecraft:villager", "tag": "gametest_jump_second" } }
                          },
                          "nodes": { "b": { "type": "line", "speaker": "x", "text": { "literal": "Second." } } }
                        }
                        """
        ), () -> {
            helper.assertTrue(Dialogues.start(player, fromId, null), "the first dialogue starts");
            expect(helper, state(player).camera().partner(), first.getId(), "x is the first villager");
            helper.assertTrue(Dialogues.holdsStill(extra), "y is in the talk");
            advance(player);
            expect(helper, state(player).dialogue(), toId, "jumped");
            expect(helper, state(player).camera().partner(), second.getId(), "x is found again by the new selector");
            helper.assertFalse(Dialogues.inDialogue(first), "the first villager is let go");
            helper.assertFalse(Dialogues.inDialogue(extra), "y, not named by the new dialogue, is let go");
            Dialogues.interrupt(player, EndReason.STOPPED);
        });
        first.discard();
        second.discard();
        extra.discard();
        remove(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void multiNpcValidationCatchesBadParticipantsAndAddressees(GameTestHelper helper) {
        helper.assertTrue(DialogueDefinition.CODEC.parse(ops(helper), JsonParser.parseString("""
                { "start": "a", "participants": { "x": { "type": "entity" } },
                  "nodes": { "a": { "type": "line", "speaker": "x", "text": { "literal": "hi" } } } }
                """)).error().isPresent(), "entity participant without npc or entity fails codec");
        helper.assertTrue(DialogueDefinition.CODEC.parse(ops(helper), JsonParser.parseString("""
                { "start": "a", "participants": { "x": { "type": "entity", "npc": "gametest:a", "entity": { "tag": "t" } } },
                  "nodes": { "a": { "type": "line", "speaker": "x", "text": { "literal": "hi" } } } }
                """)).error().isPresent(), "entity participant with both npc and entity fails codec");

        ResourceLocation badId = key("multi_bad");
        with(helper, DialogueRegistries.DIALOGUES.serverStore(), DialogueDefinition.CODEC, Map.of(
                badId, """
                        {
                          "start": "a",
                          "participants": {
                            "ghost": { "type": "entity", "npc": "gametest:no_such_npc" }
                          },
                          "nodes": {
                            "a": { "type": "line", "speaker": "ghost", "to": "nobody", "text": { "literal": "x" }, "next": "b" },
                            "b": { "type": "line", "speaker": "ghost", "to": "ghost", "text": { "literal": "y" } }
                          }
                        }
                        """
        ), () -> {
            List<ValidationIssue> issues = ValidationService.validate().issues();
            List<String> errors = messages(issues, badId, true);
            List<String> warnings = messages(issues, badId, false);
            helper.assertTrue(errors.stream().anyMatch(m -> m.contains("unknown NPC")), "unknown participant npc error: " + errors);
            helper.assertTrue(errors.stream().anyMatch(m -> m.contains("unknown participant 'nobody'")), "unknown addressee error: " + errors);
            helper.assertTrue(warnings.stream().anyMatch(m -> m.contains("addresses itself")), "self-addressing warning: " + warnings);
        });

        List<dev.dzenthai.storybound.core.story.StoryLinks.Edge> edges = dev.dzenthai.storybound.core.story.StoryLinks.collect(
                new dev.dzenthai.storybound.core.story.StoryLinks.Source() {
                    @Override
                    public Map<ResourceLocation, String> byType(ResourceLocation type) {
                        return type.equals(dev.dzenthai.storybound.core.story.StoryLinks.DIALOGUE)
                                ? Map.of(badId, """
                                        { "start": "a",
                                          "participants": { "guard": { "type": "entity", "npc": "gametest:guard_npc" } },
                                          "nodes": { "a": { "type": "line", "speaker": "guard", "text": { "literal": "hi" } } } }
                                        """)
                                : Map.of();
                    }

                    @Override
                    public @Nullable dev.dzenthai.storybound.core.story.StoryLinks.ScriptFile scriptFile(String path) {
                        return null;
                    }
                });
        helper.assertTrue(edges.stream().anyMatch(edge ->
                        edge.from().equals(new dev.dzenthai.storybound.core.story.StoryLinks.NodeKey(dev.dzenthai.storybound.core.story.StoryLinks.DIALOGUE, badId))
                        && edge.to().equals(new dev.dzenthai.storybound.core.story.StoryLinks.NodeKey(dev.dzenthai.storybound.core.story.StoryLinks.NPC, key("guard_npc")))
                        && edge.label().equals("participant")),
                "StoryLinks emits dialogue -> npc participant edge: " + edges);
        helper.succeed();
    }

    private static void withDialogues(GameTestHelper helper, String prefix, boolean closable, Runnable body) {
        Map<ResourceLocation, DialogueDefinition> previous = install(helper, prefix, closable);
        try {
            body.run();
        } finally {
            DialogueRegistries.DIALOGUES.serverStore().replace(previous);
        }
    }

    private static Map<ResourceLocation, DialogueDefinition> install(GameTestHelper helper, String prefix, boolean closable) {
        DefinitionStore<DialogueDefinition> store = DialogueRegistries.DIALOGUES.serverStore();
        Map<ResourceLocation, DialogueDefinition> previous = store.all();
        installAll(helper, store, DialogueDefinition.CODEC, Map.of(TALK, TALK_JSON.formatted(prefix, closable), ASIDE, ASIDE_JSON));
        return previous;
    }

    private static <T> void with(GameTestHelper helper, DefinitionStore<T> store, Codec<T> codec, Map<ResourceLocation, String> definitions, Runnable body) {
        Map<ResourceLocation, T> previous = store.all();
        installAll(helper, store, codec, definitions);
        try {
            body.run();
        } finally {
            store.replace(previous);
        }
    }

    /** Apart on the ground, not counting a fall: a respawned NPC may drop from where it was to the floor. */
    private static double horizontally(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private static String describe(@Nullable net.minecraft.world.entity.Entity entity) {
        if (entity == null) {
            return "gone";
        }
        String health = entity instanceof net.minecraft.world.entity.LivingEntity living ? living.getHealth() + "/" + living.getMaxHealth() : "-";
        return entity + " alive=" + entity.isAlive() + " health=" + health + " tags=" + entity.getTags() + " name=" + entity.getCustomName();
    }

    private static <T> void installAll(GameTestHelper helper, DefinitionStore<T> store, Codec<T> codec, Map<ResourceLocation, String> definitions) {
        Map<ResourceLocation, T> installed = new LinkedHashMap<>(store.all());
        definitions.forEach((id, json) -> installed.put(id, codec.parse(ops(helper), JsonParser.parseString(json)).getOrThrow(false, Codecs.throwing(GameTestAssertException::new))));
        store.replace(installed);
    }

    private static RegistryOps<JsonElement> ops(GameTestHelper helper) {
        return RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
    }

    private static ResourceLocation key(String path) {
        return new ResourceLocation("gametest", path);
    }

    private static void ok(ThrowingRunnable action) {
        try {
            action.run();
        } catch (StoryException e) {
            throw new GameTestAssertException(e.getMessage());
        }
    }

    private static void expect(GameTestHelper helper, Object actual, Object expected, String what) {
        helper.assertTrue(Objects.equals(actual, expected), what + ": expected " + expected + ", got " + actual);
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        Dialogues.interrupt(player, EndReason.STOPPED);
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws StoryException;
    }
}
