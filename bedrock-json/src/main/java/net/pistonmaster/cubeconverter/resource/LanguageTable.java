package net.pistonmaster.cubeconverter.resource;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Translate Bedrock language keys, percent tokens and arguments in an authored language table. */
public record LanguageTable(Map<String, String> entries) {
    private static final Pattern SLOT = Pattern.compile("%{1,2}([1-9][0-9]*)(?:\\$[sd])?|%[sd]");

    public LanguageTable { entries = Map.copyOf(entries); }

    private String find(String key) {
        if (key.isEmpty()) return null;
        String value = entries.get(key);
        return value != null ? value : entries.get(LanguageFile.key(key));
    }

    /** Raw lookup preserves empty values and leaves a missing key unchanged. */
    public String get(String key) {
        String value = find(key);
        return value == null ? key : value;
    }

    public Function<String, String> lookup() { return this::get; }

    public String translate(String key, Object... arguments) {
        return translate(key, Arrays.stream(arguments).map(String::valueOf).toList());
    }

    public String translate(String key, List<String> arguments) {
        return LanguageFile.decode(translate(LanguageFile.encode(key), arguments.stream().map(LanguageFile::encode).toList()));
    }

    /** Preserve malformed UTF-8 bytes through token expansion and argument substitution. */
    public byte[] translate(byte[] key, List<byte[]> arguments) {
        return LanguageTranslations.translate(key, arguments, raw -> {
            String value = find(LanguageFile.decode(raw));
            return value == null ? null : LanguageFile.encode(value);
        });
    }

    /** Single-pass literal substitution including legacy doubled percent slots. For language files use translate. */
    public static String format(String text, List<String> arguments) {
        var matcher = SLOT.matcher(text);
        var result = new StringBuilder();
        int sequential = 0;
        int offset = 0;
        while (matcher.find()) {
            result.append(text, offset, matcher.start());
            String slot = matcher.group(1);
            long index = slot == null ? sequential++ : slot.length() > 10 ? Long.MAX_VALUE : Long.parseLong(slot) - 1;
            result.append(index < arguments.size() ? arguments.get((int) index) : matcher.group());
            offset = matcher.end();
        }
        return result.append(text, offset, text.length()).toString();
    }
}
