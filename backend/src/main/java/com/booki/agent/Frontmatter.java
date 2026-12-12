package com.booki.agent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tiny subset of YAML frontmatter BooKI's Markdown uses: flat
 * {@code key: value} lines between two {@code ---}. Shared by agents and skills.
 */
public record Frontmatter(Map<String, String> fields, String body) {

    private static final Pattern BLOCK = Pattern.compile("\\A\\s*---\\s*\\R(.*?)\\R---\\s*(?:\\R|\\z)", Pattern.DOTALL);

    public static Frontmatter read(String content) {
        String text = content == null ? "" : content;
        Matcher m = BLOCK.matcher(text);
        if (!m.find()) {
            return new Frontmatter(Map.of(), text.strip());
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (String line : m.group(1).split("\\R")) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                fields.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
            }
        }
        return new Frontmatter(fields, text.substring(m.end()).strip());
    }

    public String get(String key) {
        String value = fields.get(key);
        return value == null || value.isEmpty() ? null : value;
    }
}
