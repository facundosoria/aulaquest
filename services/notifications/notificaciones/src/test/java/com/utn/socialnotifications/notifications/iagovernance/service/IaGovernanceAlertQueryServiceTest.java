package com.utn.socialnotifications.notifications.iagovernance.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.dto.IaGovernanceAlertsResponse;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class IaGovernanceAlertQueryServiceTest {

    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final Instant NOW = Instant.parse("2026-03-08T04:00:00Z");
    private static final Pageable PAGE = PageRequest.of(0, 20);

    @Mock
    private IaGovernanceAlertRepository alertRepository;

    @Mock
    private ResourceOrgGuard resourceOrgGuard;

    private IaGovernanceAlertQueryService service;

    @BeforeEach
    void setUp() {
        service = new IaGovernanceAlertQueryService(alertRepository, new OrganizationContext(), resourceOrgGuard);
    }

    private IaGovernanceAlert alert(final UUID recipient) {
        return IaGovernanceAlert.forMissingCalibration(
                recipient, GovernanceRecipientType.DOCENTE, COURSE, GovernanceSeverity.ADVERTENCIA, NOW).inOrganization(Organizations.ORG_A);
    }

    @Test
    void aDocenteOnlySeesTheAlertsAddressedToThem() {
        when(alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(Organizations.ORG_A, DOCENTE, PAGE))
                .thenReturn(new PageImpl<>(List.of(alert(DOCENTE)), PAGE, 1));

        IaGovernanceAlertsResponse response = service.list(Organizations.ORG_A, DOCENTE, false, null, PAGE);

        assertEquals(1, response.items().size());
        assertEquals(DOCENTE, response.items().get(0).recipientId());
        verify(alertRepository, never()).findByOrganizationIdOrderByCreatedAtDesc(any(), any());
    }

    @Test
    void aDocenteCannotWidenTheScopeWithACourseFilter() {
        when(alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(Organizations.ORG_A, DOCENTE, PAGE))
                .thenReturn(new PageImpl<>(List.of(), PAGE, 0));

        service.list(Organizations.ORG_A, DOCENTE, false, COURSE, PAGE);

        verify(alertRepository).findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(Organizations.ORG_A, DOCENTE, PAGE);
        verify(alertRepository, never()).findByOrganizationIdAndCourseIdOrderByCreatedAtDesc(any(), any(), any());
    }

    @Test
    void anAdminSeesEveryAlert() {
        when(alertRepository.findByOrganizationIdOrderByCreatedAtDesc(Organizations.ORG_A, PAGE))
                .thenReturn(new PageImpl<>(List.of(alert(DOCENTE), alert(ADMIN)), PAGE, 2));

        IaGovernanceAlertsResponse response = service.list(Organizations.ORG_A, ADMIN, true, null, PAGE);

        assertEquals(2, response.items().size());
        assertEquals(2, response.total());
        verify(alertRepository, never()).findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(any(), any(), any());
    }

    @Test
    void anAdminMayFilterByCourse() {
        when(alertRepository.findByOrganizationIdAndCourseIdOrderByCreatedAtDesc(Organizations.ORG_A, COURSE, PAGE))
                .thenReturn(new PageImpl<>(List.of(alert(DOCENTE)), PAGE, 1));

        IaGovernanceAlertsResponse response = service.list(Organizations.ORG_A, ADMIN, true, COURSE, PAGE);

        assertEquals(COURSE, response.items().get(0).courseId());
    }

    @Test
    void exposesThePaginationMetadata() {
        when(alertRepository.findByOrganizationIdOrderByCreatedAtDesc(Organizations.ORG_A, PAGE))
                .thenReturn(new PageImpl<>(List.of(alert(ADMIN)), PAGE, 45));

        IaGovernanceAlertsResponse response = service.list(Organizations.ORG_A, ADMIN, true, null, PAGE);

        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(45, response.total());
        assertEquals(3, response.totalPages());
        assertTrue(response.hasNext());
    }

    @Test
    void marksTheRecipientOwnAlertAsRead() {
        IaGovernanceAlert own = alert(DOCENTE);
        when(alertRepository.findByOrganizationIdAndIdAndRecipientId(Organizations.ORG_A, own.getId(), DOCENTE)).thenReturn(Optional.of(own));

        service.markRead(Organizations.ORG_A, own.getId(), DOCENTE, false, NOW);

        assertTrue(own.isRead());
        assertEquals(NOW, own.getReadAt());
    }

    @Test
    void answersNotFoundWhenTheAlertBelongsToSomebodyElse() {
        UUID alertId = UUID.randomUUID();
        when(alertRepository.findByOrganizationIdAndIdAndRecipientId(Organizations.ORG_A, alertId, DOCENTE)).thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> service.markRead(Organizations.ORG_A, alertId, DOCENTE, false, NOW));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
    }

    @Test
    void anAdminMayMarkAnyAlertAsRead() {
        IaGovernanceAlert someone = alert(DOCENTE);
        when(alertRepository.findByOrganizationIdAndId(Organizations.ORG_A, someone.getId())).thenReturn(Optional.of(someone));

        service.markRead(Organizations.ORG_A, someone.getId(), ADMIN, true, NOW);

        assertTrue(someone.isRead());
        verify(alertRepository, never()).findByOrganizationIdAndIdAndRecipientId(any(), any(), any());
    }

    @Test
    void markingAnAlreadyReadAlertKeepsTheFirstTimestamp() {
        IaGovernanceAlert own = alert(DOCENTE);
        own.markRead(NOW);
        when(alertRepository.findByOrganizationIdAndIdAndRecipientId(Organizations.ORG_A, own.getId(), DOCENTE)).thenReturn(Optional.of(own));

        service.markRead(Organizations.ORG_A, own.getId(), DOCENTE, false, NOW.plusSeconds(3600));

        assertEquals(NOW, own.getReadAt());
    }

    @Test
    void anEmptyPageIsStillAValidResponse() {
        when(alertRepository.findByOrganizationIdAndRecipientIdOrderByCreatedAtDesc(Organizations.ORG_A, DOCENTE, PAGE))
                .thenReturn(new PageImpl<>(List.of(), PAGE, 0));

        IaGovernanceAlertsResponse response = service.list(Organizations.ORG_A, DOCENTE, false, null, PAGE);

        assertTrue(response.items().isEmpty());
        assertEquals(0, response.total());
        assertFalse(response.hasNext());
    }

    @Test
    void anAdminOfAnotherOrganizationNeverReachesTheAlertsOfTup() {
        when(alertRepository.findByOrganizationIdOrderByCreatedAtDesc(Organizations.ORG_B, PAGE))
                .thenReturn(new PageImpl<>(List.of(), PAGE, 0));

        IaGovernanceAlertsResponse response = service.list(Organizations.ORG_B, ADMIN, true, null, PAGE);

        assertTrue(response.items().isEmpty());
        verify(alertRepository, never()).findByOrganizationIdOrderByCreatedAtDesc(
                org.mockito.ArgumentMatchers.eq(Organizations.ORG_A), any());
    }

    @Test
    void anAdminOfAnotherOrganizationCannotMarkAnAlertOfTupAsRead() {
        IaGovernanceAlert tupAlert = alert(DOCENTE);
        when(alertRepository.findByOrganizationIdAndId(Organizations.ORG_B, tupAlert.getId()))
                .thenReturn(Optional.empty());

        ApiException error = assertThrows(ApiException.class,
                () -> service.markRead(Organizations.ORG_B, tupAlert.getId(), ADMIN, true, NOW));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertFalse(tupAlert.isRead());
    }
}
