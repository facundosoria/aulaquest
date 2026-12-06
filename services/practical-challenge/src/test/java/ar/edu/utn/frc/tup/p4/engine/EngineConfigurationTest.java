package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.Evaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for {@link EngineConfiguration} bean wiring. */
class EngineConfigurationTest {

    private final EngineConfiguration config = new EngineConfiguration();

    @Test
    void staticAnalyzerRegistryReturnsNonNull() {
        assertThat(config.staticAnalyzerRegistry()).isNotNull();
    }

    @Test
    void qualityAggregatorReturnsNonNull() {
        assertThat(config.qualityAggregator()).isNotNull();
    }

    @Test
    void feedbackGeneratorReturnsNonNull() {
        assertThat(config.feedbackGenerator()).isNotNull();
    }

    @Test
    void correctnessEvaluatorReturnsCorrectnessType() {
        assertThat(config.correctnessEvaluator()).isInstanceOf(CorrectnessEvaluator.class);
    }

    @Test
    void performanceEvaluatorReturnsPerformanceType() {
        assertThat(config.performanceEvaluator()).isInstanceOf(PerformanceEvaluator.class);
    }

    @Test
    void complexityEvaluatorReturnsComplexityType() {
        assertThat(config.complexityEvaluator()).isInstanceOf(ComplexityEvaluator.class);
    }

    @Test
    void styleEvaluatorReturnsStyleType() {
        assertThat(config.styleEvaluator()).isInstanceOf(StyleEvaluator.class);
    }

    @Test
    void evaluationCompletionServiceReturnsNonNull() {
        var aggregator = mock(QualityAggregator.class);
        var generator = mock(FeedbackGenerator.class);
        var evaluators = List.<Evaluator>of(
                new CorrectnessEvaluator(), new PerformanceEvaluator(),
                new ComplexityEvaluator(), new StyleEvaluator());

        var service = config.evaluationCompletionService(aggregator, generator, evaluators);

        assertThat(service).isNotNull();
    }

    @Test
    void sandboxModeGuardReturnsNonNullWithLocalMode() {
        var environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"local"});

        var guard = config.sandboxModeGuard(environment, "local");

        assertThat(guard).isNotNull();
    }

    @Test
    void engineServiceReturnsNonNull() {
        var guard = mock(SandboxModeGuard.class);
        var registry = mock(StaticAnalyzerRegistry.class);
        var completion = mock(EvaluationCompletionService.class);
        var dispatcher = mock(SandboxDispatcher.class);

        var engine = config.engineService(guard, registry, completion, dispatcher,
                mock(org.springframework.beans.factory.ObjectProvider.class));

        assertThat(engine).isNotNull();
    }
}
