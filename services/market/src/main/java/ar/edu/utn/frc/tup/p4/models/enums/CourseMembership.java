package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Objects;

/**
 * Effective access level of a user in a course, derived from the role
 * Cursos reports (US-5202 T01, US-7343 T01).
 *
 * <p>The constant is the access the user really has, not the raw wire role
 * ({@link MembershipRole}): write access is granted only when the role
 * permits it and the reply does not say {@code can_write=false}.
 * {@link #of(MembershipRole, Boolean)} is the single place where that rule
 * lives. Every constant states its three flags
 * explicitly, so a constant added later grants nothing until someone decides
 * what it grants (fail closed).</p>
 */
public enum CourseMembership {

    /**
     * Student enrolled in the course.
     */
    STUDENT(true, false, false),

    /**
     * Platform manager assigned to the course, with write access.
     */
    GESTOR(false, true, true),

    /**
     * Professor assigned to the course, with write access.
     */
    PROFESSOR(false, true, true),

    /**
     * Professor assigned to the course who may read but not write.
     */
    PROFESSOR_READ_ONLY(false, true, false);

    /**
     * Whether this membership is an enrollment as a student.
     */
    private final boolean enrolled;

    /**
     * Whether this membership belongs to the course staff.
     */
    private final boolean instructor;

    /**
     * Whether this membership may change the course offer.
     */
    private final boolean write;

    /**
     * Creates a membership with its three access flags stated explicitly.
     *
     * @param enrolledFlag   whether it is an enrollment as a student
     * @param instructorFlag whether it belongs to the course staff
     * @param writeFlag      whether it may change the course offer
     */
    CourseMembership(boolean enrolledFlag, boolean instructorFlag, boolean writeFlag) {
        this.enrolled = enrolledFlag;
        this.instructor = instructorFlag;
        this.write = writeFlag;
    }

    /**
     * Tells whether the user is enrolled in the course as a student.
     *
     * @return {@code true} only for {@link #STUDENT}
     */
    public boolean isEnrolled() {
        return enrolled;
    }

    /**
     * Tells whether the user is part of the course staff and may read its
     * management data.
     *
     * @return {@code true} for {@link #GESTOR}, {@link #PROFESSOR} and
     *         {@link #PROFESSOR_READ_ONLY}
     */
    public boolean isInstructor() {
        return instructor;
    }

    /**
     * Tells whether the user may change the course offer.
     *
     * @return {@code true} for {@link #GESTOR} and {@link #PROFESSOR}
     */
    public boolean hasWriteAccess() {
        return write;
    }

    /**
     * Derives the access Mercado gives from a parsed Cursos role
     * (US-7343 T01).
     *
     * <p>Every role maps explicitly, with no default branch: a role added
     * to {@link MembershipRole} does not compile until its access is
     * decided. An explicit {@code canWrite} of {@code false} narrows a staff
     * role that could write to {@link #PROFESSOR_READ_ONLY}; {@code null} or
     * {@code true} leave it as it is, so a flag never widens access.</p>
     *
     * @param role     role reported by Cursos, never {@code null}
     * @param canWrite {@code can_write} of the reply, may be {@code null}
     * @return the effective membership
     * @throws NullPointerException when {@code role} is {@code null}
     */
    public static CourseMembership of(MembershipRole role, Boolean canWrite) {
        CourseMembership base = switch (Objects.requireNonNull(role, "role")) {
            case STUDENT -> STUDENT;
            case GESTOR -> GESTOR;
            case PROFESSOR -> PROFESSOR;
            case PROFESSOR_READ_ONLY -> PROFESSOR_READ_ONLY;
        };
        if (base.instructor && base.write && Boolean.FALSE.equals(canWrite)) {
            return PROFESSOR_READ_ONLY;
        }
        return base;
    }
}
