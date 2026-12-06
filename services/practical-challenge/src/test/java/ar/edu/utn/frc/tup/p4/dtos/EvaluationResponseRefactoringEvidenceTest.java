package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EvaluationResponseRefactoringEvidenceTest {

    @Test
    void projectsTheRefactoringEvidenceAsAJsonBlock() {
        EvaluationResponse response = EvaluationResponse.from(EngineResult.builder()
                .status(EngineResultStatus.COMPLETED).quality(BigDecimal.valueOf(80)).verdict(Verdict.PASSED)
                .feedback(List.of()).feedbackItems(List.of()).dimensionResults(List.of())
                .refactoringEvidence("{\"behavior\":{\"preserved\":true},\"maintainability\":{},"
                        + "\"policy_version\":1,\"tests_sha\":\"abc\"}")
                .build(), "profile-1");

        assertThat(response.getRefactoring()).isNotNull();

        JsonNode json = new ObjectMapper().valueToTree(response).path("refactoring");
        assertThat(json.path("behavior").path("preserved").asBoolean()).isTrue();
        assertThat(json.has("refactoring")).isFalse();
        assertThat(json.path("tests_sha").asText()).isEqualTo("abc");
    }
}
