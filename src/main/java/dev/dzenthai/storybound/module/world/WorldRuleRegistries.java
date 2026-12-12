package dev.dzenthai.storybound.module.world;

import com.mojang.serialization.Codec;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Registers the {@code world_rule} definition type ({@code storybound/world_rules}) and the dynamic
 * {@code storybound:world_loot} Global Loot Modifier serializer.
 */
public final class WorldRuleRegistries {
    public static final DefinitionType<WorldRuleDefinition> WORLD_RULES = DefinitionTypes.register(
            DefinitionType.serverOnly(Storybound.id("world_rule"), "storybound/world_rules", WorldRuleDefinition.CODEC));

    private static final DeferredRegister<Codec<? extends IGlobalLootModifier>> LOOT_MODIFIERS =
            DeferredRegister.create(ForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Storybound.MOD_ID);

    public static final RegistryObject<Codec<WorldLootModifier>> WORLD_LOOT =
            LOOT_MODIFIERS.register("world_loot", () -> WorldLootModifier.CODEC);

    private WorldRuleRegistries() {}

    public static void register(IEventBus modBus) {
        LOOT_MODIFIERS.register(modBus);
    }
}

