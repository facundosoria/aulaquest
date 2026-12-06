package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestCandidatePage;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The submitted attempts of a challenge, with what a professor needs to decide which ones to run again.
 *
 * @param candidates the submitted attempts, oldest first unless another order was asked
 * @param page zero-based page index; only when a page was asked
 * @param size requested page size; only when a page was asked
 * @param totalElements candidates that match the filters; only when a page was asked
 * @param totalPages pages available for the filters; only when a page was asked
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RetestCandidatesResponse(@JsonProperty("candidates") List<Candidate> candidates,
        @JsonProperty("page") Integer page, @JsonProperty("size") Integer size,
        @JsonProperty("total_elements") Long totalElements, @JsonProperty("total_pages") Integer totalPages) {

    /**
     * Maps the candidates to their answer.
     * @param candidates the candidates
     * @return the answer
     */
    public static RetestCandidatesResponse from(List<RetestCandidate> candidates) {
        return new RetestCandidatesResponse(candidates.stream().map(Candidate::from).toList(), null, null, null,
                null);
    }

    /**
     * Maps one page of the candidates to its answer, with the page members.
     * @param page the page
     * @return the answer
     */
    public static RetestCandidatesResponse from(RetestCandidatePage page) {
        return new RetestCandidatesResponse(page.content().stream().map(Candidate::from).toList(), page.page(),
                page.size(), page.totalElements(), page.totalPages());
    }

    /**
     * One submitted attempt.
     *
     * @param attemptId the attempt
     * @param studentId the student, or null
     * @param attemptOrdinal the ordinal of the attempt among the attempts of its student in the challenge, or null
     * @param submittedAt when the attempt was submitted, or null when it has no submission instant
     * @param gradingKind who owns the grade of the attempt
     * @param courseCohortId the cohort of the attempt, or null
     * @param submittedSha the frozen submission
     * @param testsShaUsed the tests commit the attempt was last graded against: the one of its newest confirmed
     *        retest, or the one recorded for its first dispatch, or null when none was recorded
     * @param currentQuality the grade the attempt has now, or null when it has none
     * @param currentRevision the revision of that grade, 1 for the automatic correction
     * @param outdated whether the attempt was graded with other tests than the challenge has now
     * @param eligible whether the attempt can be run again
     * @param skipReason why it cannot, or null when it can
     * @param rubricOutdated whether the challenge has another rubric than the one pinned to the attempt
     */
    public record Candidate(@JsonProperty("attempt_id") String attemptId,
            @JsonProperty("student_id") String studentId,
            @JsonProperty("attempt_ordinal") Integer attemptOrdinal,
            @JsonProperty("submitted_at") Instant submittedAt,
            @JsonProperty("grading_kind") RetestGradingKind gradingKind,
            @JsonProperty("course_cohort_id") String courseCohortId,
            @JsonProperty("submitted_sha") String submittedSha,
            @JsonProperty("tests_sha_used") String testsShaUsed,
            @JsonProperty("current_quality") BigDecimal currentQuality,
            @JsonProperty("current_revision") int currentRevision,
            @JsonProperty("outdated") boolean outdated,
            @JsonProperty("eligible") boolean eligible,
            @JsonProperty("skip_reason") RetestReasonCode skipReason,
            @JsonProperty("rubric_outdated") boolean rubricOutdated) {

        /**
         * Maps one candidate.
         * @param candidate the candidate
         * @return the answer
         */
        static Candidate from(RetestCandidate candidate) {
            return new Candidate(candidate.attemptId(), candidate.studentId(), candidate.attemptOrdinal(),
                    candidate.submittedAt(), candidate.gradingKind(), candidate.courseCohortId(),
                    candidate.submittedSha(), candidate.testsShaUsed(), candidate.currentQuality(),
                    candidate.currentRevision(), candidate.outdated(), candidate.eligible(),
                    candidate.skipReason(), candidate.rubricOutdated());
        }
    }
}
