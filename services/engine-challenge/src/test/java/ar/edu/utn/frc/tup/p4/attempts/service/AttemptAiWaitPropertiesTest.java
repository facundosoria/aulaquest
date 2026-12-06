package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Binds the wait gate through a real Spring context, as the application does. */
class AttemptAiWaitPropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(AttemptAiWaitProperties.class);

    @Test
    void theGateIsOffUnlessItIsConfigured() {
        runner.run(context -> assertThat(context.getBean(AttemptAiWaitProperties.class).isTutorWaitEnabled())
                .isFalse());
    }

    @Test
    void theConfiguredValueReachesTheBeanInTheApplicationContext() {
        runner.withPropertyValues("app.correction.ai-wait.tutor-enabled=true")
                .run(context -> assertThat(context.getBean(AttemptAiWaitProperties.class).isTutorWaitEnabled())
                        .isTrue());
    }

    @Test
    void anExplicitFalseKeepsTheGateOff() {
        runner.withPropertyValues("app.correction.ai-wait.tutor-enabled=false")
                .run(context -> assertThat(context.getBean(AttemptAiWaitProperties.class).isTutorWaitEnabled())
                        .isFalse());
    }

    @Test
    void theDefaultConstructorKeepsTheWaitDisabled() {
        assertThat(new AttemptAiWaitProperties().isTutorWaitEnabled()).isFalse();
        assertThat(new AttemptAiWaitProperties(true).isTutorWaitEnabled()).isTrue();
    }
}
