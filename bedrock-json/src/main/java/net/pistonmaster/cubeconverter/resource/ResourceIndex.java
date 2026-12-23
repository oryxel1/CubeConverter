package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A layered identifier index. Decode only requested values and fall back past malformed overrides. */
public final class ResourceIndex<T> {
    public record Source(PackResources.Layer layer, String path, String formatVersion) {}
    public record Entry<T>(Source source, T value) {}

    /** Use the same discovery rules for parsed libraries and byte-backed pack views. */
    public record Type<T>(String directory, String section, ResourceDocument discovery, JsonDecoder<T> decoder) {
        public static <T> Type<T> named(String directory, String section, JsonDecoder<T> decoder) {
            return new Type<>(directory, section, ResourceDocument.named(section), decoder);
        }

        public static <T> Type<T> described(String directory, String section, JsonDecoder<T> decoder) {
            return new Type<>(directory, section, ResourceDocument.single(section), decoder);
        }

        public ResourceLibrary.ResourceSchema<T> schema() {
            return new ResourceLibrary.ResourceSchema<>(section, discovery, (input, library, name) -> decoder.decode(input));
        }
    }

    private record Candidate<T>(Source source, Supplier<T> read) {}
    private final Map<String, List<Candidate<T>>> candidates = new LinkedHashMap<>();
    private final Map<String, Optional<Entry<T>>> cache = new ConcurrentHashMap<>();
    private final Consumer<PackResources.Problem> report;

    ResourceIndex(Consumer<PackResources.Problem> report) { this.report = report; }

    void add(String name, Source source, Supplier<T> read) {
        candidates.computeIfAbsent(name, ignored -> new ArrayList<>()).add(new Candidate<>(source, read));
    }

    void index(Type<T> type, Source source, JsonObject document) {
        type.discovery.read(new JsonInput(document, source.path), new ResourceDocument.Sink() {
            @Override
            public void add(String section, String name, JsonObject value) {
                if (section.equals(type.section))
                    ResourceIndex.this.add(name, source, () -> type.decoder.decode(value, source.path + "/" + name));
            }

            @Override
            public void invalid(JsonInput entry) {
                report.accept(new PackResources.Problem(source.layer.name(), source.path, entry.expected("object")));
            }
        });
    }

    /** Includes names whose definitions have not yet been validated. */
    public Set<String> names() { return Collections.unmodifiableSet(candidates.keySet()); }

    public Optional<Entry<T>> find(String name) {
        if (!candidates.containsKey(name)) return Optional.empty();
        return cache.computeIfAbsent(name, this::resolve);
    }

    public T get(String name) { return find(name).map(Entry::value).orElse(null); }

    private Optional<Entry<T>> resolve(String name) {
        var entries = candidates.get(name);
        for (int i = entries.size() - 1; i >= 0; i--) {
            var entry = entries.get(i);
            try {
                T value = entry.read.get();
                if (value != null) return Optional.of(new Entry<>(entry.source, value));
            } catch (RuntimeException error) {
                report.accept(new PackResources.Problem(entry.source.layer.name(), entry.source.path, error));
            }
        }
        return Optional.empty();
    }

    public Map<String, T> values() {
        var values = new LinkedHashMap<String, T>();
        for (var name : names()) find(name).ifPresent(entry -> values.put(name, entry.value));
        return Collections.unmodifiableMap(values);
    }
}
