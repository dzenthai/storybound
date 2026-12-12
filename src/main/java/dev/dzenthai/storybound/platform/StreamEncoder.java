package dev.dzenthai.storybound.platform;

@FunctionalInterface
public interface StreamEncoder<B, V> {
    void encode(B buffer, V value);
}
