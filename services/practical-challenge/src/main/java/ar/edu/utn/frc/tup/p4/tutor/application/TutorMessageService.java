package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorDocumentSelection;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterialsQuery;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorSessionNotInitializedException;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Application service that validates an attempt and supplies its trusted context
 * to the configured tutor provider. Pedagogical generation and filtering belong
 * to LLM Service; provider message content and decisions are preserved.
 */
@Service
@RequiredArgsConstructor
public class TutorMessageService {

    /** Canonical uuid shape, as {@code @UUID} enforces; rejects 1-1-1-1-1. */
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /**
     * Attempts used to resolve ownership, lifecycle and tutor session.
     */
    private final AttemptJpaRepository attemptRepository;

    /** Independent request reservation and outcome transactions. */
    private final TutorInteractionStore interactions;

    /** Organization ownership for person-facing tutor operations. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks for person-facing tutor operations.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Retrieves the initialized tutor session for an attempt.
     * @param attemptId the attempt identifier
     * @param callerStudentId the authenticated student identifier
     * @return the tutor session response
     */
    @Transactional(readOnly = true)
    public TutorSessionResponse getSession(String attemptId, String callerStudentId) {
        AttemptEntity attempt = loadAttempt(attemptId);
        validateOwner(attempt, callerStudentId);
        String sessionId = requireSession(attempt);
        return new TutorSessionResponse(attempt.getId(), sessionId);
    }

    /**
     * Retrieves the tutor conversation if the first interaction already
     * created it. LLM has no separate session-creation endpoint.
     * @param attemptId the attempt identifier
     * @param callerStudentId the authenticated student identifier
     * @return the tutor session response
     */
    @Transactional(readOnly = true)
    public TutorSessionResponse createOrGetSession(String attemptId, String callerStudentId) {
        AttemptEntity attempt = loadAttempt(attemptId);
        validateOwner(attempt, callerStudentId);
        validateActive(attempt);
        String sessionId = requireSession(attempt);
        return new TutorSessionResponse(attempt.getId(), sessionId);
    }

    /**
     * Sends a student question to the tutor associated with an active attempt.
     * @param attemptId the attempt identifier
     * @param callerStudentId the authenticated student identifier
     * @param content the student question
     * @return the validated tutor response
     */
    public TutorMessage sendMessage(String attemptId, String callerStudentId, String content) {
        return sendMessage(attemptId, callerStudentId, content, (UUID) null);
    }

    /**
     * Sends a student question with the optional preferred language header.
     * @param attemptId trusted attempt identifier
     * @param callerStudentId trusted student identifier
     * @param content validated question
     * @param acceptLanguage preferred language header, or null
     * @return validated response
     */
    public TutorMessage sendMessage(String attemptId, String callerStudentId, String content, String acceptLanguage) {
        return sendMessage(attemptId, callerStudentId, content, acceptLanguage, null);
    }

    /**
     * @param attemptId trusted attempt identifier
     * @param callerStudentId trusted student identifier
     * @param content validated question
     * @param acceptLanguage preferred language header, or null
     * @param documentIds selected material, or null
     * @return response to the question, limited to the selected material
     */
    public TutorMessage sendMessage(String attemptId, String callerStudentId, String content,
            String acceptLanguage, List<String> documentIds) {
        return sendMessage(new TutorInteractionRequest(attemptId, callerStudentId, content,
                UUID.randomUUID(), null, null, acceptLanguage, documentIds, null));
    }

    /**
     * Lists the material the learner can pick for the tutor of an attempt.
     * @param attemptId the attempt identifier
     * @param callerStudentId the authenticated student identifier
     * @param courseSectionId optional section uuid; the attempt's own wins
     * @return the available documents; empty when the attempt has no cohort
     * @throws IllegalArgumentException when the section is not a uuid
     */
    public List<TutorMaterial> listMaterials(String attemptId, String callerStudentId, String courseSectionId) {
        String section = courseSectionId == null || courseSectionId.isBlank() ? null : courseSectionId.trim();
        if (section != null && !UUID_FORMAT.matcher(section).matches()) {
            throw new IllegalArgumentException("The course section must be a UUID");
        }
        AttemptEntity attempt = loadAttempt(attemptId);
        validateOwner(attempt, callerStudentId);
        if (attempt.getCourseCohortId() == null || attempt.getCourseCohortId().isBlank()) {
            return List.of();
        }
        // The attempt's section wins: no material of later units.
        String effectiveSection = attempt.getCourseSectionId() == null || attempt.getCourseSectionId().isBlank()
                ? section : attempt.getCourseSectionId();
        return interactions.listMaterials(new TutorMaterialsQuery(attempt.getId(),
                attempt.getPracticalChallenge().getId(), attempt.getCourseCohortId(),
                attempt.getStudentId(), effectiveSection));
    }

    /**
     * Sends an assessment question with a stable upstream idempotency key.
     * @param attemptId trusted attempt identifier
     * @param callerStudentId trusted student identifier
     * @param content validated question
     * @param idempotencyKey stable upstream key
     * @return validated response
     */
    public TutorMessage sendMessage(String attemptId, String callerStudentId, String content, UUID idempotencyKey) {
        return sendMessage(new TutorInteractionRequest(attemptId, callerStudentId, content,
                idempotencyKey == null ? UUID.randomUUID() : idempotencyKey, null, null));
    }

    /**
     * Commits question evidence, then obtains or replays its durable outcome.
     * @param request authenticated request with stable identity
     * @return validated provider result
     */
    public TutorMessage sendMessage(TutorInteractionRequest request) {
        TutorDocumentSelection.require(request.documentIds());
        interactions.reserve(request);
        return interactions.execute(request).replay();
    }

    private AttemptEntity loadAttempt(String attemptId) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        return attempt;
    }

    private void validateOwner(AttemptEntity attempt, String callerStudentId) {
        if (!AttemptOwnership.isOwner(attempt, callerStudentId)) {
            throw new AttemptOwnerMismatchException(
                    "The caller is not the owner of attempt " + attempt.getId());
        }
    }

    private void validateActive(AttemptEntity attempt) {
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new TutorInteractionNotAllowedException(
                    "The submitted attempt " + attempt.getId() + " cannot interact with the tutor");
        }
    }

    private String requireSession(AttemptEntity attempt) {
        String sessionId = attempt.getLlmConversationId();
        if (sessionId == null || sessionId.isBlank()) {
            throw new TutorSessionNotInitializedException(attempt.getId());
        }
        return sessionId;
    }

}
