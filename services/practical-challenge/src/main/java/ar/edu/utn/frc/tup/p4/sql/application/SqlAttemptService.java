package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptContext;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDataset;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPolicy;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPolicyViolationException;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlScript;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;


/**
 * Use cases of an SQL attempt that the generic inline flow does not have: reading the exercise and
 * trying a script on the visible dataset. Saving the answer, submitting it and reading the result are
 * the inline ones.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SqlAttemptService {

    /**
     * Logger. The script of the student is never logged, only its fingerprint.
     */
    private static final Logger LOG = LoggerFactory.getLogger(SqlAttemptService.class);

    /**
     * Inline attempts: ownership, state and the generic view.
     */
    private final InlineAttemptService inlineAttempts;

    /**
     * Engine.
     */
    private final SqlExecutionPort executor;

    /**
     * Rate limit of the trial runs.
     */
    private final SqlRunRateLimiter rateLimiter;

    /**
     * Settings.
     */
    private final SqlProperties properties;

    /**
     * The tables of the exercise with the rows of the visible dataset.
     */
    private final SqlVisibleTables visibleTables;

    /**
     * Reads what the student needs to solve the attempt.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @return the exercise, the visible dataset and the saved script, without anything of the key
     */
    public SqlAttemptViewResponse view(String attemptId, String studentId) {
        // An SQL exercise answered in the desktop app keeps its answer in the repository, but it still
        // reads its statement, schema, visible dataset and trial runs here.
        InlineAttemptViewResponse generic = inlineAttempts.view(attemptId, studentId, true);
        InlineAttemptContext context = inlineAttempts.context(attemptId, studentId, false);
        SqlAnswerKey key = sqlKeyOf(context);
        SqlDataset visible = key.visibleDataset();
        return new SqlAttemptViewResponse(generic.getAttemptId(), generic.getChallengeId(), generic.getTitle(),
                generic.getStatement(), key.kind(), key.schema(),
                new SqlAttemptViewResponse.VisibleDataset(visible.id(), visible.seed() == null ? "" : visible.seed()),
                visibleTables.of(context.version().getId(), key, context.attempt().getOrganizationId()),
                generic.getSource(), generic.getAnswer().sql(), generic.getRevision(), generic.getSavedAt(),
                generic.getStatus(), generic.getDeadline(), generic.getSubmittedAt(),
                new SqlAttemptViewResponse.Limits(SqlLimits.student().maxScriptChars(), properties.maxRunRows(),
                        properties.timeoutMs(), properties.runsPerMinute()));
    }

    /**
     * Runs a script on the visible dataset. Nothing is stored and it is not a submission.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @param script the script to try
     * @return the result of the script or why it produced none
     * @throws SqlRateLimitedException when the student runs too often or has too many scripts running
     * @throws SqlUnavailableException when the service has no capacity to run the script now
     */
    public SqlRunResponse run(String attemptId, String studentId, String script) {
        InlineAttemptContext context = inlineAttempts.context(attemptId, studentId, true);
        SqlAnswerKey key = sqlKeyOf(context);
        rateLimiter.acquire(studentId);
        SqlScript student;
        try {
            student = SqlPolicy.checkStudent(script, key.kind(), SqlLimits.student());
        } catch (SqlPolicyViolationException rejected) {
            return new SqlRunResponse(SqlRunResponse.ERROR, null, null, null, null, 0,
                    SqlRunResponse.RunError.of("REJECTED", rejected.getMessage(), rejected.error()));
        }
        SqlRunResponse result;
        SqlRunRateLimiter.Permit running = rateLimiter.enter(studentId);
        try (running) {
            result = executor.preview(attemptId + ":" + context.version().getId(), key, script,
                    context.attempt().getOrganizationId());
        }
        LOG.info("Trial run of SQL script {} on attempt {}: {} in {} ms", student.fingerprint(), attemptId,
                result.status(), result.durationMs());
        return result;
    }

    /** Stops only this student's visible trial work.
     * @param attemptId attempt identity
     * @param studentId authenticated owner
     */
    public void cancel(String attemptId, String studentId) {
        InlineAttemptContext context = inlineAttempts.context(attemptId, studentId, false);
        sqlKeyOf(context);
        executor.cancelVisible(attemptId + ":" + context.version().getId(), context.attempt().getOrganizationId());
    }

    private static SqlAnswerKey sqlKeyOf(InlineAttemptContext context) {
        if (context.key().type() != ChallengeType.SQL_QUERY) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE,
                    "The attempt " + context.attempt().getId() + " is not an SQL attempt");
        }
        return context.key().sql();
    }
}
