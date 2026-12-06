package ar.edu.utn.frc.tup.p4.assessment.session.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import org.junit.jupiter.api.Test;

/** The exchange tells the desktop it is the IDE tutorial only for the tutorial, and says nothing otherwise. */
class IdeTutorialExchangeMarkTest {

    private AttemptEntity attemptOf(PracticalChallengeEntity challenge) {
        AttemptEntity attempt = mock(AttemptEntity.class);
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        return attempt;
    }

    @Test
    void marksTheExchangeOfTheTutorial() {
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.isIdeTutorial()).thenReturn(true);

        assertThat(SessionExchangeTransaction.ideTutorialMark(attemptOf(challenge))).isTrue();
    }

    @Test
    void leavesTheMarkOutForANormalChallenge() {
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.isIdeTutorial()).thenReturn(false);

        assertThat(SessionExchangeTransaction.ideTutorialMark(attemptOf(challenge))).isNull();
    }

    @Test
    void leavesTheMarkOutForAnAttemptWithoutChallenge() {
        assertThat(SessionExchangeTransaction.ideTutorialMark(attemptOf(null))).isNull();
    }
}
