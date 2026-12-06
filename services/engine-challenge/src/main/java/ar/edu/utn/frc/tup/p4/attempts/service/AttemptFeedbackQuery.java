package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptFeedbackSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.FeedbackItemResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PracticalReviewDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.FeedbackState;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalFeedbackItemResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Composes the summary and the review of an attempt by attempt id alone (#316).
 *
 * <p>The academic result comes from {@link AttemptQueryService}, which owns ownership, course
 * access and result visibility, so this class adds no access rule of its own. The technical
 * feedback is read from Tema 05 by the correction that set the result, never "the latest". When
 * Tema 05 cannot answer, the academic result is still returned with a TEMPORARILY_UNAVAILABLE state.
 * Nothing here opens an attempt or writes.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptFeedbackQuery {
    /** Logger of unavailable Tema 05 reads; they never fail the request. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptFeedbackQuery.class);
    /** Findings a summary shows at most. */
    static final int SUMMARY_ITEMS = 3;
    /** Scale of the Tema 05 technical score. */
    private static final int TECHNICAL_SCORE_MAX = 100;
    /** Attempt states in which no correction is expected yet. */
    private static final Set<AttemptStatus> NOT_YET_CORRECTED = Set.of(AttemptStatus.PROVISIONING,
            AttemptStatus.STARTED, AttemptStatus.SUBMITTED, AttemptStatus.EVALUATING);

    /** Attempt persistence. */
    private final AttemptRepository attempts;
    /** Challenge type lookup. */
    private final ChallengeRepository challenges;
    /** Owner of the academic result, its access rules and its visibility. */
    private final AttemptQueryService results;
    /** Tema 05 correction reads. */
    private final GatewayPracticalCorrectionClient corrections;

    /**
     * Summarizes an attempt: its academic result and up to three findings.
     *
     * @param attemptId attempt to summarize
     * @param callerId authenticated user
     * @param organizationId organization of the user
     * @param isStudent whether the caller is a student
     * @param requiresCourseAccess whether the caller needs a teaching assignment
     * @param language Accept-Language to forward to Tema 05, or null
     * @return the composed summary
     */
    public AttemptFeedbackSummaryResponse summary(
            UUID attemptId, UUID callerId, UUID organizationId, boolean isStudent, boolean requiresCourseAccess,
            String language) {
        Context context = context(attemptId, callerId, organizationId, isStudent, requiresCourseAccess);
        if (context.state() != FeedbackState.AVAILABLE) {
            return context.summary(context.state(), List.of());
        }
        try {
            Optional<List<FeedbackItemResponse>> items = latestSummaryOf(context, language);
            if (items.isPresent()) {
                AttemptResultResponse summarizedResult = overlayDeterministicForSummary(context, language);
                return context.summary(FeedbackState.AVAILABLE, items.get(), summarizedResult);
            }
            return corrections.findById(attemptId, context.correctionId(), language,
                            context.attempt().getOrganizationId())
                    .map(detail -> context.summary(FeedbackState.AVAILABLE, firstItems(detail.feedbackItems()),
                            LocalizedDeterministicCriteria.apply(context.result(), detail)))
                    .orElseGet(() -> unavailableSummary(context));
        } catch (RuntimeException failure) {
            LOGGER.warn("ATTEMPT_FEEDBACK_UNAVAILABLE attemptId={} read=summary", attemptId, failure);
            return unavailableSummary(context);
        }
    }

    private AttemptResultResponse overlayDeterministicForSummary(Context context, String language) {
        if (!LocalizedDeterministicCriteria.hasDeterministic(context.result())) {
            return context.result();
        }
        try {
            return corrections.findById(context.attempt().getId(), context.correctionId(), language,
                            context.attempt().getOrganizationId())
                    .map(detail -> LocalizedDeterministicCriteria.apply(context.result(), detail))
                    .orElseGet(context::result);
        } catch (RuntimeException failure) {
            LOGGER.warn("ATTEMPT_FEEDBACK_CRITERIA_OVERLAY_UNAVAILABLE attemptId={}",
                    context.attempt().getId(), failure);
            return context.result();
        }
    }

    /**
     * Reviews an attempt: its academic result and the technical detail of its correction.
     *
     * @param attemptId attempt to review
     * @param callerId authenticated user
     * @param organizationId organization of the user
     * @param isStudent whether the caller is a student
     * @param requiresCourseAccess whether the caller needs a teaching assignment
     * @param language Accept-Language to forward to Tema 05, or null
     * @return the composed review
     */
    public AttemptReviewResponse review(
            UUID attemptId, UUID callerId, UUID organizationId, boolean isStudent, boolean requiresCourseAccess,
            String language) {
        Context context = context(attemptId, callerId, organizationId, isStudent, requiresCourseAccess);
        if (context.state() != FeedbackState.AVAILABLE) {
            return context.review(context.state(), null);
        }
        try {
            return corrections.findById(attemptId, context.correctionId(), language,
                            context.attempt().getOrganizationId())
                    .map(detail -> context.review(FeedbackState.AVAILABLE, detail(detail),
                            LocalizedDeterministicCriteria.apply(
                                    AttemptExperienceBreakdowns.withDimensionBreakdown(
                                            context.result(), detail.dimensions()),
                                    detail)))
                    .orElseGet(() -> unavailableReview(context));
        } catch (RuntimeException failure) {
            LOGGER.warn("ATTEMPT_FEEDBACK_UNAVAILABLE attemptId={} read=review", attemptId, failure);
            return unavailableReview(context);
        }
    }

    // Reads the academic result, which also enforces access, and decides whether Tema 05 is asked.
    private Context context(UUID attemptId, UUID callerId, UUID organizationId, boolean isStudent,
            boolean requiresCourseAccess) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
        AttemptResultResponse result = results.getResult(
                attempt.getChallengeId(), attemptId, callerId, organizationId, isStudent, requiresCourseAccess);
        boolean practical = challenges.findById(attempt.getChallengeId())
                .map(challenge -> challenge.getType() == ChallengeType.PRACTICAL)
                .orElse(false);
        return new Context(attempt, result, stateOf(attempt, result, practical));
    }

    private static FeedbackState stateOf(AttemptEntity attempt, AttemptResultResponse result, boolean practical) {
        if (!practical) {
            return FeedbackState.NOT_PRACTICAL;
        }
        if (attempt.getCorrectionId() == null) {
            return NOT_YET_CORRECTED.contains(attempt.getStatus())
                    ? FeedbackState.NOT_CORRECTED : FeedbackState.NO_HISTORICAL_REFERENCE;
        }
        // The result query hides the correction reference exactly when it hides the result.
        return result.correctionId() == null ? FeedbackState.WITHHELD_BY_POLICY : FeedbackState.AVAILABLE;
    }

    // Uses Tema 05's own summary only when it was built from the correction that set the result.
    private Optional<List<FeedbackItemResponse>> latestSummaryOf(Context context, String language) {
        return corrections.findSummary(context.attempt().getId(), language, context.attempt().getOrganizationId())
                .filter(summary -> context.correctionId().equals(summary.correctionId()))
                .map(summary -> firstItems(summary.summaryItems()));
    }

    private static AttemptFeedbackSummaryResponse unavailableSummary(Context context) {
        return context.summary(FeedbackState.TEMPORARILY_UNAVAILABLE, List.of());
    }

    private static AttemptReviewResponse unavailableReview(Context context) {
        return context.review(FeedbackState.TEMPORARILY_UNAVAILABLE, null);
    }

    static List<FeedbackItemResponse> firstItems(List<PracticalFeedbackItemResponse> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream().limit(SUMMARY_ITEMS).map(AttemptFeedbackQuery::item).toList();
    }

    private static List<FeedbackItemResponse> allItems(List<PracticalFeedbackItemResponse> items) {
        return items == null ? List.of() : items.stream().map(AttemptFeedbackQuery::item).toList();
    }

    private static FeedbackItemResponse item(PracticalFeedbackItemResponse item) {
        return new FeedbackItemResponse(item.source(), item.category(), item.severity(), item.dimension(),
                item.file(), item.method(), item.line(), item.column(), item.message(), item.code(), item.params());
    }

    private static PracticalReviewDetailResponse detail(PracticalCorrectionDetailResponse detail) {
        return new PracticalReviewDetailResponse(detail.status(), detail.verdict(), detail.quality(),
                TECHNICAL_SCORE_MAX, detail.reason(), detail.feedback(), allItems(detail.feedbackItems()),
                detail.dimensions(), detail.rubric(), detail.submittedSha(), detail.evaluatedAt());
    }

    /** What every answer about the attempt shares.
     * @param attempt attempt read
     * @param result academic result, already access-checked and visibility-masked
     * @param state feedback state before asking Tema 05
     */
    private record Context(AttemptEntity attempt, AttemptResultResponse result, FeedbackState state) {

        String correctionId() {
            return attempt.getCorrectionId();
        }

        // The reference is shown only together with a visible result.
        String visibleCorrectionId() {
            return result.correctionId();
        }

        AttemptFeedbackSummaryResponse summary(FeedbackState feedbackState, List<FeedbackItemResponse> items) {
            return summary(feedbackState, items, result);
        }

        AttemptFeedbackSummaryResponse summary(FeedbackState feedbackState, List<FeedbackItemResponse> items,
                AttemptResultResponse summarizedResult) {
            return new AttemptFeedbackSummaryResponse(attempt.getId(), attempt.getChallengeId(),
                    visibleCorrectionId(), feedbackState, summarizedResult, items);
        }

        AttemptReviewResponse review(FeedbackState feedbackState, PracticalReviewDetailResponse correction) {
            return review(feedbackState, correction, result);
        }

        AttemptReviewResponse review(FeedbackState feedbackState, PracticalReviewDetailResponse correction,
                AttemptResultResponse reviewedResult) {
            return new AttemptReviewResponse(attempt.getId(), attempt.getChallengeId(),
                    visibleCorrectionId(), feedbackState, reviewedResult, correction);
        }
    }
}
