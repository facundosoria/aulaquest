package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.annotation.DirtiesContext;

/** The same HTTP and PostgreSQL scenarios against the independent progress capability. */
@SpringBootTest(classes = {ProgressWebFixture.class, ProgressScenariosTest.Slice.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProgressScenariosTest extends ProgressScenarios {
    @Autowired ApplicationContext context;
    @Autowired ProgressProjectionService projections;

    @Override
    void updateProgress(UUID studentId, UUID challengeId, UUID courseId, UUID updatedBy) {
        projections.updateOnAttemptClosed(studentId, challengeId, courseId, updatedBy);
    }

    @Test
    void isolatedCapabilityHasNoBackgroundWorkers() {
        assertThat(context.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        context.getBeansOfType(KafkaListenerEndpointRegistry.class).values().forEach(registry ->
                assertThat(registry.getListenerContainers()).isEmpty());
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ProgressWebFixture.class, ProgressConfiguration.class})
    static class Slice {
    }
}
