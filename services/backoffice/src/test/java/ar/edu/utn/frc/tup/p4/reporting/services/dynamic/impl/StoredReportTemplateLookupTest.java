package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportDimension;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetric;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.mappers.ReportTemplateMapper;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ReportTemplateRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class StoredReportTemplateLookupTest {

    private static final long TEMPLATE_ID = 42L;

    private static final String OWNER = "usr-prof-1";

    private static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");

    private static final String STORED_DEFINITION = "{\"courseId\": \"c-101\", \"metrics\": [\"WEEKLY_ACTIVITY\"],"
            + " \"groupBy\": [\"COURSE\"], \"riskLevels\": [], \"from\": \"2026-09-01\", \"to\": \"2026-09-30\"}";

    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();

    @Mock
    private ReportTemplateRepository reportTemplateRepository;

    @Mock
    private TenantContext tenantContext;

    private StoredReportTemplateLookup lookup;

    @BeforeEach
    void createLookup() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        // The real mapper: the adapter must read what the template store writes.
        lookup = new StoredReportTemplateLookup(reportTemplateRepository, new ReportTemplateMapper(objectMapper),
                tenantContext);
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    private ReportTemplate stored(String definition) throws IOException {
        ReportTemplate template = new ReportTemplate();
        template.setId(TEMPLATE_ID);
        template.setOwnerId(OWNER);
        template.setName("Weekly activity");
        template.setCourseId("c-101");
        template.setConfig(objectMapper.readTree(definition));
        return template;
    }

    @Test
    @DisplayName("findOwnedConfig - template of the caller: gives its stored definition, field by field")
    void findOwnedConfig_ownTemplate_returnsItsStoredDefinition() throws IOException {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(
                TEMPLATE_ID, TestOrganizations.ORGANIZATION_ID, OWNER))
                .thenReturn(Optional.of(stored(STORED_DEFINITION)));

        // WHEN
        Optional<ReportConfigDto> found = lookup.findOwnedConfig(TEMPLATE_ID, OWNER);

        // THEN
        ReportConfigDto config = found.orElseThrow();
        assertEquals("c-101", config.getCourseId());
        assertEquals(List.of(ReportMetric.WEEKLY_ACTIVITY), config.getMetrics());
        assertEquals(List.of(ReportDimension.COURSE), config.getGroupBy());
        assertEquals(List.of(), config.getRiskLevels());
        assertEquals(LocalDate.of(2026, 9, 1), config.getFrom());
        assertEquals(LocalDate.of(2026, 9, 30), config.getTo());
    }

    @Test
    @DisplayName("findOwnedConfig - applies the organization scope of the row level security before the lookup")
    void findOwnedConfig_ownTemplate_appliesTheOrganizationScopeBeforeQuerying() {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(
                TEMPLATE_ID, TestOrganizations.ORGANIZATION_ID, OWNER)).thenReturn(Optional.empty());

        // WHEN
        lookup.findOwnedConfig(TEMPLATE_ID, OWNER);

        // THEN
        InOrder order = inOrder(tenantContext, reportTemplateRepository);
        order.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        order.verify(reportTemplateRepository).findByIdAndOrganizationIdAndOwnerId(
                TEMPLATE_ID, TestOrganizations.ORGANIZATION_ID, OWNER);
    }

    @Test
    @DisplayName("findOwnedConfig - template of someone else: empty, exactly like a missing one")
    void findOwnedConfig_templateOfAnotherOwner_isEmptyLikeAMissingOne() {
        // GIVEN: the store is only ever asked with the caller as the owner
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(
                TEMPLATE_ID, TestOrganizations.ORGANIZATION_ID, "usr-admin")).thenReturn(Optional.empty());
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(
                987L, TestOrganizations.ORGANIZATION_ID, "usr-admin")).thenReturn(Optional.empty());

        // WHEN
        Optional<ReportConfigDto> foreign = lookup.findOwnedConfig(TEMPLATE_ID, "usr-admin");
        Optional<ReportConfigDto> missing = lookup.findOwnedConfig(987L, "usr-admin");

        // THEN
        assertTrue(foreign.isEmpty());
        assertEquals(missing, foreign);
    }

    @Test
    @DisplayName("findOwnedConfig - stored definition with a metric that left the allow-list: 422, never run")
    void findOwnedConfig_unreadableStoredDefinition_throwsUnprocessable() throws IOException {
        // GIVEN
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(
                TEMPLATE_ID, TestOrganizations.ORGANIZATION_ID, OWNER))
                .thenReturn(Optional.of(stored("{\"metrics\": [\"RETIRED_METRIC\"]}")));

        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> lookup.findOwnedConfig(TEMPLATE_ID, OWNER));

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, thrown.getStatusCode());
        assertEquals("The saved template is no longer a valid report: its stored definition cannot be read",
                thrown.getReason());
        assertInstanceOf(IllegalStateException.class, thrown.getCause());
    }

    @Test
    @DisplayName("findOwnedConfig - a template outside the request organization is not found")
    void findOwnedConfig_foreignOrganization_isEmpty() {
        // GIVEN
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, OTHER_ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(TEMPLATE_ID, OTHER_ORGANIZATION_ID, OWNER))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<ReportConfigDto> found = lookup.findOwnedConfig(TEMPLATE_ID, OWNER);

        // THEN
        assertTrue(found.isEmpty());
    }
}
