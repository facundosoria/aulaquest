package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeTypeFrontendKindAdapterTest {

    private final ChallengeTypeFrontendKindAdapter adapter = new ChallengeTypeFrontendKindAdapter();

    @Test
    void readsTheFrontendKindFromTheChallengeType() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().frontendKind(FrontendKind.ANGULAR).build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().challengeType(type).build();
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").practicalChallenge(challenge).build();

        assertThat(adapter.frontendKindOf(attempt)).isEqualTo(FrontendKind.ANGULAR);
    }

    @Test
    void declaresNoFrontendWhenThereIsNoAttempt() {
        assertThat(adapter.frontendKindOf(null)).isEqualTo(FrontendKind.NONE);
    }
}
