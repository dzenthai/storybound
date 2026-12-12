package dev.dzenthai.storybound.module.waypoint;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.data.DefinitionType;
import dev.dzenthai.storybound.core.data.DefinitionTypes;
import dev.dzenthai.storybound.core.state.StoryMigrations;
import java.util.function.Supplier;
import net.minecraftforge.eventbus.api.IEventBus;
import dev.dzenthai.storybound.platform.AttachmentType;
import net.minecraftforge.registries.DeferredRegister;
import dev.dzenthai.storybound.platform.AttachmentRegister;

public final class WaypointRegistries {
    /** Server only: each client gets just the waypoints it sees, already placed and resolved. */
    public static final DefinitionType<WaypointDefinition> WAYPOINTS = DefinitionTypes.register(
            DefinitionType.serverOnly(Storybound.id("waypoint"), "storybound/waypoints", WaypointDefinition.CODEC));

    private static final AttachmentRegister ATTACHMENT_TYPES = AttachmentRegister.create(Storybound.MOD_ID);

    /** Where the player last saw each waypoint's entity; personal, kept through death. */
    public static final Supplier<AttachmentType<WaypointSightings>> SIGHTINGS = ATTACHMENT_TYPES.register("waypoint_sightings",
            () -> AttachmentType.builder(() -> WaypointSightings.EMPTY).serialize(WaypointSightings.CODEC).copyOnDeath().build());

    private WaypointRegistries() {}

    public static void register(IEventBus modBus) {
        ATTACHMENT_TYPES.register(modBus);
        WaypointLogic.REGISTER_ACTIONS.register(modBus);
        StoryMigrations.registerServer((server, renames) -> WaypointData.get(server).migrate(renames));
    }
}
