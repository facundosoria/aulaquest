package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.assistant.application.ContextSanitizer;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiIntentClassifier;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterialsQuery;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskPolicy;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDisabledException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Commits request evidence before a separately serialized provider exchange, and
 * records the exchange as attested AI events (AIP-004, AIP-005). */
@Service
@RequiredArgsConstructor
@Slf4j
public class TutorInteractionStore {
    /** Brief attempt locks coordinate reservation and result storage with submission. */
    private final AttemptJpaRepository attempts;
    /** Persistent request evidence and replay results. */
    private final TutorInteractionRepository interactions;
    /** Trusted challenge modality lookup. */
    private final PracticalChallengeCatalog catalog;
    /** Provider port, always reached through its configured adapter. */
    private final TutorMessageClient client;
    /** Successful exchanges kept separate for the existing evaluator contract. */
    private final TutorTranscriptService transcripts;
    /** Private reference loaded only after authorization and replay checks. */
    private final TutorReferenceSolutionResolver references;
    /** Attested AI events of the exchange (AIP-004, AIP-005). */
    private final TutorAiEvidenceRecorder aiEvidence;
    /** Time source of the upstream call latency. */
    private final Clock clock;
    /** Drops the preflight entity so finalization reads the current attempt state. */
    private final EntityManager entityManager;
    /** Checks the attempt organization before replay and writes. */
    private final OrganizationAccess organizationAccess;
    /** Progressive hint step of the conversation. */
    private final TutorHintLadder hintLadder;
    /** Statement, language and sanitized code the tutor receives with each turn. */
    private final TutorChallengeContextBuilder challengeContext;

    /**
     * Lists the material the learner can pick, through the configured provider.
     * @param query trusted learner, cohort and optional section
     * @return the available documents, possibly empty
     */
    public List<TutorMaterial> listMaterials(TutorMaterialsQuery query) {
        return client.listMaterials(query);
    }

    /**
     * Commits a safe request snapshot before any external call.
     * @param request authenticated logical request
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reserve(TutorInteractionRequest request) {
        interactions.findPendingForUpdate(request.attemptId(), TutorInteractionOutcome.PENDING);
        AttemptEntity attempt = lockedAttempt(request.attemptId());
        validateAttempt(attempt, request.studentId());
        var existing = interactions.findById(request.upstreamKey());
        if (existing.isPresent()) {
            existing.orElseThrow().validateReplay(request);
            return;
        }
        if (interactions.existsByContextAttemptIdAndOutcome(request.attemptId(), TutorInteractionOutcome.PENDING)) {
            throw new TutorInteractionNotAllowedException("Another tutor question is still pending for this attempt");
        }
        var challenge = attempt.getPracticalChallenge();
        ChallengeType modality = catalog.typeOf(challenge.getChallengeType());
        TutorMessageCommand command = new TutorMessageCommand(attempt.getId(), challenge.getId(),
                attempt.getCourseCohortId(), attempt.getStudentId(), modality, TutorRiskPolicy.riskFor(modality),
                request.content().trim(), attempt.getLlmConversationId(), null, request.acceptLanguage());
        interactions.saveAndFlush(new TutorInteractionEntity(request, command));
    }

    /**
     * Serializes provider calls across replicas and commits their local outcome.
     * @param request reserved authenticated identity
     * @return finalized evidence; failure replay happens outside this transaction
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TutorInteractionEntity execute(TutorInteractionRequest request) {
        // shortcut: holds a DB connection, use claims if the pool fills.
        TutorInteractionEntity interaction = interactions.findByIdForUpdate(request.upstreamKey()).orElseThrow();
        interaction.validateReplay(request);
        AttemptEntity attempt = attempts.findByIdWithChallenge(request.attemptId())
                .orElseThrow(() -> organizationAccess.missingResource(new AttemptNotFoundException(request.attemptId())));
        validateAttempt(attempt, request.studentId());
        entityManager.detach(attempt);
        if (!interaction.pending()) {
            return interaction;
        }
        AiPolicy policy = AiPolicy.fromAttempt(attempt);
        Instant askedAt = clock.instant();
        TutorHintLadder.Decision hint = hintLadder.decide(attempt, askedAt);
        List<TutorChallengeContext.CodeFile> attachedCode = request.codeFiles();
        int hintStep = hint.step();
        TutorMessageCommand command;
        try {
            // The attempt fixes the section, so a retry sends the same value.
            command = references.resolve(interaction.getContext().command(request.acceptLanguage())
                    .withCourseSectionId(attempt.getCourseSectionId()))
                    .withDocumentIds(request.documentIds())
                    .withAssistance(policy.name(), hintStep);
            command = command.withChallengeContext(
                    challengeContext.build(attempt, attachedCode, command.expectedSolution()));
        } catch (RuntimeException failure) {
            TutorInteractionFailures.record(interaction, failure);
            return interactions.save(interaction);
        }
        AiRequestEvidence meta = new AiRequestEvidence(policy.name(), AttemptMode.of(attempt.getAttemptMode()).name(),
                Integer.valueOf(hintStep), AiIntentClassifier.classify(interaction.getContext().getContent()),
                AiRequestEvidence.CLIENT_TUTOR, null, contextFilesOf(command));
        if (!appendRequestEvidence(interaction, meta)) {
            return interactions.save(interaction);
        }
        Instant startedAt = clock.instant();
        TutorMessage response;
        try {
            response = client.sendMessage(command, interaction.getId());
            TutorInteractionFailures.validateResponse(response, interaction.getContext().getConversationId());
        } catch (RuntimeException failure) {
            if (request.clientRequestId() != null
                    && TutorInteractionFailures.uncertain(failure)) {
                // The remote request may have completed: preserve its reservation and key.
                return interactions.save(interaction);
            }
            TutorInteractionFailures.record(interaction, failure);
            TutorInteractionEntity saved = interactions.save(interaction);
            aiEvidence.recordRejected(interaction.getSessionId(), interaction.getId(), interaction.getOutcome());
            return saved;
        }
        attempt = attempts.findByIdForUpdate(request.attemptId()).orElseThrow();
        organizationAccess.requireAttempt(attempt);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            // A late answer must not change the transcript captured by submission.
            interaction.fail(TutorInteractionOutcome.UNAVAILABLE, null);
            return interactions.save(interaction);
        }
        hintLadder.commit(attempt.getId(), hint, askedAt);
        // Response and transcript commit together; database failures roll back both.
        transcripts.appendExchange(attempt.getId(), interaction.getContext().getContent(), response);
        interaction.complete(response);
        TutorInteractionEntity saved = interactions.save(interaction);
        aiEvidence.recordResponse(interaction.getSessionId(), interaction.getId(), response, latencyMs(startedAt),
                AiRequestEvidence.CLIENT_TUTOR);
        return saved;
    }

    /**
     * Appends the request evidence before the upstream call (AIP-004). Without
     * it the provider is never reached: the exchange fails closed and is
     * finalized as an error.
     * @param interaction reserved interaction
     * @param meta policy, mode, hint step and intent of the question
     * @return true when the request evidence was stored
     */
    private boolean appendRequestEvidence(TutorInteractionEntity interaction, AiRequestEvidence meta) {
        if (interaction.isRequestEvidenceRecorded()) {
            return true;
        }
        try {
            aiEvidence.recordRequest(interaction.getSessionId(), interaction.getId(),
                    interaction.getClientRequestId(), interaction.getContext().getContent(), meta);
            interaction.markRequestEvidenceRecorded();
            return true;
        } catch (RuntimeException failure) {
            log.error("AI request evidence of interaction {} could not be stored: {}",
                    interaction.getId(), failure.getClass().getSimpleName());
            interaction.fail(TutorInteractionOutcome.ERROR, null);
            return false;
        }
    }

    // The code that reached the tutor is evidenced as path and hash, never as content.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private List<AiRequestEvidence.ContextFile> contextFilesOf(TutorMessageCommand command) {
        var context = command.challengeContext();
        if (context == null || context.files() == null || context.files().isEmpty()) {
            return null;
        }
        return context.files().stream()
                .map(file -> new AiRequestEvidence.ContextFile(file.path(), ContextSanitizer.sha256(file.content())))
                .toList();
    }

    private long latencyMs(Instant startedAt) {
        return Math.max(0L, Duration.between(startedAt, clock.instant()).toMillis());
    }

    private AttemptEntity lockedAttempt(String attemptId) {
        return attempts.findByIdWithChallengeForUpdate(attemptId)
                .orElseThrow(() -> organizationAccess.missingResource(new AttemptNotFoundException(attemptId)));
    }

    private void validateAttempt(AttemptEntity attempt, String studentId) {
        organizationAccess.requireAttempt(attempt);
        if (!AttemptOwnership.isOwner(attempt, studentId)) {
            throw new AttemptOwnerMismatchException("The caller is not the owner of attempt " + attempt.getId());
        }
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new TutorInteractionNotAllowedException("The submitted attempt cannot interact with the tutor");
        }
        if (AiPolicy.fromAttempt(attempt) == AiPolicy.NONE) {
            throw new TutorDisabledException();
        }
    }
}
