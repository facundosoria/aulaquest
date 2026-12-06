package ar.edu.utn.frc.tup.p4.community.posts.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateQuestionRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdatePostRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PostRequestValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            validator = factory.getValidator();
        }
    }

    @Test
    @DisplayName("CreateQuestionRequest with null tags normalizes to empty list and produces no violation on tags")
    void createQuestion_nullTags_normalizesToEmptyList() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "Valid Title Question", "Valid markdown content",
                null, "QUESTION", null);

        assertThat(request.tags()).isEmpty();
        final Set<ConstraintViolation<CreateQuestionRequest>> violations = validator.validate(request);
        assertThat(violations).noneMatch(v -> v.getPropertyPath().toString().startsWith("tags"));
    }

    @Test
    @DisplayName("CreateQuestionRequest with empty tags produces no violation on tags")
    void createQuestion_emptyTags_producesNoViolations() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "Valid Title Question", "Valid markdown content",
                List.of(), "QUESTION", null);

        final Set<ConstraintViolation<CreateQuestionRequest>> violations = validator.validate(request);
        assertThat(violations).noneMatch(v -> v.getPropertyPath().toString().startsWith("tags"));
    }

    @Test
    @DisplayName("CreateQuestionRequest with 6 tags produces violation with expected message")
    void createQuestion_exceedingMaxTags_producesViolation() {
        final CreateQuestionRequest request = new CreateQuestionRequest(
                "Valid Title Question", "Valid markdown content",
                List.of("t1", "t2", "t3", "t4", "t5", "t6"), "QUESTION", null);

        final Set<ConstraintViolation<CreateQuestionRequest>> violations = validator.validate(request);
        assertThat(violations).anySatisfy(v -> {
            assertThat(v.getPropertyPath().toString()).isEqualTo("tags");
            assertThat(v.getMessage()).isEqualTo("tags must contain at most 5 items");
        });
    }

    @Test
    @DisplayName("UpdatePostRequest with null tags produces no violation")
    void updatePost_nullTags_producesNoViolations() {
        final UpdatePostRequest request = new UpdatePostRequest(
                "Valid Title Updated", null, "Valid markdown content", null);

        final Set<ConstraintViolation<UpdatePostRequest>> violations = validator.validate(request);
        assertThat(violations).noneMatch(v -> v.getPropertyPath().toString().startsWith("tags"));
    }

    @Test
    @DisplayName("UpdatePostRequest with empty tags produces no violation")
    void updatePost_emptyTags_producesNoViolations() {
        final UpdatePostRequest request = new UpdatePostRequest(
                "Valid Title Updated", List.of(), "Valid markdown content", null);

        final Set<ConstraintViolation<UpdatePostRequest>> violations = validator.validate(request);
        assertThat(violations).noneMatch(v -> v.getPropertyPath().toString().startsWith("tags"));
    }

    @Test
    @DisplayName("UpdatePostRequest with 6 tags produces violation with expected message")
    void updatePost_exceedingMaxTags_producesViolation() {
        final UpdatePostRequest request = new UpdatePostRequest(
                "Valid Title Updated", List.of("t1", "t2", "t3", "t4", "t5", "t6"),
                "Valid markdown content", null);

        final Set<ConstraintViolation<UpdatePostRequest>> violations = validator.validate(request);
        assertThat(violations).anySatisfy(v -> {
            assertThat(v.getPropertyPath().toString()).isEqualTo("tags");
            assertThat(v.getMessage()).isEqualTo("tags must contain at most 5 items");
        });
    }
}
