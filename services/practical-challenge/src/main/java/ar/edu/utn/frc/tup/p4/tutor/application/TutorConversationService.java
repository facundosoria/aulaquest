package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Opens the tutor chat of an attempt before the learner writes, so the tutor
 * greets first. The call is best effort: when the provider fails the chat keeps
 * working and the first question creates the conversation as before.
 *
 * <p>Opening holds the attempt row lock until the conversation id is stored, the same lock
 * a first message takes to snapshot the id, so a message either waits and sees the opened
 * conversation or is already pending, in which case opening leaves the creation to it.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
@RequiredArgsConstructor
public class TutorConversationService {

    /** Languages the provider can greet in. */
    private static final Set<String> LANGUAGES = Set.of("es", "en", "pt");
    /** Language used when the caller states none or an unsupported one. */
    private static final String DEFAULT_LANGUAGE = "es";

    /** Attempt lookup and ownership source. */
    private final AttemptJpaRepository attempts;
    /** Provider port, reached through its configured adapter. */
    private final TutorMessageClient client;
    /** Persists the opened conversation on the attempt. */
    private final TutorTranscriptService transcripts;
    /** Source of the challenge title. */
    private final EngineStubDataResolver engineData;
    /** Detects a first message that already reserved the attempt without a conversation. */
    private final TutorInteractionRepository interactions;

    /**
     * Opens the conversation of the attempt bound to the session, or returns the stored one.
     * @param principal authenticated assessment identity
     * @param acceptLanguage caller language header, or null
     * @return the conversation id and welcome message, an id alone when it already existed,
     *         or {@link TutorConversation#NONE} when the tutor is off or unreachable
     */
    @Transactional
    public TutorConversation open(SessionPrincipal principal, String acceptLanguage) {
        AttemptEntity attempt = attempts.findByIdWithChallengeForUpdate(principal.attemptId())
                .orElseThrow(() -> new AttemptNotFoundException(principal.attemptId()));
        if (!AttemptOwnership.isOwner(attempt, principal.studentId())) {
            throw new AttemptOwnerMismatchException("The caller is not the owner of attempt " + attempt.getId());
        }
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new TutorInteractionNotAllowedException("The submitted attempt cannot interact with the tutor");
        }
        String stored = attempt.getLlmConversationId();
        if (stored != null && !stored.isBlank()) {
            return new TutorConversation(stored, null);
        }
        if (!attempt.isLlmAllowed()) {
            return TutorConversation.NONE;
        }
        if (interactions.existsByContextAttemptIdAndOutcome(attempt.getId(), TutorInteractionOutcome.PENDING)) {
            // The pending message snapshotted no conversation id and will create the conversation itself.
            return TutorConversation.NONE;
        }
        try {
            return create(attempt, language(acceptLanguage));
        } catch (RuntimeException failure) {
            log.warn("Tutor conversation of attempt {} could not be opened ({})", attempt.getId(),
                    failure.getClass().getSimpleName());
            return TutorConversation.NONE;
        }
    }

    private TutorConversation create(AttemptEntity attempt, String language) {
        String challengeId = attempt.getPracticalChallenge().getId();
        TutorConversationCommand command = new TutorConversationCommand(attempt.getId(), challengeId,
                attempt.getCourseCohortId(), attempt.getStudentId(), engineData.resolveOrThrow(challengeId).getTitle(), language,
                attempt.getCourseSectionId());
        // One chat per attempt: a stable key makes a retried opening return the same conversation.
        UUID key = UUID.nameUUIDFromBytes(("tutor-conversation:" + attempt.getId()).getBytes(StandardCharsets.UTF_8));
        TutorConversation created = client.createConversation(command, key);
        if (created == null || created.id() == null || created.id().isBlank()) {
            return TutorConversation.NONE;
        }
        String effective = transcripts.establishConversation(attempt.getId(), created.id());
        return effective.equals(created.id()) ? created : new TutorConversation(effective, null);
    }

    private String language(String header) {
        if (header == null || header.isBlank()) {
            return DEFAULT_LANGUAGE;
        }
        String first = header.split(",", 2)[0].split(";", 2)[0].trim();
        String primary = first.split("-", 2)[0].toLowerCase(Locale.ROOT);
        return LANGUAGES.contains(primary) ? primary : DEFAULT_LANGUAGE;
    }
}
