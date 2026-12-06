package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.attempts.service.AutoEvaluationTimeoutSweep;
import ar.edu.utn.frc.tup.p4.attempts.worker.AutoEvaluationTimeoutWorker;
import ar.edu.utn.frc.tup.p4.authz.ServiceEndpointArchitecture;
import ar.edu.utn.frc.tup.p4.platform.config.DevCorsConfig;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.diagnostics.PingController;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.service.LegacyDailyStreakClaims;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.attempts.worker.AttemptExpirationWorker;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.outbox.controller.OutboxAdminController;
import ar.edu.utn.frc.tup.p4.platform.stubs.CourseParametersStubController;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import java.util.Map;

/** Verifies the production root composes one business implementation and maps every route once. */
class ApplicationCompositionTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withUserConfiguration(Application.class)
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(new ApplicationConversionService()))
            .withPropertyValues(
                    "spring.main.web-application-type=servlet",
                    "spring.datasource.url=jdbc:h2:mem:application-composition;DB_CLOSE_ON_EXIT=FALSE",
                    "spring.jpa.hibernate.ddl-auto=create-drop",
                    "spring.flyway.enabled=false",
                    "eureka.client.enabled=false",
                    "spring.kafka.listener.auto-startup=false",
                    "app.api.public-path=/api/engine-challenge/public",
                    "app.api.private-path=/api/engine-challenge",
                    "app.api.attempts-path=/api/intentos",
                    "app.name=application-composition-test", "app.desc=test", "app.version=test",
                    "app.url=http://localhost:8080", "app.dev-name=test", "app.dev-email=test@example.test",
                    "app.jwks-url=http://localhost:1/.well-known/jwks.json",
                    "app.correction.callback-secret=composition-test-secret",
                    "app.outbox.publisher-enabled=false",
                    "app.correction.expiration-enabled=false",
                    "app.practical-challenge.reconciliation.enabled=false",
                    "app.theoretical-challenge.reconciliation.enabled=false");

    @Test
    void automaticTimeoutHasOneRuntimeOwnerAndHonorsItsFlag() {
        runner.withPropertyValues("app.correction.auto-evaluation.enabled=true").run(context ->
                assertThat(context).hasNotFailed().hasSingleBean(AutoEvaluationTimeoutSweep.class)
                        .hasSingleBean(AutoEvaluationTimeoutWorker.class));
        runner.withPropertyValues("app.correction.auto-evaluation.enabled=false").run(context ->
                assertThat(context).hasNotFailed().hasSingleBean(AutoEvaluationTimeoutSweep.class)
                        .doesNotHaveBean(AutoEvaluationTimeoutWorker.class));
    }

    @Test
    void startsTheSingleBusinessComposition() {
        runner.run(context -> {
            assertThat(context).hasNotFailed()
                    .hasSingleBean(CommonInfrastructureConfiguration.class)
                    .hasSingleBean(EngineComposition.class)
                    .hasSingleBean(ChallengeController.class)
                    .hasSingleBean(OutboxAdminController.class)
                    .hasSingleBean(ChallengeEventListener.class)
                    .hasSingleBean(StreakService.class)
                    .hasSingleBean(LegacyDailyStreakClaims.class)
                    .doesNotHaveBean(AttemptExpirationWorker.class);
        });
    }

    @Test
    void keepsOneRegistrationPerSharedInfrastructureBean() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ProblemDetailsFactory.class)
                    .hasSingleBean(GlobalExceptionHandler.class)
                    .hasSingleBean(EngineAuthzProblemFactory.class)
                    .hasSingleBean(JwksRefreshJob.class)
                    .hasSingleBean(PingController.class)
                    .hasSingleBean(GatewayIdentityFilter.class)
                    .hasSingleBean(CourseParametersProvider.class)
                    .hasSingleBean(GatewayPracticalChallengeClient.class);
            assertThat(context).doesNotHaveBean(CourseParametersStubController.class)
                    .doesNotHaveBean(DevCorsConfig.class);
        });
    }

    @Test
    void serviceReachableRoutesDeclareTheirRequiredScopes() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThatCode(() -> ServiceEndpointArchitecture.assertServiceScopesDeclared(context, Map.of()))
                    .doesNotThrowAnyException();
        });
    }
}
