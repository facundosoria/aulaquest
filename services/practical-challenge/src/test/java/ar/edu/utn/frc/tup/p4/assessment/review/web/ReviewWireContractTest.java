package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewAuthoringStateResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewExchangeResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewPackageResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewPublishRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionResponse;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Pins the snake_case wire of the review package, codes, exchange and authoring bodies. */
class ReviewWireContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void everyReviewDtoDeclaresItsMembersExplicitlyInSnakeCase() {
        List<Class<?>> contracts = new ArrayList<>();
        for (Class<?> root : List.of(ReviewPackageResponse.class, ReviewSessionResponse.class,
                ReviewExchangeResponse.class, ReviewAuthoringStateResponse.class, ReviewCommentResponse.class,
                ReviewCommentRequest.class, ReviewPublishRequest.class)) {
            contracts.add(root);
            contracts.addAll(List.of(root.getDeclaredClasses()));
        }
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor().getAnnotation(JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
    }

    @Test
    void thePackageSerializesTheContractTheWebConsumes() {
        String json = MAPPER.writeValueAsString(new ReviewPackageResponse("attempt-1", "student-1", null, "001", 2,
                "challenge-1", null, "a".repeat(40), Instant.EPOCH, ReviewMode.PREVIEW_FRONT, true, true,
                new ReviewPackageResponse.Tests(3, 2, 1, 0)));

        assertThat(MAPPER.readTree(json).propertyNames()).containsExactlyInAnyOrder("attempt_id", "student_id",
                "student_name", "student_number", "attempt_number", "challenge_id", "challenge_title",
                "submitted_sha", "submitted_at", "review_mode", "archive_available", "correction_available",
                "tests");
    }

    @Test
    void theExchangeHidesTheTokenFromToString() {
        ReviewExchangeResponse response = new ReviewExchangeResponse("secret", Instant.EPOCH,
                new ReviewExchangeResponse.ReviewPackagePayload("attempt-1", "a".repeat(40),
                        Map.of("toolchains", List.of()),
                        new ReviewExchangeResponse.ReviewArchivePayload("/archive", "f".repeat(64), 3)));

        assertThat(response.toString()).doesNotContain("secret");
        String json = MAPPER.writeValueAsString(response);
        assertThat(MAPPER.readTree(json).propertyNames()).containsExactlyInAnyOrder("review_token", "expires_at",
                "review_package");
    }

    @Test
    void theCommentRequestAcceptsANullSuggestion() throws Exception {
        ReviewCommentRequest request = MAPPER.readValue(
                "{\"path\":\"src/Main.java\",\"start_line\":1,\"end_line\":2,\"body\":\"Rename\"}",
                ReviewCommentRequest.class);

        assertThat(request.suggestion()).isNull();
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(new ReviewCommentResponse(UUID.randomUUID(),
                "src/Main.java", 1, 2, "Rename", null))).propertyNames())
                .containsExactlyInAnyOrder("comment_id", "path", "start_line", "end_line", "body", "suggestion");
    }
}
