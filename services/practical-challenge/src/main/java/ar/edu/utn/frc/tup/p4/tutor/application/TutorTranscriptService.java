package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptMessageEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Persists complete student/tutor exchanges for later evaluation.
 */
@Service
@RequiredArgsConstructor
public class TutorTranscriptService {

    /** Locked attempt access. */
    private final AttemptJpaRepository attemptRepository;
    /** Ordered transcript persistence. */
    private final TutorTranscriptRepository transcriptRepository;

    /**
     * Stores one completed exchange and establishes its conversation id.
     * @param attemptId attempt identifier
     * @param studentMessage learner message
     * @param tutorMessage validated tutor response
     */
    @Transactional
    public void appendExchange(String attemptId, String studentMessage, TutorMessage tutorMessage) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId).orElseThrow();
        attempt.recordTutorSession(tutorMessage.conversationId());
        if (tutorMessage.state() == TutorState.COMPLETED) {
            long position = transcriptRepository.nextPosition(attemptId);
            transcriptRepository.saveAll(List.of(
                    message(attempt, TutorTranscriptRole.STUDENT, studentMessage, position),
                    message(attempt, TutorTranscriptRole.TUTOR, tutorMessage.message(), position + 1)));
        }
        attemptRepository.save(attempt);
    }

    /**
     * Keeps the conversation opened before the first question. The first
     * established id wins, so concurrent or repeated openings never replace it.
     * @param attemptId attempt identifier
     * @param conversationId conversation opened for the attempt
     * @return the conversation id the attempt ends up with
     */
    @Transactional
    public String establishConversation(String attemptId, String conversationId) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId).orElseThrow();
        String stored = attempt.getLlmConversationId();
        if (stored != null && !stored.isBlank()) {
            return stored;
        }
        attempt.recordTutorSession(conversationId);
        attemptRepository.save(attempt);
        return conversationId;
    }

    private TutorTranscriptMessageEntity message(AttemptEntity attempt, TutorTranscriptRole role,
            String content, long position) {
        return TutorTranscriptMessageEntity.builder()
                .attempt(attempt)
                .role(role)
                .content(content)
                .position(position)
                .createdAt(Instant.now())
                .build();
    }
}
