package net.pistonmaster.cubeconverter.codec;

record SizeRange(int min, int max) {
    SizeRange {
        if (min < 0 || min > max) throw new IllegalArgumentException("Invalid size range");
    }

    void check(int size, String path) {
        if (size < min || size > max)
            throw new CodecException(path, "Expected size in [" + min + ", " + max + "], found " + size);
    }
}
