package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingWireRequestTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void keepsTheRetainedPromptBytesAndNeverInjectsCredentialsOrIdentityFieldsIntoTheModelText() {
        var request = request();
        var prompt = new GradingPromptRenderer().render(request);
        var wire = GradingWireRequest.from(prompt, 4000, 15000);

        var tree = json.readTree(wire.toJson());

        assertThat(tree.path("contract_version").asInt()).isEqualTo(1);
        assertThat(tree.path("inference_id").asText()).isEqualTo(request.inferenceId().toString());
        assertThat(tree.path("evaluator_enabled").asBoolean()).isTrue();
        assertThat(tree.path("purpose").asText()).isEqualTo("PRACTICAL_GRADER");
        assertThat(tree.has("payload_hash")).isFalse();
        assertThat(tree.path("messages").get(0).path("content").asText()).isEqualTo(prompt.systemInstructions());
        assertThat(tree.path("messages").get(1).path("content").asText()).isEqualTo(prompt.inputJson());
        assertThat(tree.path("response_format").path("type").asText()).isEqualTo("JSON_SCHEMA");
        assertThat(tree.path("execution").path("max_output_tokens").asInt()).isEqualTo(4000);
        assertThat(wire.toJson()).doesNotContain("Bearer", "authorization", "api_key");
    }

    @Test
    void theSameEnvelopeAlwaysProducesTheSameBytesAndHash() {
        var prompt = new GradingPromptRenderer().render(request());
        var wire = GradingWireRequest.from(prompt, 4000, 15000);

        assertThat(wire.toJson()).isEqualTo(GradingWireRequest.from(prompt, 4000, 15000).toJson());
        assertThat(wire.bodySha256()).isEqualTo(GradingWireRequest.sha256(wire.toJson()));
        assertThat(wire.bodySha256()).matches("[a-f0-9]{64}").isNotEqualTo(wire.payloadHash());
    }

    @Test
    void anIncompleteEnvelopeIsRejectedInsteadOfBeingSent() {
        assertThatThrownBy(() -> new GradingWireRequest(UUID.randomUUID(), " ", "v2", "system", "{}", "{}", null, 10, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GradingWireRequest(UUID.randomUUID(), "hash", "v2", "system", "{}", "{}", null, 0, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static GradingInferenceRequest request() {
        var rubric = new GradingRubric(DefaultGradingRubric.create().criteria(),
                List.of(new GradingRubric.InstructionSection("private_rules", "Private rules", "Private guidance here")));
        var selection = new RepositoryGradingSelection("attempt", "challenge",
                RepositoryGradingSelection.Mode.LLM,
                new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, "practical-grading-v2", rubric));
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort",
                "a".repeat(40), ProgrammingLanguage.JAVA, "Implement addition",
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        return new GradingInferenceRequest(UUID.randomUUID(), selection, submission,
                new GradingInferenceRequest.ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
    }
}
