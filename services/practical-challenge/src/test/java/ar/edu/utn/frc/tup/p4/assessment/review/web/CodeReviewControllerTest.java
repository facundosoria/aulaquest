package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceExceptionHandler;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeCommentNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewSummaryNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.LlmGradingFeedbackService;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP, gateway identity and the real cohort policy run before any code review operation (CR-20 to CR-27). */
@WebMvcTest(CodeReviewController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, EvidenceExceptionHandler.class, CodeReviewExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, EvidenceAccessPolicy.class, TeachingCourseAccessPolicy.class})
class CodeReviewControllerTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID COMMENT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String PATH = "/api/practical-challenge/assessment/attempts/" + ATTEMPT + "/code-reviews";
    private static final String COMMENTS = PATH + "/draft/comments";
    private static final String ONE_COMMENT = COMMENTS + "/" + COMMENT;
    private static final String ONE_PUBLISHED_COMMENT = PATH + "/published/comments/" + COMMENT;
    private static final String CREATE_BODY = """
            {"path":"src/Main.java","start_line":1,"end_line":2,"body":"Rename this variable.",
             "suggestion":"int total = 0;"}
            """;
    private static final String EDIT_BODY = "{\"start_line\":2,\"end_line\":2,\"body\":\"Better.\"}";
    private static final String EDIT_PUBLISHED_BODY =
            "{\"start_line\":2,\"end_line\":3,\"body\":\"Clarified.\",\"expected_revision\":0}";
    private static final UUID SUMMARY = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String SUMMARIES = PATH + "/summaries";
    private static final String ONE_SUMMARY = SUMMARIES + "/" + SUMMARY;
    private static final String CREATE_SUMMARY_BODY =
            "{\"title\":\"Naming\",\"body\":\"Group these.\",\"comment_ids\":[\"" + COMMENT + "\"]}";
    private static final String UPDATE_SUMMARY_BODY =
            "{\"title\":\"Naming\",\"body\":\"Updated.\",\"comment_ids\":[\"" + COMMENT + "\"],\"expected_version\":1}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private EvidenceAccessPolicy evidenceAccess;
    @MockitoBean
    private AttemptCodeReviewService codeReviews;
    @MockitoBean
    private AttemptJpaRepository attempts;
    @MockitoBean
    private TeachingMembershipPort memberships;
    @MockitoBean
    private ClosedCourseGuard closedCourse;
    @MockitoBean
    private LlmGradingFeedbackService gradingFeedback;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void attemptExists() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId("student-1").courseCohortId("cohort-1").build()));
    }

    @Test
    void anAssignedTeacherWithoutProfessorRoleCannotUseThePublishedTeacherExceptionInOnMode() throws Exception {
        assignedProfessor();
        var properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.ON);
        evidenceAccess.setAuthzProperties(properties);
        try {
            mvc.perform(get(PATH + "/published").headers(identity("STUDENT")))
                    .andExpect(status().isForbidden());
            verifyNoInteractions(codeReviews, gradingFeedback);
        } finally {
            evidenceAccess.setAuthzProperties(new AuthzProperties());
        }
    }

    @Test
    void assignedProfessorReadsWritesEditsDeletesAndPublishesWithSnakeCaseWire() throws Exception {
        assignedProfessor();
        when(codeReviews.view(ATTEMPT, "professor-1")).thenReturn(
                new AttemptCodeReviewService.CodeReviewView(List.of(thread(CodeReview.State.PUBLISHED)),
                        thread(CodeReview.State.DRAFT)));
        when(codeReviews.addComment(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(comment());
        when(codeReviews.editComment(eq(ATTEMPT), eq("professor-1"), eq(COMMENT), any())).thenReturn(comment());
        when(codeReviews.publish(ATTEMPT, "professor-1", "Good work.")).thenReturn(thread(CodeReview.State.PUBLISHED));

        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published[0].review_id").value(COMMENT.toString()))
                .andExpect(jsonPath("$.published[0].submission_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.published[0].published_at").isNotEmpty())
                .andExpect(jsonPath("$.published[0].comments[0].start_line").value(1))
                .andExpect(jsonPath("$.draft.state").value("DRAFT"))
                .andExpect(jsonPath("$.draft.submissionSha").doesNotExist());
        mvc.perform(post(COMMENTS).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.comment_id").value(COMMENT.toString()))
                .andExpect(jsonPath("$.end_line").value(2));
        mvc.perform(patch(ONE_COMMENT).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(EDIT_BODY)).andExpect(status().isOk());
        mvc.perform(delete(ONE_COMMENT).headers(identity("PROFESSOR"))).andExpect(status().isNoContent());
        mvc.perform(post(PATH + "/draft/publish").headers(identity("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"summary\":\"Good work.\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("PUBLISHED"));

        verify(codeReviews).addComment(ATTEMPT, "professor-1", new AttemptCodeReviewService.CreateCommand(
                "src/Main.java", 1, 2, "Rename this variable.", "int total = 0;"));
        verify(codeReviews).editComment(ATTEMPT, "professor-1", COMMENT,
                new AttemptCodeReviewService.EditCommand(2, 2, "Better.", null));
        verify(codeReviews).deleteComment(ATTEMPT, "professor-1", COMMENT);
    }

    @Test
    void publishingWithoutABodyIsAllowedAndHasNoSummary() throws Exception {
        assignedProfessor();
        when(codeReviews.publish(ATTEMPT, "professor-1", null)).thenReturn(thread(CodeReview.State.PUBLISHED));

        mvc.perform(post(PATH + "/draft/publish").headers(identity("PROFESSOR"))).andExpect(status().isOk());
        verify(codeReviews).publish(ATTEMPT, "professor-1", null);
    }

    @Test
    void publishingOnAClosedCourseAnswersConflictAndTheDraftStaysUnpublished() throws Exception {
        assignedProfessor();
        when(closedCourse.isClosed("cohort-1")).thenReturn(true);

        mvc.perform(post(PATH + "/draft/publish").headers(identity("PROFESSOR")))
                .andExpect(status().isConflict());
        verifyNoInteractions(codeReviews);
    }

    @Test
    void publishingWhenTheCourseCannotBeReadAnswersServiceUnavailable() throws Exception {
        assignedProfessor();
        when(closedCourse.isClosed("cohort-1"))
                .thenThrow(new CourseCohortUnavailableException(new IllegalStateException("Unavailable")));

        mvc.perform(post(PATH + "/draft/publish").headers(identity("PROFESSOR")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.params.dependency").value("courses"));
        verifyNoInteractions(codeReviews);
    }

    @Test
    void commentingOnAClosedCourseIsNotChecked() throws Exception {
        assignedProfessor();
        when(codeReviews.addComment(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(comment());

        mvc.perform(post(COMMENTS).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isCreated());
        verifyNoInteractions(closedCourse);
    }

    @Test
    void invalidCommentAnswersFieldErrorsInSnakeCase() throws Exception {
        assignedProfessor();
        when(codeReviews.addComment(eq(ATTEMPT), eq("professor-1"), any())).thenThrow(new CodeReviewValidationException(
                List.of(new FieldIssue("end_line", PracticalErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("max", 3)))));

        mvc.perform(post(COMMENTS).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("end_line"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_OUT_OF_RANGE"));
    }

    @Test
    void aCommentOutsideTheCallersDraftAnswersNotFound() throws Exception {
        assignedProfessor();
        doThrow(new CodeCommentNotFoundException(COMMENT.toString())).when(codeReviews)
                .deleteComment(ATTEMPT, "professor-1", COMMENT);

        mvc.perform(delete(ONE_COMMENT).headers(identity("PROFESSOR"))).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN", "GESTOR", "UNKNOWN"})
    void otherRolesCannotReachAnyCodeReviewOperation(String role) throws Exception {
        assertAllOperationsDenied(identity(role), 403);
        verifyNoInteractions(codeReviews, memberships);
    }

    @Test
    void unassignedProfessorCannotReachAnyOperation() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.empty());
        assertAllOperationsDenied(identity("PROFESSOR"), 403);
        verifyNoInteractions(codeReviews);
    }

    @Test
    void membershipOutageNeverReachesTheReviewService() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1"))
                .thenThrow(new TeachingMembershipUnavailableException(new IllegalStateException("Unavailable")));
        assertAllOperationsDenied(identity("PROFESSOR"), 503);
        verifyNoInteractions(codeReviews);
    }

    @Test
    void missingIdentityCannotReachAnyOperation() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        assertAllOperationsDenied(headers, 401);
        verifyNoInteractions(codeReviews, memberships);
    }

    @Test
    void ownerReadsOnlyPublishedFeedbackAndNoDraftServiceIsCalled() throws Exception {
        var student = identity("STUDENT");
        student.set(IdentityHeaders.USER_ID, "student-1");
        when(codeReviews.publishedView(ATTEMPT)).thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(), null));
        when(gradingFeedback.publishedForAttempt(ATTEMPT)).thenReturn(Optional.of(publication()));
        mvc.perform(get(PATH + "/published").headers(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_feedback.published.feedback_id").value(COMMENT.toString()))
                .andExpect(jsonPath("$.grading_feedback.published.origin").value("AUTOMATIC"))
                .andExpect(jsonPath("$.grading_feedback.draft").isEmpty())
                .andExpect(jsonPath("$.draft").isEmpty());
        verify(gradingFeedback).publishedForAttempt(ATTEMPT);
        org.mockito.Mockito.verifyNoMoreInteractions(gradingFeedback);
        verifyNoInteractions(memberships);
    }

    @Test
    void theStudentResponseNeverCarriesTheAiNotes() throws Exception {
        var student = identity("STUDENT");
        student.set(IdentityHeaders.USER_ID, "student-1");
        when(codeReviews.publishedView(ATTEMPT)).thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(), null));
        when(gradingFeedback.publishedForAttempt(ATTEMPT)).thenReturn(Optional.of(publicationWithStrengths()));
        when(gradingFeedback.aiNotesForAttempt(ATTEMPT)).thenReturn(Optional.of("PRIVATE_TEACHER_NOTE"));

        var body = mvc.perform(get(PATH + "/published").headers(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_feedback.ai_notes").doesNotExist())
                .andExpect(jsonPath("$.grading_feedback.published.content.criteria[0].strengths[0]").value("Clear names."))
                .andExpect(jsonPath("$.grading_feedback.published.content.criteria[0].improvements[0]")
                        .value("Add a guard."))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("PRIVATE_TEACHER_NOTE", "ai_notes");
        verify(gradingFeedback, org.mockito.Mockito.never()).aiNotesForAttempt(ATTEMPT);
    }

    @Test
    void theTeacherReadSuppliesTheAiNotesApartFromThePublishedContent() throws Exception {
        assignedProfessor();
        when(codeReviews.view(ATTEMPT, "professor-1")).thenReturn(
                new AttemptCodeReviewService.CodeReviewView(List.of(), null));
        when(gradingFeedback.publishedForAttempt(ATTEMPT)).thenReturn(Optional.of(publicationWithStrengths()));
        when(gradingFeedback.aiNotesForAttempt(ATTEMPT)).thenReturn(Optional.of("The last file looks truncated."));

        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.grading_feedback.ai_notes").value("The last file looks truncated."))
                .andExpect(jsonPath("$.grading_feedback.published.content.criteria[0].strengths[0]").value("Clear names."))
                .andExpect(jsonPath("$.grading_feedback.published.content.summary").value("Guidance"));
    }

    @Test
    void foreignStudentCannotReadPublishedFeedback() throws Exception {
        mvc.perform(get(PATH + "/published").headers(identity("STUDENT"))).andExpect(status().isForbidden());
        verifyNoInteractions(gradingFeedback, codeReviews);
    }

    @Test
    void assignedTeacherEditsPrivatelyAndExplicitlyPublishesTheSameFeedback() throws Exception {
        assignedProfessor();
        var published = publication();
        var working = new LlmGradingFeedbackService.Draft(COMMENT, 1, published.content());
        when(gradingFeedback.openDraft(ATTEMPT, "professor-1")).thenReturn(working);
        when(gradingFeedback.editDraft(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(working);
        when(gradingFeedback.publishDraft(ATTEMPT, "professor-1")).thenReturn(published);
        mvc.perform(post(PATH + "/grading-feedback/draft").headers(identity("PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.base_revision").value(1));
        mvc.perform(patch(PATH + "/grading-feedback/draft").headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"summary\":\"Teacher clarification\"}"))
                .andExpect(status().isOk());
        verify(gradingFeedback).editDraft(ATTEMPT, "professor-1",
                new LlmGradingFeedbackService.Edits("Teacher clarification", null, null, null));
        mvc.perform(post(PATH + "/grading-feedback/draft/publish").headers(identity("PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.feedback_id").value(COMMENT.toString()));
        mvc.perform(delete(PATH + "/grading-feedback/draft").headers(identity("PROFESSOR")))
                .andExpect(status().isNoContent());
        verify(gradingFeedback).discardDraft(ATTEMPT, "professor-1");
    }

    @Test
    void feedbackTextEditCannotSilentlyChangeTheGradeOrWeights() throws Exception {
        assignedProfessor();
        mvc.perform(patch(PATH + "/grading-feedback/draft").headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"grade\":100}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(gradingFeedback);
    }

    @Test
    void newTeacherObservationIsValidatedAgainstFrozenSourceBeforeItEntersTheDraft() throws Exception {
        assignedProfessor();
        var command = new AttemptCodeReviewService.CreateCommand("src/Main.java", 1, 2, "Check the responsibility", null);
        var prepared = new AttemptCodeReviewService.PreparedFeedbackComment("a".repeat(40),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment("code_quality", "src/Main.java", 1, 2,
                        "Check the responsibility"));
        when(codeReviews.prepareFeedbackComment(ATTEMPT, "professor-1", "code_quality", command)).thenReturn(prepared);
        when(gradingFeedback.addDraftComment(ATTEMPT, "professor-1", prepared))
                .thenReturn(new LlmGradingFeedbackService.Draft(COMMENT, 1, publication().content()));
        mvc.perform(post(PATH + "/grading-feedback/draft/comments").headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"criterion_id":"code_quality","path":"src/Main.java","start_line":1,"end_line":2,
                                 "body":"Check the responsibility"}
                                """))
                .andExpect(status().isCreated());
        verify(gradingFeedback).addDraftComment(ATTEMPT, "professor-1", prepared);
    }

    @Test
    void assignedProfessorEditsAndRetractsPublishedCommentWithSnakeCaseAndClosedCourseCheck() throws Exception {
        assignedProfessor();
        Instant now = Instant.parse("2026-10-21T12:00:00Z");
        Instant editedAt = now.plusSeconds(30);
        CodeComment edited = new CodeComment(COMMENT, UUID.randomUUID(), "src/Main.java", 2, 3, "Clarified.",
                null, now, now, 1, editedAt, null);
        when(codeReviews.editPublishedComment(ATTEMPT, "professor-1", COMMENT, 0,
                new AttemptCodeReviewService.EditCommand(2, 3, "Clarified.", null))).thenReturn(edited);

        mvc.perform(patch(ONE_PUBLISHED_COMMENT).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(EDIT_PUBLISHED_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.comment_id").value(COMMENT.toString()))
                .andExpect(jsonPath("$.start_line").value(2))
                .andExpect(jsonPath("$.end_line").value(3))
                .andExpect(jsonPath("$.body").value("Clarified."))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.edited_at").value(editedAt.toString()))
                .andExpect(jsonPath("$.retracted_at").isEmpty());

        mvc.perform(delete(ONE_PUBLISHED_COMMENT + "?expected_revision=1").headers(identity("PROFESSOR")))
                .andExpect(status().isNoContent());

        verify(codeReviews).retractPublishedComment(ATTEMPT, "professor-1", COMMENT, 1);
    }

    @Test
    void editingOrRetractingPublishedCommentOnClosedCourseAnswersConflict() throws Exception {
        assignedProfessor();
        when(closedCourse.isClosed("cohort-1")).thenReturn(true);

        mvc.perform(patch(ONE_PUBLISHED_COMMENT).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(EDIT_PUBLISHED_BODY)).andExpect(status().isConflict());
        mvc.perform(delete(ONE_PUBLISHED_COMMENT + "?expected_revision=0").headers(identity("PROFESSOR")))
                .andExpect(status().isConflict());
        verifyNoInteractions(codeReviews);
    }

    @Test
    void publishedCommentRevisionConflictAndForeignCommentAnswer409And404() throws Exception {
        assignedProfessor();
        when(codeReviews.editPublishedComment(eq(ATTEMPT), eq("professor-1"), eq(COMMENT), eq(0), any()))
                .thenThrow(new CodeReviewConflictException("The comment changed. Reload it before trying again."));
        doThrow(new CodeCommentNotFoundException(COMMENT.toString())).when(codeReviews)
                .retractPublishedComment(ATTEMPT, "professor-1", COMMENT, 0);

        mvc.perform(patch(ONE_PUBLISHED_COMMENT).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(EDIT_PUBLISHED_BODY)).andExpect(status().isConflict());
        mvc.perform(delete(ONE_PUBLISHED_COMMENT + "?expected_revision=0").headers(identity("PROFESSOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void teacherViewExposesRetractedCommentFlaggedWhileStudentPublishedViewOmitsIt() throws Exception {
        assignedProfessor();
        Instant now = Instant.parse("2026-10-21T12:00:00Z");
        Instant retractedAt = now.plusSeconds(60);
        CodeReview review = new CodeReview(COMMENT, ATTEMPT, "a".repeat(40), "professor-1",
                CodeReview.State.PUBLISHED, null, now, now, now);
        CodeComment retracted = new CodeComment(COMMENT, COMMENT, "src/Main.java", 1, 2, "Original.",
                null, now, now, 1, null, retractedAt);
        when(codeReviews.view(ATTEMPT, "professor-1"))
                .thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(new ReviewThread(review, List.of(retracted))),
                        null));

        mvc.perform(get(PATH).headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published[0].comments[0].revision").value(1))
                .andExpect(jsonPath("$.published[0].comments[0].retracted_at").value(retractedAt.toString()));

        var student = identity("STUDENT");
        student.set(IdentityHeaders.USER_ID, "student-1");
        when(codeReviews.publishedView(ATTEMPT))
                .thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(new ReviewThread(review, List.of())), null));

        mvc.perform(get(PATH + "/published").headers(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published[0].comments").isEmpty());
    }

    @Test
    void assignedProfessorCreatesUpdatesAndDeletesSummariesWithClosedCourseAndConcurrencyGuards() throws Exception {
        assignedProfessor();
        Instant now = Instant.parse("2026-10-21T12:00:00Z");
        CodeReviewSummary created = new CodeReviewSummary(SUMMARY, ATTEMPT, "professor-1", "Naming",
                "Group these.", 1, now, now, List.of(COMMENT));
        CodeReviewSummary updated = new CodeReviewSummary(SUMMARY, ATTEMPT, "professor-1", "Naming",
                "Updated.", 2, now, now.plusSeconds(10), List.of(COMMENT));
        when(codeReviews.createSummary(eq(ATTEMPT), eq("professor-1"), any())).thenReturn(created);
        when(codeReviews.updateSummary(eq(ATTEMPT), eq("professor-1"), eq(SUMMARY), eq(1), any())).thenReturn(updated);

        mvc.perform(post(SUMMARIES).headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE_SUMMARY_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.summary_id").value(SUMMARY.toString()))
                .andExpect(jsonPath("$.author_id").value("professor-1"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.comment_ids[0]").value(COMMENT.toString()));

        mvc.perform(patch(ONE_SUMMARY).headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE_SUMMARY_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.body").value("Updated."));

        mvc.perform(delete(ONE_SUMMARY + "?expected_version=2").headers(identity("PROFESSOR")))
                .andExpect(status().isNoContent());

        when(codeReviews.updateSummary(eq(ATTEMPT), eq("professor-1"), eq(SUMMARY), eq(1), any()))
                .thenThrow(new CodeReviewSummaryNotFoundException(SUMMARY.toString()));
        mvc.perform(patch(ONE_SUMMARY).headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE_SUMMARY_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith("/code-review-summary-not-found")));

        when(closedCourse.isClosed("cohort-1")).thenReturn(true);
        mvc.perform(post(SUMMARIES).headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE_SUMMARY_BODY))
                .andExpect(status().isConflict());
        mvc.perform(patch(ONE_SUMMARY).headers(identity("PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE_SUMMARY_BODY))
                .andExpect(status().isConflict());
        mvc.perform(delete(ONE_SUMMARY + "?expected_version=1").headers(identity("PROFESSOR")))
                .andExpect(status().isConflict());

        when(closedCourse.isClosed("cohort-1")).thenReturn(false);
        when(codeReviews.updateSummary(eq(ATTEMPT), eq("professor-1"), eq(SUMMARY), eq(0), any()))
                .thenThrow(new CodeReviewValidationException(List.of(
                        new FieldIssue("expected_version", PracticalErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("min", 1)))));
        mvc.perform(patch(ONE_SUMMARY).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Naming\",\"body\":\"Updated.\",\"comment_ids\":[\"" + COMMENT
                                + "\"],\"expected_version\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("expected_version"));
        mvc.perform(delete(ONE_SUMMARY).headers(identity("PROFESSOR")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void teacherAndStudentPublishedViewsExposeAppropriateSummaries() throws Exception {
        assignedProfessor();
        Instant now = Instant.parse("2026-10-21T12:00:00Z");
        CodeReviewSummary teacherSummary = new CodeReviewSummary(SUMMARY, ATTEMPT, "professor-1", "Group",
                "Still visible.", 1, now, now, List.of(COMMENT));
        CodeReviewSummary studentSummary = new CodeReviewSummary(SUMMARY, ATTEMPT, "professor-1", "Group",
                "Still visible.", 1, now, now, List.of());
        when(codeReviews.view(ATTEMPT, "professor-1"))
                .thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(), null, List.of(teacherSummary)));
        when(codeReviews.publishedView(ATTEMPT))
                .thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(), null, List.of(studentSummary)));

        mvc.perform(get(PATH).headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summaries[0].comment_ids[0]").value(COMMENT.toString()));

        var student = identity("STUDENT");
        student.set(IdentityHeaders.USER_ID, "student-1");
        mvc.perform(get(PATH + "/published").headers(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summaries[0].body").value("Still visible."))
                .andExpect(jsonPath("$.summaries[0].comment_ids").isEmpty());
    }

    private static LlmGradingFeedbackService.Published publication() {
        return new LlmGradingFeedbackService.Published(COMMENT, ATTEMPT, BigDecimal.valueOf(62), 1, false,
                Instant.parse("2026-10-21T12:00:00Z"), new GradingFeedbackContent("Guidance", List.of(
                new GradingFeedbackContent.CriterionFeedback("code_quality", "Review naming")), List.of()));
    }

    private static LlmGradingFeedbackService.Published publicationWithStrengths() {
        return new LlmGradingFeedbackService.Published(COMMENT, ATTEMPT, BigDecimal.valueOf(62), 1, false,
                Instant.parse("2026-10-21T12:00:00Z"), new GradingFeedbackContent("Guidance", List.of(
                new GradingFeedbackContent.CriterionFeedback("code_quality", "Review naming", null,
                        List.of("Clear names."), List.of("Add a guard."))), List.of()));
    }

    private void assignedProfessor() {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort-1", "professor-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private void assertAllOperationsDenied(HttpHeaders headers, int expected) throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(PATH), post(COMMENTS).content(CREATE_BODY),
                patch(ONE_COMMENT).content(EDIT_BODY), delete(ONE_COMMENT),
                patch(ONE_PUBLISHED_COMMENT).content(EDIT_PUBLISHED_BODY),
                delete(ONE_PUBLISHED_COMMENT + "?expected_revision=0"), post(SUMMARIES).content(CREATE_SUMMARY_BODY),
                patch(ONE_SUMMARY).content(UPDATE_SUMMARY_BODY), delete(ONE_SUMMARY + "?expected_version=1"),
                post(PATH + "/draft/publish"),
                post(PATH + "/grading-feedback/draft"), patch(PATH + "/grading-feedback/draft").content("{}"),
                post(PATH + "/grading-feedback/draft/comments").content("{}"),
                post(PATH + "/grading-feedback/draft/publish"), delete(PATH + "/grading-feedback/draft"))) {
            mvc.perform(request.headers(headers).contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().is(expected));
        }
    }

    private HttpHeaders identity(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, "professor-1");
        headers.set(IdentityHeaders.USER_ROLES, role);
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private static CodeComment comment() {
        Instant now = Instant.parse("2026-10-21T12:00:00Z");
        return new CodeComment(COMMENT, UUID.randomUUID(), "src/Main.java", 1, 2, "Rename this variable.",
                "int total = 0;", now, now);
    }

    private static ReviewThread thread(CodeReview.State state) {
        Instant now = Instant.parse("2026-10-21T12:00:00Z");
        CodeReview review = new CodeReview(COMMENT, ATTEMPT, "a".repeat(40), "professor-1", state, null, now, now,
                state == CodeReview.State.PUBLISHED ? now : null);
        return new ReviewThread(review, List.of(comment()));
    }
}
