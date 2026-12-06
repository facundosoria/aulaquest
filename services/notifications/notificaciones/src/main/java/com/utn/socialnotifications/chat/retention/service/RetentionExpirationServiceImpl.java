package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionExpiredPayload;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionExpiringPayload;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyUnavailableException;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import java.time.Instant;
import java.time.Period;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link RetentionExpirationService} (HU 5/2 - T05, HU 5/4 - T02).
 *
 * <p>Handles scheduled batch detection of expiring and expired academic channels and AI retention messages,
 * emits corresponding Kafka events, and transitions expired channels to {@code PENDIENTE_DE_DECISION}.
 * Concurrency across replicas is managed via {@code FOR UPDATE SKIP LOCKED}.</p>
 */
@Service
@Transactional
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "checkstyle:DesignForExtension"})
public class RetentionExpirationServiceImpl implements RetentionExpirationService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionExpirationServiceImpl.class);

    /** Channel retention repository. */
    private final ChannelRetentionRepository channelRetentionRepository;

    /** Retention policy provider for the PAR-17 warning window of each organization. */
    private final RetentionPolicyProvider policyProvider;

    /** Calculator for expiration dates. */
    private final RetentionExpirationCalculator expirationCalculator;

    /** Producer for Kafka domain events. */
    private final ChatRetentionEventProducer eventProducer;

    /** Chat message repository for AI retention batches. */
    private final ChatMessageRepository chatMessageRepository;

    /** Configurable batch size. */
    private final int batchSize;

    /**
     * Backward-compatible constructor without message repository.
     *
     * @param repository channel retention repository.
     * @param provider retention policy provider.
     * @param calculator expiration calculator.
     * @param producer retention event producer.
     * @param size batch size per chunk.
     */
    public RetentionExpirationServiceImpl(
            final ChannelRetentionRepository repository,
            final RetentionPolicyProvider provider,
            final RetentionExpirationCalculator calculator,
            final ChatRetentionEventProducer producer,
            final int size) {
        this(repository, provider, calculator, producer, null, size);
    }

    /**
     * Constructs the retention expiration service with all dependencies.
     *
     * @param repository channel retention repository.
     * @param provider retention policy provider.
     * @param calculator expiration calculator.
     * @param producer retention event producer.
     * @param messageRepository chat message repository.
     * @param size batch size per chunk.
     */
    @Autowired
    public RetentionExpirationServiceImpl(
            final ChannelRetentionRepository repository,
            final RetentionPolicyProvider provider,
            final RetentionExpirationCalculator calculator,
            final ChatRetentionEventProducer producer,
            @Autowired(required = false) final ChatMessageRepository messageRepository,
            @Value("${app.chat.retention.expiration-batch-size:100}") final int size) {
        this.channelRetentionRepository = Objects.requireNonNull(repository, "repository must not be null");
        this.policyProvider = Objects.requireNonNull(provider, "provider must not be null");
        this.expirationCalculator = Objects.requireNonNull(calculator, "calculator must not be null");
        this.eventProducer = Objects.requireNonNull(producer, "producer must not be null");
        this.chatMessageRepository = messageRepository;
        this.batchSize = Math.max(1, size);
    }

    @Override
    public int processDueRetention(final Instant now) {
        final int expired = processExpirations(now);
        final int warned = processWarnings(now);
        return expired + warned;
    }

    @Override
    public int processExpirations(final Instant now) {
        int total = 0;
        List<ChannelRetention> batch;
        do {
            batch = channelRetentionRepository.claimExpired(now, batchSize);
            for (ChannelRetention retention : batch) {
                retention.markPendingDecision();
                channelRetentionRepository.save(retention);
                eventProducer.publishRetentionExpired(
                        new ChatRetentionExpiredPayload(
                                retention.getChannelId(),
                                retention.getCourseId(),
                                retention.getChannelType(),
                                retention.getRetentionStartedAt(),
                                retention.getRetentionExpiresAt(),
                                retention.getRetentionStatus(),
                                retention.getRetentionPeriod(),
                                now
                        )
                );
            }
            total += batch.size();
        } while (batch.size() == batchSize);

        if (total > 0) {
            LOGGER.info("Processed {} expired channel retentions at {}", total, now);
        }

        if (chatMessageRepository != null) {
            int aiExpiredTotal = 0;
            List<ChatMessage> aiBatch;
            do {
                aiBatch = chatMessageRepository.claimExpiredAiMessages(now, batchSize);
                aiExpiredTotal += aiBatch.size();
            } while (aiBatch.size() == batchSize);

            if (aiExpiredTotal > 0) {
                LOGGER.info("Processed {} expired AI retention messages for decision tray at {}", aiExpiredTotal, now);
            }
            total += aiExpiredTotal;
        }

        return total;
    }

    @Override
    public int processWarnings(final Instant now) {
        int total = 0;
        for (final UUID organizationId : channelRetentionRepository.findOrganizationsAwaitingWarning()) {
            total += processWarnings(organizationId, now);
        }
        if (total > 0) {
            LOGGER.info("Processed {} pre-expiration warnings at {}", total, now);
        }
        return total;
    }

    private int processWarnings(final UUID organizationId, final Instant now) {
        final Period warningWindow;
        try {
            warningWindow = policyProvider.warningWindow(organizationId);
        } catch (RetentionPolicyUnavailableException unavailable) {
            LOGGER.warn("Skipping the pre-expiration warnings of organization {}: {}", organizationId,
                    unavailable.getMessage());
            return 0;
        }
        final Instant warningWindowLimit = expirationCalculator.calculateExpiration(now, warningWindow);
        int total = 0;
        List<ChannelRetention> batch;
        do {
            batch = channelRetentionRepository.claimDueForWarning(organizationId, now, warningWindowLimit, batchSize);
            for (ChannelRetention retention : batch) {
                if (!retention.isDueForWarning(now, warningWindow)) {
                    continue;
                }
                retention.markWarningSent(now);
                channelRetentionRepository.save(retention);
                eventProducer.publishRetentionExpiring(
                        new ChatRetentionExpiringPayload(
                                retention.getChannelId(),
                                retention.getCourseId(),
                                retention.getChannelType(),
                                retention.getRetentionStartedAt(),
                                retention.getRetentionExpiresAt(),
                                retention.getRetentionStatus(),
                                retention.getRetentionPeriod(),
                                now
                        )
                );
            }
            total += batch.size();
        } while (batch.size() == batchSize);
        return total;
    }
}
