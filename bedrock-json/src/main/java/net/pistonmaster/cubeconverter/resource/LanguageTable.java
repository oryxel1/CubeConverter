package net.pistonmaster.cubeconverter.resource;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Translate authored keys and replace positional or sequential slots once. Arguments are literal text. */
public record LanguageTable(Map<String, String> entries) {
    private static final Pattern SLOT = Pattern.compile("%%([1-9][0-9]*)|%[sd]");

    public LanguageTable { entries = Map.copyOf(entries); }

    public String translate(String key, List<String> arguments) {
        String text = entries.get(LanguageFile.key(key));
        return text == null ? key : format(text, arguments);
    }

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
