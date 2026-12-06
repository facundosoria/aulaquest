package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.*;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.*;
import ar.edu.utn.frc.tup.p4.engine.dispatch.LocalSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class LocalNodeEngineTest {
    static EngineService engine(RunnerClient runner) {
        return new EngineService(new StaticAnalyzerRegistry(), new EvaluationCompletionService(new QualityAggregator(),
                new FeedbackGenerator(), List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                        new ComplexityEvaluator(), new StyleEvaluator())), new LocalSandboxDispatcher(runner));
    }

    static EvaluationProfile profile() {
        return EvaluationProfile.builder().id("javascript").version(1).language(ProgrammingLanguage.JAVASCRIPT)
                .sandboxImageId("node-22-sandbox").correctnessThreshold(BigDecimal.ZERO)
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(70))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(30)).build();
    }

    static void assertHalfPassed(EngineResult result) {
        assertThat(result.getQuality()).isEqualByComparingTo("50.00");
        for (var dimension : result.getDimensionResults()) {
            if (dimension.getDimensionType() == DimensionType.CORRECTNESS) {
                assertThat(dimension.getState()).isEqualTo(DimensionState.COMPLETED);
                assertThat(dimension.getWeight()).isEqualByComparingTo("100");
            } else {
                assertThat(dimension.getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
                assertThat(dimension.getWeight()).isEqualByComparingTo("0");
            }
        }
    }

    @Test
    void actualVitestCasesAreScoredOnlyByTheirPassedFraction() throws Exception {
        String passed = new String(VitestJunitReportMapperTest.fixture("success"), StandardCharsets.UTF_8);
        String failed = new String(VitestJunitReportMapperTest.fixture("assertion"), StandardCharsets.UTF_8)
                .replace("visible/index.test.js", "tests/hidden/index.test.js");
        String xml = "<testsuites>" + passed.substring(passed.indexOf("<testsuite "), passed.indexOf("</testsuites>"))
                + failed.substring(failed.indexOf("<testsuite "), failed.indexOf("</testsuites>")) + "</testsuites>";
        RunnerResult mapped = new VitestJunitReportMapper().parse(xml.getBytes(StandardCharsets.UTF_8), List.of(
                FileContent.builder().path("visible/index.test.js").build(),
                FileContent.builder().path("tests/hidden/index.test.js").build()));
        assertHalfPassed(engine(StubRunnerClient.returning(mapped)).evaluate("attempt", List.of(), List.of(), profile()));
    }

    @Test
    void unavailableLocalRunnerKeepsTheEvaluationPending() {
        assertThat(engine(StubRunnerClient.down("Node runner disabled")).evaluate("attempt", List.of(), List.of(), profile())
                .getStatus()).isEqualTo(EngineResultStatus.PARTIAL_PENDING);
    }
}
