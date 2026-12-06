package ar.edu.utn.frc.tup.p4.clients;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Organization a call to a peer service (Cursos, Accounting) is made for when
 * there is no HTTP request to read it from, as in the listeners and jobs that
 * revalidate an order after it was placed, or when the caller states it
 * explicitly. The organization comes from the stored row, never from a
 * payload the caller controls, and it is the one the service token of the
 * call is requested for. It is bound to the current thread only for the
 * duration of {@link #runAs}.
 */
public final class CourseCallOrganization {

    /**
     * Organization bound to the current thread, if any.
     */
    private static final ThreadLocal<UUID> BOUND = new ThreadLocal<>();

    private CourseCallOrganization() {
    }

    /**
     * Runs a call to Cursos on behalf of an organization.
     *
     * @param organizationId organization that owns the data being checked
     * @param call the call to run
     * @param <T> result type
     * @return the result of the call
     */
    public static <T> T runAs(UUID organizationId, Supplier<T> call) {
        UUID previous = BOUND.get();
        BOUND.set(organizationId);
        try {
            return call.get();
        } finally {
            if (previous == null) {
                BOUND.remove();
            } else {
                BOUND.set(previous);
            }
        }
    }

    /**
     * Organization bound to the current thread.
     *
     * @return the organization, or empty when none is bound
     */
    public static Optional<String> current() {
        return Optional.ofNullable(BOUND.get()).map(UUID::toString);
    }
}
