package dev.dzenthai.storybound.platform;

import com.mojang.serialization.DynamicOps;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.util.thread.EffectiveSide;
import net.minecraftforge.server.ServerLifecycleHooks;

/** The registries of the world the current thread belongs to. */
public final class PlatformRegistries {
    private PlatformRegistries() {}

    public static RegistryAccess access() {
        if (onClient()) {
            RegistryAccess client = ClientPlatform.registryAccess();
            if (client != null) {
                return client;
            }
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            return server.registryAccess();
        }
        return RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY);
    }

    /**
     * Ops for reading what the other side sent. On the client a tag it does not know yet is made empty and filled when
     * the server's tags come: Forge 1.20.1 sends a joining player the mod's data before the tags (1.21 sends the tags
     * first), and a story's {@code "#minecraft:raiders"} would not read. On the server a tag must exist.
     */
    public static <T> RegistryOps<T> readingOps(DynamicOps<T> delegate) {
        RegistryAccess access = access();
        return onClient() ? tagAddingOps(delegate, access) : RegistryOps.create(delegate, access);
    }

    /** Registry ops whose unknown tags are made, empty, in their registry; the registry fills them when it gets its tags. */
    static <T> RegistryOps<T> tagAddingOps(DynamicOps<T> delegate, RegistryAccess access) {
        return RegistryOps.create(delegate, new RegistryOps.RegistryInfoLookup() {
            @Override
            public <E> Optional<RegistryOps.RegistryInfo<E>> lookup(ResourceKey<? extends Registry<? extends E>> key) {
                Optional<Registry<E>> registry = access.registry(key);
                return registry.map(found -> new RegistryOps.RegistryInfo<>(found.asLookup(), found.asTagAddingLookup(), found.registryLifecycle()));
            }
        });
    }

    private static boolean onClient() {
        return FMLEnvironment.dist == Dist.CLIENT && EffectiveSide.get() == LogicalSide.CLIENT;
    }
}
