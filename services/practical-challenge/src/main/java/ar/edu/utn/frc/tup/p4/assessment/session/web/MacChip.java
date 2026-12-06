package ar.edu.utn.frc.tup.p4.assessment.session.web;

import java.util.Arrays;
import java.util.Optional;

/**
 * The kind of Mac an installer command is for. The launch page shows one command per kind, so a student
 * sees which app they install, and each installer refuses to run on the other kind of Mac.
 */
@SuppressWarnings("PMD.CommentSize")
public enum MacChip {

    /** A Mac with an Apple chip (M1 and later). */
    APPLE("apple"),

    /** A Mac with an Intel processor. */
    INTEL("intel");

    /** Name used in the installer route and in the script. */
    private final String routeName;

    MacChip(String name) {
        this.routeName = name;
    }

    /**
     * Gives the name used in the installer route and in the script.
     * @return {@code apple} or {@code intel}
     */
    public String id() {
        return routeName;
    }

    /**
     * Finds the chip with this name.
     * @param name {@code apple} or {@code intel}
     * @return the chip, or empty for any other name
     */
    public static Optional<MacChip> of(String name) {
        return Arrays.stream(values()).filter(chip -> chip.routeName.equals(name)).findFirst();
    }
}
