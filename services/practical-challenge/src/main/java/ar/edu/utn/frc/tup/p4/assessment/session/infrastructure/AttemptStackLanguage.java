package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;

/**
 * Resolves the catalog language. Unknown names never fall back to Java.
 */
public final class AttemptStackLanguage {

    private AttemptStackLanguage() {
    }

    /**
     * Reads the language of the attempt challenge.
     * @param attempt attempt being paired
     * @return stored language, Java for legacy callers without catalog metadata
     */
    public static ProgrammingLanguage of(AttemptEntity attempt) {
        return ofChallenge(attempt == null ? null : attempt.getPracticalChallenge());
    }

    /**
     * Reads the standalone function from the same challenge as the language.
     * @param attempt attempt being paired
     * @return stored function, null for legacy challenges without an explicit function
     */
    public static ExecutionFunction executionFunctionOf(AttemptEntity attempt) {
        return attempt == null || attempt.getPracticalChallenge() == null
                ? null : attempt.getPracticalChallenge().getExecutionFunction();
    }

    /**
     * Reads the language without constructing an attempt during provisioning.
     * @param challenge challenge being provisioned
     * @return stored language, Java for legacy catalog metadata
     */
    public static ProgrammingLanguage ofChallenge(PracticalChallengeEntity challenge) {
        if (challenge == null || challenge.getChallengeType() == null) {
            return ProgrammingLanguage.JAVA;
        }
        var profile = challenge.getChallengeType().getProfile();
        if (profile == null || profile.getLanguage() == null) {
            return ProgrammingLanguage.JAVA;
        }
        return ProgrammingLanguage.fromStoredName(profile.getLanguage().getName())
                .orElseThrow(() -> new AssessmentMisconfiguredException("challenge.language", "is unknown"));
    }
}
