package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitActivityQueryDao;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * History query contract: own organization only, stable ordering, safe
 * pagination validation and mapped change snapshots.
 */
class TeacherGitCredentialActivityQueryServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String OWNER = "professor-1";

    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    private TeacherGitCredentialActivityJpaRepository activities;

    private TeacherGitActivityQueryDao queries;

    private TeacherGitActivityQueryService service;

    @BeforeEach
    void setUp() {
        activities = mock(TeacherGitCredentialActivityJpaRepository.class);
        queries = mock(TeacherGitActivityQueryDao.class);
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION);
        service = new TeacherGitActivityQueryService(activities, queries, organizationAccess);
        when(queries.page(any(), any(), any()))
                .thenReturn(new TeacherGitActivityQueryDao.TeacherGitActivityPage(List.of(), 0));
    }

    @Test
    void theFilterIsScopedToTheCallerAndCurrentOrganizationOnly() {
        UUID authorization = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        service.list(OWNER, new TeacherGitActivityFilter(authorization, group, TeacherGitActivityAction.GIT_WRITE,
                TeacherGitActivityOutcome.REJECTED, NOW.minusSeconds(60), NOW, 0, 8));

        verify(queries).page(eq(ORGANIZATION), eq(OWNER), eq(new TeacherGitActivityFilter(authorization, group,
                TeacherGitActivityAction.GIT_WRITE, TeacherGitActivityOutcome.REJECTED, NOW.minusSeconds(60), NOW,
                0, 8)));
    }

    @Test
    void eventsAreMappedWithTheirChangesAndNoSecret() {
        UUID eventId = UUID.randomUUID();
        TeacherGitCredentialActivityEntity event = TeacherGitCredentialActivityEntity.builder()
                .eventId(eventId).organizationId(ORGANIZATION).ownerUserId(OWNER).occurredAt(NOW)
                .authorizationId(UUID.randomUUID()).deviceLabel("Laptop").challengeId("challenge-1")
                .action(TeacherGitActivityAction.GIT_WRITE).outcome(TeacherGitActivityOutcome.REJECTED)
                .reasonCode(TeacherGitActivityReason.READ_ONLY)
                .changes("[{\"field\":\"device_label\",\"oldValue\":\"A\",\"newValue\":\"B\"}]")
                .build();
        when(queries.page(any(), any(), any()))
                .thenReturn(new TeacherGitActivityQueryDao.TeacherGitActivityPage(List.of(eventId), 1));
        when(activities.findAllById(List.of(eventId))).thenReturn(List.of(event));

        TeacherGitPage<TeacherGitActivityView> page = service.list(OWNER,
                new TeacherGitActivityFilter(null, null, null, null, null, null, 0, 8));

        assertThat(page.totalItems()).isEqualTo(1);
        TeacherGitActivityView view = page.items().get(0);
        assertThat(view.action()).isEqualTo(TeacherGitActivityAction.GIT_WRITE);
        assertThat(view.outcome()).isEqualTo(TeacherGitActivityOutcome.REJECTED);
        assertThat(view.reasonCode()).isEqualTo(TeacherGitActivityReason.READ_ONLY);
        assertThat(view.changes()).singleElement()
                .satisfies(change -> {
                    assertThat(change.field()).isEqualTo("device_label");
                    assertThat(change.oldValue()).isEqualTo("A");
                    assertThat(change.newValue()).isEqualTo("B");
                });
    }

    @Test
    void paginationIsValidatedBeforeReachingTheDatabase() {
        assertThatThrownBy(() -> service.list(OWNER,
                new TeacherGitActivityFilter(null, null, null, null, null, null, -1, 8)))
                .isInstanceOf(TeacherGitProfileValidationException.class);
        assertThatThrownBy(() -> service.list(OWNER,
                new TeacherGitActivityFilter(null, null, null, null, null, null, 0, 101)))
                .isInstanceOf(TeacherGitProfileValidationException.class);
    }

    @Test
    void theMaximumPageSizeStaysInsideTheContract() {
        service.list(OWNER, new TeacherGitActivityFilter(null, null, null, null, null, null, 0, 100));

        verify(queries).page(eq(ORGANIZATION), eq(OWNER), eq(new TeacherGitActivityFilter(null, null, null, null,
                null, null, 0, 100)));
    }
}
