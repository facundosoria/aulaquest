package ar.edu.utn.frc.tup.p4.shared.events;

import java.util.UUID;

/**
 * Who caused an attempt closure, published as {@code performed_by_user_id}
 * and {@code performed_by_role}.
 *
 * @param userId user that caused the closure; null for system closures
 * @param role {@code STUDENT}, {@code PROFESSOR}, {@code ADMIN} or {@code SYSTEM}
 */
public record ClosurePerformer(UUID userId, String role) {

    /** Student that took the attempt. */
    public static final String ROLE_STUDENT = "STUDENT";
    /** Professor that annulled the attempt. */
    public static final String ROLE_PROFESSOR = "PROFESSOR";
    /** Administrator that annulled the attempt. */
    public static final String ROLE_ADMIN = "ADMIN";
    /** Closure triggered by the service itself, such as the expiration sweep. */
    public static final String ROLE_SYSTEM = "SYSTEM";

    /**
     * Closure caused by the student.
     *
     * @param studentId student that took the attempt
     * @return student performer
     */
    public static ClosurePerformer student(UUID studentId) {
        return new ClosurePerformer(studentId, ROLE_STUDENT);
    }

    /**
     * Closure caused by a professor or an administrator.
     *
     * @param userId user that annulled the attempt
     * @param admin whether the user acted as administrator
     * @return staff performer
     */
    public static ClosurePerformer staff(UUID userId, boolean admin) {
        return new ClosurePerformer(userId, admin ? ROLE_ADMIN : ROLE_PROFESSOR);
    }

    /**
     * Closure triggered by the service without a user.
     *
     * @return system performer
     */
    public static ClosurePerformer system() {
        return new ClosurePerformer(null, ROLE_SYSTEM);
    }
}
