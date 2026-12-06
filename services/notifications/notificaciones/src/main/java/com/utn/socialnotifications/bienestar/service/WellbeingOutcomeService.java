package com.utn.socialnotifications.bienestar.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.engine.CalculationResult;
import com.utn.socialnotifications.bienestar.engine.ComponentResult;
import com.utn.socialnotifications.bienestar.engine.WeakestComponent;
import com.utn.socialnotifications.bienestar.message.MessageContext;
import com.utn.socialnotifications.bienestar.message.SelectedMessage;
import com.utn.socialnotifications.bienestar.message.WellbeingMessageSelector;
import com.utn.socialnotifications.bienestar.model.WellbeingComponentView;
import com.utn.socialnotifications.bienestar.model.WellbeingCurrent;
import com.utn.socialnotifications.bienestar.model.WellbeingDailySnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingSnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingStateChange;
import com.utn.socialnotifications.bienestar.repository.WellbeingCurrentRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingDailySnapshotRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingStateChangeRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists the outcome of one calculation: the running row, the transition history and, when the
 * cap allows it, the bell notification.
 *
 * <p>The message is chosen here as well, because its context mixes the score with course facts
 * (roster size, course state, available optional challenges).</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingOutcomeService {

    /** Students needed for the promotion message. */
    private static final int PROMOTION_MIN_STUDENTS = 10;

    // Open question with the design document: the {n}, {x} and {y} markers of the profile texts have
    // no agreed meaning yet, so they are left unresolved and any variant using them is discarded
    // until the texts land. The {curso} marker falls back to a generic name, see the notifier.
    /** Marker with the course name. */
    private static final String COURSE_MARKER = "curso";

    /** Generic course name while no contract exposes the display name. */
    private static final String COURSE_NAME = "tu curso";

    /** Message selection. */
    private final WellbeingMessageSelector messageSelector;

    /** Course roster. */
    private final CourseRosterRepository rosterRepository;

    /** Course state. */
    private final CourseProjectionRepository courseProjectionRepository;

    /** Running results. */
    private final WellbeingCurrentRepository currentRepository;

    /** Daily points for the trend and weekly comparison. */
    private final WellbeingDailySnapshotRepository dailySnapshotRepository;

    /** Transition history. */
    private final WellbeingStateChangeRepository stateChangeRepository;

    /** Course name resolver. */
    private final WellbeingCourseNameService courseNameService;

    /** Bell notifier. */
    private final WellbeingStateChangeNotifier notifier;

    /** JSON parser for the stored component list. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the service.
     *
     * @param selector message selection.
     * @param roster course roster.
     * @param courseProjections course state.
     * @param currentResults running results.
     * @param dailySnapshots daily points.
     * @param stateChanges transition history.
     * @param nameService course name resolver.
     * @param stateChangeNotifier bell notifier.
     * @param mapper JSON parser.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public WellbeingOutcomeService(final WellbeingMessageSelector selector,
                                   final CourseRosterRepository roster,
                                   final CourseProjectionRepository courseProjections,
                                   final WellbeingCurrentRepository currentResults,
                                   final WellbeingDailySnapshotRepository dailySnapshots,
                                   final WellbeingStateChangeRepository stateChanges,
                                   final WellbeingCourseNameService nameService,
                                   final WellbeingStateChangeNotifier stateChangeNotifier,
                                   final ObjectMapper mapper) {
        this.messageSelector = Objects.requireNonNull(selector, "selector must not be null");
        this.rosterRepository = Objects.requireNonNull(roster, "roster must not be null");
        this.courseProjectionRepository = Objects.requireNonNull(courseProjections,
                "courseProjections must not be null");
        this.currentRepository = Objects.requireNonNull(currentResults, "currentResults must not be null");
        this.dailySnapshotRepository = Objects.requireNonNull(dailySnapshots,
                "dailySnapshots must not be null");
        this.stateChangeRepository = Objects.requireNonNull(stateChanges, "stateChanges must not be null");
        this.courseNameService = Objects.requireNonNull(nameService, "nameService must not be null");
        this.notifier = Objects.requireNonNull(stateChangeNotifier, "stateChangeNotifier must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Reads the state of the running row of a pair.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return stored state, or null when the pair was never calculated.
     */
    @Transactional(readOnly = true)
    public WellbeingState currentState(final UUID studentId, final UUID courseId) {
        return currentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .map(WellbeingCurrent::getState)
                .orElse(null);
    }

    /**
     * Persists one successful calculation.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param result engine outcome.
     * @param signals stored signals of the pair.
     * @param params editable parameters used.
     * @param previousState state before this calculation; null on the first one.
     * @param occurredAt moment of the calculation.
     */
    @Transactional
    public void applyOutcome(final UUID studentId, final UUID courseId, final CalculationResult result,
                             final WellbeingSignals signals, final WellbeingParams params,
                             final WellbeingState previousState, final Instant occurredAt) {
        final MessageContext context = context(studentId, courseId, result, signals, params);
        final Optional<SelectedMessage> selected = messageSelector.select(context, params);
        final WellbeingSnapshot snapshot = new WellbeingSnapshot(result.score(), result.state(),
                componentsJson(result), weakestName(result.weakest()),
                selected.map(SelectedMessage::templateKey).orElse(null),
                selected.map(SelectedMessage::text).orElse(null),
                params.version(), null, occurredAt);
        currentRepository.findByStudentIdAndCourseId(studentId, courseId).ifPresentOrElse(
                current -> {
                    current.apply(snapshot);
                    currentRepository.save(current);
                },
                () -> {
                    try {
                        currentRepository.save(new WellbeingCurrent(studentId, courseId, snapshot));
                    } catch (DataIntegrityViolationException dup) {
                        currentRepository.findByStudentIdAndCourseId(studentId, courseId)
                                .ifPresent(current -> {
                                    current.apply(snapshot);
                                    currentRepository.save(current);
                                });
                    }
                });
        storeDailySnapshot(studentId, courseId, result, signals, params, occurredAt);
        if (previousState == null || previousState != result.state()) {
            final WellbeingStateChange change = new WellbeingStateChange(studentId, courseId, previousState,
                    result.state(), result.score(), occurredAt);
            stateChangeRepository.save(change);
            if (previousState != null) {
                notifier.notifyChange(change);
            }
        }
        selected.ifPresent(message -> messageSelector.recordShown(context, message, occurredAt));
    }

    private void storeDailySnapshot(final UUID studentId, final UUID courseId,
                                    final CalculationResult result, final WellbeingSignals signals,
                                    final WellbeingParams params, final Instant occurredAt) {
        final LocalDate day = occurredAt.atZone(ZoneId.of(params.zoneId())).toLocalDate();
        final Long xpTotal = signals.getXpRecent() == null ? null : signals.getXpRecent().longValue();
        dailySnapshotRepository.findByStudentIdAndCourseIdAndSnapshotDate(studentId, courseId, day)
                .ifPresentOrElse(
                        snapshot -> {
                            snapshot.apply(result.score(), result.state(), xpTotal, occurredAt);
                            dailySnapshotRepository.save(snapshot);
                        },
                        () -> {
                            try {
                                dailySnapshotRepository.save(new WellbeingDailySnapshot(studentId, courseId,
                                        day, result.score(), result.state(), xpTotal, occurredAt));
                            } catch (DataIntegrityViolationException ignored) {
                                // concurrent insert for the same day -- other writer's snapshot is fine
                            }
                        });
    }

    private MessageContext context(final UUID studentId, final UUID courseId,
                                   final CalculationResult result, final WellbeingSignals signals,
                                   final WellbeingParams params) {
        final CourseProjection projection = courseProjectionRepository.findById(courseId).orElse(null);
        final boolean courseActive = projection != null && projection.getStatus() == CourseStatus.ACTIVE;
        final Integer lives = signals.getLivesCurrent();
        final Integer optional = signals.getOptionalAvailable();
        final Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put(COURSE_MARKER, courseNameService.nameFor(courseId,
                projection == null ? null : projection.getOrganizationId(), courseName(projection)));
        return new MessageContext(studentId, courseId, result.state(), result.weakest(), placeholders,
                lives != null && lives == 0,
                false,
                courseActive,
                optional != null && optional > 0,
                promotionApplies(signals, params, courseId));
    }

    private static String courseName(final CourseProjection projection) {
        if (projection == null || projection.getDisplayName() == null || projection.getDisplayName().isBlank()) {
            return COURSE_NAME;
        }
        return projection.getDisplayName();
    }

    private boolean promotionApplies(final WellbeingSignals signals, final WellbeingParams params,
                                     final UUID courseId) {
        final Integer minimum = params.messageRules().promotionPercentileMin();
        if (minimum == null || !Boolean.TRUE.equals(signals.getNeverLostLife())
                || signals.getPercentile() == null || signals.getPercentile() < minimum) {
            return false;
        }
        final long students = rosterRepository.countDistinctStudentIdByCourseCohortIdAndPhase(
                courseId, RosterPhase.ACTIVE);
        return students >= PROMOTION_MIN_STUDENTS;
    }

    private String componentsJson(final CalculationResult result) {
        final List<WellbeingComponentView> views = result.components().stream()
                .map(this::view)
                .toList();
        try {
            return objectMapper.writeValueAsString(views);
        } catch (JsonProcessingException impossible) {
            throw new IllegalStateException("Could not serialize the wellbeing components", impossible);
        }
    }

    private WellbeingComponentView view(final ComponentResult component) {
        return new WellbeingComponentView(component.key().name(), component.weight(), component.note(),
                component.contribution(), component.excluded(), component.detail());
    }

    private static String weakestName(final WeakestComponent weakest) {
        return weakest == null ? null : weakest.name();
    }
}
