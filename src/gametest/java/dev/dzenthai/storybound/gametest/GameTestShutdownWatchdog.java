package dev.dzenthai.storybound.gametest;

import dev.dzenthai.storybound.Storybound;
import java.lang.reflect.Field;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.MultipleTestTracker;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.apache.logging.log4j.LogManager;

/**
 * Keeps a GameTest run from hanging while the server stops: if it still has not stopped a while after the tests
 * finished, the process ends with the server's own exit code (the number of failed required tests). The results are
 * final by then and the test world is deleted before every run. GameTest server only; the mod never ships this.
 */
@Mod.EventBusSubscriber(modid = Storybound.MOD_ID)
public final class GameTestShutdownWatchdog {
    private static final long GRACE_MILLIS = 30_000;

    private GameTestShutdownWatchdog() {}

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        if (!(event.getServer() instanceof GameTestServer server)) {
            return;
        }
        Thread thread = new Thread(() -> watch(server), "storybound-gametest-shutdown-watchdog");
        thread.setDaemon(true);
        thread.start();
    }

    private static void watch(GameTestServer server) {
        try {
            Thread.sleep(GRACE_MILLIS);
        } catch (InterruptedException e) {
            return;
        }
        MultipleTestTracker tracker;
        try {
            tracker = (MultipleTestTracker) field(GameTestServer.class, "testTracker").get(server);
        } catch (ReflectiveOperationException e) {
            Storybound.LOGGER.error("GameTest watchdog: cannot read the test results", e);
            return;
        }
        if (tracker == null || !tracker.isDone()) {
            return;
        }
        int failed = tracker.getFailedRequiredCount();
        Storybound.LOGGER.error("GameTest watchdog: the server is still stopping {} s after the tests finished; ending the process with {} failed required tests",
                GRACE_MILLIS / 1000, failed);
        LogManager.shutdown();
        Runtime.getRuntime().halt(failed);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
