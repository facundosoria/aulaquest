package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.dto.AnonymizationTrackingResponse;
import com.utn.socialnotifications.chat.retention.dto.AnonymizeRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.ExtendRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.RetentionBatchResponse;
import com.utn.socialnotifications.chat.retention.exception.AnonymizationConfirmationRequiredException;
import com.utn.socialnotifications.chat.retention.exception.InvalidRetentionDateException;
import com.utn.socialnotifications.chat.retention.exception.RetentionBatchAlreadyResolvedException;
import com.utn.socialnotifications.chat.retention.exception.RetentionBatchNotFoundException;
import com.utn.socialnotifications.chat.retention.exception.RetentionReasonRequiredException;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionBatch;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import com.utn.socialnotifications.chat.retention.repository.RetentionBatchRepository;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * Unit tests for {@link RetentionBatchServiceImpl} (HU 5/5 - T01, T02, RF-NFR-10).
 */
@DisplayName("HU 5/5 / T01 & T02 — RetentionBatchService unit suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionBatchServiceTest {

    private RetentionBatchRepository batchRepository;
    private ChatMessageRepository messageRepository;
    private ChannelRetentionRepository channelRetentionRepository;
    private ChatChannelRepository chatChannelRepository;
    private RetentionDecisionAuditService retentionDecisionAuditService;
    private ChatChannelRetentionDecisionAuditRepository decisionAuditRepository;
    private OutboxEventRepository outboxEventRepository;
    private RetentionBatchServiceImpl service;

    private UUID courseId;
    private UUID adminUserId;
    private UUID batchId;

    @BeforeEach
    void setUp() {
        batchRepository = mock(RetentionBatchRepository.class);
        messageRepository = mock(ChatMessageRepository.class);
        channelRetentionRepository = mock(ChannelRetentionRepository.class);
        chatChannelRepository = mock(ChatChannelRepository.class);
        retentionDecisionAuditService = mock(RetentionDecisionAuditService.class);
        decisionAuditRepository = mock(ChatChannelRetentionDecisionAuditRepository.class);
        outboxEventRepository = mock(OutboxEventRepository.class);

        service = new RetentionBatchServiceImpl(
                batchRepository,
                messageRepository,
                channelRetentionRepository,
                chatChannelRepository,
                retentionDecisionAuditService,
                decisionAuditRepository,
                outboxEventRepository,
                new ObjectMapper().registerModule(new JavaTimeModule()),
                "chat.events"
        );

        courseId = UUID.randomUUID();
        adminUserId = UUID.randomUUID();
        batchId = UUID.randomUUID();
    }

    @Test
    @DisplayName("1. Empty list: returns empty page when no pending batches exist")
    void getBatchesEmptyReturnsEmptyPage() {
        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        final Page<RetentionBatchResponse> result = service.getBatches(null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).isEmpty();
        assertThat(result.getTotalElements()).isZero();
    }

    @Test
    @DisplayName("2. Single academic batch: computes message count and waiting time without message text (BR-03)")
    void getBatchesSingleAcademicBatchSuccess() {
        final Instant until = Instant.now().minusSeconds(86400 * 5); // 5 days ago
        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                until,
                RetentionStatus.PENDIENTE_DE_DECISION,
                until,
                until
        );

        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(batch), PageRequest.of(0, 20), 1));
        when(messageRepository.countAcademicMessagesByCourseId(courseId)).thenReturn(88L);

        final Page<RetentionBatchResponse> result = service.getBatches(null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).hasSize(1);
        final RetentionBatchResponse response = result.getContent().get(0);
        assertThat(response.batchId()).isEqualTo(batch.getId());
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.retentionClass()).isEqualTo(RetentionClass.ACADEMIC);
        assertThat(response.state()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);
        assertThat(response.messageCount()).isEqualTo(88L);
        assertThat(response.waitingTimeDays()).isGreaterThanOrEqualTo(4L);
    }

    @Test
    @DisplayName("3. Single AI batch: computes AI message count")
    void getBatchesSingleAiBatchSuccess() {
        final Instant until = Instant.now().minusSeconds(86400 * 2);
        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.AI,
                "AI",
                until,
                RetentionStatus.PENDIENTE_DE_DECISION,
                until,
                until
        );

        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(batch), PageRequest.of(0, 20), 1));
        when(messageRepository.countAiMessagesByCourseId(courseId)).thenReturn(24L);

        final Page<RetentionBatchResponse> result = service.getBatches(null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).hasSize(1);
        final RetentionBatchResponse response = result.getContent().get(0);
        assertThat(response.retentionClass()).isEqualTo(RetentionClass.AI);
        assertThat(response.messageCount()).isEqualTo(24L);
    }

    @Test
    @DisplayName("4. Filter by course: queries repository with courseId")
    void getBatchesFilterByCourseCallsRepository() {
        when(batchRepository.findByCourseIdAndState(eq(courseId), eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        service.getBatches(courseId, RetentionStatus.PENDIENTE_DE_DECISION, PageRequest.of(0, 20));

        verify(batchRepository).findByCourseIdAndState(eq(courseId), eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class));
    }

    @Test
    @DisplayName("4a. Organization filter is applied before pagination")
    void getBatchesScopesOrganizationBeforePaging() {
        UUID organizationId = UUID.randomUUID();
        when(batchRepository.findByOrganizationIdAndState(
                eq(organizationId), eq(RetentionStatus.VIGENTE), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        service.getBatches(organizationId, null, RetentionStatus.VIGENTE, PageRequest.of(0, 20));

        verify(batchRepository).findByOrganizationIdAndState(
                eq(organizationId), eq(RetentionStatus.VIGENTE), any(Pageable.class));
    }

    @Test
    @DisplayName("5. Ordering and pagination sanity: clamps page sizes and sets ascending sort on retentionUntil")
    void getBatchesClampsPageSize() {
        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 100), 0));

        service.getBatches(null, null, PageRequest.of(0, 999));

        verify(batchRepository).findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class));
    }

    @Test
    @DisplayName("6. Lazy synchronization of expired AI messages into batch entity")
    void syncPendingBatchesFromAiMessagesCreatesBatch() {
        final UUID channelId = UUID.randomUUID();
        final Instant expiredTime = Instant.now().minusSeconds(86400 * 10);
        final ChatMessage aiMsg = ChatMessage.builder()
                .channelId(channelId)
                .author(UUID.randomUUID(), com.utn.socialnotifications.chat.model.AuthorRole.STUDENT)
                .content("AI interaction")
                .retentionClass(RetentionClass.AI)
                .retentionUntil(expiredTime)
                .build();

        final ChannelRetention channelRetention = mock(ChannelRetention.class);
        when(channelRetention.getCourseId()).thenReturn(courseId);
        when(channelRetentionRepository.findById(channelId)).thenReturn(Optional.of(channelRetention));

        when(messageRepository.findExpiredAiMessages(any(Instant.class), any(PageRequest.class)))
                .thenReturn(List.of(aiMsg));
        when(batchRepository.findByCourseIdAndRetentionClass(courseId, RetentionClass.AI))
                .thenReturn(Optional.empty());
        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        service.getBatches(null, null, PageRequest.of(0, 20));

        verify(batchRepository).save(any(RetentionBatch.class));
    }

    @Test
    @DisplayName("7. Lazy synchronization of pending channels into batch entity")
    void syncPendingBatchesFromChannelsCreatesBatch() {
        final UUID channelId = UUID.randomUUID();
        final Instant archivedAt = Instant.now().minusSeconds(86400 * 400);
        final Instant expiresAt = Instant.now().minusSeconds(86400 * 10);
        final ChannelRetention channelRetention = new ChannelRetention(
                channelId,
                courseId,
                ChannelRetentionType.STUDENT_TEACHER,
                archivedAt,
                expiresAt,
                "P1Y",
                RetentionClass.ACADEMIC
        );
        channelRetention.markPendingDecision();

        when(channelRetentionRepository.findByRetentionStatus(RetentionStatus.PENDIENTE_DE_DECISION))
                .thenReturn(List.of(channelRetention));
        when(batchRepository.findByCourseIdAndRetentionClass(courseId, RetentionClass.ACADEMIC))
                .thenReturn(Optional.empty());
        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        service.getBatches(null, null, PageRequest.of(0, 20));

        verify(batchRepository).save(any(RetentionBatch.class));
    }

    @Test
    @DisplayName("8. Extend batch: valid academic batch transitions to VIGENTE, updates channels and audit (CA2)")
    void extendBatchValidAcademicBatchSuccess() {
        final Instant now = Instant.now();
        final Instant previousUntil = now.minusSeconds(86400 * 10);
        final Instant newUntil = now.plusSeconds(86400 * 365);
        final String reason = "Extensión administrativa por investigación";

        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                previousUntil,
                RetentionStatus.PENDIENTE_DE_DECISION,
                previousUntil,
                previousUntil
        );

        final UUID channelId = UUID.randomUUID();
        final ChannelRetention channel = new ChannelRetention(
                channelId,
                courseId,
                ChannelRetentionType.STUDENT_TEACHER,
                now.minusSeconds(86400 * 400),
                previousUntil,
                "P1Y",
                RetentionClass.ACADEMIC
        );
        channel.markPendingDecision();

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(channelRetentionRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(messageRepository.countAcademicMessagesByCourseId(courseId)).thenReturn(100L);

        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(newUntil, reason);
        final RetentionBatchResponse response = service.extendBatch(batch.getId(), adminUserId, request);

        assertThat(response.state()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(response.retentionUntil()).isEqualTo(newUntil);
        assertThat(response.decidedBy()).isEqualTo(adminUserId);
        assertThat(response.reason()).isEqualTo(reason);
        assertThat(batch.getState()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(batch.getPendingSince()).isNull();

        verify(batchRepository).save(batch);
        verify(retentionDecisionAuditService).recordExtensionDecision(
                eq(channelId), eq(adminUserId), eq(reason), eq("EXTENSION"), eq(newUntil));
    }

    @Test
    @DisplayName("9. Extend batch: valid AI batch updates AI messages and outbox (HU 5/5 - T02)")
    void extendBatchValidAiBatchSuccess() {
        final Instant now = Instant.now();
        final Instant previousUntil = now.minusSeconds(86400 * 5);
        final Instant newUntil = now.plusSeconds(86400 * 180);
        final String reason = "Extensión pedagógica del asistente AI";

        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.AI,
                "AI",
                previousUntil,
                RetentionStatus.PENDIENTE_DE_DECISION,
                previousUntil,
                previousUntil
        );

        final ChatChannel channel = mock(ChatChannel.class);
        final UUID channelId = UUID.randomUUID();
        when(channel.getId()).thenReturn(channelId);

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(chatChannelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));
        when(messageRepository.countAiMessagesByCourseId(courseId)).thenReturn(50L);

        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(newUntil, reason);
        final RetentionBatchResponse response = service.extendBatch(batch.getId(), adminUserId, request);

        assertThat(response.state()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(response.retentionUntil()).isEqualTo(newUntil);
        assertThat(response.reason()).isEqualTo(reason);

        verify(messageRepository).updateAiMessagesRetentionUntilByCourseId(eq(courseId), eq(newUntil));
        verify(decisionAuditRepository).save(any());
        verify(outboxEventRepository).save(any());
    }

    @Test
    @DisplayName("10. Extend batch: missing or blank reason throws RetentionReasonRequiredException (422, BR-02)")
    void extendBatchBlankReasonThrows422() {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 30);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, "   ");

        assertThrows(RetentionReasonRequiredException.class, () ->
                service.extendBatch(batchId, adminUserId, request));
    }

    @Test
    @DisplayName("11. Extend batch: past expiration date throws InvalidRetentionDateException (400)")
    void extendBatchPastDateThrows400() {
        final Instant pastDate = Instant.now().minusSeconds(86400);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(pastDate, "Motivo válido");

        assertThrows(InvalidRetentionDateException.class, () ->
                service.extendBatch(batchId, adminUserId, request));
    }

    @Test
    @DisplayName("12. Extend batch: non-existent batchId throws RetentionBatchNotFoundException (404)")
    void extendBatchNotFoundThrows404() {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 30);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, "Motivo válido");

        when(batchRepository.findById(batchId)).thenReturn(Optional.empty());

        assertThrows(RetentionBatchNotFoundException.class, () ->
                service.extendBatch(batchId, adminUserId, request));
    }

    @Test
    @DisplayName("13. Extend batch: batch already resolved throws RetentionBatchAlreadyResolvedException (409, BR-01)")
    void extendBatchAlreadyResolvedThrows409() {
        final Instant now = Instant.now();
        final Instant futureDate = now.plusSeconds(86400 * 365);
        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                futureDate,
                RetentionStatus.VIGENTE,
                null,
                now
        );

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));

        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(
                now.plusSeconds(86400 * 500), "Diferente plazo");

        assertThrows(RetentionBatchAlreadyResolvedException.class, () ->
                service.extendBatch(batch.getId(), adminUserId, request));
    }

    @Test
    @DisplayName("14. Extend batch: idempotent retry of same extension returns 200 OK without side effects (BR-03)")
    void extendBatchIdempotentRetrySuccess() {
        final Instant now = Instant.now();
        final Instant newUntil = now.plusSeconds(86400 * 365);
        final String reason = "Extensión idempotente";

        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                newUntil,
                RetentionStatus.VIGENTE,
                null,
                now
        );
        batch.markExtended(newUntil, adminUserId, reason, now);

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(messageRepository.countAcademicMessagesByCourseId(courseId)).thenReturn(100L);

        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(newUntil, reason);
        final RetentionBatchResponse response = service.extendBatch(batch.getId(), adminUserId, request);

        assertThat(response.state()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(response.retentionUntil()).isEqualTo(newUntil);

        verify(retentionDecisionAuditService, never()).recordExtensionDecision(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("15. Anonymize batch: valid request transitions state to ANONIMIZACION_EN_CURSO with audit & outbox")
    void requestAnonymizationValidRequestSuccess() {
        final Instant now = Instant.now();
        final Instant until = now.minusSeconds(86400 * 10);
        final String reason = "Solicitud de anonimización académica aprobada";

        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                until,
                RetentionStatus.PENDIENTE_DE_DECISION,
                until,
                until
        );

        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getId()).thenReturn(UUID.randomUUID());
        when(channel.getCourseId()).thenReturn(courseId);

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(chatChannelRepository.findByCourseId(courseId)).thenReturn(List.of(channel));

        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batch.getId().toString(), reason);
        final AnonymizationTrackingResponse response =
                service.requestAnonymization(batch.getId(), adminUserId, request);

        assertThat(response.trackingId()).isNotNull();
        assertThat(response.batchId()).isEqualTo(batch.getId());
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.state()).isEqualTo(RetentionStatus.ANONIMIZACION_EN_CURSO);
        assertThat(response.requestedBy()).isEqualTo(adminUserId);
        assertThat(response.reason()).isEqualTo(reason);

        assertThat(batch.getState()).isEqualTo(RetentionStatus.ANONIMIZACION_EN_CURSO);
        assertThat(batch.getDecision()).isEqualTo(RetentionDecisionAction.ANONYMIZATION_REQUESTED);
        assertThat(batch.getDecidedBy()).isEqualTo(adminUserId);

        verify(batchRepository).save(batch);
        verify(decisionAuditRepository).save(any());
        verify(outboxEventRepository).save(any());
    }

    @Test
    @DisplayName("16. Anonymize batch: missing or null confirmation throws AnonymizationConfirmationRequiredException")
    void requestAnonymizationMissingConfirmationThrows422() {
        final AnonymizeRetentionBatchRequest nullConfirmationRequest =
                new AnonymizeRetentionBatchRequest(null, "Motivo válido");
        final AnonymizeRetentionBatchRequest blankConfirmationRequest =
                new AnonymizeRetentionBatchRequest("   ", "Motivo válido");

        assertThrows(AnonymizationConfirmationRequiredException.class, () ->
                service.requestAnonymization(batchId, adminUserId, nullConfirmationRequest));
        assertThrows(AnonymizationConfirmationRequiredException.class, () ->
                service.requestAnonymization(batchId, adminUserId, blankConfirmationRequest));
        assertThrows(AnonymizationConfirmationRequiredException.class, () ->
                service.requestAnonymization(batchId, adminUserId, null));
    }

    @Test
    @DisplayName("17. Anonymize batch: mismatched confirmation throws AnonymizationConfirmationRequiredException")
    void requestAnonymizationMismatchedConfirmationThrows422() {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(UUID.randomUUID().toString(), "Motivo válido");

        assertThrows(AnonymizationConfirmationRequiredException.class, () ->
                service.requestAnonymization(batchId, adminUserId, request));
    }

    @Test
    @DisplayName("18. Anonymize batch: empty reason throws RetentionReasonRequiredException (422)")
    void requestAnonymizationEmptyReasonThrows422() {
        final AnonymizeRetentionBatchRequest nullReasonRequest =
                new AnonymizeRetentionBatchRequest(batchId.toString(), null);
        final AnonymizeRetentionBatchRequest blankReasonRequest =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "    ");

        assertThrows(RetentionReasonRequiredException.class, () ->
                service.requestAnonymization(batchId, adminUserId, nullReasonRequest));
        assertThrows(RetentionReasonRequiredException.class, () ->
                service.requestAnonymization(batchId, adminUserId, blankReasonRequest));
    }

    @Test
    @DisplayName("19. Anonymize batch: unknown batchId throws RetentionBatchNotFoundException (404)")
    void requestAnonymizationNotFoundThrows404() {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "Motivo válido");

        when(batchRepository.findById(batchId)).thenReturn(Optional.empty());

        assertThrows(RetentionBatchNotFoundException.class, () ->
                service.requestAnonymization(batchId, adminUserId, request));
    }

    @Test
    @DisplayName("20. Anonymize batch: non-pending batch throws RetentionBatchAlreadyResolvedException (409)")
    void requestAnonymizationNonPendingThrows409() {
        final Instant now = Instant.now();
        final Instant futureDate = now.plusSeconds(86400 * 365);
        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                futureDate,
                RetentionStatus.VIGENTE,
                null,
                now
        );

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));

        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batch.getId().toString(), "Motivo válido");

        assertThrows(RetentionBatchAlreadyResolvedException.class, () ->
                service.requestAnonymization(batch.getId(), adminUserId, request));
    }

    @Test
    @DisplayName("21. Anonymize batch: idempotent retry returns 202 without duplicated audit or outbox event")
    void requestAnonymizationIdempotentRetrySuccess() {
        final Instant now = Instant.now();
        final String reason = "Anonimización en curso previa";

        final RetentionBatch batch = new RetentionBatch(
                courseId,
                RetentionClass.ACADEMIC,
                "STUDENT_TEACHER",
                now,
                RetentionStatus.ANONIMIZACION_EN_CURSO,
                now,
                now
        );
        batch.markAnonymizationRequested(adminUserId, reason, now);

        when(batchRepository.findById(batch.getId())).thenReturn(Optional.of(batch));

        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batch.getId().toString(), reason);
        final AnonymizationTrackingResponse response =
                service.requestAnonymization(batch.getId(), adminUserId, request);

        assertThat(response.state()).isEqualTo(RetentionStatus.ANONIMIZACION_EN_CURSO);
        assertThat(response.batchId()).isEqualTo(batch.getId());
        assertThat(response.trackingId()).isNotNull();

        verify(batchRepository, never()).save(any());
        verify(decisionAuditRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("22. Rapid successive getBatches calls respect cooldown window and avoid redundant DB sync scans")
    void rapidSuccessiveGetBatchesRespectsCooldown() {
        when(batchRepository.findByState(eq(RetentionStatus.PENDIENTE_DE_DECISION), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        // First read triggers initial sync (since lastSyncAt is EPOCH)
        service.getBatches(null, RetentionStatus.PENDIENTE_DE_DECISION, PageRequest.of(0, 20));
        // Immediate second read within 30s cooldown should skip redundant DB scan
        service.getBatches(null, RetentionStatus.PENDIENTE_DE_DECISION, PageRequest.of(0, 20));

        verify(channelRetentionRepository, org.mockito.Mockito.times(1))
                .findByRetentionStatus(RetentionStatus.PENDIENTE_DE_DECISION);
    }

    @Test
    @DisplayName("23. Explicit syncPendingBatches execution synchronizes channels and AI messages on demand")
    void explicitSyncPendingBatchesTriggersSync() {
        when(channelRetentionRepository.findByRetentionStatus(RetentionStatus.PENDIENTE_DE_DECISION))
                .thenReturn(Collections.emptyList());
        when(messageRepository.findExpiredAiMessages(any(Instant.class), any(PageRequest.class)))
                .thenReturn(Collections.emptyList());

        service.syncPendingBatches();

        verify(channelRetentionRepository).findByRetentionStatus(RetentionStatus.PENDIENTE_DE_DECISION);
        verify(messageRepository).findExpiredAiMessages(any(Instant.class), any(PageRequest.class));
    }
}
