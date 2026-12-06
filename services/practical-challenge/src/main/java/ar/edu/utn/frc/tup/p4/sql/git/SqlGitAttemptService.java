package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptContext;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlAttemptService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlVisibleTables;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDataset;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlGitAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import ar.edu.utn.frc.tup.p4.sqlcontract.SqlOperationInput;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Use cases of an SQL attempt whose answer is a file of the student repository: reading the exercise and trying a
 * script. The trial runs reuse the ones of the browser, so they share the engine, the limits and the rate limit.
 * Saving and submitting the answer are the Git ones.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SqlGitAttemptService {

    /**
     * Ownership, state and the pinned answer key.
     */
    private final InlineAttemptService inlineAttempts;

    /**
     * Trial runs shared with the browser flow.
     */
    private final SqlAttemptService sqlAttempts;

    /**
     * The tables of the exercise with the rows of the visible dataset.
     */
    private final SqlVisibleTables visibleTables;

    /**
     * Settings.
     */
    private final SqlProperties properties;

    /**
     * Challenge titles.
     */
    private final EngineStubDataResolver engineStubResolver;

    /**
     * Reads what the student needs to solve the attempt.
     * @param attemptId the attempt id
     * @param studentId the student of the session
     * @return the exercise and the visible dataset, without anything of the key
     */
    public SqlGitAttemptViewResponse view(String attemptId, String studentId) {
        InlineAttemptContext context = inlineAttempts.context(attemptId, studentId, false);
        requireGitAnswer(context.attempt());
        SqlAnswerKey key = context.key().sql();
        SqlDataset visible = key.visibleDataset();
        AttemptEntity attempt = context.attempt();
        UUID organizationId = attempt.getOrganizationId();
        if (organizationId == null) {
            // Sin la organización persistida el sandbox no puede resolver el catálogo: se informa antes de enmascararlo como sql-busy.
            throw new IllegalStateException("The attempt " + attempt.getId()
                    + " has no persisted organization, so its visible tables cannot be resolved");
        }
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String challengeId = challenge.getId();
        return new SqlGitAttemptViewResponse(attempt.getId(), challengeId,
                engineStubResolver.resolveFromBatchOrFallback(engineStubResolver.resolveBatch(List.of(challengeId)),
                        challengeId).getTitle(),
                challenge.getStatement(), key.kind(), key.schema(),
                new SqlAttemptViewResponse.VisibleDataset(visible.id(), visible.seed() == null ? "" : visible.seed()),
                visibleTables.of(context.version().getId(), key, organizationId), context.version().getSource(),
                SqlAnswerPath.of(context.key()), AttemptAnswerSource.GIT.name(),
                attempt.getStatus().name(), attempt.getDeadline(), attempt.getSubmissionDatetime(),
                new SqlAttemptViewResponse.Limits(SqlLimits.student().maxScriptChars(), properties.maxRunRows(),
                        properties.timeoutMs(), properties.runsPerMinute()),
                SqlOperationInput.ENGINE_VERSION);
    }

    /**
     * Runs the text the student has in the editor on the visible dataset. Nothing is stored.
     * @param attemptId the attempt id
     * @param studentId the student of the session
     * @param script the script to try
     * @return the result of the script or why it produced none
     */
    public SqlRunResponse run(String attemptId, String studentId, String script) {
        requireGitAnswer(inlineAttempts.context(attemptId, studentId, true).attempt());
        return sqlAttempts.run(attemptId, studentId, script);
    }

    /**
     * Stops only the trial work of this student on this attempt.
     * @param attemptId the attempt id
     * @param studentId the student of the session
     */
    public void cancel(String attemptId, String studentId) {
        requireGitAnswer(inlineAttempts.context(attemptId, studentId, false).attempt());
        sqlAttempts.cancel(attemptId, studentId);
    }

    // The desktop routes only serve attempts whose official answer is a file of the repository.
    private static void requireGitAnswer(AttemptEntity attempt) {
        if (!attempt.answersInGitWithPinnedKey()) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE,
                    "The attempt " + attempt.getId() + " keeps its answer in the browser, not in a repository");
        }
    }
}
