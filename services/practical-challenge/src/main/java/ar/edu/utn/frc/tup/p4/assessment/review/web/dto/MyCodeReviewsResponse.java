package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;

import java.util.List;

/**
 * Published rounds and live summaries of an attempt for the owning student.
 *
 * @param published published rounds, newest first
 * @param summaries live summaries with retracted comments omitted
 */
public record MyCodeReviewsResponse(List<MyCodeReviewResponse> published,
        List<MyCodeReviewSummaryResponse> summaries) {

    /**
     * Preserves the 1-arg projection for callers without summaries.
     * @param publishedRounds the published rounds
     */
    public MyCodeReviewsResponse(List<MyCodeReviewResponse> publishedRounds) {
        this(publishedRounds, List.of());
    }

    /**
     * Maps the published rounds to the student projection.
     * @param rounds the published rounds, newest first
     * @return the response
     */
    public static MyCodeReviewsResponse from(List<ReviewThread> rounds) {
        return from(rounds, List.of());
    }

    /**
     * Maps the published rounds and filtered summaries to the student projection.
     * @param rounds the published rounds, newest first
     * @param summaries live summaries already filtered for student visibility
     * @return the response
     */
    public static MyCodeReviewsResponse from(List<ReviewThread> rounds, List<CodeReviewSummary> summaries) {
        return new MyCodeReviewsResponse(rounds.stream().map(MyCodeReviewResponse::from).toList(),
                summaries.stream().map(MyCodeReviewSummaryResponse::from).toList());
    }
}
