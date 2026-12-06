package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * Classification of the parameters a downloaded file holds: the tab of the
 * catalog the admin exports.
 */
public enum ParameterExportType {

    /** Parameters of the whole platform, the "system" tab. */
    SYSTEM,

    /** Parameters a course may override, the "course" tab. */
    COURSE;

    /**
     * Reads a type name, ignoring case and surrounding blanks.
     *
     * @param text type name, e.g. "system"
     * @return the type, or empty when the text is blank or unknown
     */
    public static Optional<ParameterExportType> parse(final String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        final String name = text.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values()).filter(type -> type.name().equals(name)).findFirst();
    }

    /**
     * Tells whether a parameter of the given classification belongs to this
     * type.
     *
     * @param parameterType classification of the parameter, SYSTEM or COURSE
     * @return true when the classification is this type; false when it is null
     */
    public boolean includes(final String parameterType) {
        return name().equalsIgnoreCase(parameterType);
    }

    /**
     * Lowercase name, the fragment of the file name.
     *
     * @return the name in lowercase, e.g. "system"
     */
    public String fileSlug() {
        return name().toLowerCase(Locale.ROOT);
    }
}
