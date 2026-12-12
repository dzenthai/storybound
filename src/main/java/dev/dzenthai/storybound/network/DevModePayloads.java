package dev.dzenthai.storybound.network;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.client.dev.ClientDevStore;
import dev.dzenthai.storybound.core.dev.DevModeServer;
import dev.dzenthai.storybound.core.state.QuestProgress;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import dev.dzenthai.storybound.platform.ByteBufCodecs;
import dev.dzenthai.storybound.platform.StreamCodec;
import dev.dzenthai.storybound.platform.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import dev.dzenthai.storybound.platform.IPayloadContext;

public final class DevModePayloads {
    private static final int MAX_JSON = 1 << 20;
    private static final StreamCodec<ByteBuf, String> LONG_STRING = ByteBufCodecs.stringUtf8(MAX_JSON);
    private static final StreamCodec<ByteBuf, Map<ResourceLocation, String>> DEFINITION_MAP =
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.RESOURCE_LOCATION, LONG_STRING);
    private static final StreamCodec<ByteBuf, Map<String, String>> TRANSLATIONS_MAP =
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, LONG_STRING);

    private DevModePayloads() {}

    public record RequestSnapshot() implements CustomPacketPayload {
        public static final Type<RequestSnapshot> TYPE = new Type<>(Storybound.id("dev_request_snapshot"));
        public static final StreamCodec<ByteBuf, RequestSnapshot> STREAM_CODEC = StreamCodec.unit(new RequestSnapshot());

        @Override
        public Type<RequestSnapshot> type() {
            return TYPE;
        }

        public static void handleOnServer(RequestSnapshot payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.sendSnapshot(player);
            }
        }
    }

    /**
     * @param lists    ids only the server knows, for the editor's pickers: {@code advancement}, {@code loot_table}
     * @param received how many editor requests the server had from this operator when it took the snapshot
     */
    public record Snapshot(Map<ResourceLocation, Map<ResourceLocation, String>> definitions, List<String> issues, String sourceLanguage, List<String> languages,
                           String namespace, Map<String, List<String>> lists, int received) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(Storybound.id("dev_snapshot"));
        private static final StreamCodec<ByteBuf, Map<ResourceLocation, Map<ResourceLocation, String>>> DEFINITIONS =
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.RESOURCE_LOCATION, DEFINITION_MAP);
        private static final StreamCodec<ByteBuf, List<String>> STRINGS = ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.STRING_UTF8);
        private static final StreamCodec<ByteBuf, Map<String, List<String>>> LISTS =
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.STRING_UTF8));
        // Seven fields: one more than StreamCodec.composite takes.
        public static final StreamCodec<ByteBuf, Snapshot> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public Snapshot decode(ByteBuf buffer) {
                return new Snapshot(DEFINITIONS.decode(buffer), STRINGS.decode(buffer), ByteBufCodecs.STRING_UTF8.decode(buffer),
                        STRINGS.decode(buffer), ByteBufCodecs.STRING_UTF8.decode(buffer), LISTS.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer));
            }

            @Override
            public void encode(ByteBuf buffer, Snapshot value) {
                DEFINITIONS.encode(buffer, value.definitions());
                STRINGS.encode(buffer, value.issues());
                ByteBufCodecs.STRING_UTF8.encode(buffer, value.sourceLanguage());
                STRINGS.encode(buffer, value.languages());
                ByteBufCodecs.STRING_UTF8.encode(buffer, value.namespace());
                LISTS.encode(buffer, value.lists());
                ByteBufCodecs.VAR_INT.encode(buffer, value.received());
            }
        };

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }

        public static void handleOnClient(Snapshot payload, IPayloadContext context) {
            ClientDevStore.setNamespace(payload.namespace());
            ClientDevStore.setServerLists(payload.lists());
            ClientDevStore.setSnapshot(payload.definitions(), payload.issues(), payload.sourceLanguage(), payload.languages(), payload.received());
        }
    }

    public record SaveDefinition(ResourceLocation typeId, ResourceLocation id, String json, Optional<String> sbtText, String language, Map<String, String> translations) implements CustomPacketPayload {
        public static final Type<SaveDefinition> TYPE = new Type<>(Storybound.id("dev_save_definition"));
        public static final StreamCodec<ByteBuf, SaveDefinition> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, SaveDefinition::typeId,
                ByteBufCodecs.RESOURCE_LOCATION, SaveDefinition::id,
                LONG_STRING, SaveDefinition::json,
                ByteBufCodecs.optional(LONG_STRING), SaveDefinition::sbtText,
                ByteBufCodecs.STRING_UTF8, SaveDefinition::language,
                TRANSLATIONS_MAP, SaveDefinition::translations,
                SaveDefinition::new);

        @Override
        public Type<SaveDefinition> type() {
            return TYPE;
        }

        public static void handleOnServer(SaveDefinition payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.saveDefinition(player, payload.typeId(), payload.id(), payload.json(), payload.sbtText(), payload.language(), payload.translations());
            }
        }
    }

    public record SaveProjectSettings(String sourceLanguage, List<String> languages, String namespace) implements CustomPacketPayload {
        public static final Type<SaveProjectSettings> TYPE = new Type<>(Storybound.id("dev_save_project_settings"));
        public static final StreamCodec<ByteBuf, SaveProjectSettings> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, SaveProjectSettings::sourceLanguage,
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.STRING_UTF8), SaveProjectSettings::languages,
                ByteBufCodecs.STRING_UTF8, SaveProjectSettings::namespace,
                SaveProjectSettings::new);

        @Override
        public Type<SaveProjectSettings> type() {
            return TYPE;
        }

        public static void handleOnServer(SaveProjectSettings payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.saveProjectSettings(player, payload.sourceLanguage(), payload.languages(), payload.namespace());
            }
        }
    }

    /** The story's preferences of {@code project.json}, as written, sent after each snapshot for the settings window. */
    public record ProjectOptions(String json) implements CustomPacketPayload {
        public static final Type<ProjectOptions> TYPE = new Type<>(Storybound.id("dev_project_options"));
        public static final StreamCodec<ByteBuf, ProjectOptions> STREAM_CODEC = StreamCodec.composite(
                LONG_STRING, ProjectOptions::json,
                ProjectOptions::new);

        @Override
        public Type<ProjectOptions> type() {
            return TYPE;
        }

        public static void handleOnClient(ProjectOptions payload, IPayloadContext context) {
            ClientDevStore.setProjectOptions(payload.json());
        }
    }

    /** The settings window's Save: the preferences to write into {@code project.json}. */
    public record SaveProjectOptions(String json) implements CustomPacketPayload {
        public static final Type<SaveProjectOptions> TYPE = new Type<>(Storybound.id("dev_save_project_options"));
        public static final StreamCodec<ByteBuf, SaveProjectOptions> STREAM_CODEC = StreamCodec.composite(
                LONG_STRING, SaveProjectOptions::json,
                SaveProjectOptions::new);

        @Override
        public Type<SaveProjectOptions> type() {
            return TYPE;
        }

        public static void handleOnServer(SaveProjectOptions payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.saveProjectOptions(player, payload.json());
            }
        }
    }

    public record SaveTranslations(String language, Map<String, String> translations) implements CustomPacketPayload {
        public static final Type<SaveTranslations> TYPE = new Type<>(Storybound.id("dev_save_translations"));
        public static final StreamCodec<ByteBuf, SaveTranslations> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, SaveTranslations::language,
                TRANSLATIONS_MAP, SaveTranslations::translations,
                SaveTranslations::new);

        @Override
        public Type<SaveTranslations> type() {
            return TYPE;
        }

        public static void handleOnServer(SaveTranslations payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.saveTranslations(player, payload.language(), payload.translations());
            }
        }
    }

    /** A long text ({@code .sbt}) on its own: a Codex section, a boss's lore or tactics. */
    public record SaveText(ResourceLocation textId, String language, String content) implements CustomPacketPayload {
        public static final Type<SaveText> TYPE = new Type<>(Storybound.id("dev_save_text"));
        public static final StreamCodec<ByteBuf, SaveText> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, SaveText::textId,
                ByteBufCodecs.STRING_UTF8, SaveText::language,
                LONG_STRING, SaveText::content,
                SaveText::new);

        @Override
        public Type<SaveText> type() {
            return TYPE;
        }

        public static void handleOnServer(SaveText payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.saveText(player, payload.textId(), payload.language(), payload.content());
            }
        }
    }

    public record DeleteDefinition(ResourceLocation typeId, ResourceLocation id) implements CustomPacketPayload {
        public static final Type<DeleteDefinition> TYPE = new Type<>(Storybound.id("dev_delete_definition"));
        public static final StreamCodec<ByteBuf, DeleteDefinition> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, DeleteDefinition::typeId,
                ByteBufCodecs.RESOURCE_LOCATION, DeleteDefinition::id,
                DeleteDefinition::new);

        @Override
        public Type<DeleteDefinition> type() {
            return TYPE;
        }

        public static void handleOnServer(DeleteDefinition payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.deleteDefinition(player, payload.typeId(), payload.id());
            }
        }
    }

    /** The editor gives a node a new id; the server moves it and what names it, then sends a new snapshot. */
    public record RenameDefinition(ResourceLocation typeId, ResourceLocation from, ResourceLocation to) implements CustomPacketPayload {
        public static final Type<RenameDefinition> TYPE = new Type<>(Storybound.id("dev_rename_definition"));
        public static final StreamCodec<ByteBuf, RenameDefinition> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, RenameDefinition::typeId,
                ByteBufCodecs.RESOURCE_LOCATION, RenameDefinition::from,
                ByteBufCodecs.RESOURCE_LOCATION, RenameDefinition::to,
                RenameDefinition::new);

        @Override
        public Type<RenameDefinition> type() {
            return TYPE;
        }

        public static void handleOnServer(RenameDefinition payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.renameDefinition(player, payload.typeId(), payload.from(), payload.to());
            }
        }
    }

    /** The editor renames a quest's stage ({@code objective} empty) or an objective of one of its stages. */
    public record RenameInQuest(ResourceLocation quest, String stage, String objective, String to) implements CustomPacketPayload {
        public static final Type<RenameInQuest> TYPE = new Type<>(Storybound.id("dev_rename_in_quest"));
        public static final StreamCodec<ByteBuf, RenameInQuest> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, RenameInQuest::quest,
                ByteBufCodecs.STRING_UTF8, RenameInQuest::stage,
                ByteBufCodecs.STRING_UTF8, RenameInQuest::objective,
                ByteBufCodecs.STRING_UTF8, RenameInQuest::to,
                RenameInQuest::new);

        @Override
        public Type<RenameInQuest> type() {
            return TYPE;
        }

        public static void handleOnServer(RenameInQuest payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.renameInQuest(player, payload.quest(), payload.stage(), payload.objective(), payload.to());
            }
        }
    }

    /** The editor renames a section of a Codex entry. */
    public record RenameCodexSection(ResourceLocation entry, String from, String to) implements CustomPacketPayload {
        public static final Type<RenameCodexSection> TYPE = new Type<>(Storybound.id("dev_rename_codex_section"));
        public static final StreamCodec<ByteBuf, RenameCodexSection> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, RenameCodexSection::entry,
                ByteBufCodecs.STRING_UTF8, RenameCodexSection::from,
                ByteBufCodecs.STRING_UTF8, RenameCodexSection::to,
                RenameCodexSection::new);

        @Override
        public Type<RenameCodexSection> type() {
            return TYPE;
        }

        public static void handleOnServer(RenameCodexSection payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.renameCodexSection(player, payload.entry(), payload.from(), payload.to());
            }
        }
    }

    /** The editor moves every node of the story folder from one namespace to another (the story's changed). */
    public record MoveNamespace(String from, String to) implements CustomPacketPayload {
        public static final Type<MoveNamespace> TYPE = new Type<>(Storybound.id("dev_move_namespace"));
        public static final StreamCodec<ByteBuf, MoveNamespace> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, MoveNamespace::from,
                ByteBufCodecs.STRING_UTF8, MoveNamespace::to,
                MoveNamespace::new);

        @Override
        public Type<MoveNamespace> type() {
            return TYPE;
        }

        public static void handleOnServer(MoveNamespace payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.moveNamespace(player, payload.from(), payload.to());
            }
        }
    }

    /** The editor renames a node of a dialogue. */
    public record RenameInDialogue(ResourceLocation dialogue, String from, String to) implements CustomPacketPayload {
        public static final Type<RenameInDialogue> TYPE = new Type<>(Storybound.id("dev_rename_in_dialogue"));
        public static final StreamCodec<ByteBuf, RenameInDialogue> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, RenameInDialogue::dialogue,
                ByteBufCodecs.STRING_UTF8, RenameInDialogue::from,
                ByteBufCodecs.STRING_UTF8, RenameInDialogue::to,
                RenameInDialogue::new);

        @Override
        public Type<RenameInDialogue> type() {
            return TYPE;
        }

        public static void handleOnServer(RenameInDialogue payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.renameInDialogue(player, payload.dialogue(), payload.from(), payload.to());
            }
        }
    }

    public record QuickAction(String action, ResourceLocation targetId) implements CustomPacketPayload {
        public static final Type<QuickAction> TYPE = new Type<>(Storybound.id("dev_quick_action"));
        public static final StreamCodec<ByteBuf, QuickAction> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, QuickAction::action,
                ByteBufCodecs.RESOURCE_LOCATION, QuickAction::targetId,
                QuickAction::new);

        @Override
        public Type<QuickAction> type() {
            return TYPE;
        }

        public static void handleOnServer(QuickAction payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.quickAction(player, payload.action(), payload.targetId());
            }
        }
    }

    /** The editor asks where a player stands in the story, for the map's progress layer (see {@link Progress}). */
    public record RequestProgress(String player) implements CustomPacketPayload {
        public static final Type<RequestProgress> TYPE = new Type<>(Storybound.id("dev_request_progress"));
        public static final StreamCodec<ByteBuf, RequestProgress> STREAM_CODEC = ByteBufCodecs.STRING_UTF8.map(RequestProgress::new, RequestProgress::player);

        @Override
        public Type<RequestProgress> type() {
            return TYPE;
        }

        public static void handleOnServer(RequestProgress payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.sendProgress(player, payload.player());
            }
        }
    }

    /** Every quest the player knows, with its state and stage; empty for a player who is not online. */
    public record Progress(String player, Map<ResourceLocation, QuestProgress> quests) implements CustomPacketPayload {
        public static final Type<Progress> TYPE = new Type<>(Storybound.id("dev_progress"));
        public static final StreamCodec<ByteBuf, Progress> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Progress::player,
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.RESOURCE_LOCATION, QuestProgress.STREAM_CODEC), Progress::quests,
                Progress::new);

        @Override
        public Type<Progress> type() {
            return TYPE;
        }

        public static void handleOnClient(Progress payload, IPayloadContext context) {
            ClientDevStore.setProgress(payload.player(), payload.quests());
        }
    }

    /** The editor asks for the server's KubeJS scripts (see {@link Scripts}). */
    public record RequestScripts() implements CustomPacketPayload {
        public static final Type<RequestScripts> TYPE = new Type<>(Storybound.id("dev_request_scripts"));
        public static final StreamCodec<ByteBuf, RequestScripts> STREAM_CODEC = StreamCodec.unit(new RequestScripts());

        @Override
        public Type<RequestScripts> type() {
            return TYPE;
        }

        public static void handleOnServer(RequestScripts payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.sendScripts(player);
            }
        }
    }

    /** The server's scripts, their handlers and what they mention, as JSON ({@code DevScripts.describe}). */
    public record Scripts(String json) implements CustomPacketPayload {
        public static final Type<Scripts> TYPE = new Type<>(Storybound.id("dev_scripts"));
        public static final StreamCodec<ByteBuf, Scripts> STREAM_CODEC = LONG_STRING.map(Scripts::new, Scripts::json);

        @Override
        public Type<Scripts> type() {
            return TYPE;
        }

        public static void handleOnClient(Scripts payload, IPayloadContext context) {
            ClientDevStore.setScripts(payload.json());
        }
    }

    /** A new script file registering the handler, made from a template; {@code condition} or else an action. */
    public record CreateScript(ResourceLocation hook, boolean condition) implements CustomPacketPayload {
        public static final Type<CreateScript> TYPE = new Type<>(Storybound.id("dev_create_script"));
        public static final StreamCodec<ByteBuf, CreateScript> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.RESOURCE_LOCATION, CreateScript::hook,
                ByteBufCodecs.BOOL, CreateScript::condition,
                CreateScript::new);

        @Override
        public Type<CreateScript> type() {
            return TYPE;
        }

        public static void handleOnServer(CreateScript payload, IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) {
                DevModeServer.createScript(player, payload.hook(), payload.condition());
            }
        }
    }
}
