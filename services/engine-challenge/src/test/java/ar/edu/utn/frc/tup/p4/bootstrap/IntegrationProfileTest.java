package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.platform.config.DevCorsConfig;
import ar.edu.utn.frc.tup.p4.platform.config.DevStubServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.outbox.controller.OutboxAdminController;
import ar.edu.utn.frc.tup.p4.platform.stubs.CourseParametersStubController;
import ar.edu.utn.frc.tup.p4.platform.stubs.RoadmapAuthorizationStubController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Checks integration-profile conditions in the selected new composition. */
@SpringBootTest(classes = EngineTestConfiguration.class, properties = {
    "spring.datasource.url=jdbc:h2:mem:new-runtime-integration;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.flyway.enabled=false",
    "spring.kafka.listener.auto-startup=false",
    "app.outbox.publisher-enabled=false",
    "app.correction.expiration-enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "eureka.client.enabled=false"
})
@ActiveProfiles("integracion")
class IntegrationProfileTest {
    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    @Test
    void keepsStubsDisabledAndCommonConsumersAvailable() {
        assertThat(context.getBeansOfType(DevCorsConfig.class)).isEmpty();
        assertThat(context.getBeansOfType(DevStubServiceTokenProvider.class)).isEmpty();
        assertThat(context.getBeansOfType(CourseParametersStubController.class)).isEmpty();
        assertThat(context.getBeansOfType(RoadmapAuthorizationStubController.class)).isEmpty();
        assertThat(context.getBeansOfType(ChallengeEventListener.class)).hasSize(1);
        assertThat(context.getBeansOfType(OutboxAdminController.class)).hasSize(1);
        assertThat(context.getBeansOfType(OutboxPublisher.class)).isEmpty();
    }
}
