package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.engine.CalculationResult;
import com.utn.socialnotifications.bienestar.engine.WellbeingCalculator;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs one recalculation end to end: parameters, signals, engine, persistence and notification.
 *
 * <p>A pair without signals, an inactive student or a course that is not running are skipped: the
 * plan freezes archived courses and never calculates for a baja.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingCalculationService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingCalculationService.class);

    /** Configuration source. */
    private final WellbeingConfigService configService;

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Score engine. */
    private final WellbeingCalculator calculator;

    /** Input builder. */
    private final WellbeingInputFactory inputFactory;

    /** Persistence and notification of the outcome. */
    private final WellbeingOutcomeService outcomeService;

    /** Course state. */
    private final CourseProjectionRepository courseProjectionRepository;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param wellbeingConfigService configuration source.
     * @param signals signals store.
     * @param wellbeingCalculator score engine.
     * @param wellbeingInputFactory input builder.
     * @param wellbeingOutcomeService outcome persistence.
     * @param courseProjections course state.
     * @param serviceClock clock.
     */
    public WellbeingCalculationService(final WellbeingConfigService wellbeingConfigService,
                                       final WellbeingSignalsRepository signals,
                                       final WellbeingCalculator wellbeingCalculator,
                                       final WellbeingInputFactory wellbeingInputFactory,
                                       final WellbeingOutcomeService wellbeingOutcomeService,
                                       final CourseProjectionRepository courseProjections,
                                       final Clock serviceClock) {
        this.configService = Objects.requireNonNull(wellbeingConfigService,
                "wellbeingConfigService must not be null");
        this.signalsRepository = Objects.requireNonNull(signals, "signals must not be null");
        this.calculator = Objects.requireNonNull(wellbeingCalculator, "wellbeingCalculator must not be null");
        this.inputFactory = Objects.requireNonNull(wellbeingInputFactory,
                "wellbeingInputFactory must not be null");
        this.outcomeService = Objects.requireNonNull(wellbeingOutcomeService,
                "wellbeingOutcomeService must not be null");
        this.courseProjectionRepository = Objects.requireNonNull(courseProjections,
                "courseProjections must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Recalculates one student and course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return true when a result was calculated and persisted.
     */
    @Transactional
    public boolean recalculate(final UUID studentId, final UUID courseId) {
        final WellbeingSignals signals = signalsRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElse(null);
        if (signals == null || !signals.isActive()) {
            return false;
        }
        final CourseProjection projection = courseProjectionRepository.findById(courseId).orElse(null);
        if (projection != null && !projection.getStatus().isActive()) {
            LOGGER.debug("Skipping recalculation for student {} in course {}: course status is {}",
                    studentId, courseId, projection.getStatus());
            return false;
        }
        final WellbeingParams params = configService.currentParams();
        final WellbeingState previousState = outcomeService.currentState(studentId, courseId);
        final CalculationResult result = calculator.calculate(params, inputFactory.build(params, signals),
                previousState);
        if (!result.hasData()) {
            LOGGER.debug("No component available for student {} in course {}", studentId, courseId);
            return false;
        }
        outcomeService.applyOutcome(studentId, courseId, result, signals, params, previousState,
                clock.instant());
        return true;
    }
}
