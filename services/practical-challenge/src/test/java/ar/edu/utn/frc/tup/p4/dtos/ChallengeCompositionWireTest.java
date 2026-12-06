package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeCompositionWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void aLegacyResponseHasExactlyTheKeysItHadBeforeTheComposition() throws Exception {
        PracticalChallengeResponse legacy = new PracticalChallengeResponse("id", "t", "s", Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, "repo", "sha", "cohort",
                null, null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(legacy));

        assertThat(json.has("composition_version")).isFalse();
        assertThat(json.has("execution_function")).isFalse();
        assertThat(json.fieldNames()).toIterable().contains("frontend_kind", "repository_url", "version_commit_sha",
                "course_cohort_id");
    }

    @Test
    void aComposedResponseExposesBothFieldsInSnakeCase() throws Exception {
        PracticalChallengeResponse composed = new PracticalChallengeResponse("id", "t", "s", Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE,
                "repo", "sha", "cohort", null, null, 1, ExecutionFunction.FRONTEND);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(composed));

        assertThat(json.get("composition_version").asInt()).isEqualTo(1);
        assertThat(json.get("execution_function").asText()).isEqualTo("FRONTEND");
        assertThat(json.has("compositionVersion")).isFalse();
        assertThat(json.has("executionFunction")).isFalse();
    }

    @Test
    void persistenceKindIsSnakeCaseAndAbsentForALegacyResponse() throws Exception {
        PracticalChallengeResponse legacy = new PracticalChallengeResponse("id", "t", "s", Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, "repo", "sha", "cohort",
                null, null);
        PracticalChallengeResponse persistent = new PracticalChallengeResponse("id", "t", "s", Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, FrontendKind.NONE,
                "repo", "sha", "cohort", null, null, 1, null);
        persistent.setPersistenceKind(ar.edu.utn.frc.tup.p4.enums.PersistenceKind.H2);

        assertThat(mapper.readTree(mapper.writeValueAsString(legacy)).has("persistence_kind")).isFalse();
        JsonNode json = mapper.readTree(mapper.writeValueAsString(persistent));
        assertThat(json.get("persistence_kind").asText()).isEqualTo("H2");
        assertThat(json.has("persistenceKind")).isFalse();
        PracticalChallengeRequest request = mapper.readValue("""
                {"challenge_id":"123e4567-e89b-12d3-a456-426614174000","course_id":"c","language":"JAVA",
                 "composition_version":1,"persistence_kind":"H2"}
                """, PracticalChallengeRequest.class);
        assertThat(request.getPersistenceKind()).isEqualTo(ar.edu.utn.frc.tup.p4.enums.PersistenceKind.H2);
    }

    @Test
    void theStackAndComponentsLayoutAreAdditiveSnakeCaseFields() throws Exception {
        PracticalChallengeResponse legacy = new PracticalChallengeResponse("id", "t", "s", Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, "repo", "sha", "cohort",
                null, null);
        PracticalChallengeResponse stacked = new PracticalChallengeResponse("id", "t", "s", Difficulty.BASIC,
                ChallengeType.REFACTORING, ProgrammingLanguage.JAVA, FrontendKind.NONE, "repo", "sha", "cohort",
                null, null, 1, null);
        stacked.setStackId("spring-boot");
        stacked.setComponentsLayout(Boolean.TRUE);

        JsonNode legacyJson = mapper.readTree(mapper.writeValueAsString(legacy));
        JsonNode stackedJson = mapper.readTree(mapper.writeValueAsString(stacked));

        assertThat(legacyJson.has("stack_id")).isFalse();
        assertThat(legacyJson.has("components_layout")).isFalse();
        assertThat(stackedJson.get("stack_id").asText()).isEqualTo("spring-boot");
        assertThat(stackedJson.get("components_layout").asBoolean()).isTrue();
        assertThat(stackedJson.has("stackId")).isFalse();
        assertThat(stackedJson.has("componentsLayout")).isFalse();
    }

    @Test
    void aLegacyRequestStillDeserializesWithNoComposition() throws Exception {
        PracticalChallengeRequest request = mapper.readValue("""
                {"challenge_id":"123e4567-e89b-12d3-a456-426614174000","course_id":"c","language":"JAVASCRIPT"}
                """, PracticalChallengeRequest.class);

        assertThat(request.getCompositionVersion()).isNull();
        assertThat(request.getExecutionFunction()).isNull();
    }

    @Test
    void aRequestReadsTheSnakeCaseCompositionFields() throws Exception {
        PracticalChallengeRequest request = mapper.readValue("""
                {"challenge_id":"123e4567-e89b-12d3-a456-426614174000","course_id":"c",
                 "language":"JAVASCRIPT","composition_version":1,"execution_function":"BACKEND"}
                """, PracticalChallengeRequest.class);

        assertThat(request.getCompositionVersion()).isEqualTo(1);
        assertThat(request.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
    }

    @Test
    void aRequestReadsTheWebStackInSnakeCase() throws Exception {
        PracticalChallengeRequest request = mapper.readValue("""
                {"challenge_id":"123e4567-e89b-12d3-a456-426614174000","course_id":"c",
                 "language":"JAVA","composition_version":1,"persistence_kind":"H2",
                 "stack_id":"spring-boot-jpa-h2"}
                """, PracticalChallengeRequest.class);

        assertThat(request.getStackId()).isEqualTo("spring-boot-jpa-h2");
        assertThat(mapper.readTree(mapper.writeValueAsString(request)).has("stackId")).isFalse();
    }

    @Test
    void aRequestReadsTheTechnologiesNextToTheFieldsItMustAgreeWith() throws Exception {
        PracticalChallengeRequest request = mapper.readValue("""
                {"challenge_id":"123e4567-e89b-12d3-a456-426614174000","course_id":"c",
                 "technologies":["java","angular"],"language":"JAVA","frontend_kind":"ANGULAR"}
                """, PracticalChallengeRequest.class);

        assertThat(request.getTechnologies()).containsExactly("java", "angular");
        assertThat(request.getFrontendKind()).isEqualTo(FrontendKind.ANGULAR);
    }
}
