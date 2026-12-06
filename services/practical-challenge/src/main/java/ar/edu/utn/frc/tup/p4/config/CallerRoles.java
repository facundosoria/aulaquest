package ar.edu.utn.frc.tup.p4.config;

import org.springframework.security.core.Authentication;

import java.util.Set;

/**
 * Reads the role of the caller from the authorities the gateway identity
 * filter built. It is the one place that decides whether a caller is limited
 * to their own attempts, so the endpoints that need it agree.
 */
public final class CallerRoles {

    /**
     * Authority granted to a caller with the student role.
     */
    private static final String STUDENT_AUTHORITY = "ROLE_STUDENT";

    /**
     * Authority granted to a caller with the professor role.
     */
    private static final String PROFESSOR_AUTHORITY = "ROLE_PROFESSOR";

    /**
     * Authority granted to a caller that is another microservice.
     */
    private static final String MS_AUTHORITY = "ROLE_MS";

    private CallerRoles() {
    }

    /**
     * Tells whether the caller is restricted to their own attempts. A caller
     * with both roles is not: the professor role wins.
     * @param authentication the caller
     * @return {@code true} for a student who is not also a professor
     */
    public static boolean isStudentOnly(Authentication authentication) {
        boolean student = has(authentication, STUDENT_AUTHORITY);
        return student && !has(authentication, PROFESSOR_AUTHORITY);
    }

    /**
     * Tells whether the caller is another microservice (the {@code MS} role),
     * analogous to {@link #isStudentOnly}: the one place that decides it, so
     * every endpoint that needs to treat a service caller specially agrees.
     * @param authentication the caller
     * @return {@code true} for a caller granted the {@code MS} role
     */
    public static boolean isMs(Authentication authentication) {
        return has(authentication, MS_AUTHORITY);
    }

    /**
     * Tells whether the caller has at least one of the given roles.
     * @param authentication the caller
     * @param roles role names without the {@code ROLE_} prefix, such as {@code ADMIN}
     * @return {@code true} when the caller is granted any of them
     */
    public static boolean hasAnyRole(Authentication authentication, Set<String> roles) {
        return roles.stream().anyMatch(role -> has(authentication, "ROLE_" + role));
    }

    private static boolean has(Authentication authentication, String authority) {
        return authentication.getAuthorities().stream()
                .anyMatch(granted -> authority.equals(granted.getAuthority()));
    }
}
