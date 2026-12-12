package com.booki.agent;

import java.util.Map;

/** The languages a session can run in. Anything else falls back to English. */
public final class Languages {

    private static final Map<String, String> NAMES = Map.of("en", "English", "es", "Spanish", "fr", "French");

    private Languages() {
    }

    /** A supported code, or "en". */
    public static String resolve(String code) {
        return code != null && NAMES.containsKey(code) ? code : "en";
    }

    /** "Spanish" for "es"; English for anything unknown. */
    public static String name(String code) {
        return NAMES.get(resolve(code));
    }
}
