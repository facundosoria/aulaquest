package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.AuthoringParametersResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Shows the professor the global Courses defaults that bound or explain what they configure. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeAuthoringParameters {
    /** Cached global Courses defaults, the same catalog that validates the writes. */
    private final CourseParametersProvider parameters;

    /** Reads the global Courses defaults the engine applies while authoring; they are not the
     * effective values of every cohort.
     * @return read-only copy of the global defaults */
    public AuthoringParametersResponse read() {
        CourseParameters current = parameters.current();
        return new AuthoringParametersResponse(
                current.maxRetries(),
                Map.copyOf(current.xpByDifficulty()),
                Map.copyOf(current.personalizedXpByComplexity()),
                current.qualityVariationPercent(),
                current.aiBonusPenaltyPercent(),
                Map.copyOf(current.versions()));
    }
}
