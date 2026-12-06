package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScore;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivity;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingWeeklyActivityRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies every external signal into the local store.
 *
 * <p>Each source keeps its own reception timestamp, so a late event never overwrites a newer value.
 * Every accepted signal, even one that is ignored for being stale, leaves a deferred recalculation
 * so the score catches up without a synchronous calculation on the ingestion path.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingSignalService {

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** AI scores store. */
    private final WellbeingAiScoreRepository aiScoreRepository;

    /** Weekly activity store. */
    private final WellbeingWeeklyActivityRepository weeklyActivityRepository;

    /** Course placement for challenge events. */
    private final WellbeingCourseResolver courseResolver;

    /** Configuration source for the week zone and the debounce. */
    private final WellbeingConfigService configService;

    /** Deferred recalculation queue. */
    private final WellbeingRecalculationService recalculationService;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param signals signals store.
     * @param aiScores AI scores store.
     * @param weeklyActivity weekly activity store.
     * @param coursePlacement course placement for challenge events.
     * @param wellbeingConfigService configuration source.
     * @param recalculations deferred recalculation queue.
     * @param serviceClock clock.
     */
    public WellbeingSignalService(final WellbeingSignalsRepository signals,
                                  final WellbeingAiScoreRepository aiScores,
                                  final WellbeingWeeklyActivityRepository weeklyActivity,
                                  final WellbeingCourseResolver coursePlacement,
                                  final WellbeingConfigService wellbeingConfigService,
                                  final WellbeingRecalculationService recalculations,
                                  final Clock serviceClock) {
        this.signalsRepository = Objects.requireNonNull(signals, "signals must not be null");
        this.aiScoreRepository = Objects.requireNonNull(aiScores, "aiScores must not be null");
        this.weeklyActivityRepository = Objects.requireNonNull(weeklyActivity,
                "weeklyActivity must not be null");
        this.courseResolver = Objects.requireNonNull(coursePlacement, "coursePlacement must not be null");
        this.configService = Objects.requireNonNull(wellbeingConfigService,
                "wellbeingConfigService must not be null");
        this.recalculationService = Objects.requireNonNull(recalculations, "recalculations must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Records an attempt or delivery of a challenge as weekly activity.
     *
     * <p>The progress counters are not touched here: only the availability signal owns them, so a
     * retried challenge event can never double count a completion.</p>
     *
     * @param studentId student identifier.
     * @param challengeId challenge identifier.
     * @param occurredAt moment the student acted.
     * @return course the challenge belongs to.
     * @throws com.utn.socialnotifications.bienestar.exception.UnresolvedCurriculumException
     *         when the challenge cannot be placed yet.
     */
    @Transactional
    public UUID recordChallengeActivity(final UUID studentId, final String challengeId,
                                        final Instant occurredAt) {
        return recordChallengeActivity(studentId, challengeId, occurredAt, null);
    }

    /**
     * Records an attempt or delivery of a challenge as weekly activity.
     *
     * @param studentId student identifier.
     * @param challengeId challenge identifier.
     * @param occurredAt moment the student acted.
     * @param courseFromEvent course carried by the event; null when the producer did not send one.
     * @return course the challenge belongs to.
     * @throws com.utn.socialnotifications.bienestar.exception.UnresolvedCurriculumException
     *         when the challenge cannot be placed yet.
     */
    @Transactional
    public UUID recordChallengeActivity(final UUID studentId, final String challengeId,
                                        final Instant occurredAt, final UUID courseFromEvent) {
        final UUID courseId = courseResolver.resolve(studentId, challengeId, courseFromEvent);
        getOrCreate(studentId, courseId, occurredAt);
        markWeekActive(studentId, courseId, occurredAt);
        recalculationService.enqueue(studentId, courseId);
        return courseId;
    }

    /**
     * Records an issued, corrected, deferred or not-evaluated AI score.
     *
     * <p>The LLM contract carries the student, the course and the attempt, so the row is stored
     * against the attempt and no curriculum lookup is needed.</p>
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param attemptId attempt identifier.
     * @param score tutor usage score; null when the evaluation produced no score.
     * @param status lifecycle status carried by the signal.
     * @param occurredAt moment the signal was produced.
     */
    @Transactional
    public void recordAiScore(final UUID studentId, final UUID courseId, final String attemptId,
                              final Integer score, final AiScoreStatus status, final Instant occurredAt) {
        getOrCreate(studentId, courseId, occurredAt);
        final WellbeingAiScore aiScore = aiScoreRepository
                .findByStudentIdAndCourseIdAndAttemptId(studentId, courseId, attemptId)
                .orElseGet(() -> new WellbeingAiScore(studentId, courseId, attemptId, occurredAt));
        final boolean accepted;
        if (status == AiScoreStatus.PENDING) {
            accepted = aiScore.markPending(occurredAt);
        } else if (status == AiScoreStatus.NOT_EVALUATED) {
            accepted = aiScore.markNotEvaluated(occurredAt);
        } else {
            if (score == null) {
                throw new IllegalArgumentException("an emitted or corrected score requires a score");
            }
            accepted = aiScore.applyScore(score, status, occurredAt);
        }
        if (accepted) {
            aiScoreRepository.save(aiScore);
        }
        recalculationService.enqueue(studentId, courseId);
    }

    /**
     * Records the availability counters of one student and course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param completed mandatory challenges completed.
     * @param available mandatory challenges available today.
     * @param optional optional challenges available today.
     * @param occurredAt moment the signal was produced.
     */
    @Transactional
    public void recordProgress(final UUID studentId, final UUID courseId, final Integer completed,
                               final Integer available, final Integer optional, final Instant occurredAt) {
        final WellbeingSignals signals = getOrCreate(studentId, courseId, occurredAt);
        if (signals.applyProgress(completed, available, optional, occurredAt)) {
            signalsRepository.save(signals);
        }
        recalculationService.enqueue(studentId, courseId);
    }

    /**
     * Records the ranking numbers of one student and course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param xpRecent two-week experience.
     * @param percentile course percentile; null when the course is small.
     * @param xpMedianCourse median experience of the course.
     * @param occurredAt moment the signal was produced.
     */
    @Transactional
    public void recordRankingSignal(final UUID studentId, final UUID courseId, final Integer xpRecent,
                                    final Integer percentile, final Integer xpMedianCourse,
                                    final Instant occurredAt) {
        final WellbeingSignals signals = getOrCreate(studentId, courseId, occurredAt);
        if (signals.applyXp(xpRecent, percentile, xpMedianCourse, occurredAt)) {
            signalsRepository.save(signals);
        }
        recalculationService.enqueue(studentId, courseId);
    }

    /**
     * Records the lives of one student and course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param current lives available right now.
     * @param max lives ceiling.
     * @param neverLostLife true while the student never lost a life.
     * @param occurredAt moment the signal was produced.
     */
    @Transactional
    public void recordLivesSignal(final UUID studentId, final UUID courseId, final Integer current,
                                  final Integer max, final Boolean neverLostLife, final Instant occurredAt) {
        final WellbeingSignals signals = getOrCreate(studentId, courseId, occurredAt);
        if (signals.applyLives(current, max, neverLostLife, occurredAt)) {
            signalsRepository.save(signals);
        }
        recalculationService.enqueue(studentId, courseId);
    }

    /**
     * Refreshes the lives ceiling of every active pair of one course.
     *
     * @param courseId course identifier.
     * @param max effective maximum lives; null is ignored.
     * @param occurredAt moment the configuration was read.
     * @return number of pairs whose ceiling changed.
     */
    @Transactional
    public int refreshLivesMaxForCourse(final UUID courseId, final Integer max,
                                        final Instant occurredAt) {
        if (max == null) {
            return 0;
        }
        int updated = 0;
        for (final WellbeingSignals signals : signalsRepository.findByCourseIdAndActiveTrue(courseId)) {
            if (signals.applyLivesMax(max, occurredAt)) {
                signalsRepository.save(signals);
                recalculationService.enqueue(signals.getStudentId(), courseId);
                updated++;
            }
        }
        return updated;
    }

    /**
     * Records the enrollment of a student, creating the pair when it is new.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param occurredAt moment of the enrollment.
     */
    @Transactional
    public void enroll(final UUID studentId, final UUID courseId, final Instant occurredAt) {
        final WellbeingSignals signals = getOrCreate(studentId, courseId, occurredAt);
        if (signals.enroll(occurredAt)) {
            signalsRepository.save(signals);
        }
        recalculationService.enqueue(studentId, courseId);
    }

    /**
     * Records the baja of a student; the row stays, deactivated.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param occurredAt moment of the baja.
     */
    @Transactional
    public void deactivate(final UUID studentId, final UUID courseId, final Instant occurredAt) {
        signalsRepository.findByStudentIdAndCourseId(studentId, courseId).ifPresent(signals -> {
            if (signals.deactivate(occurredAt)) {
                signalsRepository.save(signals);
            }
        });
    }

    /**
     * Loads the row of a pair, creating it on first sight.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param seenAt moment the pair was first seen.
     * @return stored signals.
     */
    @Transactional
    public WellbeingSignals getOrCreate(final UUID studentId, final UUID courseId, final Instant seenAt) {
        return signalsRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseGet(() -> {
                    try {
                        return signalsRepository.save(new WellbeingSignals(studentId, courseId, seenAt));
                    } catch (DataIntegrityViolationException dup) {
                        return signalsRepository.findByStudentIdAndCourseId(studentId, courseId)
                                .orElseThrow(() -> dup);
                    }
                });
    }

    /**
     * Deactivates every active row of a course, for example when the cohort is archived.
     *
     * @param courseId course identifier.
     * @param occurredAt moment the course stopped.
     */
    @Transactional
    public void deactivateCourse(final UUID courseId, final Instant occurredAt) {
        for (final WellbeingSignals signals : signalsRepository.findByCourseIdAndActiveTrue(courseId)) {
            if (signals.deactivate(occurredAt)) {
                signalsRepository.save(signals);
            }
        }
    }

    private void markWeekActive(final UUID studentId, final UUID courseId, final Instant occurredAt) {
        final ZoneId zone = ZoneId.of(configService.currentParams().zoneId());
        final LocalDate weekStart = occurredAt.atZone(zone).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        weeklyActivityRepository.findByStudentIdAndCourseIdAndWeekStart(studentId, courseId, weekStart)
                .ifPresentOrElse(
                        week -> {
                            week.recordActivity(clock.instant());
                            weeklyActivityRepository.save(week);
                        },
                        () -> {
                            try {
                                weeklyActivityRepository.save(new WellbeingWeeklyActivity(
                                        studentId, courseId, weekStart, clock.instant()));
                            } catch (DataIntegrityViolationException ignored) {
                                // concurrent insert for the same week -- already marked active
                            }
                        });
    }
}
