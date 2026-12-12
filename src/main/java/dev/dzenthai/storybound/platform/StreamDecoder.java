package dev.dzenthai.storybound.platform;

@FunctionalInterface
public interface StreamDecoder<B, V> {
    V decode(B buffer);
}
