package dev.dzenthai.storybound.core.logic;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.logic.action.BuiltinActions;
import dev.dzenthai.storybound.core.logic.condition.BuiltinConditions;
import dev.dzenthai.storybound.core.logic.trigger.BuiltinTriggers;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.RegistryBuilder;

/** Registries of condition, action and trigger types. Other mods add their types through these keys. */
public final class LogicRegistries {
    public static final ResourceKey<Registry<ConditionType<?>>> CONDITION_TYPE_KEY = ResourceKey.createRegistryKey(Storybound.id("condition_type"));
    public static final ResourceKey<Registry<ActionType<?>>> ACTION_TYPE_KEY = ResourceKey.createRegistryKey(Storybound.id("action_type"));
    public static final ResourceKey<Registry<TriggerType<?, ?>>> TRIGGER_TYPE_KEY = ResourceKey.createRegistryKey(Storybound.id("trigger_type"));

    private static final DeferredRegister<ConditionType<?>> CONDITION_REGISTRY = DeferredRegister.create(CONDITION_TYPE_KEY, Storybound.MOD_ID);
    private static final DeferredRegister<ActionType<?>> ACTION_REGISTRY = DeferredRegister.create(ACTION_TYPE_KEY, Storybound.MOD_ID);
    private static final DeferredRegister<TriggerType<?, ?>> TRIGGER_REGISTRY = DeferredRegister.create(TRIGGER_TYPE_KEY, Storybound.MOD_ID);

    // Types are code, the same on every side: nothing to save with a world or to send to a client.
    public static final Supplier<IForgeRegistry<ConditionType<?>>> CONDITION_TYPES =
            CONDITION_REGISTRY.makeRegistry(() -> new RegistryBuilder<ConditionType<?>>().disableSaving().disableSync());
    public static final Supplier<IForgeRegistry<ActionType<?>>> ACTION_TYPES =
            ACTION_REGISTRY.makeRegistry(() -> new RegistryBuilder<ActionType<?>>().disableSaving().disableSync());
    public static final Supplier<IForgeRegistry<TriggerType<?, ?>>> TRIGGER_TYPES =
            TRIGGER_REGISTRY.makeRegistry(() -> new RegistryBuilder<TriggerType<?, ?>>().disableSaving().disableSync());

    private LogicRegistries() {}

    public static void register(IEventBus modBus) {
        CONDITION_REGISTRY.register(modBus);
        ACTION_REGISTRY.register(modBus);
        TRIGGER_REGISTRY.register(modBus);
        BuiltinConditions.REGISTER.register(modBus);
        BuiltinActions.REGISTER.register(modBus);
        BuiltinTriggers.REGISTER.register(modBus);
    }

    /** Type ids default to our namespace, so modpack JSON may write {@code "flag"} for {@code "storybound:flag"}. */
    static <T> Codec<T> typeCodec(Supplier<IForgeRegistry<T>> registry, String kind) {
        return Codec.STRING.flatXmap(name -> {
            ResourceLocation id = ResourceLocation.tryParse(name.indexOf(':') >= 0 ? name : Storybound.MOD_ID + ":" + name);
            if (id == null) {
                return DataResult.error(() -> "Invalid " + kind + " type id: " + name);
            }
            T type = registry.get().containsKey(id) ? registry.get().getValue(id) : null;
            return type != null ? DataResult.success(type) : DataResult.error(() -> "Unknown " + kind + " type: " + id);
        }, type -> {
            ResourceLocation id = registry.get().getKey(type);
            return id != null ? DataResult.success(id.toString()) : DataResult.error(() -> "Unregistered " + kind + " type: " + type);
        });
    }
}
