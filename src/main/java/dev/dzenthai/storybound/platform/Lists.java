package dev.dzenthai.storybound.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

/** List helpers Java 17 lacks: the last element, and a reversed copy. */
public final class Lists {
    private Lists() {}

    public static <T> T last(List<T> list) {
        if (list.isEmpty()) {
            throw new NoSuchElementException();
        }
        return list.get(list.size() - 1);
    }

    public static <T> T removeLast(List<T> list) {
        if (list.isEmpty()) {
            throw new NoSuchElementException();
        }
        return list.remove(list.size() - 1);
    }

    /** A reversed copy. */
    public static <T> List<T> reversed(List<T> list) {
        List<T> copy = new ArrayList<>(list);
        java.util.Collections.reverse(copy);
        return copy;
    }
}
