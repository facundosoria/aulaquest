package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.platform.config.DevCorsConfig;
import ar.edu.utn.frc.tup.p4.platform.config.DevStubServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.worker.AttemptExpirationWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.TheoreticalAttemptRecoveryWorker;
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

/** Checks development-only common integrations within the selected new composition. */
@SpringBootTest(classes = EngineTestConfiguration.class, properties = {
    "spring.datasource.url=jdbc:h2:mem:new-runtime-dev;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.flyway.enabled=false",
    "spring.kafka.listener.auto-startup=false",
    "app.jwks-url=http://127.0.0.1:1/.well-known/jwks.json",
    "app.correction.expiration-enabled=true",
    "app.theoretical-challenge.reconciliation.enabled=true",
    "app.theoretical-challenge.reconciliation.initial-delay-ms=3600000",
    "eureka.client.enabled=false"
})
@ActiveProfiles("dev")
class DevProfileTest {
    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    @Test
    void keepsDevelopmentInfrastructureConditionsInTheNewComposition() {
        assertThat(context.getBeansOfType(DevCorsConfig.class)).hasSize(1);
        assertThat(context.getBeansOfType(DevStubServiceTokenProvider.class)).hasSize(1);
        assertThat(context.getBeansOfType(CourseParametersStubController.class)).hasSize(1);
        assertThat(context.getBeansOfType(RoadmapAuthorizationStubController.class)).hasSize(1);
        assertThat(context.getBeansOfType(ChallengeEventListener.class)).hasSize(1);
        assertThat(context.getBeansOfType(AttemptExpirationWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(TheoreticalAttemptRecovery.class)).hasSize(1);
        assertThat(context.getBeansOfType(TheoreticalAttemptRecoveryWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(OutboxAdminController.class)).hasSize(1);
        assertThat(context.getBeansOfType(OutboxPublisher.class)).isEmpty();
        assertThat(context.getBeansOfType(PracticalAttemptRecovery.class)).isEmpty();
    }
}
