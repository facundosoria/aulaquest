package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions.NextAttemptStake;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.NextAttemptStakesRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.NextAttemptStakesResponse;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Tells Roadmap whether the next NORMAL attempt of a student risks a life (issue #536). */
@SuppressWarnings("PMD.CommentSize")
@Service
public class NextAttemptStakesQuery {
    /** Opening rules shared with the real opening. */
    private final AttemptOpeningTransactions openings;
    /** Courses cohort parameters carrying the PAR-13 retry ceiling. */
    private final CourseParametersProvider parameters;
    /** Read-only transaction around all challenge reads. */
    private final TransactionTemplate readOnly;

    /** Creates the query.
     * @param attemptOpenings opening rules shared with the real opening
     * @param courseParameters Courses cohort parameters
     * @param transactionManager transaction manager
     */
    public NextAttemptStakesQuery(AttemptOpeningTransactions attemptOpenings,
            CourseParametersProvider courseParameters, PlatformTransactionManager transactionManager) {
        openings = attemptOpenings;
        parameters = courseParameters;
        readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
    }

    /** Predicts the stake of the next NORMAL attempt for every requested challenge without writing.
     * The cohort ceiling is read from Courses before the transaction, as the opening does.
     * @param organizationId organization the caller acts for
     * @param courseId course cohort
     * @param studentId student
     * @param challenges requested challenges and node retry overrides
     * @return one entry per requested challenge, in request order
     */
    public NextAttemptStakesResponse lookup(UUID organizationId, UUID courseId, UUID studentId,
            List<NextAttemptStakesRequest.Challenge> challenges) {
        CourseParameters cohort = parameters.forCourse(courseId, organizationId);
        if (cohort == null) {
            throw new CourseServiceUnavailableException();
        }
        int ceiling = cohort.maxRetries();
        List<NextAttemptStakesResponse.Entry> entries = readOnly.execute(status -> challenges.stream()
                .map(challenge -> entry(challenge, openings.nextNormalAttemptStake(organizationId, studentId,
                        courseId, challenge.challengeId(), node(challenge), ceiling)))
                .toList());
        return new NextAttemptStakesResponse(new NextAttemptStakesResponse.Data(entries));
    }

    private static NodeCustomParameters node(NextAttemptStakesRequest.Challenge challenge) {
        return new NodeCustomParameters(null, challenge.allowedRetries(), null, false);
    }

    private static NextAttemptStakesResponse.Entry entry(NextAttemptStakesRequest.Challenge challenge,
            Optional<NextAttemptStake> stake) {
        return stake.map(found -> new NextAttemptStakesResponse.Entry(challenge.challengeId(),
                        found.lifeAtStake(), found.attemptNumber(), found.effectiveRetries()))
                .orElseGet(() -> new NextAttemptStakesResponse.Entry(challenge.challengeId(), null, null, null));
    }
}
