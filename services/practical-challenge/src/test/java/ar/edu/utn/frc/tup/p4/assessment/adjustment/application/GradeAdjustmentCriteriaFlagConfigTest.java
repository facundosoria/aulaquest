package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriteriaCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.CriterionScoreEdit;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies Spring property binding for {@code app.grade-adjustments.criteria.enabled}
 * (default {@code true} from {@code application.yml}, and disabled when {@code false}).
 */
class GradeAdjustmentCriteriaFlagConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withBean(AttemptGradeAdjustmentRepository.class, () -> {
                var repo = mock(AttemptGradeAdjustmentRepository.class);
                when(repo.findPublishedGrade("attempt-1")).thenReturn(Optional.of(
                        new PublishedGrade(new BigDecimal("70.00"), UUID.randomUUID(), "COMPLETED", null)));
                when(repo.nextRevision("attempt-1")).thenReturn(2);
                return repo;
            })
            .withBean(EngineCorrectionJpaRepository.class, () -> mock(EngineCorrectionJpaRepository.class))
            .withBean(Clock.class, () -> Clock.fixed(Instant.parse("2026-11-18T12:00:00Z"), ZoneOffset.UTC))
            .withBean(EventPublisher.class, () -> mock(EventPublisher.class))
            .withBean(GradeAdjustmentBaselineProvider.class, () -> mock(GradeAdjustmentBaselineProvider.class))
            .withUserConfiguration(TestConfig.class, AttemptGradeAdjustmentService.class);

    @Test
    void criteriaFlagDefaultsToTrueInApplicationYml() {
        runner.run(context -> {
            assertThat(context.getEnvironment().getProperty("app.grade-adjustments.criteria.enabled", Boolean.class))
                    .isTrue();
            AttemptGradeAdjustmentService service = context.getBean(AttemptGradeAdjustmentService.class);
            assertThat(service).isNotNull();
        });
    }

    @Test
    void criteriaFlagFalseBlocksCriteriaInServiceWhileGlobalStillWorks() {
        runner.withPropertyValues("app.grade-adjustments.criteria.enabled=false").run(context -> {
            AttemptGradeAdjustmentService service = context.getBean(AttemptGradeAdjustmentService.class);
            assertThatThrownBy(() -> service.adjustCriteria("attempt-1", "prof-1", new CriteriaCommand(
                    null, List.of(new CriterionScoreEdit("c1", BigDecimal.TEN)), null, "Reason", null, false, 1)))
                    .isInstanceOf(GradeAdjustmentCriteriaDisabledException.class);

            var global = service.adjust("attempt-1", "prof-1",
                    new AdjustCommand(new BigDecimal("80.00"), "Global", null, false));
            assertThat(global.quality()).isEqualByComparingTo("80.00");
        });
    }

    @EnableConfigurationProperties
    static class TestConfig {
    }
}
