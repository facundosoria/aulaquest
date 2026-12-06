package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceExceptionHandler;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The student read of the published code review: only the owner reads it, only published rounds
 * leave, and a foreign attempt answers exactly like a missing one.
 */
@WebMvcTest(MyCodeReviewsController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({EvidenceExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class MyCodeReviewsControllerTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String STUDENT = "student-1";
    private static final String OTHER_STUDENT = "student-2";
    private static final String PATH = "/api/practical-challenge/attempts/" + ATTEMPT + "/code-reviews";
    private static final Instant PUBLISHED_AT = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AttemptCodeReviewService codeReviews;

    @MockitoBean
    private AttemptJpaRepository attempts;

    @MockitoBean
    private OrganizationAccess organizationAccess;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void attemptBelongsToStudent() {
        when(organizationAccess.missingResource(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId(STUDENT).courseCohortId("cohort-1").build()));
    }

    @Test
    void ownerReadsThePublishedRoundsWithSnakeCaseAndNoInternalFields() throws Exception {
        when(codeReviews.published(ATTEMPT)).thenReturn(List.of(thread()));

        mvc.perform(get(PATH).headers(identity(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published[0].summary").value("Good structure."))
                .andExpect(jsonPath("$.published[0].published_at").value(PUBLISHED_AT.toString()))
                .andExpect(jsonPath("$.published[0].comments[0].comment_id").isNotEmpty())
                .andExpect(jsonPath("$.published[0].comments[0].path").value("src/Main.java"))
                .andExpect(jsonPath("$.published[0].comments[0].start_line").value(1))
                .andExpect(jsonPath("$.published[0].comments[0].end_line").value(2))
                .andExpect(jsonPath("$.published[0].comments[0].body").value("Rename this variable."))
                .andExpect(jsonPath("$.published[0].comments[0].suggestion").value("int total = 0;"))
                .andExpect(jsonPath("$.published[0].review_id").doesNotExist())
                .andExpect(jsonPath("$.published[0].reviewer_id").doesNotExist())
                .andExpect(jsonPath("$.published[0].submission_sha").doesNotExist())
                .andExpect(jsonPath("$.published[0].state").doesNotExist())
                .andExpect(jsonPath("$.published[0].comments[0].created_at").doesNotExist())
                .andExpect(jsonPath("$.draft").doesNotExist());
        verify(codeReviews, never()).view(anyString(), anyString());
    }

    @Test
    void retractedPublishedCommentsAreOmittedFromStudentProjection() throws Exception {
        Instant created = Instant.parse("2026-10-20T09:00:00Z");
        UUID reviewId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        CodeReview review = new CodeReview(reviewId, ATTEMPT, "a".repeat(40), "professor-1",
                CodeReview.State.PUBLISHED, "Good structure.", created, PUBLISHED_AT, PUBLISHED_AT);
        CodeComment kept = new CodeComment(UUID.fromString("22222222-2222-2222-2222-222222222222"), reviewId,
                "src/Main.java", 1, 2, "Effective body.", null, created, created, 1, PUBLISHED_AT, null);
        CodeComment retracted = new CodeComment(UUID.fromString("33333333-3333-3333-3333-333333333333"), reviewId,
                "src/Main.java", 3, 4, "Retracted body.", null, created, created, 1, null, PUBLISHED_AT);
        when(codeReviews.published(ATTEMPT)).thenReturn(List.of(new ReviewThread(review, List.of(kept, retracted))));

        mvc.perform(get(PATH).headers(identity(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published[0].comments.length()").value(1))
                .andExpect(jsonPath("$.published[0].comments[0].comment_id")
                        .value("22222222-2222-2222-2222-222222222222"))
                .andExpect(jsonPath("$.published[0].comments[0].body").value("Effective body."))
                .andExpect(jsonPath("$.published[0].comments[0].revision").value(1))
                .andExpect(jsonPath("$.published[0].comments[0].edited_at").value(PUBLISHED_AT.toString()))
                .andExpect(jsonPath("$.published[0].comments[0].retracted_at").isEmpty());
    }

    @Test
    void ownerWithoutPublishedRoundsGetsAnEmptyList() throws Exception {
        when(codeReviews.published(ATTEMPT)).thenReturn(List.of());

        mvc.perform(get(PATH).headers(identity(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").isArray())
                .andExpect(jsonPath("$.published").isEmpty());
    }

    @Test
    void studentReadIncludesFilteredSummariesEvenWhenAllGroupedCommentsWereRetracted() throws Exception {
        UUID summaryId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        when(codeReviews.published(ATTEMPT)).thenReturn(List.of(thread()));
        when(codeReviews.publishedSummaries(ATTEMPT)).thenReturn(List.of(
                new CodeReviewSummary(summaryId, ATTEMPT, "professor-1", "Summary", "Still visible.", 1,
                        PUBLISHED_AT, PUBLISHED_AT, List.of())));

        mvc.perform(get(PATH).headers(identity(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summaries[0].summary_id").value(summaryId.toString()))
                .andExpect(jsonPath("$.summaries[0].author_id").doesNotExist())
                .andExpect(jsonPath("$.summaries[0].title").value("Summary"))
                .andExpect(jsonPath("$.summaries[0].body").value("Still visible."))
                .andExpect(jsonPath("$.summaries[0].comment_ids").isEmpty())
                .andExpect(jsonPath("$.summaries[0].version").doesNotExist());
    }

    @Test
    void anotherStudentAndAMissingAttemptAnswerTheSame404() throws Exception {
        String foreign = mvc.perform(get(PATH).headers(identity(OTHER_STUDENT, "STUDENT")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();

        when(attempts.findById("missing")).thenReturn(Optional.empty());
        String missing = mvc.perform(get(PATH.replace(ATTEMPT, "missing")).headers(identity(STUDENT, "STUDENT")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();

        assertThat(withoutTimestamp(foreign).replace(ATTEMPT, "X"))
                .isEqualTo(withoutTimestamp(missing).replace("missing", "X"));
        verifyNoInteractions(codeReviews);
    }

    @Test
    void aProfessorWhoIsNotTheOwnerGetsTheSame404WithoutReadingTheReview() throws Exception {
        mvc.perform(get(PATH).headers(identity("professor-1", "PROFESSOR")))
                .andExpect(status().isNotFound());
        verifyNoInteractions(codeReviews);
    }

    @Test
    void missingIdentityIsRefusedBeforeAnyRead() throws Exception {
        mvc.perform(get(PATH).header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(codeReviews);
    }

    /** The problem body carries the instant it was built, which differs between two answers by design. */
    private static String withoutTimestamp(String problem) {
        return problem.replaceFirst("\"timestamp\":\"[^\"]*\",", "");
    }

    private static HttpHeaders identity(String userId, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, userId);
        headers.set(IdentityHeaders.USER_ROLES, role);
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private static ReviewThread thread() {
        Instant created = Instant.parse("2026-10-20T09:00:00Z");
        UUID reviewId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        CodeReview review = new CodeReview(reviewId, ATTEMPT, "a".repeat(40), "professor-1",
                CodeReview.State.PUBLISHED, "Good structure.", created, PUBLISHED_AT, PUBLISHED_AT);
        CodeComment comment = new CodeComment(UUID.fromString("22222222-2222-2222-2222-222222222222"), reviewId,
                "src/Main.java", 1, 2, "Rename this variable.", "int total = 0;", created, created);
        return new ReviewThread(review, List.of(comment));
    }
}
