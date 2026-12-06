package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTarget;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class ContentModerationServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID TARGET_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID REPORT_ID = UUID.randomUUID();
    private static final UUID REPORTER_ID = UUID.randomUUID();
    private static final UUID MODERATOR_ID = UUID.randomUUID();
    private static final GatewayPrincipal MODERATOR =
            GatewayPrincipal.person(MODERATOR_ID, Set.of("STUDENT"));
    private static final String REASON = "Contenido ofensivo";
    private static final ModerationAuthorization AUTH =
            new ModerationAuthorization(COHORT_ID, CommunityRole.STUDENT_MODERATOR);

    private ContentHiddenStateService contentHiddenStateService;
    private PostFeatureStateService postFeatureStateService;
    private PostStatusStateService postStatusStateService;
    private ModerationAuditService moderationAuditService;
    private ReportModerationService reportModerationService;
    private PostDuplicateStateService postDuplicateStateService;
    private CommunityEventPublisher eventPublisher;
    private ModerationActionApplier applier;
    private ContentModerationService service;

    @BeforeEach
    void setUp() {
        contentHiddenStateService = mock(ContentHiddenStateService.class);
        postFeatureStateService = mock(PostFeatureStateService.class);
        postStatusStateService = mock(PostStatusStateService.class);
        moderationAuditService = mock(ModerationAuditService.class);
        reportModerationService = mock(ReportModerationService.class);
        postDuplicateStateService = mock(PostDuplicateStateService.class);
        eventPublisher = mock(CommunityEventPublisher.class);

        applier = new ModerationActionApplier(
                contentHiddenStateService, postDuplicateStateService, postFeatureStateService,
                postStatusStateService, moderationAuditService, reportModerationService, eventPublisher);
        service = new ContentModerationService(
                contentHiddenStateService, postDuplicateStateService, postFeatureStateService,
                postStatusStateService, applier, mock(ReportTargetCohorts.class),
                mock(ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService.class));
        when(contentHiddenStateService.authorize(any(), any(), any())).thenReturn(AUTH);
        when(postDuplicateStateService.authorize(any(), any())).thenReturn(AUTH);
        when(postFeatureStateService.authorize(any(), any())).thenReturn(AUTH);
        when(postStatusStateService.authorize(any(), any(), any())).thenReturn(AUTH);
    }

    private ContentStateChange change(final boolean hidden) {
        return new ContentStateChange(ReportTargetType.ANSWER, TARGET_ID, COHORT_ID, AUTHOR_ID,
                CommunityRole.STUDENT_MODERATOR, hidden,
                Map.of("is_hidden", !hidden), Map.of("is_hidden", hidden), "T");
    }

    @Test
    @DisplayName("HIDE audita, cierra el reporte vinculado y publica el evento")
    void hideAuditsResolvesReportAndPublishesEvent() {
        when(contentHiddenStateService.apply(ReportTargetType.ANSWER, TARGET_ID, ModerationAction.HIDE, AUTH))
                .thenReturn(change(true));
        when(reportModerationService.resolveFromModeration(
                REPORT_ID, ReportTargetType.ANSWER, TARGET_ID, AUTH, REASON,
                ReportStatus.RESOLVED, MODERATOR))
                .thenReturn("RESOLVED");

        ModerationActionResponse response = service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, REPORT_ID, null), MODERATOR);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.cohortId()).isEqualTo(COHORT_ID);
        assertThat(entry.action()).isEqualTo(ModerationAuditLogEntity.ACTION_HIDE_CONTENT);
        assertThat(entry.targetType()).isEqualTo("ANSWER");
        assertThat(entry.targetId()).isEqualTo(TARGET_ID);
        assertThat(entry.reason()).isEqualTo(REASON);
        assertThat(entry.role()).isEqualTo(CommunityRole.STUDENT_MODERATOR);

        verify(reportModerationService).resolveFromModeration(
                REPORT_ID, ReportTargetType.ANSWER, TARGET_ID, AUTH, REASON,
                ReportStatus.RESOLVED, MODERATOR);
        verify(eventPublisher).contentModerated(
                new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.ANSWER, TARGET_ID, AUTHOR_ID, "T"),
                ModerationAction.HIDE.name(),
                REASON);

        assertThat(response.targetType()).isEqualTo("ANSWER");
        assertThat(response.targetId()).isEqualTo(TARGET_ID);
        assertThat(response.action()).isEqualTo("HIDE");
        assertThat(response.hidden()).isTrue();
        assertThat(response.reportId()).isEqualTo(REPORT_ID);
        assertThat(response.reportStatus()).isEqualTo("RESOLVED");
    }

    @Test
    @DisplayName("RESTORE audita y avisa al autor sin cerrar reportes ajenos")
    void restoreAuditsOnly() {
        when(contentHiddenStateService.apply(ReportTargetType.COMMENT, TARGET_ID, ModerationAction.RESTORE, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.COMMENT, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.PROFESSOR, false, Map.of("is_hidden", true), Map.of("is_hidden", false), null));

        ModerationActionResponse response = service.moderate(ReportTargetType.COMMENT, TARGET_ID,
                new ModerationActionRequest(ModerationAction.RESTORE, REASON, null, null), MODERATOR);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        assertThat(captor.getValue().action()).isEqualTo(ModerationAuditLogEntity.ACTION_RESTORE_CONTENT);
        assertThat(captor.getValue().role()).isEqualTo(CommunityRole.PROFESSOR);

        verifyNoInteractions(reportModerationService);
        verify(eventPublisher).contentModerated(
                new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.COMMENT, TARGET_ID, AUTHOR_ID, null),
                "RESTORE", REASON);
        assertThat(response.hidden()).isFalse();
        assertThat(response.reportId()).isNull();
        assertThat(response.reportStatus()).isNull();
    }

    @Test
    @DisplayName("CLOSE, REOPEN, LOCK y UNLOCK auditan y avisan al autor")
    void postStatusActionsDelegateAndAuditWithTheirOwnActionCode() {
        final Map<ModerationAction, String> auditCodes = Map.of(
                ModerationAction.CLOSE, ModerationAuditLogEntity.ACTION_CLOSE_POST,
                ModerationAction.REOPEN, ModerationAuditLogEntity.ACTION_REOPEN_POST,
                ModerationAction.LOCK, ModerationAuditLogEntity.ACTION_LOCK_POST,
                ModerationAction.UNLOCK, ModerationAuditLogEntity.ACTION_UNLOCK_POST);
        auditCodes.forEach((action, auditCode) -> {
            when(postStatusStateService.apply(TARGET_ID, action, AUTH))
                    .thenReturn(new ContentStateChange(ReportTargetType.POST, TARGET_ID, COHORT_ID, AUTHOR_ID,
                            CommunityRole.PROFESSOR, false, Map.of("status", "OPEN"), Map.of("status", "CLOSED"), null));

            final ModerationActionResponse response = service.moderate(ReportTargetType.POST, TARGET_ID,
                    new ModerationActionRequest(action, REASON, null, null), MODERATOR);

            assertThat(response.action()).isEqualTo(action.name());
            assertThat(response.hidden()).isFalse();
            final ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
            verify(moderationAuditService, atLeastOnce()).recordAudit(captor.capture());
            assertThat(captor.getValue().action()).isEqualTo(auditCode);
            verify(eventPublisher).contentModerated(
                    new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.POST, TARGET_ID, AUTHOR_ID, null),
                    action.name(), REASON);
        });
        verifyNoInteractions(reportModerationService);
    }

    @Test
    @DisplayName("CLOSE sobre una respuesta o un comentario responde 422 sin tocar nada")
    void postStatusActionOnAnswerIsRejected() {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.CLOSE, REASON, null, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verifyNoInteractions(postStatusStateService, moderationAuditService);
    }

    @Test
    @DisplayName("HIDE sin report_id no intenta cerrar reportes")
    void hideWithoutReportResolvesNothing() {
        when(contentHiddenStateService.apply(ReportTargetType.POST, TARGET_ID, ModerationAction.HIDE, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.POST, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.ADMIN, true, Map.of("status", "OPEN"), Map.of("status", "HIDDEN"), null));

        ModerationActionResponse response = service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, null, null), MODERATOR);

        verifyNoInteractions(reportModerationService);
        verify(eventPublisher).contentModerated(any(), eq(ModerationAction.HIDE.name()), eq(REASON));
        assertThat(response.reportStatus()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = ModerationAction.class, names = {"HIDE", "DUPLICATE", "CLOSE", "LOCK"})
    @DisplayName("Las sanciones sin reason no llegan a moderar nada")
    void sanctionWithoutReasonFailsValidation(final ModerationAction action) {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(action, null, null, UUID.randomUUID()), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, postStatusStateService,
                postFeatureStateService, moderationAuditService, reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("Restaurar sin reason audita «Sin motivo» y lo deja como nota del reporte que descarta")
    void restoreWithoutReasonRecordsTheGenericReason() {
        when(contentHiddenStateService.apply(ReportTargetType.COMMENT, TARGET_ID, ModerationAction.RESTORE, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.COMMENT, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.PROFESSOR, false, Map.of("is_hidden", true), Map.of("is_hidden", false), null));

        service.moderate(ReportTargetType.COMMENT, TARGET_ID,
                new ModerationActionRequest(ModerationAction.RESTORE, "  ", REPORT_ID, null), MODERATOR);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        assertThat(captor.getValue().reason()).isEqualTo(ModerationActionRequest.NO_REASON);
        verify(reportModerationService).resolveFromModeration(eq(REPORT_ID), eq(ReportTargetType.COMMENT),
                eq(TARGET_ID), eq(AUTH), eq(ModerationActionRequest.NO_REASON), eq(ReportStatus.DISMISSED),
                eq(MODERATOR));
    }

    @Test
    @DisplayName("Reabrir sin reason audita «Sin motivo» con su propio código")
    void reopenWithoutReasonRecordsTheGenericReason() {
        when(postStatusStateService.apply(TARGET_ID, ModerationAction.REOPEN, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.POST, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.PROFESSOR, false, Map.of("status", "CLOSED"), Map.of("status", "OPEN"), null));

        service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.REOPEN, null, null, null), MODERATOR);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        assertThat(captor.getValue().action()).isEqualTo(ModerationAuditLogEntity.ACTION_REOPEN_POST);
        assertThat(captor.getValue().reason()).isEqualTo(ModerationActionRequest.NO_REASON);
    }

    @Test
    @DisplayName("Un reason en blanco no llega a moderar nada")
    void blankReasonFailsValidation() {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, "   ", null, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, moderationAuditService,
                reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("Un request nulo o sin action no llega a moderar nada")
    void nullRequestFailsValidation() {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.POST, TARGET_ID, null, MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        assertThatThrownBy(() -> service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(null, REASON, null, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, moderationAuditService,
                reportModerationService, eventPublisher);
    }

    private static final UUID CANONICAL_ID = UUID.randomUUID();

    private ContentStateChange duplicateChange(final UUID authorId) {
        return new ContentStateChange(ReportTargetType.POST, TARGET_ID, COHORT_ID, authorId,
                CommunityRole.PROFESSOR, false,
                Map.of("status", "OPEN"),
                Map.of("status", "DUPLICATE", "canonical_post_id", CANONICAL_ID.toString()), "T");
    }

    @Test
    @DisplayName("DUPLICATE audita MARK_DUPLICATE, resuelve el reporte y publica el evento al autor")
    void duplicateAuditsResolvesReportAndPublishesEvent() {
        when(postDuplicateStateService.markDuplicate(TARGET_ID, CANONICAL_ID, AUTH))
                .thenReturn(duplicateChange(AUTHOR_ID));
        when(reportModerationService.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, TARGET_ID, AUTH, REASON,
                ReportStatus.RESOLVED, MODERATOR))
                .thenReturn("RESOLVED");

        ModerationActionResponse response = service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.DUPLICATE, REASON, REPORT_ID, CANONICAL_ID),
                MODERATOR);

        ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.action()).isEqualTo(ModerationAuditLogEntity.ACTION_MARK_DUPLICATE);
        assertThat(entry.targetType()).isEqualTo("POST");
        assertThat(entry.before()).isEqualTo(Map.of("status", "OPEN"));
        assertThat(entry.after()).isEqualTo(
                Map.of("status", "DUPLICATE", "canonical_post_id", CANONICAL_ID.toString()));
        verify(eventPublisher).contentModerated(
                new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.POST, TARGET_ID, AUTHOR_ID, "T"),
                "DUPLICATE", REASON);
        verifyNoInteractions(contentHiddenStateService);
        assertThat(response.action()).isEqualTo("DUPLICATE");
        assertThat(response.hidden()).isFalse();
        assertThat(response.reportStatus()).isEqualTo("RESOLVED");
    }

    @Test
    @DisplayName("DUPLICATE de una pregunta propia no publica evento")
    void duplicateOfOwnQuestionDoesNotNotify() {
        when(postDuplicateStateService.markDuplicate(TARGET_ID, CANONICAL_ID, AUTH))
                .thenReturn(duplicateChange(MODERATOR_ID));

        service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.DUPLICATE, REASON, null, CANONICAL_ID), MODERATOR);

        verify(moderationAuditService).recordAudit(any());
        verifyNoInteractions(eventPublisher, reportModerationService);
    }

    @Test
    @DisplayName("DUPLICATE sobre una respuesta o un comentario falla la validacion")
    void duplicateOnAnswerOrCommentFailsValidation() {
        for (ReportTargetType type : new ReportTargetType[] {ReportTargetType.ANSWER, ReportTargetType.COMMENT}) {
            assertThatThrownBy(() -> service.moderate(type, TARGET_ID,
                    new ModerationActionRequest(ModerationAction.DUPLICATE, REASON, null, CANONICAL_ID),
                    MODERATOR))
                    .isInstanceOfSatisfying(CommunityException.class,
                            e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));
        }

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, moderationAuditService,
                reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("DUPLICATE sin canonical_post_id falla la validacion sin tocar nada")
    void duplicateWithoutCanonicalPostFailsValidation() {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.DUPLICATE, REASON, null, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, moderationAuditService,
                reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("FEATURE sobre una respuesta falla validacion 422")
    void featureOnAnswerFailsValidation() {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.FEATURE, REASON, null, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED);
                    assertThat(e.getMessage()).isEqualTo("FEATURE solo aplica a preguntas");
                });

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, moderationAuditService,
                reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("FEATURE sobre un comentario falla validacion 422")
    void featureOnCommentFailsValidation() {
        assertThatThrownBy(() -> service.moderate(ReportTargetType.COMMENT, TARGET_ID,
                new ModerationActionRequest(ModerationAction.FEATURE, REASON, null, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED);
                    assertThat(e.getMessage()).isEqualTo("FEATURE solo aplica a preguntas");
                });

        verifyNoInteractions(contentHiddenStateService, postDuplicateStateService, moderationAuditService,
                reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("Un conflicto de estado se propaga sin auditar ni notificar")
    void stateConflictPropagates() {
        doThrow(CommunityException.conflict("La respuesta ya esta oculta"))
                .when(contentHiddenStateService)
                .apply(ReportTargetType.ANSWER, TARGET_ID, ModerationAction.HIDE, AUTH);

        assertThatThrownBy(() -> service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, REPORT_ID, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        verifyNoInteractions(moderationAuditService, reportModerationService, eventPublisher);
    }

    @Test
    @DisplayName("Un reporte de otra cohorte no se cierra y se propaga el error")
    void foreignReportFailsAndNothingIsAudited() {
        when(contentHiddenStateService.apply(ReportTargetType.ANSWER, TARGET_ID, ModerationAction.HIDE, AUTH))
                .thenReturn(change(true));
        when(reportModerationService.resolveFromModeration(
                REPORT_ID, ReportTargetType.ANSWER, TARGET_ID, AUTH, REASON,
                ReportStatus.RESOLVED, MODERATOR))
                .thenThrow(CommunityException.notFound("Reporte no encontrado"));

        assertThatThrownBy(() -> service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, REPORT_ID, null), MODERATOR))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(moderationAuditService).recordAudit(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("RESTORE con report_id desestima el reporte y avisa al autor")
    void restoreWithReportDismissesIt() {
        when(contentHiddenStateService.apply(ReportTargetType.COMMENT, TARGET_ID, ModerationAction.RESTORE, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.COMMENT, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.PROFESSOR, false, Map.of("is_hidden", true), Map.of("is_hidden", false), null));
        when(reportModerationService.resolveFromModeration(
                REPORT_ID, ReportTargetType.COMMENT, TARGET_ID, AUTH, REASON,
                ReportStatus.DISMISSED, MODERATOR))
                .thenReturn("DISMISSED");

        ModerationActionResponse response = service.moderate(ReportTargetType.COMMENT, TARGET_ID,
                new ModerationActionRequest(ModerationAction.RESTORE, REASON, REPORT_ID, null), MODERATOR);

        verify(reportModerationService).resolveFromModeration(
                REPORT_ID, ReportTargetType.COMMENT, TARGET_ID, AUTH, REASON,
                ReportStatus.DISMISSED, MODERATOR);
        verify(eventPublisher).contentModerated(
                new CommunityEventTarget(COHORT_ID, CommunityEventTargetType.COMMENT, TARGET_ID, AUTHOR_ID, null),
                "RESTORE", REASON);
        assertThat(response.reportStatus()).isEqualTo("DISMISSED");
    }

    @Test
    @DisplayName("Ocultar contenido propio audita pero no publica el evento de notificacion")
    void selfHideDoesNotPublishEvent() {
        when(contentHiddenStateService.apply(ReportTargetType.ANSWER, TARGET_ID, ModerationAction.HIDE, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.ANSWER, TARGET_ID, COHORT_ID, MODERATOR_ID,
                        CommunityRole.STUDENT_MODERATOR, true,
                        Map.of("is_hidden", false), Map.of("is_hidden", true), null));

        ModerationActionResponse response = service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, null, null), MODERATOR);

        verify(moderationAuditService).recordAudit(any());
        verifyNoInteractions(eventPublisher);
        assertThat(response.hidden()).isTrue();
    }

    @Test
    @DisplayName("FEATURE post audita, resuelve reporte vinculado y no publica evento")
    void featurePostTogglesAuditsResolvesReportAndDoesNotPublishEvent() {
        when(postFeatureStateService.toggleFeature(TARGET_ID, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.POST, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.PROFESSOR, false,
                        Map.of("is_featured", false), Map.of("is_featured", true), null));
        when(reportModerationService.resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, TARGET_ID, AUTH, REASON,
                ReportStatus.RESOLVED, MODERATOR))
                .thenReturn("RESOLVED");

        final ModerationActionResponse response = service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.FEATURE, REASON, REPORT_ID, null), MODERATOR);

        verify(postFeatureStateService).toggleFeature(TARGET_ID, AUTH);
        final ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        final ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.cohortId()).isEqualTo(COHORT_ID);
        assertThat(entry.action()).isEqualTo(ModerationAuditLogEntity.ACTION_FEATURE_POST);
        assertThat(entry.targetType()).isEqualTo("POST");
        assertThat(entry.targetId()).isEqualTo(TARGET_ID);
        assertThat(entry.reason()).isEqualTo(REASON);
        assertThat(entry.before()).isEqualTo(Map.of("is_featured", false));
        assertThat(entry.after()).isEqualTo(Map.of("is_featured", true));

        verify(reportModerationService).resolveFromModeration(
                REPORT_ID, ReportTargetType.POST, TARGET_ID, AUTH, REASON,
                ReportStatus.RESOLVED, MODERATOR);
        verifyNoInteractions(eventPublisher);

        assertThat(response.targetType()).isEqualTo("POST");
        assertThat(response.targetId()).isEqualTo(TARGET_ID);
        assertThat(response.action()).isEqualTo("FEATURE");
        assertThat(response.hidden()).isFalse();
        assertThat(response.reportId()).isEqualTo(REPORT_ID);
        assertThat(response.reportStatus()).isEqualTo("RESOLVED");
    }

    @Test
    @DisplayName("FEATURE sin report_id no intenta cerrar reportes ni publica eventos")
    void featureWithoutReportResolvesNothing() {
        when(postFeatureStateService.toggleFeature(TARGET_ID, AUTH))
                .thenReturn(new ContentStateChange(ReportTargetType.POST, TARGET_ID, COHORT_ID, AUTHOR_ID,
                        CommunityRole.PROFESSOR, false,
                        Map.of("is_featured", true), Map.of("is_featured", false), null));

        final ModerationActionResponse response = service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.FEATURE, REASON, null, null), MODERATOR);

        verify(postFeatureStateService).toggleFeature(TARGET_ID, AUTH);
        verify(moderationAuditService).recordAudit(any());
        verifyNoInteractions(reportModerationService, eventPublisher);
        assertThat(response.hidden()).isFalse();
        assertThat(response.reportStatus()).isNull();
    }

    @Test
    @DisplayName("Autoriza al moderador antes de escribir la accion")
    void authorizesBeforeApplyingTheAction() {
        when(contentHiddenStateService.apply(ReportTargetType.ANSWER, TARGET_ID, ModerationAction.HIDE, AUTH))
                .thenReturn(change(true));

        service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, null, null), MODERATOR);

        final InOrder order = inOrder(contentHiddenStateService, moderationAuditService);
        order.verify(contentHiddenStateService).authorize(ReportTargetType.ANSWER, TARGET_ID, MODERATOR);
        order.verify(contentHiddenStateService).apply(
                ReportTargetType.ANSWER, TARGET_ID, ModerationAction.HIDE, AUTH);
        order.verify(moderationAuditService).recordAudit(any(ModerationAuditEntry.class));
    }

    @Test
    @DisplayName("Autoriza cada accion con el servicio que la escribe")
    void authorizesEachActionWithItsOwnService() {
        when(postDuplicateStateService.markDuplicate(TARGET_ID, CANONICAL_ID, AUTH))
                .thenReturn(duplicateChange(AUTHOR_ID));
        service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.DUPLICATE, REASON, null, CANONICAL_ID), MODERATOR);
        verify(postDuplicateStateService).authorize(TARGET_ID, MODERATOR);

        when(postFeatureStateService.toggleFeature(TARGET_ID, AUTH)).thenReturn(duplicateChange(AUTHOR_ID));
        service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.FEATURE, REASON, null, null), MODERATOR);
        verify(postFeatureStateService).authorize(TARGET_ID, MODERATOR);

        when(postStatusStateService.apply(TARGET_ID, ModerationAction.LOCK, AUTH))
                .thenReturn(duplicateChange(AUTHOR_ID));
        service.moderate(ReportTargetType.POST, TARGET_ID,
                new ModerationActionRequest(ModerationAction.LOCK, REASON, null, null), MODERATOR);
        verify(postStatusStateService).authorize(TARGET_ID, ModerationAction.LOCK, MODERATOR);
    }

    @Test
    @DisplayName("Un moderador sin permiso no llega a escribir, auditar ni notificar")
    void deniedModeratorWritesNothing() {
        when(contentHiddenStateService.authorize(ReportTargetType.ANSWER, TARGET_ID, MODERATOR))
                .thenThrow(CommunityException.accessDenied("sin permiso"));

        assertThatThrownBy(() -> service.moderate(ReportTargetType.ANSWER, TARGET_ID,
                new ModerationActionRequest(ModerationAction.HIDE, REASON, REPORT_ID, null), MODERATOR))
                .isInstanceOf(CommunityException.class);

        verify(contentHiddenStateService, never()).apply(any(), any(), any(), any());
        verifyNoInteractions(moderationAuditService, reportModerationService, eventPublisher);
    }
}
