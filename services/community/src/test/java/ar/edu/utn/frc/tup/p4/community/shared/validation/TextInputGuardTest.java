package ar.edu.utn.frc.tup.p4.community.shared.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportReason;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.CreateReportRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ResolveReportRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdatePostRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Free text accepted by a request DTO must never carry a NUL character, which PostgreSQL rejects in TEXT columns
 * and would otherwise surface as a 500.
 */
class TextInputGuardTest {

    private static final String NUL_TEXT = "before\u0000after";
    private static final String CLEAN_TEXT = "before after";
    private static final String TITLE = "A valid question title";

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("textFields")
    @DisplayName("a NUL character is rejected on the field")
    void rejectsNul(final String label, final String field, final TextCase textCase) {
        final Set<ConstraintViolation<Object>> violations = validator.validate(textCase.build(NUL_TEXT));

        assertThat(violations).extracting(v -> v.getPropertyPath().toString()).containsExactly(field);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("textFields")
    @DisplayName("clean text is accepted on the field")
    void acceptsCleanText(final String label, final String field, final TextCase textCase) {
        assertThat(validator.validate(textCase.build(CLEAN_TEXT))).isEmpty();
    }

    @Test
    @DisplayName("an absent optional text is not a violation")
    void acceptsAbsentOptionalText() {
        final CreateReportRequest report = new CreateReportRequest(
                ReportTargetType.POST, UUID.randomUUID(), ReportReason.SPAM, null);

        assertThat(validator.validate(report)).isEmpty();
        assertThat(validator.validate(new UpdateAnswerRequest(CLEAN_TEXT))).isEmpty();
    }

    @Test
    @DisplayName("a NUL character in an updated tag is rejected")
    void rejectsNulInAnUpdatedTag() {
        final UpdatePostRequest request = new UpdatePostRequest(TITLE, List.of("java", NUL_TEXT), CLEAN_TEXT, null);

        assertThat(validator.validate(request)).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("tags[1].<list element>");
    }

    @Test
    @DisplayName("a report description is bounded to 500 characters")
    void boundsReportDescription() {
        final CreateReportRequest atLimit = report("x".repeat(CreateReportRequest.MAX_DESCRIPTION_LENGTH));
        final CreateReportRequest overLimit = report("x".repeat(CreateReportRequest.MAX_DESCRIPTION_LENGTH + 1));

        assertThat(validator.validate(atLimit)).isEmpty();
        assertThat(validator.validate(overLimit)).extracting(v -> v.getPropertyPath().toString())
                .containsExactly("description");
    }

    static Stream<Arguments> textFields() {
        return Stream.of(
                field("CreateAnswerRequest", "contentMarkdown", t -> new CreateAnswerRequest(t)),
                field("UpdateAnswerRequest", "contentMarkdown", t -> new UpdateAnswerRequest(t, null)),
                field("UpdateAnswerRequest", "reason", t -> new UpdateAnswerRequest(CLEAN_TEXT, t)),
                field("CreateCommentRequest", "contentText", t -> new CreateCommentRequest(t)),
                field("UpdateCommentRequest", "contentText", t -> new UpdateCommentRequest(t)),
                field("UpdatePostRequest", "contentMarkdown",
                        t -> new UpdatePostRequest(TITLE, List.of("java"), t, null)),
                field("UpdatePostRequest", "reason",
                        t -> new UpdatePostRequest(TITLE, List.of("java"), CLEAN_TEXT, t)),
                field("FeedRequest", "tag[0].<list element>", t -> new FeedRequest(null, null, List.of(t), null, null, null, null)),
                field("FeedRequest", "q", t -> new FeedRequest(null, null, null, t, null, null, null)),
                field("CreateReportRequest", "description", t -> report(t)),
                field("ModerationActionRequest", "reason",
                        t -> new ModerationActionRequest(ModerationAction.HIDE, t, null, null)),
                field("ResolveReportRequest", "resolutionNotes",
                        t -> new ResolveReportRequest(ReportStatus.RESOLVED, t)));
    }

    private static Arguments field(final String dto, final String name, final TextCase textCase) {
        return Arguments.of(dto + "." + name, name, textCase);
    }

    private static CreateReportRequest report(final String description) {
        return new CreateReportRequest(ReportTargetType.POST, UUID.randomUUID(), ReportReason.OTHER, description);
    }

    /** Builds a request whose only variable text is the given value. */
    @FunctionalInterface
    interface TextCase {
        Object build(String text);
    }
}
