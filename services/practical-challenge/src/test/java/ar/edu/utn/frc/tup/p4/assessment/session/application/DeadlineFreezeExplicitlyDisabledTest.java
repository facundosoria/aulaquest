package ar.edu.utn.frc.tup.p4.assessment.session.application;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/** An explicit {@code app.assessment.deadline-freeze.enabled=false} is the only way to switch the job off. */
@SpringBootTest(properties = {
        "app.assessment.enabled=true",
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.deadline-freeze.enabled=false"})
class DeadlineFreezeExplicitlyDisabledTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void noSweeperIsCreated() {
        assertThat(context.getBeanNamesForType(DeadlineFreezeSweeper.class)).isEmpty();
    }
}
