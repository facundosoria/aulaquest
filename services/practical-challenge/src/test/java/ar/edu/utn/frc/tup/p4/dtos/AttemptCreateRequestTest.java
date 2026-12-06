package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests for {@link AttemptCreateRequest} cohort resolution and permissions. */
class AttemptCreateRequestTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final String CHALLENGE_ID = "22222222-2222-2222-2222-222222222222";
    private static final String STUDENT_ID = "33333333-3333-3333-3333-333333333333";
    private static final String COHORT_ID = "44444444-4444-4444-4444-444444444444";
    private static final String COURSE_ID = "55555555-5555-5555-5555-555555555555";
    private static final String PUBLICATION_ID = "66666666-6666-6666-6666-666666666666";

    @Test
    void effectiveCohortIdReturnsCohortWhenPresent() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COHORT_ID);

        assertThat(request.effectiveCohortId()).isEqualTo(COHORT_ID);
    }

    @Test
    void effectiveCohortIdReturnsCourseIdWhenCohortAbsentAndCourseIsUuid() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, null, COURSE_ID, null, null, null);

        assertThat(request.effectiveCohortId()).isEqualTo(COURSE_ID);
    }

    @Test
    void effectiveCohortIdReturnsNullWhenCourseIdIsNotUuid() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, null, "not-a-uuid", null, null, null);

        assertThat(request.effectiveCohortId()).isNull();
    }

    @Test
    void effectiveCohortIdReturnsNullWhenBothAbsent() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID);

        assertThat(request.effectiveCohortId()).isNull();
    }

    @Test
    void effectiveCohortIdReturnsNullWhenCohortIsBlank() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, "  ", COURSE_ID, null, null, null);

        assertThat(request.effectiveCohortId()).isEqualTo(COURSE_ID);
    }

    @Test
    void isCohortResolvableReturnsTrueWhenCohortPresent() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COHORT_ID);

        assertThat(request.isCohortResolvable()).isTrue();
    }

    @Test
    void isCohortResolvableReturnsTrueWhenCourseIdIsUuid() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, null, COURSE_ID, null, null, null);

        assertThat(request.isCohortResolvable()).isTrue();
    }

    @Test
    void isCohortResolvableReturnsFalseWhenNoCohortResolvable() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, null, "not-a-uuid", null, null, null);

        assertThat(request.isCohortResolvable()).isFalse();
    }

    @Test
    void isCohortResolvableReturnsFalseWhenBothNull() {
        var request = new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID);

        assertThat(request.isCohortResolvable()).isFalse();
    }

    @Test
    void omittedLlmAllowedIsDenied() {
        var request = AttemptCreateRequest.builder().attemptId(ATTEMPT_ID)
                .practicalChallengeId(CHALLENGE_ID).studentId(STUDENT_ID).courseCohortId(COHORT_ID).build();

        assertThat(request.effectiveLlmAllowed()).isFalse();
    }

    @Test
    void explicitTrueLlmAllowedIsHonored() {
        var request = AttemptCreateRequest.builder().attemptId(ATTEMPT_ID)
                .practicalChallengeId(CHALLENGE_ID).studentId(STUDENT_ID).courseCohortId(COHORT_ID)
                .llmAllowed(true).build();

        assertThat(request.effectiveLlmAllowed()).isTrue();
    }

    @Test
    void explicitFalseLlmAllowedIsHonored() {
        var request = AttemptCreateRequest.builder().attemptId(ATTEMPT_ID)
                .practicalChallengeId(CHALLENGE_ID).studentId(STUDENT_ID).courseCohortId(COHORT_ID)
                .llmAllowed(false).build();

        assertThat(request.effectiveLlmAllowed()).isFalse();
    }

    @Test
    void nullLlmAllowedIsDenied() {
        var request = AttemptCreateRequest.builder().attemptId(ATTEMPT_ID)
                .practicalChallengeId(CHALLENGE_ID).studentId(STUDENT_ID).courseCohortId(COHORT_ID)
                .llmAllowed(null).build();

        assertThat(request.effectiveLlmAllowed()).isFalse();
    }

    @Test
    void readsTheSnakeCaseWireField() throws Exception {
        var request = new ObjectMapper().readValue("{\"llm_allowed\":true}", AttemptCreateRequest.class);

        assertThat(request.getLlmAllowed()).isTrue();
        assertThat(request.effectiveLlmAllowed()).isTrue();
    }

    @Test
    void effectiveGradingModeIsNormalizedAndBlankMeansUnknown() {
        assertThat(AttemptCreateRequest.builder().build().effectiveGradingMode()).isNull();
        assertThat(AttemptCreateRequest.builder().gradingMode("  ").build().effectiveGradingMode()).isNull();
        assertThat(AttemptCreateRequest.builder().gradingMode(" manual ").build().effectiveGradingMode())
                .isEqualTo("MANUAL");
    }

    @Test
    void gradingModeIsReadFromTheSnakeCaseField() throws Exception {
        var request = new ObjectMapper().readValue("{\"grading_mode\":\"MIXED\"}", AttemptCreateRequest.class);

        assertThat(request.effectiveGradingMode()).isEqualTo("MIXED");
    }

    @Test
    void publicationIdIsReadFromTheSnakeCaseField() throws Exception {
        var request = new ObjectMapper().readValue("{\"publication_id\":\"" + PUBLICATION_ID + "\"}",
                AttemptCreateRequest.class);

        assertThat(request.getPublicationId()).isEqualTo(PUBLICATION_ID);
        assertThat(request.effectivePublicationId().toString()).isEqualTo(PUBLICATION_ID);
    }

    @Test
    void absentPublicationIdPreservesLegacyContract() {
        assertThat(AttemptCreateRequest.builder().build().effectivePublicationId()).isNull();
    }

    @Test
    void courseSectionIdIsOptionalAndReadFromTheSnakeCaseWireField() throws Exception {
        var mapper = new ObjectMapper();

        assertThat(mapper.readValue("{}", AttemptCreateRequest.class).getCourseSectionId()).isNull();
        assertThat(mapper.readValue("{\"course_section_id\":\"9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102\"}",
                AttemptCreateRequest.class).getCourseSectionId()).isEqualTo("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102");
        assertThat(mapper.writeValueAsString(AttemptCreateRequest.builder().courseSectionId("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102").build()))
                .contains("\"course_section_id\":\"9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102\"").doesNotContain("courseSectionId");
    }

    @Test
    void aCourseSectionIdThatIsNotAUuidFailsValidation() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var request = AttemptCreateRequest.builder().attemptId(ATTEMPT_ID).practicalChallengeId(CHALLENGE_ID)
                    .studentId(STUDENT_ID).courseCohortId(COHORT_ID).courseSectionId("unit-1").build();
            var valid = AttemptCreateRequest.builder().attemptId(ATTEMPT_ID).practicalChallengeId(CHALLENGE_ID)
                    .studentId(STUDENT_ID).courseCohortId(COHORT_ID).courseSectionId("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102").build();

            assertThat(factory.getValidator().validate(request)).extracting(v -> v.getPropertyPath().toString())
                    .containsExactly("courseSectionId");
            assertThat(factory.getValidator().validate(valid)).isEmpty();
        }
    }

    @Test
    void aiRolesKeepTheTriStateOnTheSnakeCaseWireField() throws Exception {
        var mapper = new ObjectMapper();

        assertThat(mapper.readValue("{}", AttemptCreateRequest.class).getAiRoles()).isNull();
        assertThat(mapper.readValue("{\"ai_roles\":null}", AttemptCreateRequest.class).getAiRoles()).isNull();
        assertThat(mapper.readValue("{\"ai_roles\":[]}", AttemptCreateRequest.class).getAiRoles()).isEmpty();
        assertThat(mapper.readValue("{\"ai_roles\":[\"TUTOR\",\"CORRECTOR\",\"UNKNOWN\"]}",
                AttemptCreateRequest.class).getAiRoles()).containsExactly("TUTOR", "CORRECTOR", "UNKNOWN");
    }

    @Test
    void aiRolesAreSerializedAsSnakeCaseAndUnknownNamesAreKeptForTheServiceToIgnore() throws Exception {
        var request = AttemptCreateRequest.builder()
                .aiRoles(List.of("TUTOR", "UNKNOWN")).build();

        var json = new ObjectMapper().writeValueAsString(request);

        assertThat(json).contains("\"ai_roles\":[\"TUTOR\",\"UNKNOWN\"]").doesNotContain("aiRoles");
        assertThat(request.getAiRoles()).containsExactly("TUTOR", "UNKNOWN");
    }

    @Test
    void nullOrAbsentAiRolesDoNotChangeTheLlmPermission() throws Exception {
        var mapper = new ObjectMapper();

        assertThat(mapper.readValue("{\"llm_allowed\":true}", AttemptCreateRequest.class).effectiveLlmAllowed())
                .isTrue();
        assertThat(mapper.readValue("{\"llm_allowed\":true,\"ai_roles\":null}", AttemptCreateRequest.class)
                .effectiveLlmAllowed()).isTrue();
        assertThat(mapper.readValue("{\"ai_roles\":[\"TUTOR\",\"CORRECTOR\"]}", AttemptCreateRequest.class)
                .effectiveLlmAllowed()).isFalse();
    }
}
