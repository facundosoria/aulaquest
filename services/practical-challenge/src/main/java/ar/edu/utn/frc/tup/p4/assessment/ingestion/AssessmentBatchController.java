package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;

/** Private assessment route for CON-202 client batch ingestion. */
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions")
public class AssessmentBatchController {

    /** Event verification and append application service. */
    private final AssessmentBatchIngestionService ingestionService;

    /**
     * Creates the assessment batch controller.
     *
     * @param service batch verification/application service
     */
    public AssessmentBatchController(AssessmentBatchIngestionService service) {
        this.ingestionService = service;
    }

    /**
     * Accepts a signed session batch after pre-body token authentication.
     *
     * @param batch signed client batch from the request body
     * @param principal authenticated session context from the session-token filter
     * @return receipt returned by the evidence store
     */
    @AssessmentSessionScope("INGEST")
    @PostMapping("/{sessionId}/batches")
    public AssessmentBatchReceiptResponse append(@RequestBody AssessmentBatch batch,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        AuthenticatedAssessmentSession session = new AuthenticatedAssessmentSession(principal.sessionId(),
                principal.deviceKeyId(), principal.devicePublicKey());
        return AssessmentBatchReceiptResponse.from(ingestionService.ingest(session, batch));
    }
}
