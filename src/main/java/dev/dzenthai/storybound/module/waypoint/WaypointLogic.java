package dev.dzenthai.storybound.module.waypoint;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.StoryException;
import dev.dzenthai.storybound.core.data.ColorCodec;
import dev.dzenthai.storybound.core.logic.Action;
import dev.dzenthai.storybound.core.logic.ActionType;
import dev.dzenthai.storybound.core.logic.LogicRegistries;
import dev.dzenthai.storybound.core.logic.StoryContext;
import dev.dzenthai.storybound.core.logic.StructureRef;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.core.state.StoryState;
import dev.dzenthai.storybound.core.text.StoryText;
import java.util.Optional;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;
import dev.dzenthai.storybound.platform.Codecs;

/** The Waypoints module's additions to the logic language. */
public final class WaypointLogic {
    static final DeferredRegister<ActionType<?>> REGISTER_ACTIONS = DeferredRegister.create(LogicRegistries.ACTION_TYPE_KEY, Storybound.MOD_ID);

    public static final RegistryObject<ActionType<AddWaypoint>> ADD_WAYPOINT =
            REGISTER_ACTIONS.register("add_waypoint", () -> new ActionType<>(AddWaypoint.CODEC));
    public static final RegistryObject<ActionType<RemoveWaypoint>> REMOVE_WAYPOINT =
            REGISTER_ACTIONS.register("remove_waypoint", () -> new ActionType<>(RemoveWaypoint.CODEC));

    private WaypointLogic() {}

    /**
     * Adds a waypoint for the player, their party or everyone ({@code visibility}). It points at {@code pos} (in
     * {@code dimension}, by default the player's), or follows the context entity with {@code "follow": true}, or marks
     * the nearest {@code structure} (searched in the background near each player who sees it, within
     * {@code search_radius} chunks, and again as they travel), or the nearest point of interest ({@code poi}), or an
     * NPC by its node ({@code npc}), or a boss ({@code boss}), or the nearest mob of a kind ({@code nearest}), or marks
     * where the context entity (else the player) stands now. The same id and visibility replaces it.
     */
    public record AddWaypoint(ResourceLocation id, StoryText name, Optional<Vec3> pos, Optional<ResourceKey<Level>> dimension, boolean follow,
                              Optional<StructureRef> structure, int searchRadius, Optional<HolderSet<PoiType>> poi,
                              Optional<ResourceLocation> npc, Optional<ResourceLocation> boss,
                              Optional<dev.dzenthai.storybound.core.logic.EntitySelector> nearest, int range,
                              int color, float radius, AreaLook look, StoryScope visibility) implements Action {
        public static final MapCodec<AddWaypoint> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(AddWaypoint::id),
                StoryText.CODEC.fieldOf("name").forGetter(AddWaypoint::name),
                Codecs.optionalFieldOf(Vec3.CODEC, "pos").forGetter(AddWaypoint::pos),
                Codecs.optionalFieldOf(Level.RESOURCE_KEY_CODEC, "dimension").forGetter(AddWaypoint::dimension),
                Codecs.optionalFieldOf(Codec.BOOL, "follow", false).forGetter(AddWaypoint::follow),
                Codecs.optionalFieldOf(StructureRef.CODEC, "structure").forGetter(AddWaypoint::structure),
                Codecs.optionalFieldOf(Codec.intRange(1, 512), "search_radius", StructureRef.DEFAULT_SEARCH_RADIUS).forGetter(AddWaypoint::searchRadius),
                Codecs.optionalFieldOf(RegistryCodecs.homogeneousList(Registries.POINT_OF_INTEREST_TYPE), "poi").forGetter(AddWaypoint::poi),
                // An NPC by its node, a boss, the nearest mob of a kind, as a waypoint's own target.
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "npc").forGetter(AddWaypoint::npc),
                Codecs.optionalFieldOf(ResourceLocation.CODEC, "boss").forGetter(AddWaypoint::boss),
                Codecs.optionalFieldOf(dev.dzenthai.storybound.core.logic.EntitySelector.TYPES_OR_SELECTOR, "nearest").forGetter(AddWaypoint::nearest),
                Codecs.optionalFieldOf(Codec.intRange(1, 256), "range", WaypointTarget.Nearest.DEFAULT_RANGE).forGetter(AddWaypoint::range),
                Codecs.optionalFieldOf(ColorCodec.CODEC, "color", WaypointDefinition.DEFAULT_COLOR).forGetter(AddWaypoint::color),
                Codecs.optionalFieldOf(Codec.floatRange(0f, 1024f), "radius", 0f).forGetter(AddWaypoint::radius),
                AreaLook.MAP_CODEC.forGetter(AddWaypoint::look),
                Codecs.optionalFieldOf(StoryScope.CODEC, "visibility", StoryScope.PLAYER).forGetter(AddWaypoint::visibility)
        ).apply(instance, AddWaypoint::new));

        @Override
        public ActionType<?> type() {
            return ADD_WAYPOINT.get();
        }

        @Override
        public void collectReferences(dev.dzenthai.storybound.core.logic.References references) {
            // A structure in its dimension, the nearest mob's place: what can never be, the validator says.
            structure.ifPresent(ref -> references.place(new dev.dzenthai.storybound.core.logic.WorldPlaces.Place(dimension, Optional.empty(),
                    Optional.of(java.util.List.of(ref)))));
            nearest.ifPresent(selector -> references.place(selector.place()));
        }

        @Override
        public void run(StoryContext context) throws StoryException {
            Entity anchor = context.entity() != null ? context.entity() : context.player();
            WaypointTarget target;
            if (pos.isPresent()) {
                target = new WaypointTarget.Fixed(pos.get(), dimension.orElse(context.player().level().dimension()));
            } else if (structure.isPresent()) {
                ServerLevel level = dimension.map(context.server()::getLevel).orElse((ServerLevel) anchor.level());
                if (level == null) {
                    throw new StoryException(Component.translatableWithFallback("storybound.waypoint.no_dimension", "No dimension %s", dimension.get().location()));
                }
                if (!structure.get().exists(level)) {
                    throw new StoryException(Component.translatableWithFallback("storybound.waypoint.unknown_structure", "Unknown structure %s",
                            structure.get().toString()));
                }
                // Searched in the background near each player who sees it; it shows once found (never, if none is in range).
                target = new WaypointTarget.Structure(structure.get(), level.dimension(), searchRadius, Optional.empty());
            } else if (poi.isPresent()) {
                target = new WaypointTarget.Poi(poi.get(), Math.min(WaypointTarget.Poi.MAX_RANGE, range));
            } else if (npc.isPresent()) {
                if (!dev.dzenthai.storybound.module.dialogue.DialogueRegistries.NPC_BINDINGS.serverStore().contains(npc.get())) {
                    throw new StoryException(Component.translatableWithFallback("storybound.waypoint.unknown_npc", "Unknown NPC %s", npc.get().toString()));
                }
                target = new WaypointTarget.Npc(npc.get(), range);
            } else if (boss.isPresent()) {
                if (!dev.dzenthai.storybound.module.boss.BossRegistries.BOSSES.serverStore().contains(boss.get())) {
                    throw new StoryException(Component.translatableWithFallback("storybound.waypoint.unknown_boss", "Unknown boss %s", boss.get().toString()));
                }
                target = new WaypointTarget.Boss(boss.get(), range);
            } else if (nearest.isPresent()) {
                target = new WaypointTarget.Nearest(nearest.get(), range);
            } else if (follow && context.entity() != null) {
                target = new WaypointTarget.Follow(context.entity().getUUID());
            } else {
                target = new WaypointTarget.Fixed(anchor.position(), anchor.level().dimension());
            }
            if (!Waypoints.add(context.player(), id, name, target, color, radius, look, visibility)) {
                throw disabled();
            }
        }
    }

    /** Removes a waypoint added with the same id and visibility. Does nothing when there is none. */
    public record RemoveWaypoint(ResourceLocation id, StoryScope visibility) implements Action {
        public static final MapCodec<RemoveWaypoint> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(RemoveWaypoint::id),
                Codecs.optionalFieldOf(StoryScope.CODEC, "visibility", StoryScope.PLAYER).forGetter(RemoveWaypoint::visibility)
        ).apply(instance, RemoveWaypoint::new));

        @Override
        public ActionType<?> type() {
            return REMOVE_WAYPOINT.get();
        }

        @Override
        public void run(StoryContext context) {
            Waypoints.remove(context.server(), id, visibility, StoryState.owner(context.player(), visibility));
        }
    }

    private static StoryException disabled() {
        return new StoryException(Component.translatableWithFallback("storybound.waypoint.disabled", "The waypoints module is disabled"));
    }
}
