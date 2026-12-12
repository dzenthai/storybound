package dev.dzenthai.storybound.module.dialogue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.Condition;
import dev.dzenthai.storybound.core.logic.EntitySelector;
import dev.dzenthai.storybound.core.logic.LogicCodecs;
import dev.dzenthai.storybound.core.logic.OnFail;
import dev.dzenthai.storybound.core.logic.condition.LogicConditions;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import dev.dzenthai.storybound.platform.Codecs;
import net.minecraft.util.ExtraCodecs;

/**
 * {@code data/<ns>/storybound/dialogues/<path>.json}: a graph of nodes run by the server. Never sent to
 * clients; they receive one line or one set of options at a time.
 *
 * @param participants who may speak besides {@code player}; by default one {@code npc}, the entity the dialogue was started with
 * @param broadcast    nearby players see the lines as speech bubbles
 * @param onAbort      run when the dialogue is interrupted (walked away, ESC, damage, the NPC died)
 * @param camera       {@code off} keeps the player's own view for the whole dialogue
 * @param combat       what a fight does to it in subtitles or bubbles: nothing, a pause until it is over, or an interruption
 * @param music        a track played while the dialogue runs (see {@code StoryMusic}); over a stage's and a place's
 * @param npcStops     the NPC talked to stands still and faces the player; false lets a companion walk on while talking
 */
public record DialogueDefinition(Map<String, Participant> participants, String start, Map<String, Node> nodes,
                                 Presentation presentation, boolean closable, boolean broadcast, List<Action> onAbort, Camera camera,
                                 Combat combat, boolean npcStops, Optional<ResourceLocation> music) {
    /** Ends the current dialogue; inside a {@code call} it returns to the caller. */
    public static final String END = "@end";
    /** Ends the whole conversation, even inside a {@code call}. */
    public static final String EXIT = "@exit";
    /** The speaker id of the player in the dialogue; always available. */
    public static final String PLAYER = "player";

    private static final Map<String, Participant> DEFAULT_PARTICIPANTS = Map.of("npc", new Participant(Participant.Kind.BOUND, Optional.empty(), Optional.empty()));

    public static final Codec<DialogueDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codecs.optionalFieldOf(Codec.unboundedMap(Codec.STRING, Participant.CODEC), "participants", DEFAULT_PARTICIPANTS).forGetter(DialogueDefinition::participants),
            Codec.STRING.fieldOf("start").forGetter(DialogueDefinition::start),
            Codec.unboundedMap(Codec.STRING, Node.CODEC).fieldOf("nodes").forGetter(DialogueDefinition::nodes),
            Codecs.optionalFieldOf(Presentation.CODEC, "presentation", Presentation.SCREEN).forGetter(DialogueDefinition::presentation),
            Codecs.optionalFieldOf(Codec.BOOL, "closable", true).forGetter(DialogueDefinition::closable),
            Codecs.optionalFieldOf(Codec.BOOL, "broadcast", true).forGetter(DialogueDefinition::broadcast),
            Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "on_abort", List.of()).forGetter(DialogueDefinition::onAbort),
            Codecs.optionalFieldOf(Camera.CODEC, "camera", Camera.AUTO).forGetter(DialogueDefinition::camera),
            Codecs.optionalFieldOf(Combat.CODEC, "combat", Combat.DEFAULT).forGetter(DialogueDefinition::combat),
            Codecs.optionalFieldOf(Codec.BOOL, "npc_stops", true).forGetter(DialogueDefinition::npcStops),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "music").forGetter(DialogueDefinition::music)
    ).apply(instance, DialogueDefinition::new));

    public static boolean isSentinel(String target) {
        return target.equals(END) || target.equals(EXIT);
    }

    /** Whether one of its participants is the entity it is started with ({@code bound}); a monologue has none. */
    public boolean hasBoundSpeaker() {
        return participants.values().stream().anyMatch(participant -> participant.kind() == Participant.Kind.BOUND);
    }

    /** Whether a fight can pause it: only subtitles and bubbles, as a fight interrupts the dialogue screen already. */
    public boolean pausesForFights() {
        return combat.mode() == Combat.Mode.PAUSE && presentation != Presentation.SCREEN;
    }

    /**
     * What a fight does to a dialogue in subtitles or bubbles, as companions' talk in God of War or Red Dead Redemption
     * 2: a story told on the way stops when a fight starts and goes on after it.
     *
     * @param mode        {@code continue}: nothing (callouts in a fight); {@code pause}: what is shown goes away until
     *                    the fight is over, then {@code resume} plays and the line is shown again; {@code stop}: the
     *                    dialogue is interrupted ({@code on_abort} runs)
     * @param resume      a node played before the line comes back ("Where was I..."); its {@code @end} returns to the
     *                    line. A line's own {@code resume} wins
     * @param quiet       seconds without fighting that end a fight
     * @param forgetAfter seconds a pause may last; then the dialogue is interrupted ({@code on_abort} runs)
     */
    public record Combat(Mode mode, Optional<String> resume, float quiet, float forgetAfter) {
        public static final Combat DEFAULT = new Combat(Mode.CONTINUE, Optional.empty(), 5, 120);

        public static final Codec<Combat> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(Mode.CODEC, "mode", Mode.CONTINUE).forGetter(Combat::mode),
                Codecs.optionalFieldOf(Codec.STRING, "resume").forGetter(Combat::resume),
                Codecs.optionalFieldOf(Codec.floatRange(1f, 60f), "quiet", 5f).forGetter(Combat::quiet),
                Codecs.optionalFieldOf(Codec.floatRange(5f, 3600f), "forget_after", 120f).forGetter(Combat::forgetAfter)
        ).apply(instance, Combat::new));

        public enum Mode implements StringRepresentable {
            CONTINUE("continue"),
            PAUSE("pause"),
            STOP("stop");

            public static final Codec<Mode> CODEC = StringRepresentable.fromEnum(Mode::values);

            private final String name;

            Mode(String name) {
                this.name = name;
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    public enum Camera implements StringRepresentable {
        /** Shot-reverse-shot on the dialogue screen, when the server and the player allow it. */
        AUTO("auto"),
        OFF("off");

        public static final Codec<Camera> CODEC = StringRepresentable.fromEnum(Camera::values);

        private final String name;

        Camera(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public enum Presentation implements StringRepresentable {
        /** A blocking screen: portrait, name, text, options. */
        SCREEN("screen"),
        /** Subtitles at the bottom of the screen; the player keeps moving. A choice still opens the screen. */
        HUD("hud"),
        BUBBLE("bubble");

        public static final Codec<Presentation> CODEC = StringRepresentable.fromEnum(Presentation::values);

        private final String name;

        Presentation(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * @param name     overrides the entity's name ({@code bound} / {@code entity}); required in practice for {@code virtual}
     * @param portrait a texture shown instead of an entity ({@code virtual} only)
     * @param npc      for {@code entity}: an NPC binding id whose nearby entity joins the conversation
     * @param entity   for {@code entity}: an entity selector matching the nearby entity joining the conversation
     * @param radius   for {@code entity}: maximum distance from the player in blocks (default {@value #DEFAULT_RADIUS})
     */
    public record Participant(Kind kind, Optional<StoryText> name, Optional<ResourceLocation> portrait,
                              Optional<ResourceLocation> npc, Optional<EntitySelector> entity, Optional<Float> radius) {
        public static final float DEFAULT_RADIUS = 32f;

        public Participant(Kind kind, Optional<StoryText> name, Optional<ResourceLocation> portrait) {
            this(kind, name, portrait, Optional.empty(), Optional.empty(), Optional.empty());
        }

        public float searchRadius() {
            return radius.orElse(DEFAULT_RADIUS);
        }

        public static final Codec<Participant> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Participant>create(instance -> instance.group(
                Kind.CODEC.fieldOf("type").forGetter(Participant::kind),
                Codecs.optionalFieldOf(StoryText.CODEC, "name").forGetter(Participant::name),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "portrait").forGetter(Participant::portrait),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "npc").forGetter(Participant::npc),
                Codecs.optionalFieldOf(EntitySelector.CODEC, "entity").forGetter(Participant::entity),
                Codecs.optionalFieldOf(Codec.floatRange(2f, 64f), "radius").forGetter(Participant::radius)
        ).apply(instance, Participant::new)), participant -> {
            if (participant.kind() == Kind.ENTITY) {
                boolean hasNpc = participant.npc().isPresent();
                boolean hasEntity = participant.entity().isPresent();
                if (hasNpc == hasEntity) {
                    return DataResult.error(() -> "Participant of type 'entity' needs either 'npc' or 'entity'");
                }
            }
            return DataResult.success(participant);
        });

        public enum Kind implements StringRepresentable {
            /** The entity the dialogue was started with (the interacted NPC, the command's speaker). */
            BOUND("bound"),
            /** Another live NPC found nearby in the world by NPC binding id or entity selector. */
            ENTITY("entity"),
            /** No entity: a narrator, a voice, a letter read aloud. */
            VIRTUAL("virtual");

            public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

            private final String name;

            Kind(String name) {
                this.name = name;
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    /** A node of the graph. {@code line} and {@code choice} are shown to the player; the rest run on the server without stopping. */
    public sealed interface Node {
        Codec<Node> CODEC = Kind.CODEC.dispatch("type", Node::kind, kind -> kind.codec().codec());

        Kind kind();

        /** Every target this node may lead to inside its own dialogue: node ids, {@code @end}, {@code @exit}. */
        void targets(Consumer<String> sink);

        default boolean visible() {
            return false;
        }

        enum Kind implements StringRepresentable {
            LINE("line", () -> Line.CODEC),
            CHOICE("choice", () -> Choice.CODEC),
            CONDITION("condition", () -> Branch.CODEC),
            ACTION("action", () -> Act.CODEC),
            RANDOM("random", () -> RandomNode.CODEC),
            JUMP("jump", () -> Jump.CODEC),
            CALL("call", () -> Call.CODEC),
            SCENE("scene", () -> SceneNode.CODEC),
            END("end", () -> End.CODEC);

            public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

            private final String name;
            // Suppliers: the node records implement Node, so reading their codecs here directly could see them uninitialized.
            private final Supplier<MapCodec<? extends Node>> codec;

            Kind(String name, Supplier<MapCodec<? extends Node>> codec) {
                this.name = name;
                this.codec = codec;
            }

            public MapCodec<? extends Node> codec() {
                return codec.get();
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    /**
     * A spoken line. The player moves on with a click; with {@code duration} (seconds) it also moves on by itself.
     *
     * @param speaker {@code player} or a participant id
     * @param to      optional addressee ({@code player} or another participant id) for NPC-to-NPC gaze and camera framing
     * @param sound   played when the line is shown, e.g. a voice clip from a resource pack
     * @param shot    the camera shot for this line; {@code auto} is shot-reverse-shot
     * @param resume  the node played before this line comes back after a fight paused it, instead of the dialogue's
     *                {@code combat.resume}: a story about the war and one about the family go on differently
     * @param fade    a fade of the screen begun as the line shows (see {@link dev.dzenthai.storybound.core.logic.action.ScreenFade})
     * @param lookAt  what the camera looks at instead of the speakers (see {@link LookAt})
     */
    public record Line(String speaker, Optional<String> to, StoryText text, String next, Optional<ResourceLocation> sound, Optional<Float> duration,
                       CameraCue.Shot shot, CameraCue.Transition transition, Optional<String> resume,
                       Optional<dev.dzenthai.storybound.core.logic.action.ScreenFade> fade, Optional<LookAt> lookAt) implements Node {
        public static final MapCodec<Line> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Codec.STRING.fieldOf("speaker").forGetter(Line::speaker),
                Codecs.optionalFieldOf(Codec.STRING, "to").forGetter(Line::to),
                StoryText.CODEC.fieldOf("text").forGetter(Line::text),
                Codecs.optionalFieldOf(Codec.STRING, "next", END).forGetter(Line::next),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "sound").forGetter(Line::sound),
                Codecs.optionalFieldOf(Codec.floatRange(0.1f, 600f), "duration").forGetter(Line::duration),
                Codecs.optionalFieldOf(CameraCue.Shot.CODEC, "shot", CameraCue.Shot.AUTO).forGetter(Line::shot),
                Codecs.optionalFieldOf(CameraCue.Transition.CODEC, "transition", CameraCue.Transition.CUT).forGetter(Line::transition),
                Codecs.optionalFieldOf(Codec.STRING, "resume").forGetter(Line::resume),
                Codecs.optionalFieldOf(dev.dzenthai.storybound.core.logic.action.ScreenFade.CODEC, "fade").forGetter(Line::fade),
                Codecs.optionalFieldOf(LookAt.CODEC, "look_at").forGetter(Line::lookAt)
        ).apply(instance, Line::new));

        @Override
        public Kind kind() {
            return Kind.LINE;
        }

        @Override
        public void targets(Consumer<String> sink) {
            sink.accept(next);
            resume.ifPresent(sink);
        }

        @Override
        public boolean visible() {
            return true;
        }
    }

    /** The player picks one option. With {@code timeout}, waiting too long picks {@code timeout.next}. */
    public record Choice(List<Option> options, Optional<Timeout> timeout) implements Node {
        public static final MapCodec<Choice> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Option.CODEC.listOf().fieldOf("options").forGetter(Choice::options),
                Codecs.optionalFieldOf(Timeout.CODEC, "timeout").forGetter(Choice::timeout)
        ).apply(instance, Choice::new));

        /** An option's id, or its position when it has none. */
        public String optionId(int index) {
            return options.get(index).id().orElse(String.valueOf(index));
        }

        @Override
        public Kind kind() {
            return Kind.CHOICE;
        }

        @Override
        public void targets(Consumer<String> sink) {
            options.forEach(option -> sink.accept(option.next()));
            timeout.ifPresent(value -> sink.accept(value.next()));
        }

        @Override
        public boolean visible() {
            return true;
        }
    }

    /**
     * @param locked     what happens when {@code conditions} fail: {@code hide} the option or {@code show} it greyed out
     * @param lockedText the hint on a greyed-out option
     * @param once       hidden for this player after being chosen once
     * @param actions    run when chosen; if they abort (e.g. a price could not be taken), the choice is shown again
     * @param think      seconds the NPC "thinks" (animated dots) before answering; 0 for none; by default clients derive it from the option's length
     */
    public record Option(Optional<String> id, StoryText text, Condition conditions, Locked locked, Optional<StoryText> lockedText,
                         boolean once, List<Action> actions, String next, Optional<Float> think) {
        public static final Codec<Option> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "id").forGetter(Option::id),
                StoryText.CODEC.fieldOf("text").forGetter(Option::text),
                Codecs.optionalFieldOf(LogicCodecs.CONDITION, "conditions", LogicConditions.ALWAYS).forGetter(Option::conditions),
                Codecs.optionalFieldOf(Locked.CODEC, "locked", Locked.HIDE).forGetter(Option::locked),
                Codecs.optionalFieldOf(StoryText.CODEC, "locked_text").forGetter(Option::lockedText),
                Codecs.optionalFieldOf(Codec.BOOL, "once", false).forGetter(Option::once),
                Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "actions", List.of()).forGetter(Option::actions),
                Codecs.optionalFieldOf(Codec.STRING, "next", END).forGetter(Option::next),
                Codecs.optionalFieldOf(Codec.floatRange(0f, 10f), "think").forGetter(Option::think)
        ).apply(instance, Option::new));

        public enum Locked implements StringRepresentable {
            HIDE("hide"),
            SHOW("show");

            public static final Codec<Locked> CODEC = StringRepresentable.fromEnum(Locked::values);

            private final String name;

            Locked(String name) {
                this.name = name;
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    public record Timeout(float seconds, String next) {
        public static final Codec<Timeout> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.floatRange(1f, 600f).fieldOf("seconds").forGetter(Timeout::seconds),
                Codec.STRING.fieldOf("next").forGetter(Timeout::next)
        ).apply(instance, Timeout::new));
    }

    /** JSON type {@code condition}: branches without showing anything. */
    public record Branch(Condition conditions, String then, String otherwise) implements Node {
        public static final MapCodec<Branch> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                LogicCodecs.CONDITION.fieldOf("conditions").forGetter(Branch::conditions),
                Codec.STRING.fieldOf("then").forGetter(Branch::then),
                Codec.STRING.fieldOf("else").forGetter(Branch::otherwise)
        ).apply(instance, Branch::new));

        @Override
        public Kind kind() {
            return Kind.CONDITION;
        }

        @Override
        public void targets(Consumer<String> sink) {
            sink.accept(then);
            sink.accept(otherwise);
        }
    }

    /** JSON type {@code action}: runs actions, then moves on. An aborted list ends the dialogue as interrupted. */
    public record Act(List<Action> actions, String next, OnFail onFail) implements Node {
        public static final MapCodec<Act> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                LogicCodecs.ACTIONS.fieldOf("actions").forGetter(Act::actions),
                Codecs.optionalFieldOf(Codec.STRING, "next", END).forGetter(Act::next),
                Codecs.optionalFieldOf(OnFail.CODEC, "on_fail", OnFail.ABORT).forGetter(Act::onFail)
        ).apply(instance, Act::new));

        @Override
        public Kind kind() {
            return Kind.ACTION;
        }

        @Override
        public void targets(Consumer<String> sink) {
            sink.accept(next);
        }
    }

    public record RandomNode(List<Weighted> options) implements Node {
        public static final MapCodec<RandomNode> CODEC = Codecs.listOf(Weighted.CODEC, 1, Integer.MAX_VALUE).fieldOf("options")
                .xmap(RandomNode::new, RandomNode::options);

        @Override
        public Kind kind() {
            return Kind.RANDOM;
        }

        @Override
        public void targets(Consumer<String> sink) {
            options.forEach(option -> sink.accept(option.next()));
        }

        public record Weighted(int weight, String next) {
            public static final Codec<Weighted> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codecs.optionalFieldOf(Codec.intRange(1, 10_000), "weight", 1).forGetter(Weighted::weight),
                    Codec.STRING.fieldOf("next").forGetter(Weighted::next)
            ).apply(instance, Weighted::new));
        }
    }

    /** Continues at a node of this dialogue, or at another dialogue (its {@code start} unless {@code node} is given), without returning. */
    public record Jump(Optional<String> node, Optional<ResourceLocation> dialogue) implements Node {
        public static final MapCodec<Jump> CODEC = ExtraCodecs.validate(RecordCodecBuilder.<Jump>mapCodec(instance -> instance.group(
                Codecs.optionalFieldOf(Codec.STRING, "node").forGetter(Jump::node),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "dialogue").forGetter(Jump::dialogue)
        ).apply(instance, Jump::new)), jump -> jump.node().isPresent() || jump.dialogue().isPresent()
                ? DataResult.success(jump)
                : DataResult.error(() -> "A jump needs 'node' or 'dialogue'"));

        @Override
        public Kind kind() {
            return Kind.JUMP;
        }

        @Override
        public void targets(Consumer<String> sink) {
            if (dialogue.isEmpty()) {
                node.ifPresent(sink);
            }
        }
    }

    /** Runs another dialogue (greetings, trading); when it ends, continues at {@code next}. */
    public record Call(ResourceLocation dialogue, Optional<String> node, String next) implements Node {
        public static final MapCodec<Call> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("dialogue").forGetter(Call::dialogue),
                Codecs.optionalFieldOf(Codec.STRING, "node").forGetter(Call::node),
                Codecs.optionalFieldOf(Codec.STRING, "next", END).forGetter(Call::next)
        ).apply(instance, Call::new));

        @Override
        public Kind kind() {
            return Kind.CALL;
        }

        @Override
        public void targets(Consumer<String> sink) {
            sink.accept(next);
        }
    }

    /**
     * Plays a scene in the middle of the talk (the elder tells, and the player sees it): the dialogue steps aside, the
     * scene plays, and the talk goes on at {@code next} however the scene ends.
     */
    public record SceneNode(ResourceLocation scene, String next) implements Node {
        public static final MapCodec<SceneNode> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("scene").forGetter(SceneNode::scene),
                Codecs.optionalFieldOf(Codec.STRING, "next", END).forGetter(SceneNode::next)
        ).apply(instance, SceneNode::new));

        @Override
        public Kind kind() {
            return Kind.SCENE;
        }

        @Override
        public void targets(Consumer<String> sink) {
            sink.accept(next);
        }
    }

    /** Ends the dialogue (like {@code @end}) after running its actions. */
    public record End(List<Action> actions) implements Node {
        public static final MapCodec<End> CODEC = Codecs.optionalFieldOf(LogicCodecs.ACTIONS, "actions", List.of()).xmap(End::new, End::actions);

        @Override
        public Kind kind() {
            return Kind.END;
        }

        @Override
        public void targets(Consumer<String> sink) {}
    }
}
