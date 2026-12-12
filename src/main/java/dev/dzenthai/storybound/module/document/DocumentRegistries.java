package dev.dzenthai.storybound.module.document;

import com.mojang.serialization.Codec;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

public final class DocumentRegistries {
    /** Clients get titles, kinds and styles for the item name and the screens, but never {@code on_read}. */
    public static final DefinitionType<DocumentDefinition> DOCUMENTS = DefinitionTypes.register(
            DefinitionType.syncedView(Storybound.id("document"), "storybound/documents", DocumentDefinition.CODEC, DocumentDefinition::clientView));

    /** The item's NBT key holding which document it is. */
    public static final String DOCUMENT_TAG = "StoryboundDocument";
    /** The item's NBT key vanilla reads for the model override. */
    public static final String CUSTOM_MODEL_DATA_TAG = "CustomModelData";

    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Storybound.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Storybound.MOD_ID);
    private static final DeferredRegister<Codec<? extends IGlobalLootModifier>> LOOT_MODIFIERS =
            DeferredRegister.create(ForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Storybound.MOD_ID);

    public static final RegistryObject<Codec<DocumentLootModifier>> DOCUMENT_LOOT =
            LOOT_MODIFIERS.register("document_loot", () -> DocumentLootModifier.CODEC);

    public static final RegistryObject<DocumentItem> DOCUMENT_ITEM = ITEMS.register("document", () -> new DocumentItem(new Item.Properties().stacksTo(16)));

    /** Every loaded document, built on the client from the synced definitions. */
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("storybound", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.storybound"))
            .icon(() -> new ItemStack(DOCUMENT_ITEM.get()))
            .displayItems((parameters, output) -> DOCUMENTS.clientStore().all()
                    .forEach((id, definition) -> output.accept(Documents.createStack(id, definition))))
            .build());

    private DocumentRegistries() {}

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        TABS.register(modBus);
        LOOT_MODIFIERS.register(modBus);
        DocumentLogic.REGISTER_CONDITIONS.register(modBus);
        DocumentLogic.REGISTER_ACTIONS.register(modBus);
        DocumentLogic.REGISTER_TRIGGERS.register(modBus);
    }

    /** Which document the stack is; null for none. */
    public static @Nullable DocumentRef document(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(DOCUMENT_TAG, Tag.TAG_STRING)) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(tag.getString(DOCUMENT_TAG));
        return id == null ? null : new DocumentRef(id);
    }

    public static void setDocument(ItemStack stack, DocumentRef document) {
        stack.getOrCreateTag().putString(DOCUMENT_TAG, document.id().toString());
    }

    public static void setCustomModelData(ItemStack stack, int value) {
        stack.getOrCreateTag().putInt(CUSTOM_MODEL_DATA_TAG, value);
    }
}
