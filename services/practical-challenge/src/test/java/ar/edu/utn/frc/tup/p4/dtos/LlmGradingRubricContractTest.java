package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.services.LlmGradingRubricMapper;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LlmGradingRubricContractTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final LlmGradingRubricMapper mapper = new LlmGradingRubricMapper();

    @Test
    void everyNewWireMemberHasAnExplicitSnakeCaseName() throws Exception {
        for (Class<?> type : new Class<?>[]{LlmGradingRubricRequest.class, LlmGradingRubricRequest.Criterion.class,
                LlmGradingRubricRequest.InstructionSection.class, LlmGradingRubricResponse.class, LlmGradingCriteriaResponse.class,
                LlmGradingEvaluatorRequest.class, LlmGradingEvaluatorResponse.class,
                LlmGradingPromptApprovalRequest.class, LlmGradingPromptResponse.class}) {
            for (var component : type.getRecordComponents()) {
                var property = type.getDeclaredField(component.getName()).getAnnotation(JsonProperty.class);
                assertThat(property).as(type.getSimpleName() + "." + component.getName()).isNotNull();
                assertThat(property.value()).matches("[a-z][a-z0-9]*(_[a-z0-9]+)*");
            }
        }
    }

    @Test
    void templateCanBeSubmittedWithoutRenamingKeysOrLosingPrivateInstructions() {
        var request = mapper.template();
        var roundtrip = json.readValue(json.writeValueAsString(request), LlmGradingRubricRequest.class);

        assertThat(roundtrip).isEqualTo(request);
        assertThat(mapper.toDomain(roundtrip)).isEqualTo(DefaultGradingRubric.create());
        assertThat(keys(request)).isEqualTo(Set.of("criteria", "instruction_sections"));
        assertThat(keys(request.criteria().getFirst())).isEqualTo(Set.of("criterion_id", "label", "description", "weight"));
        assertThat(keys(request.instructionSections().getFirst())).isEqualTo(Set.of("section_id", "title", "content"));
    }

    @Test
    void publicProjectionStructurallyExcludesPrivateContentAndInternalTemplateIdentity() {
        var version = new GradingRubricVersion(UUID.randomUUID(), "challenge", 7,
                DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, DefaultGradingRubric.create());
        var teacher = mapper.authoring(version);
        var student = mapper.criteria(version);

        assertThat(keys(teacher)).isEqualTo(Set.of("rubric_version_id", "challenge_id", "rubric_version",
                "prompt_template_version", "criteria", "instruction_sections"));
        assertThat(keys(student)).isEqualTo(Set.of("rubric_version_id", "challenge_id", "rubric_version", "criteria"));
        assertThat(student.criteria()).isEqualTo(teacher.criteria());
        assertThat(json.writeValueAsString(student)).doesNotContain("instruction_sections", "execution_evidence",
                "prompt_template_version", "instructionSections");
    }

    private Set<?> keys(Object value) {
        return json.readValue(json.writeValueAsString(value), Map.class).keySet();
    }
}
