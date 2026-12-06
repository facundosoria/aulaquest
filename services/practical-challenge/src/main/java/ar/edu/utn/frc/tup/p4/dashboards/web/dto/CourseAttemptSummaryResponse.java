package ar.edu.utn.frc.tup.p4.dashboards.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * Aggregate view of the attempts of a course for the teacher dashboard (issue #256). It only carries counts
 * and statistics: no student identity, code, answer or tutor content.
 *
 * @param courseId the course cohort the figures belong to
 * @param generatedAt the UTC instant the figures were computed
 * @param status {@code AVAILABLE}, or {@code NO_DATA} when the course has no attempts yet
 * @param attempts attempt counts
 * @param timeToSubmitMinutes minutes between opening and submitting, null when nothing was submitted
 * @param tutor tutor usage counts
 * @param challenges per challenge figures
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@SuppressWarnings("PMD.CommentSize") // Document every field of the public response contract.
public record CourseAttemptSummaryResponse(
        @JsonProperty("course_id") String courseId,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("status") String status,
        @JsonProperty("attempts") Attempts attempts,
        @JsonProperty("time_to_submit_minutes") TimeToSubmit timeToSubmitMinutes,
        @JsonProperty("tutor") Tutor tutor,
        @JsonProperty("challenges") List<ChallengeFigures> challenges) {

    /** Status of a course with figures. */
    public static final String AVAILABLE = "AVAILABLE";

    /** Status of a course without attempts. */
    public static final String NO_DATA = "NO_DATA";

    /**
     * Attempt counts of the course.
     *
     * @param total attempts opened
     * @param submitted attempts submitted or frozen
     * @param inProgress attempts not submitted yet
     * @param late attempts submitted after their deadline
     * @param pendingReview submitted attempts still waiting for a grade
     */
    public record Attempts(
            @JsonProperty("total") long total,
            @JsonProperty("submitted") long submitted,
            @JsonProperty("in_progress") long inProgress,
            @JsonProperty("late") long late,
            @JsonProperty("pending_review") long pendingReview) { }

    /**
     * Time between opening and submitting an attempt.
     *
     * @param average mean in minutes, null without submissions
     * @param median median in minutes, null without submissions
     */
    public record TimeToSubmit(
            @JsonProperty("average") Double average,
            @JsonProperty("median") Double median) { }

    /**
     * Tutor usage, counted by interaction and never by content.
     *
     * @param studentsUsing distinct students that asked the tutor
     * @param attemptsUsing distinct attempts where the tutor was used; with {@code attempts.total} as the
     *        denominator it gives a usage percentage
     * @param interactionsTotal tutor interactions
     * @param averagePerAttempt interactions per attempt of the course, null without attempts
     */
    public record Tutor(
            @JsonProperty("students_using") long studentsUsing,
            @JsonProperty("attempts_using") long attemptsUsing,
            @JsonProperty("interactions_total") long interactionsTotal,
            @JsonProperty("average_per_attempt") Double averagePerAttempt) { }

    /**
     * Figures of one challenge.
     *
     * @param challengeId the challenge identifier
     * @param title the challenge title, null because Motor owns it and this service does not store it
     * @param submitted attempts submitted on the challenge
     * @param late attempts submitted late on the challenge
     * @param averageScore average grade from 0 to 100, null when no attempt is graded
     * @param aiPending attempts that have an AI criterion still being graded in the background
     * @param aiReviewRequired AI criteria that wait for the teacher after the automatic retries ended
     * @param teacherKeyFallbacks gradings of the last 30 days the organization key did because the teacher's own
     *        key could not
     */
    public record ChallengeFigures(
            @JsonProperty("challenge_id") String challengeId,
            @JsonProperty("title") String title,
            @JsonProperty("submitted") long submitted,
            @JsonProperty("late") long late,
            @JsonProperty("average_score") Double averageScore,
            @JsonProperty("ai_pending") int aiPending,
            @JsonProperty("ai_review_required") int aiReviewRequired,
            @JsonProperty("teacher_key_fallbacks") int teacherKeyFallbacks) {

        /**
         * Figures without the AI counters.
         * @param id the challenge identifier
         * @param name the challenge title, or null
         * @param submittedCount attempts submitted on the challenge
         * @param lateCount attempts submitted late on the challenge
         * @param average average grade, or null
         */
        public ChallengeFigures(String id, String name, long submittedCount, long lateCount, Double average) {
            this(id, name, submittedCount, lateCount, average, 0, 0, 0);
        }
    }
}
