package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assistant.application.AssistancePolicy;
import ar.edu.utn.frc.tup.p4.assistant.application.ContextSanitizer;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext.CodeFile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds what the tutor is told about the exercise: the statement and the language come from the challenge, the
 * code from what the IDE attached. Paths that point outside the project or to credentials are dropped, secrets are
 * redacted, a copy of the reference solution is removed and the sizes are capped, the same controls the assistant
 * applies to its attachments.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TutorChallengeContextBuilder {
    /** Profile of the challenge, which names its language. */
    private final EvaluationProfileJpaRepository profiles;
    /** Decides which paths may be sent. */
    private final AssistancePolicy policy;

    /**
     * Builds the context of one turn.
     * @param attempt the attempt, with its challenge loaded
     * @param attached code the client attached, or null
     * @param referenceSolution private reference to keep out of the text, or null
     * @return the context, or null when there is nothing to tell the tutor
     */
    public TutorChallengeContext build(AttemptEntity attempt, List<CodeFile> attached, String referenceSolution) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String statement = challenge == null ? null : cap(challenge.getStatement(),
                TutorChallengeContext.MAX_STATEMENT_CHARS);
        List<CodeFile> files = new ArrayList<>();
        if (attached != null) {
            for (CodeFile file : attached) {
                if (files.size() < TutorChallengeContext.MAX_FILES && policy.safePath(file.path())
                        && file.content() != null && !file.content().isBlank()) {
                    files.add(new CodeFile(file.path().trim(), cap(
                            ContextSanitizer.redact(file.content(), referenceSolution),
                            TutorChallengeContext.MAX_FILE_CHARS)));
                }
            }
        }
        var context = new TutorChallengeContext(statement, languageOf(challenge), List.copyOf(files));
        return context.isEmpty() ? null : context;
    }

    private String languageOf(PracticalChallengeEntity challenge) {
        if (challenge == null || challenge.getEvaluationProfileId() == null) {
            return null;
        }
        return profiles.findById(challenge.getEvaluationProfileId())
                .map(profile -> profile.getLanguage() == null ? null : profile.getLanguage().displayName())
                .orElse(null);
    }

    private static String cap(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
