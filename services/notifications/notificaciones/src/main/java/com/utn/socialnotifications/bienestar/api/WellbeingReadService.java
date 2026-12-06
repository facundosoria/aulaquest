package com.utn.socialnotifications.bienestar.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScore;
import com.utn.socialnotifications.bienestar.model.WellbeingComponentView;
import com.utn.socialnotifications.bienestar.model.WellbeingCurrent;
import com.utn.socialnotifications.bienestar.model.WellbeingDailySnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivity;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingCurrentRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingDailySnapshotRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingWeeklyActivityRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingConfigService;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the wellbeing score: serves the stored result of the authenticated student.
 *
 * <p>The read never recalculates and never touches the signal store: an archived course keeps
 * answering its last stored state. The student can only read their own pair; asking for a course
 * they do not belong to is a 403.</p>
 *
 * <p>The extended blocks (weekly summary, seven-day evolution and pillar balance) are derived from
 * the daily snapshots, the weekly activity rows, the current signals and the stored components. Every
 * block is optional, so a pair with an old calculation still answers without inventing data.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class WellbeingReadService {

    /** Reason returned when no component could be calculated yet. */
    public static final String NO_DATA_REASON = "SIN_DATOS_SUFICIENTES";

    /** Note at or above which the AI usage quality is high. */
    private static final double QUALITY_HIGH = 80.0;

    /** Note at or above which the AI usage quality is medium. */
    private static final double QUALITY_MEDIUM = 50.0;

    /** Calendar weeks inspected when calculating the current weekly streak. */
    private static final int STREAK_WEEKS = 12;

    /** Days included in the evolution chart, today included. */
    private static final int TREND_DAYS = 7;

    /** Days used for the weekly comparison baseline. */
    private static final int BASELINE_DAYS = 7;

    /** Scale used to round averages and percentages to one decimal. */
    private static final double ONE_DECIMAL = 10.0;

    /** Hundred used by percentages. */
    private static final double HUNDRED = 100.0;

    /** AI statuses that count as an evaluation with a usable score. */
    private static final List<AiScoreStatus> SCORED_AI = List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED);

    /** Course roster. */
    private final CourseRosterRepository rosterRepository;

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Running results. */
    private final WellbeingCurrentRepository currentRepository;

    /** Daily points. */
    private final WellbeingDailySnapshotRepository snapshotRepository;

    /** Weekly activity. */
    private final WellbeingWeeklyActivityRepository weeklyActivityRepository;

    /** AI evaluations. */
    private final WellbeingAiScoreRepository aiScoreRepository;

    /** Configuration source for the thresholds. */
    private final WellbeingConfigService configService;

    /** JSON parser for the stored component list. */
    private final ObjectMapper objectMapper;

    /** Praise and suggestion lists. */
    private final WellbeingFeedbackComposer feedbackComposer;

    /** Cut that separates a praise from a suggestion. */
    private final WellbeingFeedbackProperties feedbackProperties;

    /** Clock used for the calendar week and the daily window. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param roster course roster.
     * @param signals signals store.
     * @param currentResults running results.
     * @param snapshots daily points.
     * @param weeklyActivity weekly activity.
     * @param aiScores AI evaluations.
     * @param wellbeingConfigService configuration source.
     * @param mapper JSON parser.
     * @param composer praise and suggestion lists.
     * @param properties cut that separates a praise from a suggestion.
     * @param serviceClock clock.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public WellbeingReadService(final CourseRosterRepository roster,
                                final WellbeingSignalsRepository signals,
                                final WellbeingCurrentRepository currentResults,
                                final WellbeingDailySnapshotRepository snapshots,
                                final WellbeingWeeklyActivityRepository weeklyActivity,
                                final WellbeingAiScoreRepository aiScores,
                                final WellbeingConfigService wellbeingConfigService,
                                final ObjectMapper mapper,
                                final WellbeingFeedbackComposer composer,
                                final WellbeingFeedbackProperties properties,
                                final Clock serviceClock) {
        this.rosterRepository = Objects.requireNonNull(roster, "roster must not be null");
        this.signalsRepository = Objects.requireNonNull(signals, "signals must not be null");
        this.currentRepository = Objects.requireNonNull(currentResults, "currentResults must not be null");
        this.snapshotRepository = Objects.requireNonNull(snapshots, "snapshots must not be null");
        this.weeklyActivityRepository = Objects.requireNonNull(weeklyActivity,
                "weeklyActivity must not be null");
        this.aiScoreRepository = Objects.requireNonNull(aiScores, "aiScores must not be null");
        this.configService = Objects.requireNonNull(wellbeingConfigService,
                "wellbeingConfigService must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.feedbackComposer = Objects.requireNonNull(composer, "composer must not be null");
        this.feedbackProperties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Reads the wellbeing of one student in one course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return response, always with the requested course.
     * @throws AccessDeniedException when the student does not belong to the course.
     */
    @Transactional(readOnly = true)
    public WellbeingMeResponse readForStudent(final UUID studentId, final UUID courseId) {
        return readForStudent(studentId, courseId, null);
    }

    /**
     * Reads the wellbeing of one student in one course with a previously resolved attendance.
     *
     * <p>Attendance is resolved outside this transaction so a slow Courses call never holds a
     * database connection.</p>
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param attendance weekly attendance, or null when it is unavailable.
     * @return response, always with the requested course.
     * @throws AccessDeniedException when the student does not belong to the course.
     */
    @Transactional(readOnly = true)
    public WellbeingMeResponse readForStudent(final UUID studentId, final UUID courseId,
                                              final WellbeingAttendanceView attendance) {
        requireMembership(studentId, courseId);
        return currentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .map(current -> fromStored(studentId, courseId, current, attendance))
                .orElseGet(() -> withoutData(courseId));
    }

    /**
     * Checks that the student belongs to the course before any external call is made.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @throws AccessDeniedException when the student does not belong to the course.
     */
    public void requireMembership(final UUID studentId, final UUID courseId) {
        final List<CourseRosterEntry> roster = rosterRepository.findByCourseCohortId(courseId);
        if (roster.isEmpty()) {
            // No projected roster: only a stored pair of the caller proves the enrollment.
            final WellbeingSignals signals = signalsRepository
                    .findByStudentIdAndCourseId(studentId, courseId).orElse(null);
            if (signals == null || !signals.isActive()) {
                throw new AccessDeniedException("the student does not belong to the course");
            }
            return;
        }
        final boolean member = roster.stream()
                .anyMatch(entry -> entry.getStudentId().equals(studentId)
                        && entry.getPhase() == RosterPhase.ACTIVE);
        if (!member) {
            throw new AccessDeniedException("the student does not belong to the course");
        }
    }

    private WellbeingMeResponse fromStored(final UUID studentId, final UUID courseId,
                                           final WellbeingCurrent current,
                                           final WellbeingAttendanceView attendance) {
        final WellbeingParams params = configService.currentParams();
        final WellbeingSignals signals = signalsRepository
                .findByStudentIdAndCourseId(studentId, courseId).orElse(null);
        final List<WellbeingAiScore> aiScores = aiScoreRepository
                .findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(studentId, courseId, SCORED_AI);
        final LocalDate currentWeek = currentWeek(params);
        final List<WellbeingWeeklyActivity> weeks = weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(
                        studentId, courseId, currentWeek.minusWeeks(STREAK_WEEKS));
        final List<WellbeingComponentView> components = enrich(components(current.getComponents()),
                signals, aiScores, weeks, currentWeek);
        final WellbeingFeedback feedback = feedbackComposer.compose(components,
                optionalsAvailable(signals), feedbackProperties.getMetricGoodMin());
        return new WellbeingMeResponse(courseId, current.getScore(),
                current.getState().name().toLowerCase(Locale.ROOT),
                missingForNextState(params, current.getState(), current.getScore()),
                components, current.getWeakestComponent(),
                withComparison(feedback.loQueEstaBien(), signals),
                withComparison(feedback.aMejorar(), signals),
                current.getCalculatedAt(), null,
                weeklySummary(studentId, courseId, current, signals, currentWeek, attendance, params),
                evolution(studentId, courseId, current, params),
                pillarBalance(components));
    }

    private WellbeingMeResponse withoutData(final UUID courseId) {
        return new WellbeingMeResponse(courseId, null, null, null, List.of(), null, List.of(), List.of(),
                null, NO_DATA_REASON, null, null, null);
    }

    private List<WellbeingComponentView> components(final String storedJson) {
        try {
            final List<WellbeingComponentView> parsed = objectMapper.readValue(storedJson,
                    new TypeReference<>() {
                    });
            return parsed == null ? List.of() : parsed;
        } catch (JsonProcessingException corrupted) {
            return List.of();
        }
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private List<WellbeingComponentView> enrich(final List<WellbeingComponentView> components,
                                                final WellbeingSignals signals,
                                                final List<WellbeingAiScore> aiScores,
                                                final List<WellbeingWeeklyActivity> weeks,
                                                final LocalDate currentWeek) {
        final List<WellbeingComponentView> enriched = new ArrayList<>();
        for (final WellbeingComponentView component : components) {
            final Map<String, Object> detail = new LinkedHashMap<>(
                    component.detalle() == null ? Map.of() : component.detalle());
            switch (component.clave()) {
                case "AVANCE" -> optionalChallenges(detail, signals);
                case "XP" -> totalExperience(detail, signals);
                case "IA" -> aiDetail(detail, component.nota(), aiScores);
                case "VIDAS_CONSTANCIA" -> weeklyStreak(detail, weeks, currentWeek);
                default -> {
                    // Unknown components keep the stored detail untouched.
                }
            }
            enriched.add(new WellbeingComponentView(component.clave(), component.peso(),
                    component.nota(), component.aporte(), component.excluido(), detail));
        }
        return List.copyOf(enriched);
    }

    private static void optionalChallenges(final Map<String, Object> detail, final WellbeingSignals signals) {
        if (signals != null && signals.getOptionalAvailable() != null) {
            detail.put("opcionales_disponibles", signals.getOptionalAvailable());
        }
    }

    private static void totalExperience(final Map<String, Object> detail, final WellbeingSignals signals) {
        if (signals != null && signals.getXpRecent() != null) {
            detail.put("xp_total", signals.getXpRecent());
        }
    }

    private static void aiDetail(final Map<String, Object> detail, final Double note,
                                 final List<WellbeingAiScore> aiScores) {
        if (!aiScores.isEmpty()) {
            detail.put("evaluaciones", aiScores.size());
        }
        if (note != null) {
            detail.put("calidad", qualityOf(note));
        }
    }

    private static String qualityOf(final double note) {
        if (note >= QUALITY_HIGH) {
            return "alta";
        }
        if (note >= QUALITY_MEDIUM) {
            return "media";
        }
        return "baja";
    }

    private static void weeklyStreak(final Map<String, Object> detail,
                                     final List<WellbeingWeeklyActivity> weeks,
                                     final LocalDate currentWeek) {
        final Set<LocalDate> active = new HashSet<>();
        for (final WellbeingWeeklyActivity week : weeks) {
            if (week.isActive()) {
                active.add(week.getWeekStart());
            }
        }
        LocalDate cursor = active.contains(currentWeek) ? currentWeek : currentWeek.minusWeeks(1);
        if (!active.contains(cursor)) {
            detail.put("racha_semanas", 0);
            return;
        }
        int streak = 0;
        while (active.contains(cursor)) {
            streak++;
            cursor = cursor.minusWeeks(1);
        }
        detail.put("racha_semanas", streak);
    }

    private WellbeingWeeklySummary weeklySummary(final UUID studentId, final UUID courseId,
                                                 final WellbeingCurrent current,
                                                 final WellbeingSignals signals,
                                                 final LocalDate currentWeek,
                                                 final WellbeingAttendanceView attendance,
                                                 final WellbeingParams params) {
        final int activities = weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStart(studentId, courseId, currentWeek)
                .map(WellbeingWeeklyActivity::getActivityCount)
                .orElse(0);
        final LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(params.zoneId())));
        final Optional<WellbeingDailySnapshot> baseline = snapshotRepository
                .findTopByStudentIdAndCourseIdAndSnapshotDateLessThanEqualOrderBySnapshotDateDesc(
                        studentId, courseId, today.minusDays(BASELINE_DAYS));
        final Integer xpGanado = baseline.flatMap(point -> difference(signals == null
                ? null : signals.getXpRecent(), point.getXpTotal())).orElse(null);
        final Integer variacion = baseline.map(point -> current.getScore() - point.getScore()).orElse(null);
        return new WellbeingWeeklySummary(xpGanado, activities, attendance, variacion);
    }

    private static Optional<Integer> difference(final Integer current, final Long baseline) {
        if (current == null || baseline == null) {
            return Optional.empty();
        }
        final long delta = current.longValue() - baseline;
        return Optional.of((int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, delta)));
    }

    @SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.AvoidLiteralsInIfCondition"})
    private WellbeingEvolution evolution(final UUID studentId, final UUID courseId,
                                         final WellbeingCurrent current, final WellbeingParams params) {
        final LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(params.zoneId())));
        final List<WellbeingDailySnapshot> stored = snapshotRepository
                .findByStudentIdAndCourseIdAndSnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(
                        studentId, courseId, today.minusDays(TREND_DAYS - 1L));
        final List<WellbeingScorePoint> points = new ArrayList<>();
        for (final WellbeingDailySnapshot snapshot : stored) {
            points.add(new WellbeingScorePoint(snapshot.getSnapshotDate().toString(), snapshot.getScore(),
                    snapshot.getState().name().toLowerCase(Locale.ROOT)));
        }
        if (points.isEmpty() || !stored.get(stored.size() - 1).getSnapshotDate().equals(today)) {
            points.add(new WellbeingScorePoint(today.toString(), current.getScore(),
                    current.getState().name().toLowerCase(Locale.ROOT)));
        }
        if (points.size() < 2) {
            return new WellbeingEvolution(List.copyOf(points), null, null);
        }
        final int first = points.get(0).puntaje();
        final int last = points.get(points.size() - 1).puntaje();
        final Integer percentage = first == 0 ? null
                : (int) Math.round((last - first) * HUNDRED / first);
        return new WellbeingEvolution(List.copyOf(points), last - first, percentage);
    }

    private WellbeingPillarBalance pillarBalance(final List<WellbeingComponentView> components) {
        final List<Double> notes = components.stream()
                .filter(component -> !component.excluido() && component.nota() != null)
                .map(WellbeingComponentView::nota)
                .toList();
        if (notes.isEmpty()) {
            return null;
        }
        final double average = notes.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        final int objective = feedbackProperties.getPillarObjective();
        final int above = (int) notes.stream().filter(note -> note >= objective).count();
        return new WellbeingPillarBalance(Math.round(average * ONE_DECIMAL) / ONE_DECIMAL,
                objective, above, notes.size());
    }

    @SuppressWarnings("PMD.AvoidLiteralsInIfCondition")
    private List<WellbeingFeedbackItem> withComparison(final List<WellbeingFeedbackItem> items,
                                                       final WellbeingSignals signals) {
        final WellbeingComparisonView comparison = xpComparison(signals);
        if (comparison == null) {
            return items;
        }
        final List<WellbeingFeedbackItem> enriched = new ArrayList<>();
        for (final WellbeingFeedbackItem item : items) {
            if ("xp".equals(item.metrica())) {
                enriched.add(new WellbeingFeedbackItem(item.metrica(), item.titulo(), item.texto(),
                        item.accion(), comparison));
            } else {
                enriched.add(item);
            }
        }
        return List.copyOf(enriched);
    }

    @SuppressWarnings("PMD.AvoidLiteralsInIfCondition")
    private static WellbeingComparisonView xpComparison(final WellbeingSignals signals) {
        if (signals == null || signals.getXpRecent() == null || signals.getXpMedianCourse() == null
                || signals.getXpMedianCourse() <= 0) {
            return null;
        }
        final double value = (signals.getXpRecent() - signals.getXpMedianCourse()) * HUNDRED
                / signals.getXpMedianCourse();
        return new WellbeingComparisonView(Math.round(value * ONE_DECIMAL) / ONE_DECIMAL,
                "PORCENTAJE", "PROMEDIO_CURSO");
    }

    private static boolean optionalsAvailable(final WellbeingSignals signals) {
        return signals != null && signals.getOptionalAvailable() != null && signals.getOptionalAvailable() > 0;
    }

    private LocalDate currentWeek(final WellbeingParams params) {
        return LocalDate.now(clock.withZone(ZoneId.of(params.zoneId())))
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /**
     * Points missing to reach the next state up.
     *
     * @param params editable parameters.
     * @param state stored state.
     * @param score stored score.
     * @return missing points; zero when the student is already happy.
     */
    private static int missingForNextState(final WellbeingParams params, final WellbeingState state,
                                           final int score) {
        return switch (state) {
            case TRISTE -> Math.max(0, params.hysteresis().upToNeutral() - score);
            case NEUTRO -> Math.max(0, params.hysteresis().upToHappy() - score);
            case FELIZ -> 0;
        };
    }
}
