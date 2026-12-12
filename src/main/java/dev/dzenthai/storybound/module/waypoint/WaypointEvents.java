package dev.dzenthai.storybound.module.waypoint;

import dev.dzenthai.storybound.platform.DatapackSync;
import dev.dzenthai.storybound.core.data.ValidationIssue;
import dev.dzenthai.storybound.core.data.ValidationService;
import dev.dzenthai.storybound.core.event.PartyEvent;
import dev.dzenthai.storybound.core.event.QuestChangedEvent;
import dev.dzenthai.storybound.core.event.StoryValueChangedEvent;
import dev.dzenthai.storybound.core.logic.LogicOwners;
import dev.dzenthai.storybound.core.state.StoryScope;
import dev.dzenthai.storybound.module.quest.QuestDefinition;
import dev.dzenthai.storybound.module.quest.QuestRegistries;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;

public final class WaypointEvents {
    private WaypointEvents() {}

    public static void register(IEventBus gameBus) {
        gameBus.addListener(EventPriority.HIGH, WaypointEvents::onTagsUpdated);
        // LOWEST: quest progress, flags and party are synced first, so names and bindings are current.
        gameBus.addListener(EventPriority.LOWEST, WaypointEvents::onDatapackSync);
        gameBus.addListener(WaypointEvents::onValueChanged);
        gameBus.addListener(WaypointEvents::onQuestChanged);
        gameBus.addListener(WaypointEvents::onPartyJoined);
        gameBus.addListener(WaypointEvents::onPartyLeft);
        gameBus.addListener(WaypointEvents::onLoggedOut);
        gameBus.addListener(WaypointEvents::onServerTick);
        gameBus.addListener(WaypointEvents::onServerStopped);
        gameBus.addListener(WaypointEvents::onEntityLeave);
        gameBus.addListener(WaypointEvents::onEntityJoin);
        LogicOwners.register(WaypointRegistries.WAYPOINTS, (waypoint, references) -> {
            waypoint.conditions().collectReferences(references);
            waypoint.quest().ifPresent(quest -> references.quest(quest, waypoint.stage().orElse(null)));
            WaypointTarget.place(waypoint.target()).ifPresent(references::place);
        });
        ValidationService.registerValidator(WaypointEvents::validate);
    }

    private static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            Waypoints.rebuild();
        }
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        DatapackSync.players(event).forEach(Waypoints::syncFull);
    }

    private static void onValueChanged(StoryValueChangedEvent event) {
        Waypoints.refreshScope(event.getServer(), event.getScope(), event.getOwner());
    }

    private static void onQuestChanged(QuestChangedEvent event) {
        Waypoints.refreshScope(event.getServer(), event.getScope(), event.getOwner());
    }

    private static void onPartyJoined(PartyEvent.Joined event) {
        refresh(event);
    }

    private static void onPartyLeft(PartyEvent.Left event) {
        refresh(event);
    }

    private static void refresh(PartyEvent event) {
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(event.getPlayer());
        if (player != null) {
            Waypoints.refresh(player);
        }
        // The rest of the party: a newcomer may have brought quest stages whose waypoints they now see.
        Waypoints.refreshScope(event.getServer(), StoryScope.PARTY, event.getPartyId());
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Waypoints.forget(player);
        }
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Waypoints.tick(event.getServer());
        WaypointTracks.tick(event.getServer());
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        Waypoints.reset();
        WaypointTracks.reset();
    }

    /** A followed entity killed or removed for good (not unloaded, not through a portal) is gone for every player. */
    private static void onEntityLeave(EntityLeaveLevelEvent event) {
        Entity.RemovalReason reason = event.getEntity().getRemovalReason();
        if (event.getLevel() instanceof ServerLevel level && reason != null && reason.shouldDestroy()
                && reason != Entity.RemovalReason.CHANGED_DIMENSION && !(event.getEntity() instanceof Player)) {
            WaypointTargets.get(level.getServer()).left(event.getEntity().getUUID());
        }
    }

    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !(event.getEntity() instanceof Player)) {
            WaypointTargets.get(level.getServer()).back(event.getEntity().getUUID());
        }
    }

    /** Quest stages must list waypoints that exist; a waypoint bound to a stage needs a quest. */
    private static void validate(Consumer<ValidationIssue> sink) {
        QuestRegistries.QUESTS.serverStore().all().forEach((quest, definition) -> {
            for (QuestDefinition.Stage stage : definition.stages()) {
                for (var waypoint : stage.waypoints()) {
                    if (!WaypointRegistries.WAYPOINTS.serverStore().contains(waypoint)) {
                        sink.accept(ValidationIssue.error(QuestRegistries.QUESTS.id(), quest, "Stage '" + stage.id() + "' lists unknown waypoint " + waypoint));
                    }
                }
            }
        });
        WaypointRegistries.WAYPOINTS.serverStore().all().forEach((id, waypoint) -> {
            if (waypoint.stage().isPresent() && waypoint.quest().isEmpty()) {
                sink.accept(ValidationIssue.error(WaypointRegistries.WAYPOINTS.id(), id, "'stage' needs 'quest'"));
            }
            if (waypoint.trace().isEmpty() && waypoint.radius() == 0 && waypoint.look().areaChanged()) {
                sink.accept(ValidationIssue.warning(WaypointRegistries.WAYPOINTS.id(), id,
                        "'show_radius' and 'show_ring' are for a search area; without a 'radius' this is a point and they do nothing"));
            }
            if (waypoint.trace().orElse(null) instanceof WaypointTrace.Recorded recorded) {
                if (!(waypoint.target() instanceof WaypointTarget.Fixed)) {
                    sink.accept(ValidationIssue.error(WaypointRegistries.WAYPOINTS.id(), id, "A recorded 'trace' ends at its target, which must be a 'pos'"));
                }
                if (recorded.points().size() < 2) {
                    sink.accept(ValidationIssue.warning(WaypointRegistries.WAYPOINTS.id(), id, "The 'trace' has fewer than two points: nothing is drawn"));
                }
            }
            if (waypoint.trace().orElse(null) instanceof WaypointTrace.Found
                    && (waypoint.target() instanceof WaypointTarget.Fixed || waypoint.target() instanceof WaypointTarget.Structure || waypoint.target() instanceof WaypointTarget.Poi)) {
                sink.accept(ValidationIssue.error(WaypointRegistries.WAYPOINTS.id(), id,
                        "Found tracks are a creature's: an entity, the nearest mob, an NPC or a boss; for a place, record the trail"));
            }
            if (waypoint.trace().isPresent()) {
                if (waypoint.radius() > 0 || waypoint.look().areaChanged()) {
                    sink.accept(ValidationIssue.warning(WaypointRegistries.WAYPOINTS.id(), id,
                            "A trace has no area: 'radius', 'show_radius' and 'show_ring' do nothing"));
                }
                if (waypoint.look().marker() == AreaLook.Marker.EVENT || waypoint.look().marker() == AreaLook.Marker.QUESTION) {
                    sink.accept(ValidationIssue.warning(WaypointRegistries.WAYPOINTS.id(), id,
                            "A trace shows its tracks or its scent: 'marker' is 'point' or 'scent' for it"));
                }
            } else if (waypoint.look().marker() == AreaLook.Marker.SCENT) {
                sink.accept(ValidationIssue.warning(WaypointRegistries.WAYPOINTS.id(), id, "'scent' is a trail's: this waypoint shows its icon"));
            }
            if (waypoint.target() instanceof WaypointTarget.Npc npc && !dev.dzenthai.storybound.module.dialogue.DialogueRegistries.NPC_BINDINGS.serverStore().contains(npc.npc())) {
                sink.accept(ValidationIssue.error(WaypointRegistries.WAYPOINTS.id(), id, "Points at unknown NPC " + npc.npc()));
            }
            if (waypoint.target() instanceof WaypointTarget.Boss boss
                    && !dev.dzenthai.storybound.module.boss.BossRegistries.BOSSES.serverStore().contains(boss.boss())) {
                sink.accept(ValidationIssue.error(WaypointRegistries.WAYPOINTS.id(), id, "Points at unknown boss " + boss.boss()));
            }
        });
    }
}
