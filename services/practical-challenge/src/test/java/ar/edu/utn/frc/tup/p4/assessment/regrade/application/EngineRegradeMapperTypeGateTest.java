package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class EngineRegradeMapperTypeGateTest {

    private static EngineResult.EngineResultBuilder completed() {
        return EngineResult.builder().status(EngineResultStatus.COMPLETED).quality(BigDecimal.TEN)
                .verdict(Verdict.PASSED);
    }

    @Test
    void theOutcomeCarriesTheGateTheGradersRecorded() {
        assertThat(EngineRegradeMapper.finished(completed().typeGateMet(false).build()).typeGateMet()).isFalse();
        assertThat(EngineRegradeMapper.finished(completed().typeGateMet(true).build()).typeGateMet()).isTrue();
    }

    @Test
    void anEvaluationWithoutAGateLeavesItEmpty() {
        assertThat(EngineRegradeMapper.finished(completed().build()).typeGateMet()).isNull();
    }
}
