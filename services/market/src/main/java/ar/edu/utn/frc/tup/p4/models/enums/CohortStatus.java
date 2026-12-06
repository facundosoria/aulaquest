package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Status of a course cohort as Cursos reports it in the
 * {@code cohort_status} of a membership reply (US-7343 T01).
 *
 * <p>It only informs: whether the market of the cohort is enabled is
 * decided by its consumer. An unrecognized value is absent, never a
 * default status.</p>
 */
public enum CohortStatus {

    /**
     * Cohort being prepared, not open to students yet.
     */
    DRAFT,

    /**
     * Cohort in progress.
     */
    ACTIVE,

    /**
     * Cohort closed.
     */
    ARCHIVED;

    /**
     * Exact, case-sensitive lookup from wire value to status.
     */
    private static final Map<String, CohortStatus> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));

    /**
     * Parses a wire status. Surrounding whitespace is trimmed and the
     * rest must equal a constant name exactly, with the same case.
     *
     * @param value wire value, may be {@code null}
     * @return the status, or empty when missing, blank or unrecognized
     */
    public static Optional<CohortStatus> fromWire(String value) {
        return value == null ? Optional.empty() : Optional.ofNullable(BY_NAME.get(value.trim()));
    }
}
