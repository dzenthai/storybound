package dev.dzenthai.storybound.platform;

import org.jetbrains.annotations.Nullable;

/** Every entity, through a mixin: where it keeps its {@link Attachments}, readable for as long as the entity object lives. */
public interface AttachmentCarrier {
    @Nullable Attachments.Holder storybound$attachments();

    void storybound$setAttachments(Attachments.Holder holder);
}
