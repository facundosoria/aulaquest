package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionExpiredPayload;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionExpiringPayload;
import com.utn.socialnotifications.chat.retention.job.RetentionExpirationJob;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyUnavailableException;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.Period;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests verifying {@link RetentionExpirationServiceImpl} and {@link RetentionExpirationJob} (HU 5/2 - T05).
 *
 * <p>Covers simulated timeline moments:
 * <ul>
 *   <li>Before warning window: no events, no transitions.</li>
 *   <li>Within warning window: single pre-warning event, warning_sent marked (BR-02).</li>
 *   <li>At expiration date: transitions to PENDIENTE_DE_DECISION, single expired event (BR-01).</li>
 *   <li>Months after expiration: channel remains in PENDIENTE_DE_DECISION indefinitely untouched (BR-03).</li>
 *   <li>Concurrency: SKIP LOCKED skips already claimed channels.</li>
 * </ul>
 * </p>
 */
@DisplayName("HU 5/2 / T05 — Scheduled retention expiration and warning service suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionExpirationServiceTest {

    private static final UUID ORG_A = Organizations.ORG_A;
    private static final UUID ORG_B = Organizations.ORG_B;

    private ChannelRetentionRepository channelRetentionRepository;
    private RetentionPolicyProvider policyProvider;
    private RetentionExpirationCalculator expirationCalculator;
    private ChatRetentionEventProducer eventProducer;

    private RetentionExpirationServiceImpl service;

    @BeforeEach
    void setUp() {
        channelRetentionRepository = mock(ChannelRetentionRepository.class);
        policyProvider = mock(RetentionPolicyProvider.class);
        expirationCalculator = new RetentionExpirationCalculator();
        eventProducer = mock(ChatRetentionEventProducer.class);

        when(policyProvider.warningWindow(ORG_A)).thenReturn(Period.ofDays(90));
        when(channelRetentionRepository.findOrganizationsAwaitingWarning()).thenReturn(List.of(ORG_A));

        service = new RetentionExpirationServiceImpl(
                channelRetentionRepository,
                policyProvider,
                expirationCalculator,
                eventProducer,
                50
        );
    }

    private ChannelRetention createRetention(final Instant startedAt, final Instant expiresAt, final RetentionStatus status) {
        final ChannelRetention retention = new ChannelRetention(
                UUID.randomUUID(),
                UUID.randomUUID(),
                ChannelRetentionType.STUDENT_TEACHER,
                startedAt,
                expiresAt,
                "P5Y",
                RetentionClass.ACADEMIC
        );
        if (status == RetentionStatus.PENDIENTE_DE_DECISION) {
            retention.markPendingDecision();
        }
        return retention;
    }

    @Test
    @DisplayName("1. Before warning window: neither warning nor expiration triggered")
    void beforeWarningWindowDoesNotEmitWarningNorExpire() {
        final Instant now = Instant.parse("2026-10-15T12:00:00Z");

        when(channelRetentionRepository.claimExpired(eq(now), anyInt())).thenReturn(Collections.emptyList());
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt())).thenReturn(Collections.emptyList());

        final int processed = service.processDueRetention(now);

        assertThat(processed).isZero();
        verify(eventProducer, never()).publishRetentionExpiring(any());
        verify(eventProducer, never()).publishRetentionExpired(any());
        verify(channelRetentionRepository, never()).save(any());
    }

    @Test
    @DisplayName("2. Within warning window: emits single chat.retention.expiring event and marks warning_sent")
    void withinWarningWindowEmitsSingleExpiringEventAndMarksWarningSent() {
        final Instant now = Instant.parse("2031-08-01T12:00:00Z");
        final Instant expiresAt = Instant.parse("2031-10-15T12:00:00Z"); // ~75 days away (within 90d window)
        final ChannelRetention retention = createRetention(now.minusSeconds(86400 * 365 * 5), expiresAt, RetentionStatus.VIGENTE);

        assertThat(retention.isWarningSent()).isFalse();

        when(channelRetentionRepository.claimExpired(eq(now), anyInt())).thenReturn(Collections.emptyList());
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt()))
                .thenReturn(List.of(retention))
                .thenReturn(Collections.emptyList());

        final int processed = service.processDueRetention(now);

        assertThat(processed).isEqualTo(1);
        assertThat(retention.isWarningSent()).isTrue();
        assertThat(retention.getWarningSentAt()).isEqualTo(now);
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.VIGENTE);

        verify(channelRetentionRepository).save(retention);

        final ArgumentCaptor<ChatRetentionExpiringPayload> payloadCaptor =
                ArgumentCaptor.forClass(ChatRetentionExpiringPayload.class);
        verify(eventProducer, times(1)).publishRetentionExpiring(payloadCaptor.capture());
        final ChatRetentionExpiringPayload payload = payloadCaptor.getValue();
        assertThat(payload.channelId()).isEqualTo(retention.getChannelId());
        assertThat(payload.courseId()).isEqualTo(retention.getCourseId());
        assertThat(payload.retentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(payload.retentionExpiresAt()).isEqualTo(expiresAt);
        assertThat(payload.warningIssuedAt()).isEqualTo(now);

        // Subsequent call returns empty list because warning_sent is now true in db
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt())).thenReturn(Collections.emptyList());
        final int secondRun = service.processDueRetention(now);
        assertThat(secondRun).isZero();
        verify(eventProducer, times(1)).publishRetentionExpiring(any());
    }

    @Test
    @DisplayName("3. At expiration date: transitions to PENDIENTE_DE_DECISION and emits chat.retention.expired")
    void atExpirationDateTransitionsToPendingDecisionAndEmitsExpiredEvent() {
        final Instant now = Instant.parse("2031-10-15T12:00:00Z");
        final ChannelRetention retention = createRetention(now.minusSeconds(86400 * 365 * 5), now, RetentionStatus.VIGENTE);

        when(channelRetentionRepository.claimExpired(eq(now), anyInt()))
                .thenReturn(List.of(retention))
                .thenReturn(Collections.emptyList());
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt())).thenReturn(Collections.emptyList());

        final int processed = service.processDueRetention(now);

        assertThat(processed).isEqualTo(1);
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);

        verify(channelRetentionRepository).save(retention);

        final ArgumentCaptor<ChatRetentionExpiredPayload> payloadCaptor =
                ArgumentCaptor.forClass(ChatRetentionExpiredPayload.class);
        verify(eventProducer, times(1)).publishRetentionExpired(payloadCaptor.capture());
        final ChatRetentionExpiredPayload payload = payloadCaptor.getValue();
        assertThat(payload.channelId()).isEqualTo(retention.getChannelId());
        assertThat(payload.courseId()).isEqualTo(retention.getCourseId());
        assertThat(payload.retentionStatus()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);
        assertThat(payload.retentionExpiresAt()).isEqualTo(now);
        assertThat(payload.expiredAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("4. Months after expiration: channel in PENDIENTE_DE_DECISION remains untouched (BR-03)")
    void monthsAfterExpirationRemainsInPendingDecisionUntouched() {
        final Instant now = Instant.parse("2032-04-15T12:00:00Z"); // 6 months after expiration

        // Database queries strictly filter for retention_status = 'VIGENTE',
        // so channels in PENDIENTE_DE_DECISION are never matched
        when(channelRetentionRepository.claimExpired(eq(now), anyInt())).thenReturn(Collections.emptyList());
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt())).thenReturn(Collections.emptyList());

        final int processed = service.processDueRetention(now);

        assertThat(processed).isZero();
        verify(channelRetentionRepository, never()).save(any());
        verify(eventProducer, never()).publishRetentionExpiring(any());
        verify(eventProducer, never()).publishRetentionExpired(any());
    }

    @Test
    @DisplayName("5. Concurrency: multiple instances executing at once do not duplicate processing")
    void concurrentInstancesDoNotDuplicateProcessing() {
        final Instant now = Instant.parse("2031-10-15T12:00:00Z");
        final ChannelRetention retention = createRetention(now.minusSeconds(86400 * 365 * 5), now, RetentionStatus.VIGENTE);

        // Instance 1 claims the row
        when(channelRetentionRepository.claimExpired(eq(now), eq(50)))
                .thenReturn(List.of(retention))
                .thenReturn(Collections.emptyList());
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), eq(50))).thenReturn(Collections.emptyList());

        final int instance1Processed = service.processDueRetention(now);
        assertThat(instance1Processed).isEqualTo(1);
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);

        // Instance 2 running concurrently gets empty list (due to SKIP LOCKED or committed PENDIENTE_DE_DECISION)
        final RetentionExpirationServiceImpl serviceInstance2 = new RetentionExpirationServiceImpl(
                channelRetentionRepository,
                policyProvider,
                expirationCalculator,
                eventProducer,
                50
        );
        when(channelRetentionRepository.claimExpired(eq(now), eq(50))).thenReturn(Collections.emptyList());

        final int instance2Processed = serviceInstance2.processDueRetention(now);
        assertThat(instance2Processed).isZero();

        // Exactly one event was published across both instances
        verify(eventProducer, times(1)).publishRetentionExpired(any());
    }

    @Test
    @DisplayName("6. RetentionExpirationJob triggers scheduled sweep")
    void jobTriggersScheduledSweep() {
        final RetentionExpirationService mockService = mock(RetentionExpirationService.class);
        final RetentionExpirationJob job = new RetentionExpirationJob(mockService);

        job.run();

        verify(mockService, times(1)).processDueRetention(any(Instant.class));
    }

    @Test
    @DisplayName("6. Each organization is warned with its own PAR-17 window")
    void eachOrganizationUsesItsOwnWarningWindow() {
        final Instant now = Instant.parse("2026-10-15T12:00:00Z");
        when(channelRetentionRepository.findOrganizationsAwaitingWarning()).thenReturn(List.of(ORG_A, ORG_B));
        when(policyProvider.warningWindow(ORG_B)).thenReturn(Period.ofDays(30));
        when(channelRetentionRepository.claimExpired(eq(now), anyInt())).thenReturn(Collections.emptyList());
        when(channelRetentionRepository.claimDueForWarning(any(), eq(now), any(), anyInt()))
                .thenReturn(Collections.emptyList());

        service.processWarnings(now);

        verify(channelRetentionRepository).claimDueForWarning(eq(ORG_A), eq(now),
                eq(expirationCalculator.calculateExpiration(now, Period.ofDays(90))), anyInt());
        verify(channelRetentionRepository).claimDueForWarning(eq(ORG_B), eq(now),
                eq(expirationCalculator.calculateExpiration(now, Period.ofDays(30))), anyInt());
    }

    @Test
    @DisplayName("7. An organization without a usable PAR-17 is skipped; the others are still warned")
    void organizationWithoutWarningWindowIsSkipped() {
        final Instant now = Instant.parse("2026-10-15T12:00:00Z");
        when(channelRetentionRepository.findOrganizationsAwaitingWarning()).thenReturn(List.of(ORG_B, ORG_A));
        when(policyProvider.warningWindow(ORG_B))
                .thenThrow(new RetentionPolicyUnavailableException(ORG_B, "PAR-17", "no value"));
        when(channelRetentionRepository.claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt()))
                .thenReturn(Collections.emptyList());

        assertThat(service.processWarnings(now)).isZero();

        verify(channelRetentionRepository, never()).claimDueForWarning(eq(ORG_B), any(), any(), anyInt());
        verify(channelRetentionRepository).claimDueForWarning(eq(ORG_A), eq(now), any(), anyInt());
    }
}
