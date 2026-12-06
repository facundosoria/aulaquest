package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLocalizer;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Selects evidence before localization, independently of quality and weights. */
public final class CorrectionSummaryMapper {
    /** Maximum number of findings displayed in a summary. */
    private static final int SUMMARY_LIMIT = 3;
    /** Maximum value of the technical quality scale. */
    private static final int SCORE_MAX = 100;
    /** Reading priority for legacy findings with no severity. */
    private static final int UNKNOWN_SEVERITY_PRIORITY = 5;
    /** Stable category of an inconsistent weighted result and observed cases. */
    private static final String EVIDENCE_MISMATCH_CATEGORY = "RESULT_EVIDENCE_MISMATCH";
    /** Categories of the notes explaining a grade below the passed cases. */
    private static final List<String> EXPLANATION_CATEGORIES = List.of("STYLE_DEDUCTION", "CORRECTNESS_GATE");
    private CorrectionSummaryMapper() {
    }

    /**
     * Selects safe evidence independently of grade and localizes the response.
     * @param correction the authorized correction projection
     * @param evidence the stored student-safe findings
     * @param submissionAvailable whether review is configured, without a Git probe
     * @param language the requested Accept-Language value
     * @return the authorized read result
     */
    public static CorrectionSummaryResponse map(CorrectionResponse correction, List<FeedbackItem> evidence,
            boolean submissionAvailable, String language) {
        List<FeedbackItem> items = select(evidence);
        boolean available = evidence != null && !evidence.isEmpty()
                || correction.getFeedback() != null && correction.getFeedback().stream()
                        .anyMatch(text -> text != null && !text.isBlank());
        return new CorrectionSummaryResponse(correction.getAttemptId(), correction.getChallengeId(),
                correction.getCorrectionId(), correction.getStatus(), correction.getVerdict(), correction.getReason(),
                correction.getQuality(), SCORE_MAX, FeedbackLocalizer.localize(items, language), available, true,
                submissionAvailable, correction.getEvaluatedAt(), correction.getGradingFeedback() == null ? null
                        : GradingFeedbackResponse.Summary.from(correction.getGradingFeedback()),
                correction.getFailedCriteria());
    }

    static List<FeedbackItem> select(List<FeedbackItem> evidence) {
        if (evidence == null) {
            return List.of();
        }
        Map<List<Object>, FeedbackItem> unique = new LinkedHashMap<>();
        for (FeedbackItem item : evidence) {
            if (item == null || item.message() == null || item.message().isBlank()) {
                continue;
            }
            List<Object> identity = Arrays.asList(item.source(), item.category(), item.dimension(), item.file(),
                    item.method(), item.line(), item.column(), item.caseName(), item.messageKey(),
                    item.messageKey() == null ? item.message() : item.messageArgs());
            unique.putIfAbsent(identity, item);
        }
        List<FeedbackItem> sorted = unique.values().stream().sorted(Comparator
                .comparingInt(CorrectionSummaryMapper::priority)
                .thenComparing(FeedbackItem::dimension, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(FeedbackItem::file, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(FeedbackItem::line, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        List<FeedbackItem> selected = new ArrayList<>(sorted.stream().limit(SUMMARY_LIMIT).toList());
        for (boolean staticSource : List.of(true, false)) {
            includeSource(selected, sorted, staticSource);
        }
        includeExplanation(selected, sorted);
        selected.sort(Comparator.comparingInt(CorrectionSummaryMapper::priority));
        return List.copyOf(selected);
    }

    /**
     * Reserves a slot for the note explaining a grade deduction, so the summary
     * never shows a lower grade without the reason. Keeps the size limit and
     * the source mix of the selection.
     * @param selected the items chosen so far, changed in place
     * @param sorted every candidate in reading order
     */
    private static void includeExplanation(List<FeedbackItem> selected, List<FeedbackItem> sorted) {
        if (selected.stream().anyMatch(CorrectionSummaryMapper::isExplanation)) {
            return;
        }
        FeedbackItem explanation = sorted.stream().filter(CorrectionSummaryMapper::isExplanation).findFirst()
                .orElse(null);
        if (explanation == null) {
            return;
        }
        if (selected.size() < SUMMARY_LIMIT) {
            selected.add(explanation);
            return;
        }
        int replaceable = -1;
        for (int index = selected.size() - 1; index >= 0; index--) {
            FeedbackItem candidate = selected.get(index);
            if (priority(candidate) <= 1 || !keepsOtherSource(selected, candidate)) {
                continue;
            }
            if (candidate.source() == FeedbackSource.STATIC) {
                replaceable = index;
                break;
            }
            if (replaceable < 0) {
                replaceable = index;
            }
        }
        if (replaceable >= 0) {
            selected.set(replaceable, explanation);
        }
    }

    /**
     * The explanation is not static: only a static candidate needs another
     * static item to stay.
     * @param selected the items chosen so far
     * @param candidate the item that could be replaced
     * @return whether the selection keeps its source mix without the candidate
     */
    private static boolean keepsOtherSource(List<FeedbackItem> selected, FeedbackItem candidate) {
        return candidate.source() != FeedbackSource.STATIC
                || selected.stream().filter(item -> item.source() == FeedbackSource.STATIC).count() > 1;
    }

    private static boolean isExplanation(FeedbackItem item) {
        return EXPLANATION_CATEGORIES.contains(item.category());
    }

    private static void includeSource(List<FeedbackItem> selected, List<FeedbackItem> sorted, boolean staticSource) {
        if (selected.stream().anyMatch(item -> (item.source() == FeedbackSource.STATIC) == staticSource)) {
            return;
        }
        sorted.stream().filter(item -> (item.source() == FeedbackSource.STATIC) == staticSource).findFirst()
                .ifPresent(item -> {
                    if (selected.size() == SUMMARY_LIMIT) {
                        selected.set(SUMMARY_LIMIT - 1, item);
                    } else {
                        selected.add(item);
                    }
                });
    }

    private static int priority(FeedbackItem item) {
        if (item.source() == FeedbackSource.COMPILE || "ENVIRONMENT".equals(item.category())) {
            return 0;
        }
        if (EVIDENCE_MISMATCH_CATEGORY.equals(item.category())) {
            return 1;
        }
        return item.severity() == null ? UNKNOWN_SEVERITY_PRIORITY : item.severity().ordinal() + 2;
    }
}
