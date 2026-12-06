package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Optional;

/**
 * Decides, when an attempt is created, where an SQL attempt keeps its answer. Every SQL exercise is solved in the
 * desktop app on the repository file its key names, or the default one when it names none; the switch of the
 * environment can keep them in the browser instead.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
@RequiredArgsConstructor
public class SqlGitAttemptPlanner {

    /**
     * The switch.
     */
    private final SqlGitAnswersFeature feature;

    /**
     * Grading versions: they read the template and pin the answer key.
     */
    private final InlineGradingVersionService gradingVersions;

    /**
     * Chooses where the answer of a new attempt lives.
     * @param challenge the challenge being attempted
     * @param type the inline type of the challenge
     * @return the binding of a Git attempt, empty when the attempt is answered in the browser
     * @throws InlineAttemptConflictException when the answer path is not valid or the certified template is not
     *         the version the key was read from
     */
    public Optional<SqlGitBinding> bindingFor(PracticalChallengeEntity challenge, ChallengeType type) {
        if (type != ChallengeType.SQL_QUERY || !feature.isEnabled()) {
            return Optional.empty();
        }
        InlineGradingVersionEntity version = gradingVersions.resolve(challenge, type);
        AnswerKey key = gradingVersions.answerKey(version);
        String path;
        try {
            // Every SQL exercise keeps its answer in the repository; a key that names no file uses the default.
            path = SqlAnswerPath.of(key);
        } catch (InvalidSqlAnswerPathException invalid) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INVALID,
                    invalid.getMessage(), invalid);
        }
        // The student repository comes from the certified commit: the pinned key must be the one of that same commit.
        if (!Objects.equals(version.getTemplateCommitSha(), challenge.getSanitizedTemplateCommitSha())) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INVALID,
                    "The answer key is not the one of the certified template version");
        }
        return Optional.of(new SqlGitBinding(version.getId(), path));
    }
}
