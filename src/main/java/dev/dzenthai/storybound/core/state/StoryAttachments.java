package dev.dzenthai.storybound.core.state;

import dev.dzenthai.storybound.Storybound;
import java.util.function.Supplier;
import net.minecraftforge.eventbus.api.IEventBus;
import dev.dzenthai.storybound.platform.AttachmentType;
import net.minecraftforge.registries.DeferredRegister;
import dev.dzenthai.storybound.platform.AttachmentRegister;

public final class StoryAttachments {
    private static final AttachmentRegister ATTACHMENT_TYPES = AttachmentRegister.create(Storybound.MOD_ID);

    /** The {@code player} scope; survives death and relogging. */
    public static final Supplier<AttachmentType<StoryContainer>> PLAYER_STATE = ATTACHMENT_TYPES.register("player_state",
            () -> AttachmentType.builder(() -> new StoryContainer()).serialize(StoryContainer.CODEC).copyOnDeath().build());

    private StoryAttachments() {}

    public static void register(IEventBus modBus) {
        ATTACHMENT_TYPES.register(modBus);
    }
}
