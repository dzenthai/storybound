package dev.dzenthai.storybound.module.boss;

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

public final class BossRegistries {
    /** Clients get titles, selectors, texts and reward items; actions and unlock rules stay on the server. */
    public static final DefinitionType<BossDefinition> BOSSES = DefinitionTypes.register(
            DefinitionType.syncedView(Storybound.id("boss"), "storybound/bosses", BossDefinition.CODEC, BossDefinition::clientView));

    private static final AttachmentRegister ATTACHMENT_TYPES = AttachmentRegister.create(Storybound.MOD_ID);

    public static final Supplier<AttachmentType<BossData>> DATA = ATTACHMENT_TYPES.register("bosses",
            () -> AttachmentType.builder(BossData::new).serialize(BossData.CODEC).copyOnDeath().build());

    private BossRegistries() {}

    public static void register(IEventBus modBus) {
        ATTACHMENT_TYPES.register(modBus);
        BossLogic.REGISTER_CONDITIONS.register(modBus);
        BossLogic.REGISTER_ACTIONS.register(modBus);
        BossLogic.REGISTER_TRIGGERS.register(modBus);
        StoryMigrations.registerPlayer((player, renames) -> Attachments.getData(player, DATA).migrate(renames));
        StoryMigrations.registerServer((server, renames) -> BossVictoriesOwed.get(server).migrate(renames));
    }
}
