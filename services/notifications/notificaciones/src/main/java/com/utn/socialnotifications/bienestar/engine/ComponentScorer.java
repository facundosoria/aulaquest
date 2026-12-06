package com.utn.socialnotifications.bienestar.engine;

import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Calculates the four components that feed the wellbeing score.
 *
 * <p>Pure logic: no database, no clock, no events. Every missing input makes its component drop out
 * so the caller can redistribute its weight.</p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class ComponentScorer {

    /** Maximum note any component can reach. */
    private static final double MAX_NOTE = 100.0;

    /** Note for a student whose experience matches the median, in the small-course plan. */
    private static final double MEDIAN_MATCH_NOTE = 50.0;

    /**
     * Calculates the progress component.
     *
     * @param weight configured weight.
     * @param input normalized signals.
     * @return component result.
     */
    public ComponentResult progress(final BigDecimal weight, final CalculationInput input) {
        final Map<String, Object> detail = new LinkedHashMap<>();
        final Integer completed = input.mandatoryCompleted();
        final Integer available = input.mandatoryAvailable();
        if (completed != null) {
            detail.put("superados", completed);
        }
        if (available != null) {
            detail.put("disponibles", available);
        }
        if (completed == null || available == null || available == 0) {
            return new ComponentResult(ComponentKey.AVANCE, null, weight, null, detail);
        }
        final double note = Math.min(MAX_NOTE, completed * MAX_NOTE / available);
        return new ComponentResult(ComponentKey.AVANCE, note, weight, contribution(weight, note), detail);
    }

    /**
     * Calculates the experience component: percentile when it exists, small-course plan otherwise.
     *
     * @param weight configured weight.
     * @param input normalized signals.
     * @return component result.
     */
    public ComponentResult xp(final BigDecimal weight, final CalculationInput input) {
        final Map<String, Object> detail = new LinkedHashMap<>();
        final Integer percentile = input.percentile();
        if (percentile != null) {
            detail.put("percentil", percentile);
            final double note = percentile;
            return new ComponentResult(ComponentKey.XP, note, weight, contribution(weight, note), detail);
        }
        final Integer recent = input.xpRecent();
        final Integer median = input.xpMedianCourse();
        if (recent == null || median == null) {
            return new ComponentResult(ComponentKey.XP, null, weight, null, detail);
        }
        detail.put("xp_reciente", recent);
        detail.put("mediana_curso", median);
        if (median == 0 && recent == 0) {
            return new ComponentResult(ComponentKey.XP, null, weight, null, detail);
        }
        final double note;
        if (median == 0) {
            note = MAX_NOTE;
        } else {
            note = Math.min(MAX_NOTE, MEDIAN_MATCH_NOTE * recent / median);
        }
        return new ComponentResult(ComponentKey.XP, note, weight, contribution(weight, note), detail);
    }

    /**
     * Calculates the lives and constancy component: the average of the available sub-notes.
     *
     * @param weight configured weight.
     * @param params editable parameters.
     * @param input normalized signals.
     * @return component result together with both sub-notes.
     */
    public LivesConstancyOutcome livesConstancy(final BigDecimal weight, final WellbeingParams params,
                                                final CalculationInput input) {
        final Map<String, Object> detail = new LinkedHashMap<>();
        final Double livesNote = livesNote(input);
        if (livesNote != null) {
            detail.put("vidas", input.livesCurrent());
            detail.put("vidas_maximas", input.livesMax());
            detail.put("nota_vidas", livesNote);
        }
        final ConstancyOutcome constancy = constancy(params, input);
        if (constancy.note() != null) {
            detail.put("semanas_activas", constancy.activeWeeks());
            detail.put("semanas_ventana", constancy.windowWeeks());
            detail.put("nota_constancia", constancy.note());
        }
        Double combined = null;
        if (livesNote != null && constancy.note() != null) {
            combined = (livesNote + constancy.note()) / 2.0;
        } else if (livesNote != null) {
            combined = livesNote;
        } else if (constancy.note() != null) {
            combined = constancy.note();
        }
        final ComponentResult component = combined == null
                ? new ComponentResult(ComponentKey.VIDAS_CONSTANCIA, null, weight, null, detail)
                : new ComponentResult(ComponentKey.VIDAS_CONSTANCIA, combined, weight,
                        contribution(weight, combined), detail);
        return new LivesConstancyOutcome(component, livesNote, constancy.note());
    }

    /**
     * Calculates the AI usage component: average of the recent usable scores.
     *
     * @param weight configured weight.
     * @param params editable parameters.
     * @param input normalized signals.
     * @return component result.
     */
    public ComponentResult ai(final BigDecimal weight, final WellbeingParams params,
                              final CalculationInput input) {
        final Map<String, Object> detail = new LinkedHashMap<>();
        final List<Integer> scores = input.aiScores();
        if (scores.isEmpty()) {
            return new ComponentResult(ComponentKey.IA, null, weight, null, detail);
        }
        final int window = params.windows().aiRecentScores();
        final List<Integer> recent = scores.size() > window ? scores.subList(0, window) : scores;
        final double average = recent.stream().mapToInt(Integer::intValue).average().orElse(0.0);
        detail.put("evaluaciones", recent.size());
        return new ComponentResult(ComponentKey.IA, average, weight, contribution(weight, average), detail);
    }

    /**
     * Calculates the lives sub-note.
     *
     * @param input normalized signals.
     * @return note or null when lives are unknown.
     */
    private Double livesNote(final CalculationInput input) {
        final Integer current = input.livesCurrent();
        final Integer max = input.livesMax();
        if (current == null || max == null || max == 0) {
            return null;
        }
        return Math.min(MAX_NOTE, current * MAX_NOTE / max);
    }

    /**
     * Calculates the constancy sub-note over the last finished weeks.
     *
     * <p>The week in progress only enters the window when it already counted activity, replacing the
     * oldest one. Weeks before the enrollment of the student are not valid, and when the enrollment
     * day is unknown the sub-note is excluded: counting weeks the student may not have had would
     * punish them for a missing signal. Open question with the roadmap group: weeks without
     * available challenges should also leave the denominator, but that signal is not published yet,
     * so every week after the enrollment counts today.</p>
     *
     * @param params editable parameters.
     * @param input normalized signals.
     * @return note with the counts used.
     */
    private ConstancyOutcome constancy(final WellbeingParams params, final CalculationInput input) {
        if (input.enrolledOn() == null) {
            return new ConstancyOutcome(null, 0, 0);
        }
        final int window = params.windows().constancyWeeks();
        final LocalDate currentWeek = input.currentWeekStart();
        final Set<LocalDate> active = new HashSet<>(input.activeWeekStarts());
        final List<LocalDate> candidates = new ArrayList<>();
        for (int i = 1; i <= window; i++) {
            candidates.add(currentWeek.minusWeeks(i));
        }
        if (active.contains(currentWeek)) {
            candidates.add(0, currentWeek);
            candidates.remove(candidates.size() - 1);
        }
        final LocalDate enrolledWeek = input.enrolledOn()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        final List<LocalDate> valid = candidates.stream()
                .filter(week -> !week.isBefore(enrolledWeek))
                .toList();
        if (valid.isEmpty()) {
            return new ConstancyOutcome(null, 0, 0);
        }
        final long activeWeeks = valid.stream().filter(active::contains).count();
        final double note = MAX_NOTE * activeWeeks / valid.size();
        return new ConstancyOutcome(note, (int) activeWeeks, valid.size());
    }

    /**
     * Builds the contribution of a component.
     *
     * @param weight configured weight.
     * @param note component note.
     * @return weight multiplied by the note.
     */
    private BigDecimal contribution(final BigDecimal weight, final double note) {
        return weight.multiply(BigDecimal.valueOf(note));
    }

    /**
     * Outcome of the constancy sub-note.
     *
     * @param note sub-note; null when there is no valid week.
     * @param activeWeeks active weeks inside the window.
     * @param windowWeeks valid weeks inside the window.
     */
    private record ConstancyOutcome(Double note, int activeWeeks, int windowWeeks) {
    }
}
