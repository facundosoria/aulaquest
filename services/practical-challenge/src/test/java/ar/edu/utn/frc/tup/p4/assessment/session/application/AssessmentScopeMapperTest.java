package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssessmentScopeMapperTest {

    @Test
    void mapsAllGatewayScopeNames() {
        assertThat(AssessmentScopeMapper.map("assessment.ingest,assessment.git,assessment.ai,assessment.submit"))
                .containsExactlyInAnyOrder(SessionScope.INGEST, SessionScope.GIT, SessionScope.AI, SessionScope.SUBMIT);
    }

    @Test
    void deniesUnknownOrMissingScopes() {
        assertThatThrownBy(() -> AssessmentScopeMapper.map("assessment.unknown"))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> AssessmentScopeMapper.map(null)).isInstanceOf(RuntimeException.class);
    }
}
