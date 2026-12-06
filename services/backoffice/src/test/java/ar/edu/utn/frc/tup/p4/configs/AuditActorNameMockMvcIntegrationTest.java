package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.services.audit.ResolveAuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditRecorderImpl;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies MVC actor resolution before a real PostgreSQL audit transaction. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = AuditActorNameMockMvcIntegrationTest.AuditWebConfiguration.class,
        properties = "app.api.private-path=/api/backoffice")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("Audit actor names through MVC and PostgreSQL")
class AuditActorNameMockMvcIntegrationTest {

    /** Focused V178 database, matching the recorder integration tests. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withInitScript("db/audit-entry-foundation-init.sql");
    /** Test-only mutation path; parameter wiring belongs to WU-4. */
    private static final String PATH = "/api/backoffice/audit-test-mutation";
    /** Tenant asserted by the Gateway. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    /** Person asserted by the Gateway. */
    private static final String ACTOR_ID = "actor-1";
    /** Historical display name supplied by the directory. */
    private static final String ACTOR_NAME = "Ana Gomez";
    /** MVC context containing the real interceptor registration. */
    private final WebApplicationContext webContext;
    /** Reads committed audit rows, outside the business transaction. */
    private final AuditEntryRepository repository;
    /** Test cleanup bypasses the append-only delete trigger. */
    private final JdbcTemplate jdbc;
    /** Real request-local state for cleanup assertions. */
    private final AuditActorContext actorContext;
    /** Only the remote directory boundary is replaced. */
    @MockitoBean
    private AuditActorNameLookup lookup;
    /** MVC request driver using the configured handler chain. */
    private MockMvc mvc;

    /** Injects the real MVC and persistence components.
     * @param webContext MVC context
     * @param repository audit repository
     * @param jdbc direct cleanup access
     * @param actorContext request-local identity
     */
    AuditActorNameMockMvcIntegrationTest(WebApplicationContext webContext, AuditEntryRepository repository,
                                        JdbcTemplate jdbc, AuditActorContext actorContext) {
        this.webContext = webContext;
        this.repository = repository;
        this.jdbc = jdbc;
        this.actorContext = actorContext;
    }

    /** Configures the same focused migration as AuditRecorderIntegrationTest.
     * @param registry test properties
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.schemas", () -> "administration");
        registry.add("spring.flyway.default-schema", () -> "administration");
        registry.add("spring.flyway.baseline-on-migrate", () -> "true");
        registry.add("spring.flyway.baseline-version", () -> "177");
        registry.add("spring.flyway.target", () -> "178");
    }

    /** Uses the actual WebMvcConfigurer rather than standalone interceptors. */
    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(webContext).build();
    }

    /** Releases persisted fixtures and request-local state. */
    @AfterEach
    void cleanUp() {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
        actorContext.clear();
        SecurityContextHolder.clearContext();
    }

    /** Proves lookup happens before, and persistence inside, the transaction.
     * @throws Exception if MVC invocation fails
     */
    @Test
    @DisplayName("A name resolved before the transaction reaches the committed audit row")
    void update_directoryAvailable_savesResolvedName() throws Exception {
        // GIVEN
        when(lookup.namesOf(List.of(ACTOR_ID), ORGANIZATION_ID)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return Map.of(ACTOR_ID, ACTOR_NAME);
        });
        // WHEN
        performMutation();
        // THEN
        AuditEntry entry = savedEntry();
        assertEquals(ACTOR_NAME, entry.getActorName());
    }

    /** Proves a failed remote lookup cannot fail the administrative write.
     * @throws Exception if MVC invocation fails
     */
    @Test
    @DisplayName("Directory failure still returns 200 and commits an audit row without a name")
    void update_directoryThrows_savesNullName() throws Exception {
        // GIVEN
        when(lookup.namesOf(List.of(ACTOR_ID), ORGANIZATION_ID)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw new IllegalStateException("Directory unavailable");
        });
        // WHEN
        performMutation();
        // THEN
        assertNull(savedEntry().getActorName());
    }

    /** Proves valid authorized administration parameter updates resolve actor names.
     * @throws Exception if MVC invocation fails
     */
    @Test
    @DisplayName("Authorized administration parameter update resolves actor name through aspect")
    void updateAdministrationParameter_authorizedValidRequest_resolvesActorName() throws Exception {
        // GIVEN
        authenticate("ROLE_ADMIN");
        when(lookup.namesOf(List.of(ACTOR_ID), ORGANIZATION_ID)).thenReturn(Map.of(ACTOR_ID, ACTOR_NAME));

        // WHEN
        mvc.perform(put("/api/administration/parameters/PAR-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"updated\"}")
                        .header(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user")
                        .header(GatewayAuthenticationFilter.HEADER_USER_ID, ACTOR_ID)
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString()))
                .andExpect(status().isOk());

        // THEN
        assertEquals(ACTOR_NAME, savedEntry().getActorName());
    }

    /** Proves validation failures return 400 before invoking the directory lookup.
     * @throws Exception if MVC invocation fails
     */
    @Test
    @DisplayName("Invalid request body skips directory lookup")
    void updateAdministrationParameter_invalidBody_skipsDirectoryLookup() throws Exception {
        // GIVEN
        authenticate("ROLE_ADMIN");

        // WHEN
        mvc.perform(put("/api/administration/parameters/PAR-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"\"}")
                        .header(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user")
                        .header(GatewayAuthenticationFilter.HEADER_USER_ID, ACTOR_ID)
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString()))
                .andExpect(status().isBadRequest());

        // THEN
        verifyNoInteractions(lookup);
        assertEquals(0, repository.count());
        assertNull(actorContext.getActorId());
    }

    /** Proves @PreAuthorize denials return 403 before invoking the directory lookup.
     * @throws Exception if MVC invocation fails
     */
    @Test
    @DisplayName("Denied caller skips directory lookup")
    void updateAdministrationParameter_deniedRole_skipsDirectoryLookup() throws Exception {
        // GIVEN
        authenticate("ROLE_STUDENT");

        // WHEN
        mvc.perform(put("/api/administration/parameters/PAR-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"updated\"}")
                        .header(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user")
                        .header(GatewayAuthenticationFilter.HEADER_USER_ID, ACTOR_ID)
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString()))
                .andExpect(status().isForbidden());

        // THEN
        verifyNoInteractions(lookup);
        assertEquals(0, repository.count());
        assertNull(actorContext.getActorId());
    }

    /** Proves unaudited endpoints never call the directory lookup.
     * @throws Exception if MVC invocation fails
     */
    @Test
    @DisplayName("Unaudited validation endpoint skips directory lookup")
    void validateParameter_unauditedEndpoint_skipsDirectoryLookup() throws Exception {
        // GIVEN / WHEN
        mvc.perform(post("/api/backoffice/parameters/PAR-01/validate")
                        .header(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user")
                        .header(GatewayAuthenticationFilter.HEADER_USER_ID, ACTOR_ID)
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString()))
                .andExpect(status().isOk());

        // THEN
        verifyNoInteractions(lookup);
        assertEquals(0, repository.count());
        assertNull(actorContext.getActorId());
    }

    /** Populates method-security context for PreAuthorize checks in MockMvc.
     * @param role granted authority name
     */
    private static void authenticate(String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ACTOR_ID, null,
                        List.of(new SimpleGrantedAuthority(role))));
    }

    /** Sends the trusted person and tenant headers through the MVC chain.
     * @throws Exception if MVC invocation fails
     */
    private void performMutation() throws Exception {
        mvc.perform(put(PATH)
                        .header(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user")
                        .header(GatewayAuthenticationFilter.HEADER_USER_ID, ACTOR_ID)
                        .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString()))
                .andExpect(status().isOk());
    }

    /** Checks the committed row, single lookup and request cleanup.
     * @return the single committed entry
     */
    private AuditEntry savedEntry() {
        List<AuditEntry> entries = repository.findAll();
        assertEquals(1, entries.size());
        AuditEntry entry = entries.getFirst();
        assertEquals(ACTOR_ID, entry.getActorId());
        assertEquals(ORGANIZATION_ID, entry.getOrganizationId());
        verify(lookup).namesOf(List.of(ACTOR_ID), ORGANIZATION_ID);
        verifyNoMoreInteractions(lookup);
        assertNull(actorContext.getActorId());
        assertNull(actorContext.getActorName());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        return entry;
    }

    /** Starts the real MVC, security, aspect, interceptor and persistence components. */
    @Configuration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = AuditEntry.class)
    @EnableJpaRepositories(basePackageClasses = AuditEntryRepository.class)
    @Import({AuditRecorderImpl.class, AuditSnapshotSanitizer.class, AuditCorrelationResolver.class,
            AuditActorContext.class, AuditActorNameAspect.class, AuditActorNameInterceptor.class,
            AuditActorNameWebConfig.class, MutationController.class, MutationService.class,
            SecurityExceptionAdvice.class})
    static class AuditWebConfiguration {
    }

    /** Maps method-security denials to 403 when standalone MockMvc omits the security filter chain. */
    @RestControllerAdvice
    static class SecurityExceptionAdvice {
        /** Returns HTTP 403 on access denied exceptions.
         * @param ignored exception thrown by method security
         * @return empty 403 response
         */
        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Void> handleDenied(AccessDeniedException ignored) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
    }

    /** Minimal controller exposing audited and unaudited paths. */
    @RestController
    @RequiredArgsConstructor
    static class MutationController {
        /** Transactional test business boundary. */
        private final MutationService service;

        /** Delegates the simulated mutation to its transactional service.
         * @param actorId trusted Gateway person identifier
         */
        @ResolveAuditActor
        @PutMapping(PATH)
        public void update(@RequestHeader(GatewayAuthenticationFilter.HEADER_USER_ID) String actorId) {
            service.update(actorId);
        }

        /** Simulates the secured administration parameter endpoint with validation and actor resolution.
         * @param key parameter key
         * @param actorId trusted Gateway person identifier
         * @param body validated request body
         */
        @PreAuthorize("hasRole('ADMIN')")
        @ResolveAuditActor
        @PutMapping("/api/administration/parameters/{key}")
        public void updateAdministrationParameter(@PathVariable String key,
                                                  @RequestHeader(GatewayAuthenticationFilter.HEADER_USER_ID)
                                                  String actorId,
                                                  @Valid @RequestBody UpdateBody body) {
            service.update(actorId);
        }

        /** Simulates the excluded validation endpoint without actor resolution.
         * @param key parameter key
         */
        @PostMapping("/api/backoffice/parameters/{key}/validate")
        public void validateParameter(@PathVariable String key) {
            // Unaudited read-only check.
        }
    }

    /** Minimal request payload for bean validation ordering checks. */
    @Getter
    @Setter
    @NoArgsConstructor
    static class UpdateBody {
        /** Non-blank parameter value. */
        @NotBlank
        private String value;
    }

    /** Simulates a caller-owned transaction without changing WU-4 code. */
    @RequiredArgsConstructor
    static class MutationService {
        /** Real recorder joins this service's transaction. */
        private final AuditRecorder recorder;

        /** Records the simulated change with no explicit actor name.
         * @param actorId trusted Gateway person identifier
         */
        @Transactional
        public void update(String actorId) {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            recorder.record(AuditRecord.builder().organizationId(OrganizationContext.requireOrganizationId())
                    .eventType("PARAMETER_CHANGED").entityType("PARAMETER").entityKey("PAR-01")
                    .actorKind(AuditActorKind.PERSON).actorId(actorId).actorName(null).build());
        }
    }
}
