package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records which attempt left a student at zero lives. */
@Service
public class AccountingLifeDepletionRecorder {
    /** Depletion audit trail. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingLifeDepletionRecorder.class);

    /** Durable depletion storage keyed by the Accounting event identity. */
    private final AttemptLifeDepletionRepository depletions;
    /** Debited attempts. */
    private final AttemptRepository attempts;

    /** Creates the depletion use case.
     * @param depletionRepository depletion storage
     * @param attemptRepository debited attempt lookup
     */
    public AccountingLifeDepletionRecorder(AttemptLifeDepletionRepository depletionRepository,
            AttemptRepository attemptRepository) {
        depletions = depletionRepository;
        attempts = attemptRepository;
    }

    /** Persists one depleting challenge debit.
     * @param eventId Accounting LIFE_DEBITED identity, deduplicates redeliveries
     * @param attemptId debited Motor attempt, the debit source reference
     * @param studentId student named by the payload
     * @param courseId course named by the payload
     * @param debitedAt time Accounting recorded the debit
     */
    @Transactional
    public void recordDepletion(UUID eventId, UUID attemptId, UUID studentId, UUID courseId, Instant debitedAt) {
        if (depletions.existsById(eventId)) {
            LOGGER.info("LIFE_DEPLETION_DUPLICATE_IGNORED eventId={}", eventId);
            return;
        }
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown attempt: " + attemptId));
        if (!Objects.equals(attempt.getStudentId(), studentId) || !Objects.equals(attempt.getCourseId(), courseId)) {
            throw new IllegalArgumentException("Debit student or course does not match the attempt");
        }
        try {
            depletions.saveAndFlush(new AttemptLifeDepletionEntity(eventId, attemptId, attempt.getOrganizationId(),
                    studentId, courseId, debitedAt, Instant.now(), false));
            LOGGER.info("LIFE_DEPLETION_RECORDED eventId={} attemptId={}", eventId, attemptId);
        } catch (DataIntegrityViolationException duplicate) {
            if (depletions.existsById(eventId)) {
                LOGGER.info("LIFE_DEPLETION_DUPLICATE_IGNORED eventId={}", eventId);
                return;
            }
            throw duplicate;
        }
    }

    /** Marks the depletions of one attempt reversed when Accounting undoes its debit.
     * @param attemptId attempt named by the reversal source reference
     */
    @Transactional
    public void recordReversal(UUID attemptId) {
        List<AttemptLifeDepletionEntity> found = depletions.findByAttemptId(attemptId);
        for (AttemptLifeDepletionEntity depletion : found) {
            if (!depletion.isReversed()) {
                depletion.setReversed(true);
                LOGGER.info("LIFE_DEPLETION_REVERSED eventId={} attemptId={}", depletion.getEventId(), attemptId);
            }
        }
    }
}
