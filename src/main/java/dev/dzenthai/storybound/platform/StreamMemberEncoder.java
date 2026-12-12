package dev.dzenthai.storybound.platform;

/** An encoder written as the value's own method: {@code value.write(buffer)}. */
@FunctionalInterface
public interface StreamMemberEncoder<B, V> {
    void encode(V value, B buffer);
}
