package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class GradingInferenceFingerprintTest {

    @Test
    void aV5RequestWithoutLanguageHashesLikeTheSpanishPromptItIsRenderedWith() throws Exception {
        var unspecified = GradingPromptFixtures.requestV5(null);
        var spanish = GradingPromptFixtures.requestV5("es");

        var rendered = new GradingPromptRenderer().render(unspecified);

        assertThat(JsonMapper.builder().build().readTree(rendered.inputJson()).get("language").asText())
                .isEqualTo("es");
        assertThat(GradingInferenceFingerprint.of(unspecified)).isEqualTo(GradingInferenceFingerprint.of(spanish));
        assertThat(GradingInferenceFingerprint.of(unspecified))
                .isNotEqualTo(GradingInferenceFingerprint.of(GradingPromptFixtures.requestV5("en")));
    }

    @Test
    void earlierTemplatesKeepTheirHashAndAreNeverNormalizedToSpanish() {
        var legacy = GradingPromptFixtures.request(
                DefaultGradingRubric.LEGACY_PROMPT_TEMPLATE_VERSION, ProgrammingLanguage.JAVA);
        var readable = GradingPromptFixtures.request(
                GradingPromptRenderer.READABLE_TEXT_TEMPLATE, ProgrammingLanguage.JAVA);
        var readableWithLanguage = new GradingInferenceRequest(readable.inferenceId(), readable.selection(),
                readable.submission(), readable.execution(), readable.refactoringEvidence(), "es");

        assertThat(legacy.feedbackLanguage()).isNull();
        assertThat(GradingInferenceFingerprint.of(legacy)).isEqualTo(GradingInferenceFingerprint.of(legacy));
        assertThat(GradingInferenceFingerprint.of(readable))
                .isNotEqualTo(GradingInferenceFingerprint.of(readableWithLanguage));
    }
}
