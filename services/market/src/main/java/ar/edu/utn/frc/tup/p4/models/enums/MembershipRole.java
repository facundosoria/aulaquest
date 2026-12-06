package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Role of a user in a cohort as Cursos reports it in the {@code role}
 * of a membership reply (US-7343 T01).
 *
 * <p>It grants nothing by itself: the access Mercado gives is
 * {@link CourseMembership}, derived from this role. An unrecognized
 * value is absent, which means "not a member".</p>
 */
public enum MembershipRole {

    /**
     * Student enrolled in the cohort.
     */
    STUDENT,

    /**
     * Professor assigned to the cohort.
     */
    PROFESSOR,

    /**
     * Professor assigned to the cohort who may only read.
     */
    PROFESSOR_READ_ONLY,

    /**
     * Platform manager assigned to the cohort.
     */
    GESTOR;

    /**
     * Exact, case-sensitive lookup from wire value to role.
     */
    private static final Map<String, MembershipRole> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));

    /**
     * Parses a wire role. Surrounding whitespace is trimmed and the
     * rest must equal a constant name exactly, with the same case.
     *
     * @param value wire value, may be {@code null}
     * @return the role, or empty when missing, blank or unrecognized
     */
    public static Optional<MembershipRole> fromWire(String value) {
        return value == null ? Optional.empty() : Optional.ofNullable(BY_NAME.get(value.trim()));
    }
}
