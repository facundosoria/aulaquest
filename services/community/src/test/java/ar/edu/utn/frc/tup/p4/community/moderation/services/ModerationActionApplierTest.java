package ar.edu.utn.frc.tup.p4.community.moderation.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentStateChange;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuthorization;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ModerationActionApplierTest {

    @Test
    void hidesThirdPartyContentAndNotifiesItsAuthor() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, authorId,
                CommunityRole.PROFESSOR, true, Map.of("status", "OPEN"), Map.of("status", "HIDDEN"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.HIDE, "  spam  ", reportId,
                null);
        when(hidden.apply(ReportTargetType.POST, targetId, ModerationAction.HIDE, authorization)).thenReturn(change);
        when(reports.resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "spam",
                ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus.RESOLVED, caller))
                .thenReturn("RESOLVED");

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "HIDE", true, reportId,
                "RESOLVED"));
        verify(audit).recordAudit(new ModerationAuditEntry(cohortId,
                new UserIdentity(moderatorId, java.util.Set.of("PROFESSOR")), CommunityRole.PROFESSOR,
                "HIDE_CONTENT", "POST", targetId, "spam", Map.of("status", "OPEN"),
                Map.of("status", "HIDDEN")));
        verify(events).contentModerated(any(), org.mockito.ArgumentMatchers.eq("HIDE"),
                org.mockito.ArgumentMatchers.eq("spam"));
        verify(duplicate, never()).markDuplicate(any(), any(), any());
        verify(feature, never()).toggleFeature(any(), any());
        verify(status, never()).apply(any(), any(), any());
    }

    @Test
    void restoresOwnContentAndDismissesLinkedReportWithoutNotification() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, moderatorId,
                CommunityRole.PROFESSOR, false, Map.of("status", "HIDDEN"), Map.of("status", "OPEN"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.RESTORE, " restore ",
                reportId, null);
        when(hidden.apply(ReportTargetType.POST, targetId, ModerationAction.RESTORE, authorization)).thenReturn(change);
        when(reports.resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "restore",
                ReportStatus.DISMISSED, caller)).thenReturn("DISMISSED");

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "RESTORE", false, reportId,
                "DISMISSED"));
        verify(events, never()).contentModerated(any(), any(), any());
        verify(reports).resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "restore",
                ReportStatus.DISMISSED, caller);
    }

    @Test
    void closesPostWithoutReportAndUsesStatusTransition() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, null,
                CommunityRole.PROFESSOR, false, Map.of("status", "OPEN"), Map.of("status", "CLOSED"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.CLOSE, " closed ", null,
                null);
        when(status.apply(targetId, ModerationAction.CLOSE, authorization)).thenReturn(change);

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "CLOSE", false, null, null));
        verify(status).apply(targetId, ModerationAction.CLOSE, authorization);
        verify(audit).recordAudit(new ModerationAuditEntry(cohortId,
                new UserIdentity(moderatorId, java.util.Set.of("PROFESSOR")), CommunityRole.PROFESSOR,
                "CLOSE_POST", "POST", targetId, "closed", Map.of("status", "OPEN"),
                Map.of("status", "CLOSED")));
        verify(reports, never()).resolveFromModeration(any(), any(), any(), any(), any(), any(), any());
        verify(events, never()).contentModerated(any(), any(), any());
        verify(hidden, never()).apply(any(), any(), any(), any());
        verify(duplicate, never()).markDuplicate(any(), any(), any());
        verify(feature, never()).toggleFeature(any(), any());
    }

    @Test
    void marksDuplicateWithCanonicalPostAndNotifiesDifferentAuthor() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID canonicalId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, authorId,
                CommunityRole.PROFESSOR, false, Map.of("status", "OPEN"), Map.of("status", "DUPLICATE"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.DUPLICATE, "  repeated  ",
                null, canonicalId);
        when(duplicate.markDuplicate(targetId, canonicalId, authorization)).thenReturn(change);

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "DUPLICATE", false, null,
                null));
        verify(duplicate).markDuplicate(targetId, canonicalId, authorization);
        verify(audit).recordAudit(new ModerationAuditEntry(cohortId,
                new UserIdentity(moderatorId, java.util.Set.of("PROFESSOR")), CommunityRole.PROFESSOR,
                "MARK_DUPLICATE", "POST", targetId, "repeated", Map.of("status", "OPEN"),
                Map.of("status", "DUPLICATE")));
        verify(events).contentModerated(any(), org.mockito.ArgumentMatchers.eq("DUPLICATE"),
                org.mockito.ArgumentMatchers.eq("repeated"));
        verify(reports, never()).resolveFromModeration(any(), any(), any(), any(), any(), any(), any());
        verify(hidden, never()).apply(any(), any(), any(), any());
        verify(feature, never()).toggleFeature(any(), any());
        verify(status, never()).apply(any(), any(), any());
    }

    @Test
    void featuresPostAndResolvesLinkedReportWithoutContentNotification() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, authorId,
                CommunityRole.PROFESSOR, false, Map.of("is_featured", false), Map.of("is_featured", true), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.FEATURE, "  useful  ",
                reportId, null);
        when(feature.toggleFeature(targetId, authorization)).thenReturn(change);
        when(reports.resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "useful",
                ReportStatus.RESOLVED, caller)).thenReturn("RESOLVED");

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "FEATURE", false, reportId,
                "RESOLVED"));
        verify(feature).toggleFeature(targetId, authorization);
        verify(reports).resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "useful",
                ReportStatus.RESOLVED, caller);
        verify(audit).recordAudit(new ModerationAuditEntry(cohortId,
                new UserIdentity(moderatorId, java.util.Set.of("PROFESSOR")), CommunityRole.PROFESSOR,
                "FEATURE_POST", "POST", targetId, "useful", Map.of("is_featured", false),
                Map.of("is_featured", true)));
        verify(events, never()).contentModerated(any(), any(), any());
        verify(hidden, never()).apply(any(), any(), any(), any());
        verify(duplicate, never()).markDuplicate(any(), any(), any());
        verify(status, never()).apply(any(), any(), any());
    }

    @Test
    void locksPostAndUsesResolvedReportStatus() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, null,
                CommunityRole.PROFESSOR, false, Map.of("status", "OPEN"), Map.of("status", "LOCKED"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.LOCK, "  answered  ",
                reportId, null);
        when(status.apply(targetId, ModerationAction.LOCK, authorization)).thenReturn(change);
        when(reports.resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "answered",
                ReportStatus.RESOLVED, caller)).thenReturn("RESOLVED");

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "LOCK", false, reportId,
                "RESOLVED"));
        verify(status).apply(targetId, ModerationAction.LOCK, authorization);
        verify(reports).resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "answered",
                ReportStatus.RESOLVED, caller);
        verify(events, never()).contentModerated(any(), any(), any());
        verify(hidden, never()).apply(any(), any(), any(), any());
        verify(duplicate, never()).markDuplicate(any(), any(), any());
        verify(feature, never()).toggleFeature(any(), any());
    }

    @Test
    void reopensPostAndResolvesLinkedReport() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, null,
                CommunityRole.PROFESSOR, false, Map.of("status", "CLOSED"), Map.of("status", "OPEN"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.REOPEN, "  reopened  ",
                reportId, null);
        when(status.apply(targetId, ModerationAction.REOPEN, authorization)).thenReturn(change);
        when(reports.resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "reopened",
                ReportStatus.RESOLVED, caller)).thenReturn("RESOLVED");

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "REOPEN", false, reportId,
                "RESOLVED"));
        verify(status).apply(targetId, ModerationAction.REOPEN, authorization);
        verify(reports).resolveFromModeration(reportId, ReportTargetType.POST, targetId, authorization, "reopened",
                ReportStatus.RESOLVED, caller);
        verify(events, never()).contentModerated(any(), any(), any());
        verify(hidden, never()).apply(any(), any(), any(), any());
        verify(duplicate, never()).markDuplicate(any(), any(), any());
        verify(feature, never()).toggleFeature(any(), any());
    }

    @Test
    void unlocksPostWithoutPublishingContentNotification() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ContentStateChange change = new ContentStateChange(ReportTargetType.POST, targetId, cohortId, null,
                CommunityRole.PROFESSOR, false, Map.of("status", "LOCKED"), Map.of("status", "OPEN"), null);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.UNLOCK, "  unlocked  ",
                null, null);
        when(status.apply(targetId, ModerationAction.UNLOCK, authorization)).thenReturn(change);

        ModerationActionResponse response = applier.apply(ReportTargetType.POST, targetId, request, caller,
                authorization);

        assertThat(response).isEqualTo(new ModerationActionResponse("POST", targetId, "UNLOCK", false, null, null));
        verify(status).apply(targetId, ModerationAction.UNLOCK, authorization);
        verify(reports, never()).resolveFromModeration(any(), any(), any(), any(), any(), any(), any());
        verify(events, never()).contentModerated(any(), any(), any());
        verify(hidden, never()).apply(any(), any(), any(), any());
        verify(duplicate, never()).markDuplicate(any(), any(), any());
        verify(feature, never()).toggleFeature(any(), any());
    }

    @Test
    void propagatesStateFailureWithoutWritingAuditOrClosingReport() {
        ContentHiddenStateService hidden = mock(ContentHiddenStateService.class);
        PostDuplicateStateService duplicate = mock(PostDuplicateStateService.class);
        PostFeatureStateService feature = mock(PostFeatureStateService.class);
        PostStatusStateService status = mock(PostStatusStateService.class);
        ModerationAuditService audit = mock(ModerationAuditService.class);
        ReportModerationService reports = mock(ReportModerationService.class);
        CommunityEventPublisher events = mock(CommunityEventPublisher.class);
        ModerationActionApplier applier = new ModerationActionApplier(hidden, duplicate, feature, status,
                audit, reports, events);
        UUID cohortId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID moderatorId = UUID.randomUUID();
        GatewayPrincipal caller = GatewayPrincipal.person(moderatorId, java.util.Set.of("PROFESSOR"));
        ModerationAuthorization authorization = new ModerationAuthorization(cohortId, CommunityRole.PROFESSOR);
        ModerationActionRequest request = new ModerationActionRequest(ModerationAction.CLOSE, "reason", null, null);
        IllegalStateException failure = new IllegalStateException("state transition failed");
        when(status.apply(targetId, ModerationAction.CLOSE, authorization)).thenThrow(failure);

        assertThatThrownBy(() -> applier.apply(ReportTargetType.POST, targetId, request, caller, authorization))
                .isSameAs(failure);

        verify(audit, never()).recordAudit(any());
        verify(reports, never()).resolveFromModeration(any(), any(), any(), any(), any(), any(), any());
        verify(events, never()).contentModerated(any(), any(), any());
    }
}
