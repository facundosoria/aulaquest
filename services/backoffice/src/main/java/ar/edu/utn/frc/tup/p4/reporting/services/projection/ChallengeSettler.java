package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.ChallengeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeId;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentChallengeOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ChallengeTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Settles the challenges of the cohort read model (V30), as US-11 and the
 * report engine count them: a challenge is approved once any attempt passes,
 * and failed only when its last allowed attempt fails (PRD RF-DES-07). LIVES
 * and LLM have no limit of attempts and never settle.
 */
@Component
@RequiredArgsConstructor
public class ChallengeSettler {

    /** Settled challenges of each student (V30). */
    private final StudentChallengeOutcomeRepository studentChallengeOutcomeRepository;

    /**
     * Settles the challenge of an outcome and moves the challenge counters; a
     * pass on a challenge stored as failed moves it to passed.
     *
     * @param outcome the normalized outcome
     * @param summary the student's counters
     * @param settled challenge outcomes touched by the batch
     */
    public void settle(ChallengeOutcome outcome, StudentActivitySummary summary,
            Map<StudentChallengeId, StudentChallengeOutcome> settled) {
        ChallengeOutcomeStatus status = settlementOf(outcome);
        if (status == null) {
            return;
        }
        StudentChallengeId key = new StudentChallengeId(outcome.courseId(), outcome.studentId(),
                outcome.challengeId());
        StudentChallengeOutcome current = settled.containsKey(key)
                ? settled.get(key)
                : studentChallengeOutcomeRepository.findById(key).orElse(null);
        if (current != null && !summary.getOrganizationId().equals(current.getOrganizationId())) {
            return;
        }
        if (current == null) {
            settled.put(key, new StudentChallengeOutcome(key.getCourseId(), key.getStudentId(),
                    summary.getOrganizationId(), key.getChallengeId(), status, outcome.completedAt()));
            if (status == ChallengeOutcomeStatus.APPROVED) {
                summary.setChallengesPassed(summary.getChallengesPassed() + 1);
            } else {
                summary.setChallengesFailed(summary.getChallengesFailed() + 1);
            }
        } else if (status == ChallengeOutcomeStatus.APPROVED
                && current.getStatus() == ChallengeOutcomeStatus.FAILED) {
            current.setStatus(ChallengeOutcomeStatus.APPROVED);
            current.setDecidedAt(outcome.completedAt());
            settled.put(key, current);
            summary.setChallengesFailed(Math.max(0, summary.getChallengesFailed() - 1));
            summary.setChallengesPassed(summary.getChallengesPassed() + 1);
        }
    }

    /**
     * Stores the challenge outcomes a batch touched, in its transaction.
     *
     * @param settled challenge outcomes touched by the batch
     */
    public void save(Map<StudentChallengeId, StudentChallengeOutcome> settled) {
        studentChallengeOutcomeRepository.saveAll(settled.values());
    }

    /**
     * How an attempt settles its challenge, if it does.
     *
     * @param outcome the normalized outcome
     * @return APPROVED for a pass, FAILED for a failed last attempt, null when
     *     the challenge stays open or cannot be identified
     */
    static ChallengeOutcomeStatus settlementOf(ChallengeOutcome outcome) {
        String challengeId = outcome.challengeId();
        if (challengeId == null || challengeId.length() > ReadModelProjectorImpl.MAX_ID_LENGTH
                || ChallengeTypes.isUnlimited(outcome.challengeType())) {
            return null;
        }
        if (outcome.verdict() == ChallengeVerdict.APPROVED) {
            return ChallengeOutcomeStatus.APPROVED;
        }
        return outcome.verdict() == ChallengeVerdict.DISAPPROVED && outcome.lastAttempt()
                ? ChallengeOutcomeStatus.FAILED
                : null;
    }
}
