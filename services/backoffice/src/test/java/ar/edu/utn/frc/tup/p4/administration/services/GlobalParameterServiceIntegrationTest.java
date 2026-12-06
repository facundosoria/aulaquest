package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameter;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GlobalParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.InstanceOfAssertFactories.INTEGER;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

/**
 * Integration tests of US-01 (global parameters) against a real PostgreSQL (Testcontainers).
 * Flyway runs the real migrations, so the seed, the versioning and the idempotency are exercised
 * end to end through the service. Only PostgreSQL is required: configuration events go through the
 * transactional outbox, so the test does not need Kafka (no jsonKafkaTemplate).
 *
 * <p>The catalog assertions expect the Skill Hub seed of V24 (PR #56): 23 parameters, including
 * PAR-03/06/07/12/24 and the PAR-14 {@code {average, dimension}} shape. V24 must be in
 * {@code develop} before this test runs.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.flyway.enabled=true",
        "spring.flyway.schemas=administration,reporting",
        "spring.flyway.default-schema=administration"
})
class GlobalParameterServiceIntegrationTest {

    /**
     * PostgreSQL container shared by all the tests of this class.
     */
    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("backoffice_db")
            .withUsername("backoffice")
            .withPassword("backoffice");

    /**
     * Use case port under test.
     */
    private final GlobalParameterService parameterService;

    /**
     * Repository used to verify the persisted state after a change.
     */
    private final GlobalParameterRepository globalParameterRepository;

    /**
     * Repository used to verify the override stored for the organization.
     */
    private final OrganizationParameterRepository organizationParameterRepository;

    /** Repository used to verify immutable organization parameter history. */
    private final OrganizationParameterHistoryRepository organizationParameterHistoryRepository;

    /** Repository used to verify strictly organization-scoped audit writes. */
    private final AuditEntryRepository auditEntryRepository;

    /**
     * Constructor injection follows the strict injection standard of the
     * project; JUnit needs the {@code @Autowired} for the SpringExtension.
     *
     * @param parameterService          use case port under test
     * @param globalParameterRepository repository used to verify the persisted state
     * @param organizationParameterRepository organization override repository
     * @param organizationParameterHistoryRepository organization history repository
     * @param auditEntryRepository audit entry repository
     */
    @Autowired
    GlobalParameterServiceIntegrationTest(GlobalParameterService parameterService,
                                         GlobalParameterRepository globalParameterRepository,
                                         OrganizationParameterRepository organizationParameterRepository,
                                         OrganizationParameterHistoryRepository organizationParameterHistoryRepository,
                                         AuditEntryRepository auditEntryRepository) {
        this.parameterService = parameterService;
        this.globalParameterRepository = globalParameterRepository;
        this.organizationParameterRepository = organizationParameterRepository;
        this.organizationParameterHistoryRepository = organizationParameterHistoryRepository;
        this.auditEntryRepository = auditEntryRepository;
    }

    /**
     * Runs every test as the Gateway would call an organization user: the organization header
     * of the request decides which configuration the service reads and writes.
     */
    @BeforeEach
    void setOrganizationContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER,
                TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearOrganizationContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Builds a valid update request.
     *
     * @param value new value of the parameter
     * @return the update request
     */
    private UpdateParameterRequestDto request(int value) {
        return UpdateParameterRequestDto.builder()
                .value(value)
                .reason("Adjustment agreed upon in faculty meeting")
                .build();
    }

    /**
     * GET catalog: the seed must expose the 23 parameters of the Skill Hub alignment (V24),
     * including the ones that were once considered external (PAR-03/06/07/12/24), plus PAR-27 (V43).
     * PAR-26 (V34) is seeded too, but the catalog leaves it out: SYS-06 edits it.
     */
    @Test
    @DisplayName("The seeded catalog exposes 24 parameters and leaves out PAR-26, which SYS-06 edits")
    void findAll_seededCatalog_returnsTwentyFourParametersWithoutPar26() {
        // GIVEN the Flyway seed ran on the PostgreSQL container

        // WHEN
        PageDto<ParameterResponseDto> page = parameterService.findAll(new ParameterCatalogQueryDto());
        List<ParameterResponseDto> catalog = page.getContent();

        // THEN
        assertThat(catalog).hasSize(24);
        assertThat(page.getTotalElements()).isEqualTo(24);
        assertThat(page.getTotalPages()).isEqualTo(1);
        assertThat(catalog).extracting(ParameterResponseDto::getKey)
                .contains("PAR-01", "PAR-13", "PAR-03", "PAR-06", "PAR-07", "PAR-12", "PAR-24", "PAR-27")
                .doesNotContain("PAR-26")
                .isSorted();
    }

    /**
     * PAR-26 is hidden from the catalog but still served by key: users-service reads it
     * there and SYS-06 saves it through the same service.
     */
    @Test
    @DisplayName("PAR-26 without an organization override resolves as unrestricted")
    void findByKey_institutionalDomainsWithoutOverride_returnsEmptyList() {
        // GIVEN a new organization with no PAR-26 override
        UUID organizationId = UUID.randomUUID();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        // WHEN
        ParameterResponseDto result = parameterService.findByKey("PAR-26");

        // THEN
        assertThat(result.getKey()).isEqualTo("PAR-26");
        assertThat(result.getValue()).isEqualTo(List.of());
        assertThat(result.getVersion()).isEqualTo(2);
        assertThat(result.getOrganizationId()).isEqualTo(organizationId);
    }

    @Test
    @DisplayName("PAR-26 read without organization (users-service) answers the empty platform list, not 404")
    void findByKey_institutionalDomainsWithoutOrganization_returnsEmptyPlatformList() {
        // GIVEN a service request without X-Organization-Id
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));

        // WHEN
        ParameterResponseDto result = parameterService.findByKey("PAR-26");

        // THEN
        assertThat(result.getKey()).isEqualTo("PAR-26");
        assertThat(result.getValue()).isEqualTo(List.of());
        assertThat(result.getVersion()).isEqualTo(2);
        assertThat(result.getOrganizationId()).isNull();
    }

    @Test
    @DisplayName("Duplicate organization creation events leave one PAR-26 history row")
    void initializeOrganizationDomains_duplicateEvent_isIdempotent() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();

        // WHEN
        parameterService.initializeOrganizationDomains(organizationId, List.of());
        parameterService.initializeOrganizationDomains(organizationId, List.of("frc.utn.edu.ar"));

        // THEN
        assertThat(organizationParameterRepository.findByOrganizationIdAndParamKey(organizationId, "PAR-26"))
                .get().extracting(OrganizationParameter::getValue).isEqualTo(List.of());
        // AND the override starts above the platform PAR-26 version (2 since V166)
        assertThat(organizationParameterRepository.findByOrganizationIdAndParamKey(organizationId, "PAR-26"))
                .get().extracting(OrganizationParameter::getVersion).isEqualTo(3);
        assertThat(organizationParameterHistoryRepository
                .findAllByOrganizationIdAndParamKeyOrderByVersionAsc(organizationId, "PAR-26"))
                .hasSize(1);
        List<AuditEntry> auditRows = auditEntryRepository.findAll().stream()
                .filter(entry -> organizationId.equals(entry.getOrganizationId()))
                .toList();
        assertThat(auditRows).hasSize(1);
        assertThat(auditRows.getFirst().getActorKind()).isEqualTo("SYSTEM");
        assertThat(auditRows.getFirst().getActorId()).isEqualTo("SYSTEM");
        assertThat(auditRows.getFirst().getEntityKey()).isEqualTo("PAR-26");
    }

    /** Platform-level parameter updates must not write organization audit entries. */
    @Test
    @DisplayName("Platform parameter update without organization context writes zero audit rows")
    void update_platformParameterWithoutOrganization_writesZeroAuditRows() {
        // GIVEN
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        long auditCountBefore = auditEntryRepository.count();
        Object originalValue = globalParameterRepository.findByParamKey("PAR-13").orElseThrow().getValue();

        // WHEN
        try {
            parameterService.update("PAR-13", request(5),
                    "idem-platform-update-" + UUID.randomUUID(), "usr-admin-8831");

            // THEN
            assertThat(auditEntryRepository.count()).isEqualTo(auditCountBefore);
        } finally {
            parameterService.update("PAR-13",
                    UpdateParameterRequestDto.builder()
                            .value(originalValue).reason("Restore platform baseline").build(),
                    "idem-platform-restore-" + UUID.randomUUID(), "usr-admin-8831");
        }
    }

    /**
     * GET PAR-14: after V24 the tolerance uses the Skill Hub average/dimension shape.
     */
    @Test
    @DisplayName("PAR-14 is seeded with the average/dimension shape of Skill Hub")
    void findByKey_toleranceParameter_returnsAverageShape() {
        // GIVEN the migrated seed

        // WHEN
        ParameterResponseDto result = parameterService.findByKey("PAR-14");

        // THEN
        assertThat(result.getValue())
                .asInstanceOf(MAP)
                .containsKeys("average", "dimension")
                .extractingByKey("average", INTEGER).isEqualTo(5);
        assertThat(result.getValue())
                .asInstanceOf(MAP)
                .extractingByKey("dimension", INTEGER).isEqualTo(10);
    }

    /**
     * GET PAR-12: V24 seeds the lives and V31 renames their keys to snake_case
     * as a new version (issue #164).
     */
    @Test
    @DisplayName("PAR-12 is served with the initial_lives/max_lives keys, as version 2")
    void findByKey_livesParameter_returnsInitialAndMaxLivesShape() {
        // GIVEN the migrated seed

        // WHEN
        ParameterResponseDto result = parameterService.findByKey("PAR-12");

        // THEN
        assertThat(result.getValue())
                .asInstanceOf(MAP)
                .containsOnlyKeys("initial_lives", "max_lives")
                .extractingByKey("initial_lives", INTEGER).isEqualTo(3);
        assertThat(result.getValue())
                .asInstanceOf(MAP)
                .extractingByKey("max_lives", INTEGER).isEqualTo(3);
        assertThat(result.getVersion()).isEqualTo(2);
    }

    /**
     * GET one parameter: PAR-16 is untouched by the update tests, so its seed value remains stable.
     */
    @Test
    @DisplayName("findByKey PAR-16 returns its seeded value and version 1")
    void findByKey_existingParameter_returnsItsValueAndVersion() {
        // GIVEN a seeded parameter

        // WHEN
        ParameterResponseDto result = parameterService.findByKey("PAR-16");

        // THEN
        assertThat(result.getKey()).isEqualTo("PAR-16");
        assertThat(result.getValue()).isEqualTo(5);
        assertThat(result.getVersion()).isEqualTo(1);
    }

    /**
     * PUT PAR-13: the version is incremented and the change is persisted.
     */
    @Test
    @DisplayName("update PAR-13 increments the version and persists the new value")
    void update_validRequest_incrementsVersionAndPersists() {
        // GIVEN a seeded parameter and its current version
        String idempotencyKey = "idem-us-01-inc-" + UUID.randomUUID();
        GlobalParameter sharedBefore = globalParameterRepository.findByParamKey("PAR-13").orElseThrow();

        // WHEN an ADMIN updates PAR-13 with a valid request
        ParameterResponseDto result = parameterService.update("PAR-13", request(5), idempotencyKey,
                "usr-admin-8831");

        // THEN the change is stored as the override of the organization and the shared row stays as it was
        assertThat(result.getKey()).isEqualTo("PAR-13");
        assertThat(result.getValue()).isEqualTo(5);

        OrganizationParameter override = organizationParameterRepository
                .findByOrganizationIdAndParamKey(TestOrganizations.ORGANIZATION_ID, "PAR-13").orElseThrow();
        assertThat(override.getVersion()).isEqualTo(result.getVersion());
        assertThat(override.getUpdatedBy()).isEqualTo("usr-admin-8831");
        assertThat(override.getUpdatedAt()).isNotNull();

        GlobalParameter shared = globalParameterRepository.findByParamKey("PAR-13").orElseThrow();
        assertThat(shared.getValue()).isEqualTo(sharedBefore.getValue());
        assertThat(shared.getVersion()).isEqualTo(sharedBefore.getVersion());
    }

    /**
     * PUT with the same Idempotency-Key must return the cached result without a new version.
     */
    @Test
    @DisplayName("update with the same Idempotency-Key does not create another version")
    void update_sameIdempotencyKey_returnsCachedResultWithoutNewVersion() {
        // GIVEN an update already performed with an Idempotency-Key
        String idempotencyKey = "idem-us-01-cache-" + UUID.randomUUID();
        ParameterResponseDto initial = parameterService.update("PAR-13", request(5), idempotencyKey,
                "usr-admin-8831");

        // WHEN the same key is replayed
        ParameterResponseDto cached = parameterService.update("PAR-13", request(5), idempotencyKey,
                "usr-admin-8831");

        // THEN the cached result is returned without a new version
        assertThat(cached.getKey()).isEqualTo("PAR-13");
        assertThat(cached.getValue()).isEqualTo(5);
        assertThat(cached.getVersion()).isEqualTo(initial.getVersion());
    }

    /**
     * PUT with a value out of range must be rejected by the domain validation.
     */
    @Test
    @DisplayName("update PAR-13 with value 0 throws InvalidParameterValueException")
    void update_outOfRangeValue_throwsInvalidParameterValueException() {
        // GIVEN an invalid value for a positive-integer parameter

        // WHEN an update with the invalid value is attempted
        Throwable thrown = catchThrowable(() -> parameterService.update("PAR-13", request(0),
                "idem-us-01-invalid-" + UUID.randomUUID(), "usr-admin-8831"));

        // THEN the domain validation rejects the value
        assertThat(thrown)
                .isInstanceOf(InvalidParameterValueException.class)
                .hasMessage("Value for PAR-13 must be an integer between 1 and 2147483647");
    }

    /**
     * GET of an unknown key must throw ParameterNotFoundException.
     */
    @Test
    @DisplayName("findByKey of an unknown key throws ParameterNotFoundException")
    void findByKey_unknownKey_throwsParameterNotFoundException() {
        // GIVEN a key that does not exist in the registry

        // WHEN the registry is queried for it
        Throwable thrown = catchThrowable(() -> parameterService.findByKey("PAR-99"));

        // THEN a ParameterNotFoundException is raised
        assertThat(thrown)
                .isInstanceOf(ParameterNotFoundException.class)
                .hasMessageContaining("Parameter not found with key: PAR-99");
    }
}
