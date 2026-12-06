package com.utn.tpi.roadmap.models;

import java.util.Locale;

/** Why the Engine asks the gate: to open an attempt or just to look. */
public enum GateIntent {
    /** The Engine will open an attempt if approved (the default). */
    START,
    /** Read-only lookup: no attempt is opened, nothing is recorded. */
    PREVIEW;

    /**
     * Reads the {@code intent} query value.
     * Absent means START (backward compatible); an unknown value means
     * PREVIEW, so a typo can never lock a node by mistake.
     * @param value raw query value, may be {@code null}
     * @return the intent
     */
    public static GateIntent parse(String value) {
        if (value == null || value.isBlank()) {
            return START;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return PREVIEW;
        }
    }
}
