package com.utn.socialnotifications.chat.retention.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.retention.dto.RetentionDecisionResponse;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Unit tests for {@link RetentionDecisionServiceImpl} (HU 5/5 - T04, BR-01, BR-02).
 */
@DisplayName("HU 5/5 / T04 — RetentionDecisionService unit suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionDecisionServiceTest {

    private ChatChannelRetentionDecisionAuditRepository auditRepository;
    private RetentionDecisionServiceImpl service;

    private UUID courseId;
    private UUID adminUserId;
    private UUID channelId;
    private UUID batchId;
    private UUID decisionId;

    @BeforeEach
    void setUp() {
        auditRepository = mock(ChatChannelRetentionDecisionAuditRepository.class);
        service = new RetentionDecisionServiceImpl(auditRepository);

        courseId = UUID.randomUUID();
        adminUserId = UUID.randomUUID();
        channelId = UUID.randomUUID();
        batchId = UUID.randomUUID();
        decisionId = UUID.randomUUID();
    }

    @Test
    @DisplayName("1. Empty list: returns empty page when no decisions match filters")
    void getDecisionsEmptyReturnsEmptyPage() {
        when(auditRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        final Page<RetentionDecisionResponse> result =
                service.getDecisions(null, null, null, null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).isEmpty();
        assertThat(result.getTotalElements()).isZero();
        verify(auditRepository).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    @DisplayName("2. Single decision: maps all audit fields and extracts batchId from resource (BR-02)")
    void getDecisionsSingleDecisionSuccess() {
        final Instant now = Instant.now();
        final Instant newUntil = now.plusSeconds(86400 * 365);
        final String reason = "Extensión aprobada en consejo académico";

        final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                decisionId,
                channelId,
                courseId,
                RetentionDecisionAction.EXTENDED,
                adminUserId,
                now,
                "chat_batch:" + batchId,
                reason,
                RetentionStatus.PENDIENTE_DE_DECISION,
                RetentionStatus.VIGENTE,
                newUntil,
                "EXTENSION"
        );

        when(auditRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(audit), PageRequest.of(0, 20), 1));

        final Page<RetentionDecisionResponse> result =
                service.getDecisions(courseId, adminUserId, RetentionDecisionAction.EXTENDED, null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).hasSize(1);
        final RetentionDecisionResponse response = result.getContent().get(0);
        assertThat(response.decisionId()).isEqualTo(decisionId);
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.channelId()).isEqualTo(channelId);
        assertThat(response.batchId()).isEqualTo(batchId);
        assertThat(response.action()).isEqualTo(RetentionDecisionAction.EXTENDED);
        assertThat(response.author()).isEqualTo(adminUserId);
        assertThat(response.reason()).isEqualTo(reason);
        assertThat(response.statusBefore()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);
        assertThat(response.statusAfter()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(response.newRetentionUntil()).isEqualTo(newUntil);
    }

    @Test
    @DisplayName("3. Anonymization decision: maps decision from T03 correctly")
    void getDecisionsAnonymizationDecisionSuccess() {
        final Instant now = Instant.now();
        final String reason = "Fin definitivo del ciclo lectivo";

        final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                decisionId,
                channelId,
                courseId,
                RetentionDecisionAction.ANONYMIZATION_REQUESTED,
                adminUserId,
                now,
                "chat_batch:" + batchId,
                reason,
                RetentionStatus.PENDIENTE_DE_DECISION,
                RetentionStatus.ANONIMIZACION_EN_CURSO,
                null,
                "ANONYMIZATION_REQUESTED"
        );

        when(auditRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(audit), PageRequest.of(0, 20), 1));

        final Page<RetentionDecisionResponse> result =
                service.getDecisions(null, null, null, null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).hasSize(1);
        final RetentionDecisionResponse response = result.getContent().get(0);
        assertThat(response.action()).isEqualTo(RetentionDecisionAction.ANONYMIZATION_REQUESTED);
        assertThat(response.statusBefore()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);
        assertThat(response.statusAfter()).isEqualTo(RetentionStatus.ANONIMIZACION_EN_CURSO);
        assertThat(response.batchId()).isEqualTo(batchId);
    }

    @Test
    @DisplayName("4. Response parsing: handles non-batch affectedResource without error")
    void getDecisionsHandlesNonBatchResource() {
        final Instant now = Instant.now();
        final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                decisionId,
                channelId,
                courseId,
                RetentionDecisionAction.EXTENDED,
                adminUserId,
                now,
                "channel:" + channelId,
                "Extensión de canal individual",
                RetentionStatus.PENDIENTE_DE_DECISION,
                RetentionStatus.VIGENTE,
                now.plusSeconds(86400 * 30),
                "EXTENSION"
        );

        final RetentionDecisionResponse response = RetentionDecisionResponse.of(audit);
        assertThat(response.batchId()).isNull();
        assertThat(response.action()).isEqualTo(RetentionDecisionAction.EXTENDED);
    }
}
