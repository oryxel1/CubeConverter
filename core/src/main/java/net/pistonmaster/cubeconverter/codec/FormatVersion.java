package net.pistonmaster.cubeconverter.codec;

/** Numeric format versions compare by component, so 1.10 sorts after 1.9. */
public record FormatVersion(int major, int minor, int patch) implements Comparable<FormatVersion> {
    public FormatVersion {
        if (major < 0 || minor < 0 || patch < 0) throw new IllegalArgumentException("Negative version component");
    }

    public static FormatVersion parse(String value) {
        var parts = value.split("\\.", -1);
        if (parts.length != 3) throw new IllegalArgumentException("Expected major.minor.patch");
        return new FormatVersion(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
    }

    @Override public int compareTo(FormatVersion other) {
        int order = Integer.compare(major, other.major);
        if (order == 0) order = Integer.compare(minor, other.minor);
        return order == 0 ? Integer.compare(patch, other.patch) : order;
    }

    @Override public String toString() { return major + "." + minor + "." + patch; }
}
