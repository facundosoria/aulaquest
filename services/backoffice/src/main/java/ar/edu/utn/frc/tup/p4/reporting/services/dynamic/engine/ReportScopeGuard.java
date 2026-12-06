package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the scope of a dynamic report (US-15) before anything is read.
 * The shared {@link ReportScopeResolver} decides it without opening the
 * report transaction; the runner applies the authorized scope to its reads.
 */
@Component
@RequiredArgsConstructor
public class ReportScopeGuard {

    /** Shared resolver of the report scope before the read transaction. */
    private final ReportScopeResolver resolver;

    /**
     * Resolves the data the caller may read; a denial answers 403.
     *
     * @param requestedCourseId course asked for, or null for the platform
     * @return the scope the report may read, not yet applied
     */
    public ReportScope resolve(String requestedCourseId) {
        return resolver.resolveUnapplied(requestedCourseId);
    }

    /**
     * Gives the id of the caller, e.g. to find the templates it owns.
     *
     * @return the user id the Gateway authenticated
     */
    public String callerId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("There is no authenticated caller");
        }
        return authentication.getName();
    }
}
