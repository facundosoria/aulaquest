package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.RunObservationService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationRequest;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Session-token route of the desktop app (CON-104, TML-003): the trusted app
 * registers a finished run it observed, and the server stores it as its own
 * {@code RUN_FINISHED} fact for corroboration. The session comes from the token,
 * never from the body; the route needs the {@code INGEST} scope.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions")
@RequiredArgsConstructor
public class RunObservationController {

    /**
     * Registration use case.
     */
    private final RunObservationService service;

    /**
     * Registers one finished run of the session of the token.
     * @param sessionId the session named by the path
     * @param request the run facts the app reported
     * @param principal the authenticated session context
     * @return the stored run and when the server observed it
     */
    @PostMapping("/{sessionId}/runs")
    public ResponseEntity<RunObservationResponse> observe(@PathVariable UUID sessionId,
            @Valid @RequestBody RunObservationRequest request,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        if (!principal.sessionId().equals(sessionId)) {
            throw new AssessmentAccessDeniedException();
        }
        return ResponseEntity.accepted().body(service.observe(sessionId, request));
    }
}
