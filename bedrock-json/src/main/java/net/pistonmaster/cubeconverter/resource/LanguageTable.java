package net.pistonmaster.cubeconverter.resource;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Translate Bedrock language keys, percent tokens and arguments in an authored language table. */
public record LanguageTable(Map<String, String> entries) {
    private static final Pattern SLOT = Pattern.compile("%{1,2}([1-9][0-9]*)(?:\\$[sd])?|%[sd]");

    public LanguageTable { entries = Map.copyOf(entries); }

    public String translate(String key, List<String> arguments) {
        byte[] translated = LanguageTranslations.translate(LanguageFile.encode(key),
                arguments.stream().map(LanguageFile::encode).toList(), raw -> {
                    String name = LanguageFile.decode(raw);
                    String value = entries.get(name);
                    if (value == null) value = entries.get(LanguageFile.key(name));
                    return value == null ? null : LanguageFile.encode(value);
                });
        return LanguageFile.decode(translated);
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
