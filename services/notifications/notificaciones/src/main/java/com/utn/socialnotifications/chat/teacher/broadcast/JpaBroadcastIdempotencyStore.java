package com.utn.socialnotifications.chat.teacher.broadcast;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Broadcast idempotency store backed by the database: scoped by teacher, shared across replicas
 * and surviving a restart, with a 24-hour expiry.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class JpaBroadcastIdempotencyStore implements BroadcastIdempotencyStore {

    /** How long a stored batch can be replayed. */
    static final Duration TTL = Duration.ofHours(24);

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(JpaBroadcastIdempotencyStore.class);

    /** Persistence. */
    private final TeacherBroadcastBatchRepository repository;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the store.
     *
     * @param batchRepository persistence.
     * @param mapper JSON mapper.
     * @param serviceClock clock.
     */
    public JpaBroadcastIdempotencyStore(final TeacherBroadcastBatchRepository batchRepository,
                                        final ObjectMapper mapper,
                                        final Clock serviceClock) {
        this.repository = batchRepository;
        this.objectMapper = mapper;
        this.clock = serviceClock;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BroadcastBatchResponse> find(final UUID teacherId, final String batchId) {
        Instant now = clock.instant();
        return repository.findByTeacherIdAndBatchId(teacherId, batchId)
                .filter(row -> row.isValidAt(now))
                .flatMap(this::read);
    }

    @Override
    public final void save(final UUID teacherId, final String batchId, final BroadcastBatchResponse response) {
        Instant now = clock.instant();
        final String json;
        try {
            json = objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException ex) {
            LOGGER.warn("Could not persist broadcast batch {} for teacher {}", batchId, teacherId, ex);
            return;
        }
        final Optional<TeacherBroadcastBatch> existing = repository.findByTeacherIdAndBatchId(teacherId, batchId);
        if (existing.filter(row -> row.isValidAt(now)).isPresent()) {
            return;
        }
        existing.ifPresent(row -> {
            repository.delete(row);
            repository.flush();
        });
        try {
            repository.saveAndFlush(new TeacherBroadcastBatch(
                    UUID.randomUUID(), teacherId, batchId, json, now, now.plus(TTL)));
        } catch (DataIntegrityViolationException ex) {
            LOGGER.debug("Broadcast batch {} already stored for teacher {}", batchId, teacherId);
        }
    }

    private Optional<BroadcastBatchResponse> read(final TeacherBroadcastBatch row) {
        try {
            return Optional.of(objectMapper.readValue(row.getResponseJson(), BroadcastBatchResponse.class));
        } catch (JsonProcessingException ex) {
            LOGGER.warn("Could not read stored broadcast batch", ex);
            return Optional.empty();
        }
    }
}
