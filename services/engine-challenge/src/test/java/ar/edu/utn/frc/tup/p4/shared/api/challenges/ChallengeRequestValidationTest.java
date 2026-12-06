package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.LocalDateTime;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Boundary and required-field tests for challenge HTTP request bodies. */
class ChallengeRequestValidationTest {

    private static final jakarta.validation.ValidatorFactory FACTORY =
            Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();
    

    @AfterAll
    static void closeFactory() {
        FACTORY.close();
    }

    @Test
    void createAcceptsExactTextLimitsAndRejectsTheNextCharacter() {
        ChallengeCreateRequest boundary = create("t".repeat(100), "d".repeat(20000),
                "PRACTICAL", "MEDIUM");

        assertThat(VALIDATOR.validate(boundary)).isEmpty();
        assertThat(fields(VALIDATOR.validate(create("t".repeat(101), "d".repeat(20001),
                "PRACTICAL" + "x".repeat(92), "MEDIUM" + "x".repeat(95)))))
                .containsExactlyInAnyOrder("title", "description", "type", "difficulty");
    }

    @Test
    void createAndUpdateDescriptionViolationsNameTheHtmlLengthLimit() {
        String tooLong = "d".repeat(20001);
        ChallengeCreateRequest create = create("Title", tooLong, "THEORETICAL", "MEDIUM");
        ChallengeUpdateRequest update = new ChallengeUpdateRequest(
                "Title", tooLong, "MEDIUM", 2, 60, null, null, null, 1);

        assertThat(VALIDATOR.validate(create)).singleElement()
                .satisfies(violation -> assertThat(violation.getMessage())
                        .isEqualTo("description must not exceed 20000 characters"));
        assertThat(VALIDATOR.validate(update)).singleElement()
                .satisfies(violation -> assertThat(violation.getMessage())
                        .isEqualTo("description must not exceed 20000 characters"));
    }

    @Test
    void updateEnforcesRequiredFieldsBeforeTheUseCaseRuns() {
        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                null, null, null, null, null, null, null, null, null);

        assertThat(fields(VALIDATOR.validate(request))).containsExactlyInAnyOrder(
                "title", "difficulty", "retries", "approvalThreshold", "baseVersion");
    }

    @Test
    void optionalDatesDoNotChangeTheChallengeRequirements() {
        ChallengeCreateRequest create = new ChallengeCreateRequest(
                "Title", "Description", "THEORETICAL", "MEDIUM", 2, 60, null, null, null, null);
        ChallengeUpdateRequest update = new ChallengeUpdateRequest(
                "Title", "Description", "MEDIUM", 2, 60, null, null, null, 1);

        assertThat(VALIDATOR.validate(create)).isEmpty();
        assertThat(VALIDATOR.validate(update)).isEmpty();
    }

    @Test
    void creationNoLongerDeclaresDatesWhileTheEditStillBindsTheDueDate() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        String updateJson = """
                {"title":"Title","description":"Description","difficulty":"MEDIUM",
                 "retries":2,"approval_threshold":60,"due_date":"2026-10-16T12:00:00",
                 "base_version":1}
                """;
        ChallengeCreateRequest create = new ChallengeCreateRequest(
                "Title", "Description", "THEORETICAL", "MEDIUM", 2, 60, null, null, null, null);

        ChallengeUpdateRequest update = mapper.readValue(updateJson, ChallengeUpdateRequest.class);

        assertThat(mapper.writeValueAsString(create)).doesNotContain("due_date", "opens_at");
        assertThat(update.dueDate()).isEqualTo(LocalDateTime.parse("2026-10-16T12:00:00"));
    }

    @Test
    void statusRejectsMissingValues() {
        assertThat(fields(VALIDATOR.validate(new ChallengeStatusChangeRequest(" \t", null))))
                .containsExactly("status");
    }

    private static ChallengeCreateRequest create(String title, String description, String type, String difficulty) {
        return new ChallengeCreateRequest(title, description, type, difficulty, 1, 60, null, null, null, null);
    }

    private static Set<String> fields(Set<? extends ConstraintViolation<?>> violations) {
        return violations.stream().map(violation -> violation.getPropertyPath().toString())
                .collect(java.util.stream.Collectors.toSet());
    }
}
