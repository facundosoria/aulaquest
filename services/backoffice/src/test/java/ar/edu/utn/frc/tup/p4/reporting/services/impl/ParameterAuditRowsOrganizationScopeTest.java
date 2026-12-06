package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.AuditExportReadService;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.ReportEngineProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies exports forward the job tenant rather than a thread context. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Audit export organization scope")
class ParameterAuditRowsOrganizationScopeTest {
    /** Organization captured by the job. */
    private static final UUID ORGANIZATION = new UUID(0, 2);
    /** Administration read boundary. */
    @Mock
    private AuditExportReadService reader;
    /** Directory dependency. */
    @Mock
    private ExportNameResolver nameResolver;
    /** Time zone dependency. */
    @Mock
    private ReportEngineProperties properties;
    /** JSON dependency. */
    @Mock
    private ObjectMapper mapper;
    /** Subject under test. */
    @InjectMocks
    private ParameterAuditRows rows;

    /** Even creations must reach the organization-scoped query. */
    @Test
    @DisplayName("Creation-only exports query the job's organization")
    void build_creationsOnly_passesOrganization() {
        // GIVEN
        AuditHistoryFilter filter = AuditHistoryFilter.of(null, null,
                List.of("PARAMETER_DEFINITION_CREATED"), null, null);
        // WHEN
        rows.build(filter, ORGANIZATION);
        // THEN
        verify(reader).findEntries(ParameterAuditRows.exportable(filter), null, ORGANIZATION,
                ParameterAuditRows.MAX_AUDIT_ROWS);
        verifyNoInteractions(nameResolver);
    }

    /** Missing tenants must fail closed before any read. */
    @Test
    @DisplayName("Missing organization is rejected for rows and existence")
    void build_missingOrganization_rejectsRead() {
        // GIVEN
        // WHEN
        assertThrows(NullPointerException.class, () -> rows.build(null, null));
        assertThrows(NullPointerException.class, () -> rows.hasRows(null, null));
        // THEN
        verifyNoInteractions(reader);
    }

    /** Existence uses the same normalized predicates and owning tenant. */
    @Test
    @DisplayName("Existence passes the organization and does not load audit rows")
    void hasRows_creationsOnly_usesExistenceRead() {
        // GIVEN
        AuditHistoryFilter filter = AuditHistoryFilter.of(null, null,
                List.of("PARAMETER_DEFINITION_CREATED"), null, null);
        when(reader.hasEntries(ParameterAuditRows.exportable(filter), ORGANIZATION)).thenReturn(true);
        // WHEN
        boolean result = rows.hasRows(filter, ORGANIZATION);
        // THEN
        assertTrue(result);
        verify(reader).hasEntries(ParameterAuditRows.exportable(filter), ORGANIZATION);
        verifyNoInteractions(nameResolver, mapper);
    }

    /** Null filters preserve the same no-narrowing default as the endpoint. */
    @Test
    @DisplayName("No matching entries produce a false existence result")
    void hasRows_noMatches_returnsFalse() {
        // GIVEN
        when(reader.hasEntries(ParameterAuditRows.exportable(AuditHistoryFilter.NONE), ORGANIZATION)).thenReturn(false);
        // WHEN
        boolean result = rows.hasRows(null, ORGANIZATION);
        // THEN
        assertFalse(result);
        verify(reader).hasEntries(ParameterAuditRows.exportable(AuditHistoryFilter.NONE), ORGANIZATION);
    }
}
