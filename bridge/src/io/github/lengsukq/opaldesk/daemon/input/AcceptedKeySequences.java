package io.github.lengsukq.opaldesk.daemon.input;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Records only accepted initial presses. Caller serializes injection and release. */
final class AcceptedKeySequences<T> {
    static final class Key {
        final int device, code, scan;
        Key(int device, int code, int scan) {
            this.device = device; this.code = code; this.scan = scan;
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Key)) return false;
            Key k = (Key) other;
            return device == k.device && code == k.code && scan == k.scan;
        }
        @Override public int hashCode() { return Objects.hash(device, code, scan); }
    }
    private final Map<Key, T> held = new HashMap<>();
    T get(Key key) { return held.get(key); }
    void accept(Key key, T target) { held.put(key, target); }
    T finish(Key key) { return held.remove(key); }
    List<Map.Entry<Key, T>> drain(Predicate<T> predicate) {
        List<Map.Entry<Key, T>> removed = new ArrayList<>();
        held.entrySet().removeIf(entry -> {
            if (!predicate.test(entry.getValue())) return false;
            removed.add(new java.util.AbstractMap.SimpleImmutableEntry<>(entry));
            return true;
        });
        return removed;
    }
}
