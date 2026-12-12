package dev.dzenthai.storybound.platform;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;

/** A particle in one colour, written as an ARGB integer. */
public record ColorParticleOption(ParticleType<ColorParticleOption> type, int color) implements ParticleOptions {

    public static ColorParticleOption create(ParticleType<ColorParticleOption> type, int argb) {
        return new ColorParticleOption(type, argb);
    }

    /** A particle type whose options are a colour. */
    public static ParticleType<ColorParticleOption> type(boolean overrideLimiter) {
        return new ParticleType<>(overrideLimiter, DESERIALIZER) {
            @Override
            public Codec<ColorParticleOption> codec() {
                ParticleType<ColorParticleOption> self = this;
                return Codec.INT.xmap(argb -> new ColorParticleOption(self, argb), ColorParticleOption::color);
            }
        };
    }

    private static final Deserializer<ColorParticleOption> DESERIALIZER = new Deserializer<>() {
        @Override
        public ColorParticleOption fromCommand(ParticleType<ColorParticleOption> type, StringReader reader) throws CommandSyntaxException {
            reader.expect(' ');
            return new ColorParticleOption(type, reader.readInt());
        }

        @Override
        public ColorParticleOption fromNetwork(ParticleType<ColorParticleOption> type, FriendlyByteBuf buffer) {
            return new ColorParticleOption(type, buffer.readInt());
        }
    };

    public float getRed() {
        return (color >> 16 & 0xFF) / 255.0F;
    }

    public float getGreen() {
        return (color >> 8 & 0xFF) / 255.0F;
    }

    public float getBlue() {
        return (color & 0xFF) / 255.0F;
    }

    public float getAlpha() {
        return (color >>> 24) / 255.0F;
    }

    @Override
    public ParticleType<?> getType() {
        return type;
    }

    @Override
    public void writeToNetwork(FriendlyByteBuf buffer) {
        buffer.writeInt(color);
    }

    @Override
    public String writeToString() {
        return BuiltInRegistries.PARTICLE_TYPE.getKey(type) + " " + color;
    }
}
