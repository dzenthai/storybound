package dev.dzenthai.storybound.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import dev.dzenthai.storybound.platform.Codecs;

/**
 * A KubeJS script block of the dev mode's story canvas, in {@code config/storybound/kubejs/}: a KubeJS handler the story
 * calls (the action or condition "Script" with {@code hook}), the file it is written in, and what it leads to. The
 * code stays in KubeJS; this only shows where it enters the story. The game never reads script blocks.
 *
 * @param hook    the handler's id; the block's own id when absent
 * @param file    under {@code kubejs/server_scripts/}
 * @param leadsTo what the script goes on to (starts, gives), for what reading its file does not show
 * @param hidden  not on the canvas: deleted while the scripts still register its handler, which would bring it back
 */
public record ScriptDefinition(Optional<StoryText> title, Optional<String> description, Optional<String> file, Optional<ResourceLocation> hook,
                               List<Target> leadsTo, boolean hidden) {
    public static final Codec<ScriptDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codecs.optionalFieldOf(StoryText.CODEC, "title").forGetter(ScriptDefinition::title),
            Codecs.optionalFieldOf(Codec.STRING, "description").forGetter(ScriptDefinition::description),
            Codecs.optionalFieldOf(Codec.STRING, "file").forGetter(ScriptDefinition::file),
            Codecs.optionalFieldOf(ResourceLocation.CODEC, "hook").forGetter(ScriptDefinition::hook),
            Codecs.optionalFieldOf(Target.CODEC.listOf(), "leads_to", List.of()).forGetter(ScriptDefinition::leadsTo),
            Codecs.optionalFieldOf(Codec.BOOL, "hidden", false).forGetter(ScriptDefinition::hidden)
    ).apply(instance, ScriptDefinition::new));

    /** A definition by its type ({@code quest}, {@code dialogue}...; the namespace defaults to storybound) and id. */
    public record Target(ResourceLocation type, ResourceLocation id) {
        public static final Codec<Target> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StoryIds.CODEC.fieldOf("type").forGetter(Target::type),
                ResourceLocation.CODEC.fieldOf("id").forGetter(Target::id)
        ).apply(instance, Target::new));
    }
}
