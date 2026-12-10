package io.jam.tool;

import java.util.Locale;

/** Maximum side effect a tool may cause, ordered from read-only to irreversible. */
public enum ToolPermission {
    READ,
    WRITE,
    IRREVERSIBLE;

    public boolean allows(ToolPermission required) {
        return ordinal() >= required.ordinal();
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ToolPermission parse(String value) {
        if (value == null || value.isBlank()) {
            return READ;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown tool permission '" + value + "'; expected read/write/irreversible", e);
        }
    }
}
