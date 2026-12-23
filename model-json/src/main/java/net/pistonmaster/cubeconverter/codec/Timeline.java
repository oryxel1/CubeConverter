package net.pistonmaster.cubeconverter.codec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;

/** Sort by numeric time without discarding spellings or reordering equal-time entries. */
public final class Timeline {
    private Timeline() {}

    private enum Layout { ORDERED, EVENTS, FRAMES }
    private record Entry(String key, float time, JsonInput value) {}

    public static <V, T> JsonDecoder<List<T>> ordered(JsonDecoder<Float> keys, JsonDecoder<V> values,
                                                       JsonDecoder.KeyedEntry<Float, V, T> entry) {
        return decoder(keys, (key, time) -> values.map(value -> entry.create(key, time, value)),
                Layout.ORDERED, Integer.MAX_VALUE, Float.POSITIVE_INFINITY);
    }

    @FunctionalInterface
    public interface AtTime<T> {
        JsonDecoder<T> at(float time);
    }

    public static <T> JsonDecoder<List<T>> events(JsonDecoder<Float> keys, AtTime<T> event, int limit, float maxTime) {
        return decoder(keys, (key, time) -> event.at(time), Layout.EVENTS, limit, maxTime);
    }

    public static <T> JsonDecoder<List<T>> frames(JsonDecoder<Float> keys, AtTime<T> frame, int limit, float maxTime) {
        return decoder(keys, (key, time) -> frame.at(time), Layout.FRAMES, limit, maxTime);
    }

    private static <T> JsonDecoder<List<T>> decoder(JsonDecoder<Float> keys,
            BiFunction<String, Float, JsonDecoder<T>> schema, Layout layout,
            int limit, float maxTime) {
        var entries = JsonCodecs.INPUT.keyedEntries(keys, Entry::new);
        return in -> {
            if (in.object().size() > limit) throw in.expected("at most " + limit + " times");
            var sorted = new ArrayList<>(entries.decode(in));
            sorted.sort(Comparator.comparingDouble(Entry::time));
            var result = new ArrayList<T>();
            Entry previous = null;
            for (var entry : sorted) {
                var value = entry.value;
                if (entry.time > maxTime) throw value.expected("time at most " + maxTime);
                if (layout == Layout.FRAMES && previous != null && Float.compare(previous.time, entry.time) == 0)
                    throw value.expected("unique time");
                previous = entry;
                var decoder = schema.apply(entry.key, entry.time);
                if (layout == Layout.EVENTS && value.value().isJsonArray()) {
                    result.addAll(decoder.list(0, limit - result.size()).decode(value));
                } else {
                    if (result.size() >= limit) throw value.expected("at most " + limit + " entries");
                    result.add(decoder.decode(value));
                }
            }
            return List.copyOf(result);
        };
    }
}
