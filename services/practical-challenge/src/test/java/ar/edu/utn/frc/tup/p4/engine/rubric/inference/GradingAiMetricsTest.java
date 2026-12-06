package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class GradingAiMetricsTest {
    private static final String NL = "\n";
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final GradingAiMetrics metrics = new GradingAiMetrics(provider(registry));

    @Test
    void eachEventIncrementsItsCounterWithABoundedTag() {
        metrics.retried("OUTPUT_TRUNCATED");
        metrics.retried("not-a-known-reason/with-an-id-1234");
        metrics.provisionalPublished();
        metrics.rectified();
        metrics.normalized("TEXT_TRIMMED");
        metrics.normalized("something-unbounded");
        metrics.feedbackCorrected("SOLUTION");
        metrics.feedbackCorrected("made-up");
        metrics.teacherKeyFallback("TEACHER_KEY_REJECTED");
        metrics.teacherKeyFallback(null);

        assertThat(count("grading.ai.retries", "reason", "OUTPUT_TRUNCATED")).isEqualTo(1);
        assertThat(count("grading.ai.retries", "reason", "OTHER")).isEqualTo(1);
        assertThat(registry.find("grading.ai.retries").tag("reason", "not-a-known-reason/with-an-id-1234").counter())
                .isNull();
        assertThat(registry.counter("grading.ai.provisional.published").count()).isEqualTo(1);
        assertThat(registry.counter("grading.ai.rectified").count()).isEqualTo(1);
        assertThat(count("grading.ai.normalizations", "rule", "TEXT_TRIMMED")).isEqualTo(1);
        assertThat(count("grading.ai.normalizations", "rule", "OTHER")).isEqualTo(1);
        assertThat(count("grading.ai.feedback.corrections", "violation", "SOLUTION")).isEqualTo(1);
        assertThat(count("grading.ai.feedback.corrections", "violation", "REJECTED")).isEqualTo(1);
        assertThat(count("grading.ai.teacher.key.fallbacks", "reason", "TEACHER_KEY_REJECTED")).isEqualTo(1);
        assertThat(count("grading.ai.teacher.key.fallbacks", "reason", "OTHER")).isEqualTo(1);
    }

    @Test
    void eachProductionNormalizationIsCounted() {
        for (var rule : GradingOutputNormalizer.Normalization.values()) {
            metrics.normalized(rule.name());
            assertThat(count("grading.ai.normalizations", "rule", rule.name())).isEqualTo(1);
        }
        assertThat(registry.find("grading.ai.normalizations").tag("rule", "OTHER").counter()).isNull();
        assertThat(GradingAiMetrics.NORMALIZATION_RULES).hasSameSizeAs(
                GradingOutputNormalizer.Normalization.values());
    }

    @Test
    void theProductionReaderCountsTheFixesOfAnAnswerItRead() {
        var reader = new GradingWireResponseReader(metrics);
        var request = GradingPromptFixtures.requestV6();
        var receipt = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
        receipt.put("contract_version", 1);
        receipt.put("inference_id", request.inferenceId().toString());
        receipt.put("request_sha256", "b".repeat(64));
        receipt.put("status", "COMPLETED");
        String wrapped = "Here is my grading:" + NL + "```json" + NL + GradingPromptFixtures.OUTPUT_V6
                .replace("\"score\":90", "\"score\":\"90\"") + "```" + NL + "Hope it helps.";
        receipt.putObject("output").put("schema_valid", true).put("raw_text", wrapped);

        var outcome = reader.read(request, "b".repeat(64),
                new LlmInferenceTransport.Response(200, receipt.toString(), null));

        assertThat(outcome).isInstanceOf(GradingInferencePort.Completed.class);
        assertThat(count("grading.ai.normalizations", "rule", "WRAPPER_STRIPPED")).isEqualTo(1);
        assertThat(count("grading.ai.normalizations", "rule", "SCORE_COERCED")).isEqualTo(1);
    }

    @Test
    void withoutARegistryEveryCallIsANoOp() {
        var detached = new GradingAiMetrics(new StaticListableBeanFactory().getBeanProvider(MeterRegistry.class));

        assertThatCode(() -> {
            detached.retried("OUTPUT_TRUNCATED");
            detached.provisionalPublished();
            detached.rectified();
            detached.normalized("TRIM_TEXT");
            detached.feedbackCorrected("SOLUTION");
            detached.teacherKeyFallback("NO_TEACHER_KEY");
        }).doesNotThrowAnyException();
    }

    private double count(String name, String tag, String value) {
        return registry.get(name).tag(tag, value).counter().count();
    }

    private static ObjectProvider<MeterRegistry> provider(MeterRegistry meters) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", meters);
        return beans.getBeanProvider(MeterRegistry.class);
    }
}
