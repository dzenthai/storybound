package dev.dzenthai.storybound.client.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.dzenthai.storybound.module.scene.SceneDefinition;
import dev.dzenthai.storybound.network.ScenePayloads;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** A line and a caption fade in and out; a short one still reaches full. */
class ClientSceneTest {
    @Test
    void aTextFadesOverItsFirstAndLastTicks() {
        // 100 ticks: 8 up, 8 down.
        assertEquals(0f, ClientScene.fadeAlpha(0, 0, 100), 1e-6f);
        assertEquals(0.5f, ClientScene.fadeAlpha(4.0, 0, 100), 1e-6f);
        assertEquals(1f, ClientScene.fadeAlpha(50, 0, 100), 1e-6f);
        assertEquals(0.5f, ClientScene.fadeAlpha(96.0, 0, 100), 1e-6f);
        assertEquals(0f, ClientScene.fadeAlpha(100, 0, 100), 1e-6f);
        assertEquals(0f, ClientScene.fadeAlpha(120, 0, 100), 1e-6f);
        // Not before it starts.
        assertEquals(0f, ClientScene.fadeAlpha(40, 50, 150), 1e-6f);
    }

    @Test
    void aShortTextFadesOverAQuarterOfItsTimeEachWay() {
        // 24 ticks: 6 up, 6 down (leaving half at full opacity).
        assertEquals(0.5f, ClientScene.fadeAlpha(3, 0, 24), 1e-6f);
        assertEquals(1f, ClientScene.fadeAlpha(12, 0, 24), 1e-6f);
        assertEquals(0.5f, ClientScene.fadeAlpha(21, 0, 24), 1e-6f);
    }

    @Test
    void aTextWithNoTimeNeverDividesByZero() {
        assertEquals(0f, ClientScene.fadeAlpha(5, 5, 5), 1e-6f);
        assertEquals(0f, ClientScene.fadeAlpha(4, 5, 5), 1e-6f);
    }

    @Test
    void skipHoldReachesFullAfterConfiguredDuration() {
        assertEquals(0f, SceneScreen.skipHoldProgress(-100L), 1e-6f);
        assertEquals(0f, SceneScreen.skipHoldProgress(0L), 1e-6f);
        assertEquals(0.5f, SceneScreen.skipHoldProgress(SceneScreen.SKIP_HOLD_MS / 2), 1e-6f);
        assertEquals(1f, SceneScreen.skipHoldProgress(SceneScreen.SKIP_HOLD_MS), 1e-6f);
        assertEquals(1f, SceneScreen.skipHoldProgress(SceneScreen.SKIP_HOLD_MS + 1000L), 1e-6f);
    }

    @Test
    void letterboxBarsEaseInAndOutSmoothly() {
        assertEquals(0f, ClientScene.letterboxProgress(10, 100, false, false), 1e-6f, "disabled stays at 0");
        assertEquals(0f, ClientScene.letterboxProgress(0, 100, true, false), 1e-6f, "starts closed on fresh scene");
        float midIn = ClientScene.letterboxProgress(3, 100, true, false);
        assertEquals(0.875f, midIn, 1e-4f, "cubic ease-out at halfway through slide-in");
        assertEquals(1f, ClientScene.letterboxProgress(50, 100, true, false), 1e-6f, "full height in the middle");
        float midOut = ClientScene.letterboxProgress(97, 100, true, false);
        assertEquals(0.875f, midOut, 1e-4f, "smooth cubic slide-out near end");
        assertEquals(0f, ClientScene.letterboxProgress(100, 100, true, false), 1e-6f, "retracted at scene end");
        assertEquals(1f, ClientScene.letterboxProgress(0, 100, true, true), 1e-6f, "chained letterbox scene stays full at tick 0");
    }

    @Test
    void transitionFadeHoldsSolidBlackAcrossShotCut() {
        List<ScenePayloads.Shot> shots = List.of(
                shotAt(0, 160, SceneDefinition.Transition.FADE),
                shotAt(160, 100, SceneDefinition.Transition.FADE)
        );
        // Shot 0 opening fade-in from solid black (hold 0..1, ramp 1..9).
        assertEquals(1f, ClientScene.transitionFadeAlpha(0.0, shots), 1e-6f, "solid black at tick 0");
        assertEquals(1f, ClientScene.transitionFadeAlpha(1.0, shots), 1e-6f, "solid black through initial hold");
        assertEquals(0.5f, ClientScene.transitionFadeAlpha(5.0, shots), 1e-6f, "halfway faded in on shot 0");
        assertEquals(0f, ClientScene.transitionFadeAlpha(9.0, shots), 1e-6f, "clear after opening fade");
        assertEquals(0f, ClientScene.transitionFadeAlpha(80.0, shots), 1e-6f, "clear mid-shot");

        // Shot 0 -> Shot 1 cut at tick 160 (ramp 150.5..158.5, solid hold 158.5..161.5, ramp 161.5..169.5).
        assertEquals(0f, ClientScene.transitionFadeAlpha(150.5, shots), 1e-6f, "clear before transition begins");
        assertEquals(0.5f, ClientScene.transitionFadeAlpha(154.5, shots), 1e-6f, "halfway to black before cut");
        assertEquals(1f, ClientScene.transitionFadeAlpha(158.5, shots), 1e-6f, "solid black before cut");
        assertEquals(1f, ClientScene.transitionFadeAlpha(159.9, shots), 1e-6f, "solid black right before cut");
        assertEquals(1f, ClientScene.transitionFadeAlpha(160.0, shots), 1e-6f, "solid black on exact cut frame");
        assertEquals(1f, ClientScene.transitionFadeAlpha(160.1, shots), 1e-6f, "solid black right after cut");
        assertEquals(1f, ClientScene.transitionFadeAlpha(161.5, shots), 1e-6f, "solid black through post-cut hold");
        assertEquals(0.5f, ClientScene.transitionFadeAlpha(165.5, shots), 1e-6f, "halfway cleared after cut");
        assertEquals(0f, ClientScene.transitionFadeAlpha(169.5, shots), 1e-6f, "clear after transition ends");
    }

    @Test
    void nonFadeTransitionsNeverDarkenTheScreen() {
        List<ScenePayloads.Shot> shots = List.of(
                shotAt(0, 60, SceneDefinition.Transition.CUT),
                shotAt(60, 60, SceneDefinition.Transition.EASE)
        );
        assertEquals(0f, ClientScene.transitionFadeAlpha(0.0, shots), 1e-6f);
        assertEquals(0f, ClientScene.transitionFadeAlpha(59.9, shots), 1e-6f);
        assertEquals(0f, ClientScene.transitionFadeAlpha(60.0, shots), 1e-6f);
        assertEquals(0f, ClientScene.transitionFadeAlpha(60.1, shots), 1e-6f);
    }

    private static ScenePayloads.Shot shotAt(int start, int ticks, SceneDefinition.Transition transition) {
        return new ScenePayloads.Shot(Vec3.ZERO, List.of(), Vec3.ZERO, ScenePayloads.LOOK_PATH, Vec3.ZERO, -1,
                start, ticks, 0, transition.ordinal(), 0f);
    }
}

