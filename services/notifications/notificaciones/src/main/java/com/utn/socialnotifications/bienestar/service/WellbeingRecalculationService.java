package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.model.WellbeingRecalculation;
import com.utn.socialnotifications.bienestar.repository.WellbeingRecalculationRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deferred recalculation queue: consecutive events for the same student and course collapse into a
 * single due row.
 *
 * <p>Claiming locks the due rows with a write lock and deletes them in the same transaction, so two
 * replicas never pick the same pair. A pair whose recalculation fails is re-enqueued with a delay
 * instead of spinning.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingRecalculationService {

    /** Delay used to retry a pair whose recalculation failed. */
    private static final long RETRY_DELAY_SECONDS = 60L;

    /** Pending rows. */
    private final WellbeingRecalculationRepository repository;

    /** Configuration source for the debounce. */
    private final WellbeingConfigService configService;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param recalculationRepository pending rows.
     * @param wellbeingConfigService configuration source.
     * @param serviceClock clock.
     */
    public WellbeingRecalculationService(final WellbeingRecalculationRepository recalculationRepository,
                                         final WellbeingConfigService wellbeingConfigService,
                                         final Clock serviceClock) {
        this.repository = Objects.requireNonNull(recalculationRepository,
                "recalculationRepository must not be null");
        this.configService = Objects.requireNonNull(wellbeingConfigService,
                "wellbeingConfigService must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Requests a recalculation, grouping it with any signal of the next seconds.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     */
    @Transactional
    public void enqueue(final UUID studentId, final UUID courseId) {
        final Instant now = clock.instant();
        final long debounceSeconds = configService.currentParams().messageRules().recalcDebounceSeconds();
        final Instant dueAt = now.plusSeconds(debounceSeconds);
        repository.findByStudentIdAndCourseId(studentId, courseId).ifPresentOrElse(
                pending -> {
                    pending.reschedule(dueAt);
                    repository.save(pending);
                },
                () -> repository.save(new WellbeingRecalculation(studentId, courseId, dueAt, now)));
    }

    /**
     * Takes the due pairs, deleting them from the queue.
     *
     * @param batchSize maximum rows to take.
     * @return pairs ready to be recalculated.
     */
    @Transactional
    public List<WellbeingRecalculation> claimDue(final int batchSize) {
        final List<WellbeingRecalculation> due = repository.findByDueAtLessThanEqualOrderByDueAtAsc(
                clock.instant(), PageRequest.of(0, batchSize));
        if (!due.isEmpty()) {
            repository.deleteAll(due);
        }
        return due;
    }

    /**
     * Puts a pair back in the queue after a failed recalculation.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     */
    @Transactional
    public void retryLater(final UUID studentId, final UUID courseId) {
        final Instant now = clock.instant();
        final Instant retryAt = now.plusSeconds(RETRY_DELAY_SECONDS);
        repository.findByStudentIdAndCourseId(studentId, courseId).ifPresentOrElse(
                pending -> {
                    pending.reschedule(retryAt);
                    repository.save(pending);
                },
                () -> repository.save(new WellbeingRecalculation(studentId, courseId, retryAt, now)));
    }
}
