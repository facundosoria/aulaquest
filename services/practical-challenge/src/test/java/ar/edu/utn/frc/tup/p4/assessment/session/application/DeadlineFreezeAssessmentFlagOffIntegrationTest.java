package ar.edu.utn.frc.tup.p4.assessment.session.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SES-012: the deadline freeze job keeps working for attempts already in environment mode when
 * {@code app.assessment.enabled} is switched off, so a restart with the flag off still runs the
 * startup catch-up. Every scenario of the base class runs again here with the flag off.
 */
@SpringBootTest(properties = {
        "app.assessment.enabled=false",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-freeze.batch-size=2"})
@Import(DeadlineFreezeIntegrationTest.FixedClockConfig.class)
class DeadlineFreezeAssessmentFlagOffIntegrationTest extends DeadlineFreezeIntegrationTest {

    @Test
    void theSweeperIsStillWiredWhenTheAssessmentFlagIsOff() {
        assertThat(sweeper()).isNotNull();
    }
}
