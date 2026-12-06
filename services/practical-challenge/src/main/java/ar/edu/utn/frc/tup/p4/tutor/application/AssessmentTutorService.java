package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Maps assessment identity to the durable tutor request ledger. */
@Service
public class AssessmentTutorService {
    /** Authenticated request orchestration. */
    private final TutorMessageService messages;

    /** @param messageService durable tutor use case */
    public AssessmentTutorService(TutorMessageService messageService) {
        this.messages = messageService;
    }

    /**
     * Lists the material the learner of the session can pick for the tutor:
     * the unit of the attempt and the previous ones, from the attempt bound
     * to the token.
     * @param principal authenticated assessment identity
     * @return the selectable documents, empty when the attempt has no cohort
     */
    public List<TutorMaterial> listMaterials(SessionPrincipal principal) {
        return messages.listMaterials(principal.attemptId(), principal.studentId(), null);
    }

    /**
     * Sends or replays a question using a session-scoped upstream identity.
     * @param principal authenticated assessment identity
     * @param clientRequestId identity retained across retries
     * @param content validated question
     * @return retained provider result
     */
    public TutorMessage send(SessionPrincipal principal, UUID clientRequestId, String content) {
        return send(principal, clientRequestId, content, new Attachments(null, null));
    }

    /**
     * Sends or replays a question restricted to the material the learner selected.
     * @param principal authenticated assessment identity
     * @param clientRequestId identity retained across retries
     * @param content validated question
     * @param documentIds selected material (1 to 100 ids), or null for the whole scope
     * @return retained provider result
     */
    public TutorMessage send(SessionPrincipal principal, UUID clientRequestId, String content,
            List<String> documentIds) {
        return send(principal, clientRequestId, content, new Attachments(documentIds, null));
    }

    /**
     * What the learner attached to one question.
     * @param documentIds selected material, or null
     * @param codeFiles code attached for this turn, or null
     */
    public record Attachments(List<String> documentIds, List<TutorChallengeContext.CodeFile> codeFiles) {
    }

    /**
     * Sends or replays a question, optionally with material and code.
     * @param principal authenticated assessment identity
     * @param clientRequestId identity retained across retries
     * @param content validated question
     * @param attachments selected material and attached code
     * @return retained provider result
     */
    public TutorMessage send(SessionPrincipal principal, UUID clientRequestId, String content,
            Attachments attachments) {
        String key = principal.sessionId() + ":" + clientRequestId;
        UUID upstreamKey = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        return messages.sendMessage(new TutorInteractionRequest(principal.attemptId(), principal.studentId(),
                content.trim(), upstreamKey, principal.sessionId(), clientRequestId, null,
                attachments.documentIds(), attachments.codeFiles()));
    }
}
