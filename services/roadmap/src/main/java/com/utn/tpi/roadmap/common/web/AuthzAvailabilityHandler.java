package com.utn.tpi.roadmap.common.web;

import ar.edu.utn.frc.tup.p4.authz.UsersUnavailableException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps a Users outage to the platform Problem Details contract. */
@RestControllerAdvice
@RequiredArgsConstructor
public class AuthzAvailabilityHandler {

    /** Roadmap authorization error writer. */
    private final RoadmapAuthzErrorResponder errors;

    /**
     * Returns 503 authz.unavailable when Users cannot resolve permissions.
     * @return Problem Details response
     */
    @ExceptionHandler(UsersUnavailableException.class)
    public ResponseEntity<?> unavailable() {
        return errors.unavailable();
    }
}
