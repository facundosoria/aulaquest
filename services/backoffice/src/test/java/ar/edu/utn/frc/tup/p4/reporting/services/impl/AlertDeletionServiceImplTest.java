package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertAuditor;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Scope, validation and audit of atomic logical alert deletion. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Logical alert deletion and audit")
class AlertDeletionServiceImplTest {

    @Mock
    private AlertRepository repository;
    @Mock
    private ReportScopeResolver scope;
    /** Audit boundary for successful logical deletions. */
    @Mock
    private AlertAuditor auditor;
    @InjectMocks
    private AlertDeletionServiceImpl service;

    @BeforeEach
    void setUp() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A null alert ID is rejected without audit")
    void deleteAlert_nullId_rejectsInput() {
        // GIVEN / WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> service.deleteAlert(null));
        verify(repository, never()).markDeleted(any(), any(), any());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("A missing alert returns the existing not-found contract")
    void deleteAlert_missingAlert_reportsNotFound() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        // WHEN / THEN
        final ResourceNotFoundException error = assertThrows(ResourceNotFoundException.class,
                () -> service.deleteAlert(id));
        assertEquals(BackofficeErrorCode.BACKOFFICE_ALERT_NOT_FOUND, error.getErrorCode());
        assertEquals(String.valueOf(id), error.getParams().get("alert_id"));
        verify(scope).resolve(null);
        verify(repository, never()).markDeleted(any(), any(), any());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("Successful logical deletion is audited after the update")
    void deleteAlert_existingAlert_marksDeletedWithoutPhysicalRemoval() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        Alert alert = new Alert();
        alert.setId(id);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(repository.findById(id)).thenReturn(Optional.of(alert));
        when(repository.markDeleted(eq(id), eq(TestOrganizations.ORGANIZATION_ID), any(OffsetDateTime.class))).thenReturn(1);
        // WHEN
        service.deleteAlert(id);
        // THEN
        verify(scope).resolve(null);
        verify(repository).markDeleted(eq(id), eq(TestOrganizations.ORGANIZATION_ID), any(OffsetDateTime.class));
        verify(repository, never()).deleteById(any());
        InOrder auditOrder = inOrder(repository, auditor);
        auditOrder.verify(repository).findById(id);
        auditOrder.verify(repository).markDeleted(eq(id), eq(TestOrganizations.ORGANIZATION_ID), any());
        auditOrder.verify(auditor).deleted(alert);
    }

    @Test
    @DisplayName("Scope denial prevents deletion and audit")
    void deleteAlert_deniedScope_neverWrites() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        when(scope.resolve(null)).thenThrow(new AccessDeniedException("Administrator scope required"));
        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> service.deleteAlert(id));
        verify(repository, never()).markDeleted(any(), any(), any());
        verifyNoInteractions(auditor);
    }

    /** Keeps tenant validation independent of database RLS. */
    @Test
    @DisplayName("An alert from another organization cannot be deleted or audited")
    void deleteAlert_otherOrganization_reportsNotFoundWithoutAudit() {
        // GIVEN
        UUID id = UUID.randomUUID();
        Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.OTHER_ORGANIZATION_ID);
        when(repository.findById(id)).thenReturn(Optional.of(alert));
        // WHEN
        ResourceNotFoundException error = assertThrows(ResourceNotFoundException.class,
                () -> service.deleteAlert(id));
        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_ALERT_NOT_FOUND, error.getErrorCode());
        verify(repository, never()).markDeleted(any(), any(), any());
        verifyNoInteractions(auditor);
    }

    /** The atomic update remains authoritative after the metadata pre-read. */
    @Test
    @DisplayName("A concurrent deletion returns not found without another audit")
    void deleteAlert_alreadyDeletedAfterRead_reportsNotFoundWithoutAudit() {
        // GIVEN
        UUID id = UUID.randomUUID();
        Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(repository.findById(id)).thenReturn(Optional.of(alert));
        // WHEN
        ResourceNotFoundException error = assertThrows(ResourceNotFoundException.class,
                () -> service.deleteAlert(id));
        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_ALERT_NOT_FOUND, error.getErrorCode());
        verify(repository).markDeleted(eq(id), eq(TestOrganizations.ORGANIZATION_ID), any());
        verifyNoInteractions(auditor);
    }

    /** Audit storage failures must abort the caller transaction. */
    @Test
    @DisplayName("Audit failure propagates after a successful logical update")
    void deleteAlert_auditFailure_propagatesException() {
        // GIVEN
        UUID id = UUID.randomUUID();
        Alert alert = new Alert();
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(repository.findById(id)).thenReturn(Optional.of(alert));
        when(repository.markDeleted(eq(id), eq(TestOrganizations.ORGANIZATION_ID), any())).thenReturn(1);
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(auditor).deleted(alert);
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> service.deleteAlert(id));
        // THEN
        assertEquals(failure, thrown);
    }
}
