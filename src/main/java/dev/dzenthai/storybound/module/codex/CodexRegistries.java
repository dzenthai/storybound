package dev.dzenthai.storybound.module.codex;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import dev.dzenthai.storybound.core.state.StoryMigrations;
import java.util.function.Supplier;
import net.minecraftforge.eventbus.api.IEventBus;
import dev.dzenthai.storybound.platform.AttachmentType;
import net.minecraftforge.registries.DeferredRegister;
import dev.dzenthai.storybound.platform.Attachments;
import dev.dzenthai.storybound.platform.AttachmentRegister;

public final class CodexRegistries {
    /** Clients get titles, categories, entities and section texts; how sections open stays on the server. */
    public static final DefinitionType<CodexDefinition> CODEX = DefinitionTypes.register(
            DefinitionType.syncedView(Storybound.id("codex"), "storybound/codex", CodexDefinition.CODEC, CodexDefinition::clientView));

    private static final AttachmentRegister ATTACHMENT_TYPES = AttachmentRegister.create(Storybound.MOD_ID);

    public static final Supplier<AttachmentType<CodexData>> DATA = ATTACHMENT_TYPES.register("codex",
            () -> AttachmentType.builder(CodexData::new).serialize(CodexData.CODEC).copyOnDeath().build());

    private CodexRegistries() {}

    public static void register(IEventBus modBus) {
        ATTACHMENT_TYPES.register(modBus);
        CodexLogic.REGISTER_CONDITIONS.register(modBus);
        CodexLogic.REGISTER_ACTIONS.register(modBus);
        StoryMigrations.registerPlayer((player, renames) -> Attachments.getData(player, DATA).migrate(renames, (entry, section) -> {
            CodexDefinition definition = CODEX.serverStore().getOrNull(entry);
            return definition != null && definition.section(section).isPresent();
        }));
    }
}
