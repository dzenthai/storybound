package dev.dzenthai.storybound.mixin;

import dev.dzenthai.storybound.platform.AttachmentCarrier;
import dev.dzenthai.storybound.platform.Attachments;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Gives every entity a field for its attachments ({@link AttachmentCarrier}). */
@Mixin(Entity.class)
public abstract class EntityAttachmentsMixin implements AttachmentCarrier {
    @Unique
    private Attachments.Holder storybound$attachments;

    @Override
    public Attachments.Holder storybound$attachments() {
        return storybound$attachments;
    }

    @Override
    public void storybound$setAttachments(Attachments.Holder holder) {
        storybound$attachments = holder;
    }
}
