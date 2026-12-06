package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Frontend a Java challenge declares next to its backend stack.
 * The definitive value lives in the challenge type (HU25-A); until then
 * {@link FrontendKindPort} supplies it. {@link #NONE} is the default and
 * protects existing challenges. Constant names are a stable contract.
 */
public enum FrontendKind {

    /** The challenge has no frontend. */
    NONE,

    /** An Angular application. */
    ANGULAR,

    /** A TypeScript application without a framework. */
    TYPESCRIPT,

    /** A JavaScript application without a framework. */
    JAVASCRIPT,

    /** Static files served as they are. */
    STATIC;

    /** Value used whenever nothing declares a frontend. */
    public static final FrontendKind DEFAULT = NONE;

    /** Default port of {@code ng serve}. */
    private static final int ANGULAR_PORT = 4200;

    /** Default port of the Vite dev server. */
    private static final int VITE_PORT = 5173;

    /**
     * Values used by the HTTP catalog response.
     * @return supported frontend names in stable wire order
     */
    public static List<String> wireValues() {
        return Arrays.stream(values()).map(kind -> kind.name().toLowerCase(Locale.ROOT)).toList();
    }

    /**
     * Language whose configuration section holds the toolchain of this kind.
     * @return JavaScript or TypeScript; empty for {@link #NONE}
     */
    public Optional<ProgrammingLanguage> toolchainLanguage() {
        return switch (this) {
            case NONE -> Optional.empty();
            case JAVASCRIPT, STATIC -> Optional.of(ProgrammingLanguage.JAVASCRIPT);
            case ANGULAR, TYPESCRIPT -> Optional.of(ProgrammingLanguage.TYPESCRIPT);
        };
    }

    /**
     * Port the dev server of this kind listens on inside the frontend toolchain. The
     * values are the defaults measured in the HU24-A spike: {@code ng serve} for
     * Angular and Vite for the rest. The kinds without a framework share Vite's port
     * until the challenge templates (HU25-B) fix theirs.
     * @return the port; empty for {@link #NONE}, which has no dev server
     */
    public OptionalInt devServerPort() {
        return switch (this) {
            case NONE -> OptionalInt.empty();
            case ANGULAR -> OptionalInt.of(ANGULAR_PORT);
            case TYPESCRIPT, JAVASCRIPT, STATIC -> OptionalInt.of(VITE_PORT);
        };
    }

    /**
     * Resolves a kind from a stored name, ignoring case and surrounding blanks.
     * @param storedName the stored name, may be null
     * @return the matching kind, {@link #DEFAULT} if unknown; never null
     */
    public static FrontendKind fromStoredName(String storedName) {
        if (storedName == null) {
            return DEFAULT;
        }
        String normalized = storedName.trim();
        for (FrontendKind kind : values()) {
            if (kind.name().equalsIgnoreCase(normalized)) {
                return kind;
            }
        }
        return DEFAULT;
    }
}
