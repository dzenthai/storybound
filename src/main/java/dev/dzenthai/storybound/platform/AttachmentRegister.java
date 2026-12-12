package dev.dzenthai.storybound.platform;

import com.google.common.base.Suppliers;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;

/** Names a module's {@link AttachmentType}s; each is built on first use. */
public final class AttachmentRegister {
    private final String namespace;

    private AttachmentRegister(String namespace) {
        this.namespace = namespace;
    }

    public static AttachmentRegister create(String namespace) {
        return new AttachmentRegister(namespace);
    }

    public <T> Supplier<AttachmentType<T>> register(String name, Supplier<AttachmentType<T>> factory) {
        ResourceLocation id = new ResourceLocation(namespace, name);
        Supplier<AttachmentType<T>> type = Suppliers.memoize(() -> {
            AttachmentType<T> built = factory.get();
            built.setId(id);
            return built;
        });
        Attachments.TYPES.put(id, type);
        return type;
    }

    /** Nothing to hand to the mod bus: the types are plain objects, kept by {@link Attachments}. */
    public void register(IEventBus modBus) {}
}
