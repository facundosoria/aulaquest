package ar.edu.utn.frc.tup.p4.assessment.session.web;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

/** Reads the authenticated attempt identity propagated for a request. */
public interface RequestAttemptIdentityPort {

    /**
     * Resolves the attempt identifier ({@code aid}) for an incoming request.
     * @param request servlet request carrying gateway-propagated identity
     * @return the attempt id, or empty when the request has no assessment identity
     */
    Optional<String> attemptId(HttpServletRequest request);
}
