package net.pistonmaster.cubeconverter.resource;

import java.util.List;

/** A selected variant over the base pack. Writes never change the input store. */
public final class PackView<T> implements PackFiles<T> {
    private final PackOverlay<T> overlay;
    private final PackLayout layout;

    PackView(PackFiles<T> source, PackLayout layout) {
        this.overlay = new PackOverlay<>(source, "");
        this.layout = layout;
    }

    @Override public String selectedSubpack() { return layout.folder(); }
    @Override public PackFiles<T> source() { return overlay.effectiveSource(); }
    @Override public T get(String path) { return layout.get(path, overlay::get); }

    @Override public boolean contains(String path) {
        return layout.get(path, file -> overlay.contains(file) ? Boolean.TRUE : null) != null;
    }

    @Override public List<String> files() {
        return List.copyOf(layout.files(overlay.files()).keySet());
    }

    @Override public boolean put(String path, T value) {
        String target = layout.physicalPath(path);
        boolean existed = contains(path);
        overlay.put(target, value);
        return existed;
    }
}
