package dev.dzenthai.storybound;

/** The game's registries for unit tests that touch them: even a registry key needs the game bootstrapped first. */
public final class TestBootstrap {
    private TestBootstrap() {}

    public static synchronized void ensure() {
        net.minecraft.SharedConstants.tryDetectVersion();
        try {
            net.minecraft.server.Bootstrap.bootStrap();
        } catch (ExceptionInInitializerError e) {
            // Forge's network set-up, the last step, needs the mod loader's event transformer, which plain JUnit
            // lacks; the registries are ready before it.
            if (!e.getStackTrace()[0].getClassName().startsWith("net.minecraftforge.network.")) {
                throw e;
            }
        }
    }
}
