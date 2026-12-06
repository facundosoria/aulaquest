package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditPageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ParameterAuditRows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PostgreSQL integration coverage for organization-owned parameter isolation. */
@Testcontainers(disabledWithoutDocker = true)
@Tag("integration")
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=administration,reporting",
        "spring.flyway.default-schema=administration"
})
class OrganizationParameterIsolationIntegrationTest {

    /** PostgreSQL executes the production Flyway migrations. */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("backoffice_db")
            .withUsername("backoffice")
            .withPassword("backoffice");

    private final ParameterDefinitionService definitionService;
    private final GlobalParameterService parameterService;
    private final AdministrativeAuditQueryService auditQueryService;
    private final ParameterAuditRows parameterAuditRows;

    /** Injects the use cases and export formatter under test. */
    @Autowired
    OrganizationParameterIsolationIntegrationTest(ParameterDefinitionService definitionService,
                                                   GlobalParameterService parameterService,
                                                   AdministrativeAuditQueryService auditQueryService,
                                                   ParameterAuditRows parameterAuditRows) {
        this.definitionService = definitionService;
        this.parameterService = parameterService;
        this.auditQueryService = auditQueryService;
        this.parameterAuditRows = parameterAuditRows;
    }

    @AfterEach
    void clearContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("Organizations create and manage same-key definitions without cross-organization reads")
    void organizationDefinitions_sameKeyAndPrivateKey_remainIsolated() {
        // GIVEN
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        bindOrganization(organizationA);
        definitionService.createDefinition(definition("org.shared", "A value"), "SYSTEM_SEED");
        definitionService.createDefinition(definition("org.private.a", "A only"), "SYSTEM_SEED");
        bindOrganization(organizationB);
        definitionService.createDefinition(definition("org.shared", "B value"), "SYSTEM_SEED");
        bindOrganization(organizationA);
        parameterService.update("org.shared", UpdateParameterRequestDto.builder()
                .value("A changed")
                .reason("A only")
                .build(), null, "SYSTEM_SEED");

        // WHEN
        bindOrganization(organizationB);
        ParameterResponseDto valueForB = parameterService.findEffectiveByKey("org.shared");
        List<ParameterDefinitionResponseDto> definitionsForB = definitionService.getAllDefinitions();
        ParameterResponseDto valueForA = readFor(organizationA, "org.shared");

        // THEN
        assertThat(valueForB.getValue()).isEqualTo("B value");
        assertThat(valueForB.getOrganizationId()).isEqualTo(organizationB);
        assertThat(valueForA.getValue()).isEqualTo("A changed");
        assertThat(definitionsForB).extracting(ParameterDefinitionResponseDto::getParamKey)
                .contains("org.shared").doesNotContain("org.private.a");
        bindOrganization(organizationB);
        assertThatThrownBy(() -> definitionService.getDefinitionByKey("org.private.a"))
                .isInstanceOf(ParameterNotFoundException.class);
        assertThatThrownBy(() -> parameterService.findHistoryByKey("org.private.a", new PageQueryDto()))
                .isInstanceOf(ParameterNotFoundException.class);
        ParameterResponseDto deletedForB = parameterService.deleteByKey("org.shared", "SYSTEM_SEED");
        assertThat(deletedForB.getStatus()).isEqualTo("DEPRECATED");
        assertThatThrownBy(() -> parameterService.findEffectiveByKey("org.shared"))
                .isInstanceOf(ParameterNotFoundException.class);
        assertThat(readFor(organizationA, "org.shared").getValue()).isEqualTo("A changed");
    }

    @Test
    @DisplayName("Organization updates, history, audit and export stay in the owning organization")
    void organizationUpdate_historyAuditAndExport_areOrganizationScoped() {
        // GIVEN
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        bindOrganization(organizationA);
        definitionService.createDefinition(definition("org.audit.a", "A value"), "SYSTEM_SEED");
        bindOrganization(organizationB);
        definitionService.createDefinition(definition("org.audit.b", "B value"), "SYSTEM_SEED");
        bindOrganization(organizationA);
        UpdateParameterRequestDto update = UpdateParameterRequestDto.builder()
                .value("A changed")
                .reason("A only")
                .build();
        parameterService.update("org.audit.a", update, null, "SYSTEM_SEED");

        // WHEN
        bindOrganization(organizationB);
        List<ParameterHistoryResponseDto> historyForB =
                parameterService.findHistoryByKey("org.audit.b", new PageQueryDto()).getContent();
        AuditPageDto auditForAKeyFromB = auditQueryService.findAuditEvents(AuditQueryDto.builder()
                .resource("org.audit.a").limit(10).offset(0).build());
        List<List<String>> exportForAKeyFromB = parameterAuditRows.build(
                AuditHistoryFilter.of("org.audit.a", null, List.of(), null, null), organizationB);

        // THEN
        assertThat(historyForB).hasSize(1);
        assertThat(auditForAKeyFromB.getTotal()).isZero();
        assertThat(exportForAKeyFromB).isEmpty();
        assertThat(readFor(organizationB, "org.audit.b").getValue()).isEqualTo("B value");
    }

    @Test
    @DisplayName("History pages keep previous_value across the page boundary and never leak another organization")
    void organizationHistory_pagedAcrossBoundary_keepsPreviousValueAndIsolation() {
        // GIVEN: organization A with three versions (create + two updates), organization B with its own one
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        bindOrganization(organizationA);
        definitionService.createDefinition(definition("org.paged.history", "v1"), "SYSTEM_SEED");
        parameterService.update("org.paged.history", UpdateParameterRequestDto.builder()
                .value("v2").reason("second").build(), null, "SYSTEM_SEED");
        parameterService.update("org.paged.history", UpdateParameterRequestDto.builder()
                .value("v3").reason("third").build(), null, "SYSTEM_SEED");
        bindOrganization(organizationB);
        definitionService.createDefinition(definition("org.paged.history", "b1"), "SYSTEM_SEED");

        // WHEN
        bindOrganization(organizationA);
        PageDto<ParameterHistoryResponseDto> firstPage = parameterService.findHistoryByKey(
                "org.paged.history", PageQueryDto.builder().page(0).size(2).build());
        PageDto<ParameterHistoryResponseDto> secondPage = parameterService.findHistoryByKey(
                "org.paged.history", PageQueryDto.builder().page(1).size(2).build());
        PageDto<ParameterHistoryResponseDto> pastEnd = parameterService.findHistoryByKey(
                "org.paged.history", PageQueryDto.builder().page(5).size(2).build());

        // THEN
        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.getContent()).extracting(ParameterHistoryResponseDto::getValue)
                .containsExactly("v3", "v2");
        assertThat(firstPage.getContent()).extracting(ParameterHistoryResponseDto::getPreviousValue)
                .containsExactly("v2", "v1");
        assertThat(secondPage.getContent()).extracting(ParameterHistoryResponseDto::getValue)
                .containsExactly("v1");
        assertThat(pastEnd.getContent()).isEmpty();
        assertThat(pastEnd.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("The free text of the audit finds only the rows of the caller's organization")
    void auditFreeText_textOfAnotherOrganization_findsNothing() {
        // GIVEN: only organization A changed a parameter whose key carries the text
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        bindOrganization(organizationA);
        definitionService.createDefinition(definition("org.text.secret", "A value"), "SYSTEM_SEED");
        parameterService.update("org.text.secret", UpdateParameterRequestDto.builder()
                .value("A changed")
                .reason("A only")
                .build(), null, "SYSTEM_SEED");

        // WHEN
        AuditPageDto forA = auditQueryService.findAuditEvents(AuditQueryDto.builder().q("TEXT.SECRET").build());
        bindOrganization(organizationB);
        AuditPageDto forB = auditQueryService.findAuditEvents(AuditQueryDto.builder().q("text.secret").build());
        AuditPageDto sortedForB = auditQueryService.findAuditEvents(AuditQueryDto.builder()
                .q("secret").sort("entity_key,asc").build());

        // THEN: the text matches the key for A and for nobody else
        assertThat(forA.getTotal()).isPositive();
        assertThat(forB.getTotal()).isZero();
        assertThat(forB.getItems()).isEmpty();
        assertThat(sortedForB.getItems()).isEmpty();
    }

    private ParameterDefinitionRequestDto definition(String key, String value) {
        return ParameterDefinitionRequestDto.builder()
                .paramKey(key)
                .name(key)
                .parameterType("COURSE")
                .valueType("STRING")
                .defaultValue(value)
                .build();
    }

    private void bindOrganization(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Organization-Id", organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private ParameterResponseDto readFor(UUID organizationId, String key) {
        bindOrganization(organizationId);
        return parameterService.findEffectiveByKey(key);
    }
}
