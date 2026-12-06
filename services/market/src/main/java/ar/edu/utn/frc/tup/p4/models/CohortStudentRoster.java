package ar.edu.utn.frc.tup.p4.models;

import java.util.List;

/**
 * The students of a cohort as Cursos lists them (US-9478).
 *
 * <p>When {@code available} is {@code false} Cursos gave no list and
 * {@code students} is empty: the caller must not read it as "the cohort has
 * no students".</p>
 *
 * @param available whether Cursos gave the list
 * @param students  the students; empty when not available
 */
public record CohortStudentRoster(boolean available, List<CohortStudent> students) {

    /**
     * The answer used when Cursos gave no list.
     */
    private static final CohortStudentRoster UNAVAILABLE =
            new CohortStudentRoster(false, List.of());

    /**
     * Returns the answer for a Cursos that gave no list.
     *
     * @return the unavailable roster, with no students
     */
    public static CohortStudentRoster unavailable() {
        return UNAVAILABLE;
    }
}
