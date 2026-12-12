package dev.dzenthai.storybound.platform;

/** How far the frame being drawn is between two game ticks, handed to the mod's HUD layers. */
@FunctionalInterface
public interface DeltaTracker {
    float getGameTimeDeltaPartialTick(boolean runsNormally);

    static DeltaTracker of(float partialTick) {
        return runsNormally -> partialTick;
    }
}
