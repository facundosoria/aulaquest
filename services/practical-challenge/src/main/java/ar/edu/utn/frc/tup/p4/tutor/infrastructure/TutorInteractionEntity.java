package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServerException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Durable evidence and replay result of one logical tutor question. */
@Entity
@Table(name = "tutor_interactions", uniqueConstraints =
        @UniqueConstraint(name = "uq_tutor_interaction_session_request",
                columnNames = {"session_id", "client_request_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TutorInteractionEntity {
    /** Outcome storage length. */
    private static final int OUTCOME_LENGTH = 32;
    /** Conversation storage length. */
    private static final int CONVERSATION_LENGTH = 36;
    /** Hex SHA-256 storage length. */
    private static final int HASH_LENGTH = 64;
    /** Stable upstream key and primary identity. */
    @Id
    @Column(name = "interaction_id", updatable = false)
    private UUID id;
    /** Optional assessment session. */
    @Column(name = "session_id")
    private UUID sessionId;
    /** Optional desktop request identity. */
    @Column(name = "client_request_id")
    private UUID clientRequestId;
    /** Trusted command snapshot, without secrets or teacher solutions. */
    @Embedded
    private TutorInteractionContext context;
    /** Reservation time, committed before the provider call. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    /** Local completion time; absent until finalized. */
    @Column(name = "finished_at")
    private Instant finishedAt;
    /** Local outcome, distinct from the evaluator transcript. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = OUTCOME_LENGTH)
    private TutorInteractionOutcome outcome;
    /** Valid provider text only; no exception body or stack trace. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "response_message")
    private String responseMessage;
    /** Conversation returned by a validated response. */
    @Column(name = "response_conversation_id", length = CONVERSATION_LENGTH)
    private String responseConversationId;
    /** Quota header received from upstream; absent when not supplied. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "retry_after")
    private String retryAfter;
    /** Request evidence already committed before an uncertain remote result. */
    @Column(name = "request_evidence_recorded", nullable = false)
    private boolean requestEvidenceRecorded;
    // shortcut: rollback can repeat request evidence;
    // use atomic dedup when exactly-once events are required.

    /** Provider origin; absent for legacy responses and local failures. */
    @Column(length = OUTCOME_LENGTH)
    private String origin;
    /** SHA-256 of the normalized selection, or null; the selection is not stored. */
    @Column(name = "document_selection_hash", length = HASH_LENGTH)
    private String documentSelectionHash;
    /** Provider incident reason; never inferred from message text or state. */
    @Column(name = "incident_reason", length = OUTCOME_LENGTH)
    private String incidentReason;

    /** Marks the logical request evidence once, across explicit recovery calls. */
    public void markRequestEvidenceRecorded() {
        requestEvidenceRecorded = true;
    }

    /**
     * Reserves a question with its frozen outbound context.
     * @param request trusted identity
     * @param command safe command
     */
    public TutorInteractionEntity(TutorInteractionRequest request, TutorMessageCommand command) {
        this.id = request.upstreamKey();
        this.sessionId = request.sessionId();
        this.clientRequestId = request.clientRequestId();
        this.context = new TutorInteractionContext(command);
        this.documentSelectionHash = selectionHash(request.documentIds());
        this.createdAt = Instant.now();
        this.outcome = TutorInteractionOutcome.PENDING;
    }

    /**
     * Rejects identity or content collisions before any provider invocation.
     * @param request authenticated retry
     */
    public void validateReplay(TutorInteractionRequest request) {
        if (!context.getAttemptId().equals(request.attemptId())
                || !context.getLearnerId().equals(request.studentId())
                || !Objects.equals(sessionId, request.sessionId())
                || !Objects.equals(clientRequestId, request.clientRequestId())
                || !context.getContent().equals(request.content().trim())
                || !Objects.equals(documentSelectionHash, selectionHash(request.documentIds()))) {
            throw new IllegalArgumentException("A client request id cannot be reused for another question");
        }
    }

    /**
     * Hashes a selection regardless of order, so a retry can be compared.
     * @param documentIds selected material, or null
     * @return the hex SHA-256, or null when there is no selection
     */
    static String selectionHash(List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            return null;
        }
        String normalized = documentIds.stream().map(documentId -> documentId.trim().toLowerCase(Locale.ROOT))
                .distinct().sorted().collect(Collectors.joining(","));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required by the platform", unavailable);
        }
    }

    /** @return whether the committed record still needs its provider result */
    public boolean pending() {
        return outcome == TutorInteractionOutcome.PENDING;
    }

    /**
     * Stores the validated provider response.
     * @param response validated message
     */
    public void complete(TutorMessage response) {
        outcome = TutorInteractionOutcome.valueOf(response.state().name());
        responseMessage = response.message();
        responseConversationId = response.conversationId();
        origin = response.origin();
        incidentReason = response.incidentReason();
        finishedAt = Instant.now();
    }

    /**
     * Stores only a safe failure classification and available quota metadata.
     * @param failureOutcome local failure category
     * @param upstreamRetryAfter quota header, or null
     */
    public void fail(TutorInteractionOutcome failureOutcome, String upstreamRetryAfter) {
        outcome = failureOutcome;
        retryAfter = upstreamRetryAfter;
        finishedAt = Instant.now();
    }

    /** @return retained response, or the same public failure on replay */
    public TutorMessage replay() {
        if (pending()) {
            throw new TutorResultUncertainException(null);
        }
        if (responseMessage != null) {
            return new TutorMessage(responseMessage, TutorState.valueOf(outcome.name()), responseConversationId,
                    origin, incidentReason);
        }
        if (outcome == TutorInteractionOutcome.QUOTA_REJECTED) {
            throw new TutorUsageLimitReachedException(retryAfter, null);
        }
        if (outcome == TutorInteractionOutcome.REFERENCE_INVALID) {
            throw new TutorServerException();
        }
        if (outcome == TutorInteractionOutcome.SELECTION_INVALID) {
            throw new TutorDocumentSelectionInvalidException("The selected material is not available for this attempt");
        }
        if (outcome == TutorInteractionOutcome.INVALID_RESPONSE) {
            throw new TutorProviderContractException("The tutor provider returned an invalid message");
        }
        throw new TutorServiceUnavailableException("The AI tutor is temporarily unavailable");
    }
}
