package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.engine.CalculationInput;
import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.port.CurriculumPort;
import com.utn.socialnotifications.bienestar.port.LivesPort;
import com.utn.socialnotifications.bienestar.port.RankingPort;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingWeeklyActivityRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Builds the normalized input of one calculation from the stored signals.
 *
 * <p>When a signal never arrived, the matching port is consulted as a last resort: with the
 * simulated adapters this is what makes the whole flow demonstrable today, and with the real
 * adapters it disappears the moment the events exist. A port that still has no answer leaves its
 * value empty and the engine excludes the component.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingInputFactory {

    /** AI scores store. */
    private final WellbeingAiScoreRepository aiScoreRepository;

    /** Weekly activity store. */
    private final WellbeingWeeklyActivityRepository weeklyActivityRepository;

    /** Curriculum fallback. */
    private final CurriculumPort curriculumPort;

    /** Ranking fallback. */
    private final RankingPort rankingPort;

    /** Lives fallback. */
    private final LivesPort livesPort;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the factory.
     *
     * @param aiScores AI scores store.
     * @param weeklyActivity weekly activity store.
     * @param curriculum curriculum fallback.
     * @param ranking ranking fallback.
     * @param lives lives fallback.
     * @param serviceClock clock.
     */
    public WellbeingInputFactory(final WellbeingAiScoreRepository aiScores,
                                 final WellbeingWeeklyActivityRepository weeklyActivity,
                                 final CurriculumPort curriculum,
                                 final RankingPort ranking,
                                 final LivesPort lives,
                                 final Clock serviceClock) {
        this.aiScoreRepository = Objects.requireNonNull(aiScores, "aiScores must not be null");
        this.weeklyActivityRepository = Objects.requireNonNull(weeklyActivity,
                "weeklyActivity must not be null");
        this.curriculumPort = Objects.requireNonNull(curriculum, "curriculum must not be null");
        this.rankingPort = Objects.requireNonNull(ranking, "ranking must not be null");
        this.livesPort = Objects.requireNonNull(lives, "lives must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Builds the input of one calculation.
     *
     * @param params editable parameters.
     * @param signals stored signals of the pair.
     * @return normalized input for the engine.
     */
    public CalculationInput build(final WellbeingParams params, final WellbeingSignals signals) {
        final UUID studentId = signals.getStudentId();
        final UUID courseId = signals.getCourseId();
        final ZoneId zone = ZoneId.of(params.zoneId());
        final LocalDate currentWeekStart = clock.instant().atZone(zone).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        final LocalDate fromWeek = currentWeekStart.minusWeeks(params.windows().constancyWeeks() + 1L);

        final List<LocalDate> activeWeeks = weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(
                        studentId, courseId, fromWeek).stream()
                .filter(activity -> activity.isActive())
                .map(activity -> activity.getWeekStart())
                .toList();

        final List<Integer> aiScores = aiScoreRepository
                .findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(studentId, courseId,
                        List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED)).stream()
                .map(score -> score.getScore())
                .filter(Objects::nonNull)
                .toList();

        final Progress progress = progress(signals, studentId, courseId);
        final Ranking ranking = ranking(signals, studentId, courseId);
        final Lives lives = lives(signals, studentId, courseId);
        final LocalDate enrolledOn = enrolledOn(signals, activeWeeks, zone);

        return new CalculationInput(progress.completed(), progress.available(), ranking.xpRecent(),
                ranking.percentile(), ranking.xpMedian(), lives.current(), lives.max(), aiScores,
                activeWeeks, enrolledOn, currentWeekStart);
    }

    private Progress progress(final WellbeingSignals signals, final UUID studentId, final UUID courseId) {
        if (signals.getMandatoryAvailable() != null) {
            return new Progress(signals.getMandatoryCompleted(), signals.getMandatoryAvailable());
        }
        return curriculumPort.availableFor(courseId, studentId)
                .map(availability -> new Progress(availability.mandatoryCompleted(),
                        availability.mandatoryAvailable()))
                .orElse(new Progress(signals.getMandatoryCompleted(), null));
    }

    private Ranking ranking(final WellbeingSignals signals, final UUID studentId, final UUID courseId) {
        if (signals.getXpRecent() != null || signals.getXpMedianCourse() != null) {
            return new Ranking(signals.getXpRecent(), signals.getPercentile(), signals.getXpMedianCourse());
        }
        return rankingPort.snapshotFor(courseId, studentId)
                .map(snapshot -> new Ranking(snapshot.xpRecent(), snapshot.percentile(),
                        snapshot.xpMedianCourse()))
                .orElse(new Ranking(null, signals.getPercentile(), null));
    }

    private Lives lives(final WellbeingSignals signals, final UUID studentId, final UUID courseId) {
        if (signals.getLivesCurrent() != null || signals.getLivesMax() != null) {
            return new Lives(signals.getLivesCurrent(), signals.getLivesMax());
        }
        return livesPort.livesFor(courseId, studentId)
                .map(snapshot -> new Lives(snapshot.current(), snapshot.max()))
                .orElse(new Lives(null, null));
    }

    private LocalDate enrolledOn(final WellbeingSignals signals, final List<LocalDate> activeWeeks,
                                 final ZoneId zone) {
        if (signals.getEnrolledAt() != null) {
            return signals.getEnrolledAt().atZone(zone).toLocalDate();
        }
        // Enrollment is unknown (for example, a pair reconciled from the roster): the earliest known
        // activity week is used as the floor, so the student is not punished for weeks that predate
        // every signal this service ever saw.
        return activeWeeks.stream().min(LocalDate::compareTo).orElse(null);
    }

    /**
     * Progress values chosen for the input.
     *
     * @param completed mandatory challenges completed.
     * @param available mandatory challenges available.
     */
    private record Progress(Integer completed, Integer available) {
    }

    /**
     * Ranking values chosen for the input.
     *
     * @param xpRecent two-week experience.
     * @param percentile course percentile.
     * @param xpMedian median experience of the course.
     */
    private record Ranking(Integer xpRecent, Integer percentile, Integer xpMedian) {
    }

    /**
     * Lives values chosen for the input.
     *
     * @param current lives available right now.
     * @param max lives ceiling.
     */
    private record Lives(Integer current, Integer max) {
    }
}
