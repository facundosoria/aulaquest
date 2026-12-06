package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.services.LlmGradingRetentionService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class GradingRetentionPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(BindingConfiguration.class);

    @Test
    void bindsExplicitOperationalLimitsAndRejectsMissingOrUnsafeLimits() {
        runner.withPropertyValues("app.engine.grading.retention.days=30", "app.engine.grading.retention.batch-size=100")
                .run(context -> assertThat(context.getBean(GradingRetentionProperties.class))
                        .isEqualTo(new GradingRetentionProperties(30, 100)));
        for (String days : new String[] {"0", "-1", "3651", "invalid", ""}) {
            runner.withPropertyValues("app.engine.grading.retention.days=" + days,
                            "app.engine.grading.retention.batch-size=100")
                    .run(context -> assertThat(context).hasFailed());
        }
        for (String size : new String[] {"0", "-1", "1001", "invalid", ""}) {
            runner.withPropertyValues("app.engine.grading.retention.days=30",
                            "app.engine.grading.retention.batch-size=" + size)
                    .run(context -> assertThat(context).hasFailed());
        }
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void scheduledEntryPointDelegatesOneBoundedBatchToTheTransactionalService() {
        var retention = mock(LlmGradingRetentionService.class);
        new GradingRetentionJob(retention).eraseExpiredPayloads();
        verify(retention).eraseExpiredBatch();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(GradingRetentionProperties.class)
    static class BindingConfiguration {
    }
}
