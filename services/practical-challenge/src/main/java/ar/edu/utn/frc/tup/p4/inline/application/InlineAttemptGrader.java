package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineItemVerdictEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.InlineGrader;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineItemVerdictJpaRepository;
import ar.edu.utn.frc.tup.p4.sql.application.SqlGrader;
import ar.edu.utn.frc.tup.p4.sql.application.SqlRunRateLimiter;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.git.AttemptSqlAnswerSnapshotJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Grades a frozen inline attempt by rules, stores the verdict of each item and
 * announces a completed quality to Motor with the existing {@code CHALLENGE_CORRECTED}.
 * An unavailable SQL Sandbox leaves the submitted answer pending without quality.
 * It runs in the transaction of the freeze, so the attempt, its verdicts and
 * the event to Motor commit together.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class InlineAttemptGrader {

    /**
     * Status of a graded attempt in the result.
     */
    private static final String GRADED = "GRADED";
    /** Status of a submitted attempt awaiting SQL correction. */
    private static final String PENDING_CORRECTION = "PENDING_CORRECTION";
    /** Reason shown while the SQL Sandbox cannot grade the attempt. */
    private static final String SANDBOX_UNAVAILABLE = "Sandbox is unavailable; correction is pending and retryable";

    /**
     * Attempts.
     */
    private final AttemptJpaRepository attempts;

    /**
     * Item verdicts.
     */
    private final InlineItemVerdictJpaRepository verdicts;

    /**
     * Grading versions.
     */
    private final InlineGradingVersionService gradingVersions;

    /**
     * Announces the quality to Motor.
     */
    private final MotorCorrectionPublisher motorPublisher;

    /**
     * Grades SQL scripts; absent when the SQL module is not wired.
     */
    @Autowired(required = false)
    private SqlGrader sqlGrader;

    /**
     * Keeps one student from grading in many places at once; absent when the SQL module is not wired.
     */
    @Autowired(required = false)
    private SqlRunRateLimiter sqlLimiter;

    /**
     * Snapshots of the SQL answers kept in Git; absent when the SQL module is not wired.
     */
    @Autowired(required = false)
    private AttemptSqlAnswerSnapshotJpaRepository sqlSnapshots;

    // The official answer: the row for an inline attempt, the frozen snapshot for one that answers in Git.
    // The repository is never read here: a push after the freeze cannot change the grade.
    private InlineAnswerPayload answerOf(AttemptEntity attempt) {
        if (!attempt.answersInGitWithPinnedKey()) {
            return InlineAnswers.stored(attempt);
        }
        if (sqlSnapshots == null) {
            throw new IllegalStateException("SQL attempts are not available");
        }
        return new InlineAnswerPayload(List.of(), Map.of(), sqlSnapshots.findById(attempt.getId())
                .orElseThrow(() -> new IllegalStateException("The attempt " + attempt.getId()
                        + " has no frozen SQL answer"))
                .getScript());
    }

    /**
     * Grades a frozen attempt with its stored answer.
     * @param attempt the frozen attempt
     */
    public void grade(AttemptEntity attempt) {
        InlineGradingVersionEntity version = gradingVersions.find(attempt.getInlineGradingVersionId());
        AnswerKey key = gradingVersions.answerKey(version);
        InlineAnswerPayload answer = answerOf(attempt);
        Map<String, Boolean> itemVerdicts = new LinkedHashMap<>();
        Map<String, String> details = new LinkedHashMap<>();
        BigDecimal quality;
        if (key.type() == ChallengeType.BUG_HUNTING) {
            boolean located = InlineGrader.bugsLocated(key.bugs(), answer.bugRanges());
            itemVerdicts.put(InlineItemVerdictEntity.BUGS_ITEM, located);
            quality = located ? InlineGrader.FULL : InlineGrader.NONE;
        } else if (key.type() == ChallengeType.SQL_QUERY) {
            try {
                for (SqlGrader.Item item : gradeSql(key, answer, attempt)) {
                    itemVerdicts.put(item.datasetId(), item.correct());
                    details.put(item.datasetId(), InlineJson.write(item.feedback()));
                }
            } catch (SqlUnavailableException unavailable) {
                // Only the remote execution is a pending correction. A rate limit is a refusal of this run, so it
                // propagates as 429 instead of becoming a pending grade (on submit the freeze is rolled back).
                log.warn("SQL correction of attempt {} is pending because Sandbox is unavailable: {}",
                        attempt.getId(), unavailable.getMessage());
                return;
            }
            quality = quality(key, itemVerdicts);
        } else {
            itemVerdicts.putAll(InlineGrader.gradeBlanks(key.blanks(), answer.blanks()));
            quality = quality(key, itemVerdicts);
        }
        Instant gradedAt = Instant.now();
        itemVerdicts.forEach((itemId, correct) -> verdicts.save(InlineItemVerdictEntity.builder()
                .attemptId(attempt.getId())
                .itemId(itemId)
                .correct(correct)
                .source(InlineItemVerdictEntity.RULE)
                .detail(details.get(itemId))
                .createdAt(gradedAt)
                .build()));
        attempt.recordInlineQuality(quality);
        attempts.save(attempt);
        // An inline attempt is graded by rules and has no correction row: Motor
        // reads its result at /attempts/{id}/inline/result, so there is no
        // correction_id to pin, as in the events published before that field.
        motorPublisher.publish(attempt.getId(), EngineCorrectionStatus.COMPLETED, quality, null);
    }

    /**
     * Reads the result of an attempt, without the answer key.
     * @param attempt the attempt
     * @return its quality and the verdict of each item, empty while in progress
     */
    public InlineResultResponse result(AttemptEntity attempt) {
        if (attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
            return new InlineResultResponse(attempt.getId(), AttemptStatus.IN_PROGRESS.name(), null, null, List.of());
        }
        if (attempt.getInlineQuality() == null) {
            return new InlineResultResponse(attempt.getId(), PENDING_CORRECTION, null,
                    attempt.getSubmissionDatetime(), List.of(), SANDBOX_UNAVAILABLE);
        }
        List<InlineResultResponse.InlineItemResult> items = verdicts.findAllByAttemptId(attempt.getId()).stream()
                .map(verdict -> new InlineResultResponse.InlineItemResult(verdict.getItemId(), verdict.isCorrect(),
                        feedbackOf(verdict)))
                .toList();
        return new InlineResultResponse(attempt.getId(), GRADED, attempt.getInlineQuality(),
                attempt.getSubmissionDatetime(), items);
    }

    private static BigDecimal quality(AnswerKey key, Map<String, Boolean> itemVerdicts) {
        int correct = (int) itemVerdicts.values().stream().filter(Boolean::booleanValue).count();
        return InlineGrader.quality(key.scoringMode(), correct, itemVerdicts.size());
    }

    private static SqlDatasetFeedback feedbackOf(InlineItemVerdictEntity verdict) {
        return verdict.getDetail() == null ? null : InlineJson.read(verdict.getDetail(), SqlDatasetFeedback.class);
    }

    // A student has a few SQL executions in flight at the same time, trial runs and gradings together;
    // past that the grading is refused as if the service were busy, so it can be asked again.
    private List<SqlGrader.Item> gradeSql(AnswerKey key, InlineAnswerPayload answer, AttemptEntity attempt) {
        SqlGrader grader = requireSqlGrader();
        if (sqlLimiter == null) {
            return grader.grade(attempt.getId() + ":" + attempt.getInlineGradingVersionId(), key.sql(), answer.sql(),
                    attempt.getOrganizationId());
        }
        SqlRunRateLimiter.Permit running = sqlLimiter.enter(attempt.getStudentId());
        try (running) {
            return grader.grade(attempt.getId() + ":" + attempt.getInlineGradingVersionId(), key.sql(), answer.sql(),
                    attempt.getOrganizationId());
        }
    }

    private SqlGrader requireSqlGrader() {
        if (sqlGrader == null) {
            throw new IllegalStateException("SQL attempts are not available");
        }
        return sqlGrader;
    }
}
