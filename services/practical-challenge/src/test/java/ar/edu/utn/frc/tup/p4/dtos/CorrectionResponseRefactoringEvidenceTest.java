package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringEvidenceProjection;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CorrectionResponseRefactoringEvidenceTest {

    @Test
    void exposesTheRefactoringBlockAsStructuredJson() {
        CorrectionResponse response = CorrectionResponse.builder()
                .attemptId("attempt-1")
                .refactoring(RefactoringEvidenceProjection.parse(
                        "{\"behavior\":{\"preserved\":true},\"maintainability\":{},\"policy_version\":1,"
                                + "\"tests_sha\":\"abc\"}"))
                .build();

        JsonNode json = new ObjectMapper().valueToTree(response).path("refactoring");

        assertThat(json.path("behavior").path("preserved").asBoolean()).isTrue();
        assertThat(json.has("refactoring")).isFalse();
        assertThat(json.path("tests_sha").asText()).isEqualTo("abc");
    }

    @Test
    void unwrapsEvidenceStoredWithTheLegacyWrapper() {
        CorrectionResponse response = CorrectionResponse.builder()
                .attemptId("attempt-1")
                .refactoring(RefactoringEvidenceProjection.parse(
                        "{\"refactoring\":{\"behavior\":{\"preserved\":true}}}"))
                .build();

        JsonNode json = new ObjectMapper().valueToTree(response).path("refactoring");

        assertThat(json.path("behavior").path("preserved").asBoolean()).isTrue();
        assertThat(json.has("refactoring")).isFalse();
    }
}
