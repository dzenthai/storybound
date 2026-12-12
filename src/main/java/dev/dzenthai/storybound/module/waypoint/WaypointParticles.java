package dev.dzenthai.storybound.module.waypoint;

import dev.dzenthai.storybound.Storybound;
import java.util.function.Supplier;
import dev.dzenthai.storybound.platform.ColorParticleOption;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;

/**
 * The trail's particles, each in a colour, the waypoint's, which the client draws glowing: {@code storybound:trail}, a
 * mote rising from a step (the client's {@code TrailParticle}), and {@code storybound:trail_wisp}, a puff drifting
 * along the trail ({@code WispParticle}). Registered on both sides, as every particle type is, though only clients
 * make them.
 */
public final class WaypointParticles {
    private static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, Storybound.MOD_ID);

    public static final Supplier<ParticleType<ColorParticleOption>> TRAIL = PARTICLES.register("trail", () -> ColorParticleOption.type(true));
    public static final Supplier<ParticleType<ColorParticleOption>> WISP = PARTICLES.register("trail_wisp", () -> ColorParticleOption.type(true));

    private WaypointParticles() {}

    public static void register(IEventBus modBus) {
        PARTICLES.register(modBus);
    }
}
