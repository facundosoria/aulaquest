package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStacks;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Reads the stack from the challenge row and its catalog type, the same sources provisioning used.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class JpaChallengeStacks implements ChallengeStacks {

    /** Challenge rows. */
    private final PracticalChallengeJpaRepository challenges;

    /**
     * Creates the adapter.
     * @param challengeRows the challenge repository
     */
    public JpaChallengeStacks(PracticalChallengeJpaRepository challengeRows) {
        this.challenges = challengeRows;
    }

    /**
     * Reads the stack inside a read-only transaction. The class is not final only so Spring can proxy the
     * transaction; it is not meant to be subclassed.
     * @param challengeId the challenge id
     * @return the stack, empty when the challenge does not exist
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<ChallengeStack> of(String challengeId) {
        return challenges.findByIdWithCatalog(challengeId).map(JpaChallengeStacks::stackOf);
    }

    private static ChallengeStack stackOf(PracticalChallengeEntity challenge) {
        FrontendKind kind = challenge.getChallengeType() == null || challenge.getChallengeType().getFrontendKind() == null
                ? FrontendKind.NONE : challenge.getChallengeType().getFrontendKind();
        return new ChallengeStack(challenge.getCompositionVersion() != null,
                new Stack(AttemptStackLanguage.ofChallenge(challenge), kind, challenge.getExecutionFunction()));
    }
}
