package dev.dzenthai.storybound.module.dialogue;

import dev.dzenthai.storybound.config.StoryboundConfig;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.event.DialogueEvent.EndReason;
import dev.dzenthai.storybound.core.logic.LogicOwners;
import dev.dzenthai.storybound.core.logic.References;
import dev.dzenthai.storybound.core.logic.trigger.ObservationTracker;
import dev.dzenthai.storybound.core.state.StoryMigrations;
import dev.dzenthai.storybound.module.dialogue.DialogueDefinition.Node;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import dev.dzenthai.storybound.platform.Lists;

public final class DialogueEvents {
    private DialogueEvents() {}

    public static void register(IEventBus gameBus) {
        gameBus.addListener(EventPriority.HIGH, DialogueEvents::onTagsUpdated);
        gameBus.addListener(DialogueEvents::onServerTick);
        gameBus.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.START) {
                NpcReactions.beforeTick();
            }
        });
        gameBus.addListener(DialogueEvents::onLoggedIn);
        gameBus.addListener(DialogueEvents::onLoggedOut);
        gameBus.addListener(DialogueEvents::onDeath);
        gameBus.addListener(EventPriority.LOWEST, DialogueEvents::onDamage);
        gameBus.addListener(DialogueEvents::onBoundInteract);
        // LOWEST: a story event may have started the dialogue from this very click.
        gameBus.addListener(EventPriority.LOWEST, DialogueEvents::onEntityInteract);
        gameBus.addListener(DialogueEvents::onServerStopped);
        gameBus.addListener(NpcReactions::onIncomingDamage);
        NpcReputation.register(gameBus);
        gameBus.addListener(NpcReactions::onChangeTarget);
        gameBus.addListener(NpcReactions::onLeave);
        gameBus.addListener(NpcNames::converted);
        NpcRespawns.register(gameBus);
        NpcParts.register(gameBus);
        NpcMovement.register(gameBus);
        // "Once" marks: per dialogue option (node and option follow the id), per NPC binding.
        StoryMigrations.registerKeyPrefix(Dialogues.ONCE_PREFIX, StoryMigrations.Kind.DIALOGUES, 2);
        StoryMigrations.registerKeyPrefix(NpcBindings.ONCE_PREFIX, StoryMigrations.Kind.NPC_BINDINGS, 0);
        LogicOwners.register(DialogueRegistries.DIALOGUES, DialogueEvents::collectReferences);
        LogicOwners.register(DialogueRegistries.NPC_BINDINGS, (binding, references) -> {
            binding.entities().forEach(selector -> references.place(selector.place()));
            binding.dialogues().forEach(entry -> {
                entry.dialogue().ifPresent(references::dialogue);
                entry.conditions().collectReferences(references);
            });
            binding.whenAttacked().flatMap(NpcBinding.WhenAttacked::dialogue).ifPresent(references::dialogue);
            binding.chatter().ifPresent(chatter -> {
                chatter.conditions().collectReferences(references);
                chatter.variants().forEach(variant -> variant.conditions().collectReferences(references));
            });
            binding.follow().ifPresent(follow -> follow.conditions().collectReferences(references));
        });
        ValidationService.registerValidator(DialogueEvents::validate);
        // A dialogue that holds the screen freezes the player's look on whatever was in front of them.
        ObservationTracker.blindWhile(Dialogues::holdsTheScreen);
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            NpcBindings.rebuild();
        }
    }

    private static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Dialogues.recoverOpen(player);
            NpcBindings.loggedIn(player);
        }
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Dialogues.tick(event.getServer());
        NpcBindings.tick(event.getServer());
        NpcReactions.tick(event.getServer());
        NpcChatter.tick(event.getServer());
        NpcNames.tick(event.getServer());
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Dialogues.interrupt(player, EndReason.LOGGED_OUT);
            Dialogues.dropQueue(player);
            NpcBindings.forget(player);
        }
    }

    private static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Dialogues.interrupt(player, EndReason.DIED);
            Dialogues.dropQueue(player);
        }
    }

    private static void onDamage(LivingDamageEvent event) {
        if (event.getAmount() > 0 && event.getEntity().level() instanceof ServerLevel level) {
            // First, so a dialogue a fight pauses is paused rather than interrupted below.
            Dialogues.hit(event.getEntity(), event.getSource().getEntity(), level.getServer().getTickCount());
        }
        // Only a dialogue that holds the screen: subtitles (a monologue in a fight) let the player fight on.
        if (event.getEntity() instanceof ServerPlayer player && event.getAmount() > 0 && StoryboundConfig.COMMON.dialogueInterruptOnDamage.get()
                && Dialogues.holdsTheScreen(player)) {
            // Not the one a fight paused: that one waits for the fight to end.
            Dialogues.interruptShown(player, EndReason.DAMAGED);
        }
    }

    // Talking is on its own key, so right-click keeps trading and mods' own screens; a server may also allow right-click.
    private static void onBoundInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player) {
            if (NpcBindings.rightClick(player, event.getTarget())) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
        }
    }

    // Right-clicking the NPC you talk to must not also open its trades.
    private static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer player && Dialogues.isTalkingTo(player, event.getTarget())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        Dialogues.reset();
        NpcBindings.reset();
        NpcReactions.reset();
        NpcChatter.reset();
        NpcPhrases.reset();
    }

    /** Walks the conditions and actions of every node, option and {@code on_abort}. */
    public static void collectReferences(DialogueDefinition dialogue, References references) {
        dialogue.participants().values().forEach(participant -> participant.entity().ifPresent(selector -> references.place(selector.place())));
        dialogue.onAbort().forEach(action -> action.collectReferences(references));
        for (Node node : dialogue.nodes().values()) {
            if (node instanceof DialogueDefinition.Choice choice) {
                choice.options().forEach(option -> {
                    option.conditions().collectReferences(references);
                    option.actions().forEach(action -> action.collectReferences(references));
                });
            } else if (node instanceof DialogueDefinition.Branch branch) {
                branch.conditions().collectReferences(references);
            } else if (node instanceof DialogueDefinition.Act act) {
                act.actions().forEach(action -> action.collectReferences(references));
            } else if (node instanceof DialogueDefinition.End end) {
                end.actions().forEach(action -> action.collectReferences(references));
            } else if (node instanceof DialogueDefinition.SceneNode scene) {
                references.scene(scene.scene());
            }
        }
    }

    /**
     * Each dialogue's graph (start node, targets, speakers, jumps and calls into other dialogues,
     * unreachable nodes, loops that never show anything) and references to dialogues everywhere.
     */
    private static void validate(Consumer<ValidationIssue> sink) {
        DefinitionType<DialogueDefinition> type = DialogueRegistries.DIALOGUES;
        type.serverStore().all().forEach((id, dialogue) -> {
            Consumer<String> error = message -> sink.accept(ValidationIssue.error(type.id(), id, message));
            Map<String, Node> nodes = dialogue.nodes();
            if (!nodes.containsKey(dialogue.start())) {
                error.accept("Start node '" + dialogue.start() + "' does not exist");
            }
            long bound = dialogue.participants().values().stream().filter(p -> p.kind() == DialogueDefinition.Participant.Kind.BOUND).count();
            if (bound > 1) {
                error.accept("Only one participant can be 'bound' (the entity the dialogue was started with)");
            }
            if (dialogue.participants().containsKey(DialogueDefinition.PLAYER)) {
                error.accept("'player' is reserved for the player and cannot be a participant id");
            }
            dialogue.participants().forEach((participantId, participant) -> {
                if (participant.kind() == DialogueDefinition.Participant.Kind.ENTITY && participant.npc().isPresent()
                        && !DialogueRegistries.NPC_BINDINGS.serverStore().contains(participant.npc().get())) {
                    error.accept("Participant '" + participantId + "' names unknown NPC " + participant.npc().get());
                }
            });
            DialogueDefinition.Combat combat = dialogue.combat();
            combat.resume().ifPresent(resume -> {
                if (!nodes.containsKey(resume)) {
                    error.accept("combat.resume leads to unknown node '" + resume + "'");
                }
            });
            Consumer<String> warning = message -> sink.accept(ValidationIssue.warning(type.id(), id, message));
            if (combat.mode() != DialogueDefinition.Combat.Mode.CONTINUE && dialogue.presentation() == DialogueDefinition.Presentation.SCREEN) {
                warning.accept("combat." + combat.mode().getSerializedName() + " does nothing on the dialogue screen (a hit interrupts it); it is for hud and bubble");
            }
            boolean ownResume = nodes.values().stream().anyMatch(node -> node instanceof DialogueDefinition.Line line && line.resume().isPresent());
            if (combat.mode() != DialogueDefinition.Combat.Mode.PAUSE && (combat.resume().isPresent() || ownResume)) {
                warning.accept("A resume plays only after a pause: set combat.mode to pause");
            }
            nodes.forEach((nodeId, node) -> {
                node.targets(target -> {
                    if (!DialogueDefinition.isSentinel(target) && !nodes.containsKey(target)) {
                        error.accept("Node '" + nodeId + "' leads to unknown node '" + target + "'");
                    }
                });
                if (node instanceof DialogueDefinition.Line line) {
                    if (!line.speaker().equals(DialogueDefinition.PLAYER) && !dialogue.participants().containsKey(line.speaker())) {
                        error.accept("Node '" + nodeId + "' has unknown speaker '" + line.speaker() + "'");
                    }
                    line.to().ifPresent(addressee -> {
                        if (!addressee.equals(DialogueDefinition.PLAYER) && !dialogue.participants().containsKey(addressee)) {
                            error.accept("Node '" + nodeId + "' addresses unknown participant '" + addressee + "'");
                        } else if (addressee.equals(line.speaker())) {
                            warning.accept("Node '" + nodeId + "' addresses itself ('" + addressee + "')");
                        }
                    });
                } else if (node instanceof DialogueDefinition.Choice choice) {
                    if (choice.options().isEmpty()) {
                        error.accept("Choice '" + nodeId + "' has no options");
                    }
                    Set<String> optionIds = new HashSet<>();
                    for (int i = 0; i < choice.options().size(); i++) {
                        if (!optionIds.add(choice.optionId(i))) {
                            error.accept("Choice '" + nodeId + "' has duplicate option id '" + choice.optionId(i) + "'");
                        }
                    }
                } else if (node instanceof DialogueDefinition.Jump jump) {
                    jump.dialogue().ifPresent(other -> checkEntry(other, jump.node().orElse(null), nodeId, error));
                } else if (node instanceof DialogueDefinition.Call call) {
                    checkEntry(call.dialogue(), call.node().orElse(null), nodeId, error);
                }
            });
            for (String unreachable : unreachable(dialogue)) {
                sink.accept(ValidationIssue.warning(type.id(), id, "Node '" + unreachable + "' is never reached"));
            }
            List<String> loop = silentLoop(nodes);
            if (!loop.isEmpty()) {
                sink.accept(ValidationIssue.warning(type.id(), id, "Nodes " + loop + " can loop without showing anything; the server stops such a dialogue"));
            }
        });
        DialogueRegistries.PHRASES.serverStore().all().forEach((id, phrases) -> {
            if (phrases.lines().isEmpty()) {
                sink.accept(ValidationIssue.warning(DialogueRegistries.PHRASES.id(), id, "No lines: the NPC says nothing"));
            }
        });
        DialogueRegistries.NPC_BINDINGS.serverStore().all().forEach((id, binding) -> {
            // An NPC that only chatters, reacts to hits, is invulnerable or named does something too; so does one
            // writing custom, invulnerable or respawn either way, over the bindings below it; one that only sets how it
            // walks.
            if (binding.dialogues().isEmpty() && binding.custom().isEmpty() && binding.chatter().isEmpty() && binding.whenAttacked().isEmpty()
                    && binding.invulnerable().isEmpty() && binding.respawn().isEmpty() && binding.displayName().isEmpty() && binding.names().isEmpty()
                    && binding.movement().isEmpty() && binding.follow().isEmpty() && binding.voice().isEmpty()) {
                sink.accept(ValidationIssue.warning(DialogueRegistries.NPC_BINDINGS.id(), id, "Binds no dialogue and sets nothing else; it does nothing"));
            }
            Consumer<String> bindingError = message -> sink.accept(ValidationIssue.error(DialogueRegistries.NPC_BINDINGS.id(), id, message));
            Consumer<String> bindingWarning = message -> sink.accept(ValidationIssue.warning(DialogueRegistries.NPC_BINDINGS.id(), id, message));
            if (binding.showName().orElse(true) && binding.displayName().isPresent() && NpcNames.byName(binding)) {
                bindingWarning.accept("display_name is not shown over its head: the NPC is known by the name it carries (entity name), which it keeps");
            }
            // A name belongs to one NPC, names from a list to every entity of a kind.
            if (binding.displayName().isPresent() && !binding.byHand() && !binding.isOne()) {
                bindingWarning.accept("display_name names nobody: the NPC is every entity of its kind, and one name would name them all alike;"
                        + " give them names (a list), or make it one NPC (\"one\": true, or a tag)");
            }
            if (!binding.names().isEmpty() && (binding.byHand() || binding.isOne())) {
                bindingWarning.accept("names are not given: they are for every entity of a kind (an NPC without a tag); this NPC is one, named by its display_name");
            }
            if (binding.one() && binding.byHand()) {
                bindingWarning.accept("one is not used: the tag already makes it one NPC, the entities carrying it");
            }
            if (binding.share().isPresent() && (binding.byHand() || binding.one())) {
                bindingWarning.accept("share is not used: it is for every entity of a kind, all such (an NPC without a tag, not one)");
            }
            binding.dialogues().forEach(entry -> entry.phrases().flatMap(PhrasesRef::node)
                    .filter(phrases -> !DialogueRegistries.PHRASES.serverStore().contains(phrases))
                    .ifPresent(phrases -> bindingError.accept("dialogues: unknown phrases " + phrases)));
            binding.busy().flatMap(PhrasesRef::node).filter(phrases -> !DialogueRegistries.PHRASES.serverStore().contains(phrases))
                    .ifPresent(phrases -> bindingError.accept("busy: unknown phrases " + phrases));
            binding.chatter().ifPresent(chatter -> {
                chatter.allPhrases().forEach(said -> said.node().filter(phrases -> !DialogueRegistries.PHRASES.serverStore().contains(phrases))
                        .ifPresent(phrases -> bindingError.accept("chatter: unknown phrases " + phrases)));
                if (chatter.minInterval() > chatter.maxInterval()) {
                    bindingWarning.accept("chatter: min_interval is over max_interval; it waits min_interval each time");
                }
            });
            binding.movement().filter(movement -> movement.mode() != NpcBinding.Movement.Mode.HOME
                            && movement.homeRadius() != NpcBinding.Movement.DEFAULT_RADIUS)
                    .ifPresent(movement -> bindingWarning.accept("home_radius counts only for movement home; it does nothing with "
                            + movement.mode().getSerializedName()));
            binding.follow().filter(follow -> follow.teleportDistance() > 0f && follow.teleportDistance() <= follow.distance())
                    .ifPresent(follow -> bindingWarning.accept("follow: teleport_distance (" + follow.teleportDistance()
                            + ") must be larger than distance (" + follow.distance() + "); 0 disables teleporting"));
            binding.whenAttacked().ifPresent(rules -> {
                rules.phrases().flatMap(PhrasesRef::node).filter(phrases -> !DialogueRegistries.PHRASES.serverStore().contains(phrases))
                        .ifPresent(phrases -> bindingError.accept("when_attacked: unknown phrases " + phrases));
                rules.warning().flatMap(PhrasesRef::node).filter(phrases -> !DialogueRegistries.PHRASES.serverStore().contains(phrases))
                        .ifPresent(phrases -> bindingError.accept("when_attacked: unknown warning phrases " + phrases));
                if (rules.reaction() != NpcBinding.WhenAttacked.Reaction.FIGHT && (rules.patience() > 0 || rules.warning().isPresent())) {
                    bindingWarning.accept("when_attacked: patience and warning count only for fight; they do nothing with " + rules.reaction().getSerializedName());
                }
                if (rules.reaction() == NpcBinding.WhenAttacked.Reaction.FIGHT) {
                    // A kind with no attack damage (a villager, a cow) has nothing to fight with.
                    binding.entities().forEach(selector -> selector.type().ifPresent(types -> types.forEach(holder -> {
                        EntityType<?> kind = holder.value();
                        // A kind with attributes is a living one.
                        @SuppressWarnings("unchecked")
                        EntityType<? extends LivingEntity> living = (EntityType<? extends LivingEntity>) kind;
                        if (!DefaultAttributes.hasSupplier(kind) || !DefaultAttributes.getSupplier(living).hasAttribute(Attributes.ATTACK_DAMAGE)) {
                            sink.accept(ValidationIssue.warning(DialogueRegistries.NPC_BINDINGS.id(), id, "when_attacked: fight, but "
                                    + BuiltInRegistries.ENTITY_TYPE.getKey(kind) + " cannot attack; it does nothing to the player"));
                        }
                    })));
                }
            });
        });
        LogicOwners.walkAll((owner, ownerId) -> new References() {
            @Override
            public void dialogue(ResourceLocation dialogue) {
                if (!type.serverStore().contains(dialogue)) {
                    sink.accept(ValidationIssue.error(owner.id(), ownerId, "Unknown dialogue " + dialogue));
                }
            }
        });
        Set<String> boundTags = new HashSet<>();
        DialogueRegistries.NPC_BINDINGS.serverStore().all().values().forEach(binding -> boundTags.addAll(binding.tags()));
        LogicOwners.walkAll((owner, ownerId) -> new NpcCopies(owner, ownerId, boundTags, false, new HashSet<>(), sink));
    }

    /**
     * Warns about a spawn of an NPC that a binding talks through (by its tag), written without {@code unique}, where it
     * may run more than once (for each player or party that gets there): each would get a copy of their own (three
     * players, three elders). An explicit {@code unique} says which was meant.
     */
    private record NpcCopies(DefinitionType<?> owner, ResourceLocation ownerId, Set<String> boundTags, boolean runsOnce, Set<String> reported,
                             Consumer<ValidationIssue> sink) implements References {
        @Override
        public void spawn(List<String> tags, Optional<Boolean> unique) {
            if (runsOnce || unique.isPresent()) {
                return;
            }
            tags.stream().filter(boundTags::contains).findFirst().filter(reported::add).ifPresent(tag -> sink.accept(ValidationIssue.warning(owner.id(), ownerId,
                    "spawn_entity of the NPC tagged '" + tag + "' (an NPC binding talks through it) may run for each player or party that gets"
                            + " here, and each would get a copy of their own: \"unique\": true for one NPC they all share, \"unique\": false"
                            + " if each is meant to have their own")));
        }

        @Override
        public References once() {
            return new NpcCopies(owner, ownerId, boundTags, true, reported, sink);
        }
    }

    private static void checkEntry(ResourceLocation other, String node, String from, Consumer<String> error) {
        DialogueDefinition target = DialogueRegistries.DIALOGUES.serverStore().getOrNull(other);
        if (target == null) {
            error.accept("Node '" + from + "' goes to unknown dialogue " + other);
        } else if (node != null && !target.nodes().containsKey(node)) {
            error.accept("Node '" + from + "' goes to unknown node '" + node + "' of dialogue " + other);
        }
    }

    private static Set<String> unreachable(DialogueDefinition dialogue) {
        Set<String> reached = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        if (dialogue.nodes().containsKey(dialogue.start())) {
            queue.add(dialogue.start());
        }
        // Played after a pause, from any line.
        dialogue.combat().resume().ifPresent(queue::add);
        while (!queue.isEmpty()) {
            String nodeId = queue.poll();
            Node node = dialogue.nodes().get(nodeId);
            if (node == null || !reached.add(nodeId)) {
                continue;
            }
            node.targets(queue::add);
        }
        Set<String> result = new LinkedHashSet<>(dialogue.nodes().keySet());
        result.removeAll(reached);
        return result;
    }

    /**
     * A cycle made only of nodes that show nothing (conditions, actions, random, local jumps) could spin
     * forever; returns one such cycle, or an empty list. Calls are not followed: the called dialogue shows something.
     */
    private static List<String> silentLoop(Map<String, Node> nodes) {
        Map<String, Integer> state = new HashMap<>();
        for (String nodeId : nodes.keySet()) {
            List<String> path = new ArrayList<>();
            if (findLoop(nodeId, nodes, state, path)) {
                return path;
            }
        }
        return List.of();
    }

    // state: 1 = on the current path, 2 = finished without a loop
    private static boolean findLoop(String nodeId, Map<String, Node> nodes, Map<String, Integer> state, List<String> path) {
        Node node = nodes.get(nodeId);
        if (node == null || node.visible() || node instanceof DialogueDefinition.Call || state.getOrDefault(nodeId, 0) == 2) {
            return false;
        }
        if (state.getOrDefault(nodeId, 0) == 1) {
            path.subList(0, path.indexOf(nodeId)).clear();
            return true;
        }
        state.put(nodeId, 1);
        path.add(nodeId);
        List<String> targets = new ArrayList<>();
        node.targets(targets::add);
        for (String target : targets) {
            if (findLoop(target, nodes, state, path)) {
                return true;
            }
        }
        Lists.removeLast(path);
        state.put(nodeId, 2);
        return false;
    }
}
