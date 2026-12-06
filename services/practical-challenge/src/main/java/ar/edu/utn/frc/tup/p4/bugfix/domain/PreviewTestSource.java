package ar.edu.utn.frc.tup.p4.bugfix.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/** Where the tests of an editor preview come from. */
public enum PreviewTestSource {

    /** Private tests of the last saved tests commit. */
    SAVED,
    /** Complete authoring snapshot, tests and grading included. */
    DRAFT;

    /**
     * Reads the wire value; a missing one keeps the saved-tests behavior.
     * @param value {@code saved} or {@code draft}, case-insensitive, may be null
     * @return the matching source
     */
    @JsonCreator
    public static PreviewTestSource fromWire(String value) {
        if (value == null || value.isBlank()) {
            return SAVED;
        }
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Wire value of this source.
     * @return lower-case name
     */
    @JsonValue
    public String wire() {
        return name().toLowerCase(Locale.ROOT);
    }
}
