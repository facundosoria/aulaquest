package ar.edu.utn.frc.tup.p4.publication.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionValidationService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationEvidenceSource;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.application.RuntimeDigests;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.ConfiguredRuntimeDigests;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationProperties;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The freeze endpoint end to end over the real service, evidence source and digest adapter: the digest source
 * decides whether anything is frozen, and nothing is frozen by default.
 */
@WebMvcTest(PublicationController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class, PublicationRuntimeDigestHttpTest.Wiring.class})
class PublicationRuntimeDigestHttpTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID FOREIGN = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final String PATH = "/api/practical-challenge/publications/freeze?organization_id=" + OWNER;
    private static final String SCOPE = "MS, practical-challenge.publication.freeze";
    private static final String DIGEST = "sha256:" + "d".repeat(64);
    private static final String BODY = "{\"challenge_id\": \"c1\", \"operation_id\": \"op-1\","
            + " \"draft_revision\": \"draft-1\", \"requested_by\": \"prof-1\"}";
    private static final CompositionLimits LIMITS = new CompositionLimits(6);
    private static final AtomicReference<MockEnvironment> ENVIRONMENT = new AtomicReference<>();
    private static final AtomicReference<PublicationProperties> PROPERTIES = new AtomicReference<>();
    private static final InMemoryStore STORE = new InMemoryStore();

    @Autowired
    private MockMvc mockMvc;

    /** The real publication stack, with the settings each test sets before its first request. */
    @TestConfiguration
    @EnableWebSecurity
    static class Wiring {

        @Bean
        PublicationFreezeService freezes() {
            RuntimeDigests digests = runtime -> new ConfiguredRuntimeDigests(PROPERTIES.get(), ENVIRONMENT.get())
                    .verifiedDigest(runtime);
            CompositionCapabilityService capabilities = new CompositionCapabilityService(
                    definition -> Optional.empty(), LIMITS);
            ComponentTemplateSources templates = mock(ComponentTemplateSources.class);
            when(templates.resolve(any(), any(), any())).thenReturn(TemplateSource.unavailable("NO_SOURCE", "none"));
            CanonicalTemplate canonical = new CanonicalTemplate(
                    new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), "a".repeat(40),
                            "b".repeat(40)),
                    List.of(new WorkspaceFile(".tpi/composition.json",
                            fixture("two-java-backends.json").replace("HTTP_SERVICE", "CONSOLE")),
                            new WorkspaceFile("tests/composition-evaluation.json",
                                    fixture("two-java-backends.evaluation.json"))));
            PublicationEvidenceSource evidence = new PublicationEvidenceSource(
                    (challengeId, professorId) -> canonical,
                    new CompositionValidationService(capabilities, LIMITS), templates, digests);
            PublicationStore store = STORE;
            PublicationService service = new PublicationService(store,
                    Clock.fixed(Instant.parse("2026-10-28T00:00:00Z"), ZoneOffset.UTC));
            return new PublicationFreezeService(() -> PROPERTIES.get().isFreezeEnabled(), evidence, service, store,
                    (challengeId, organizationId) -> "c1".equals(challengeId) && OWNER.equals(organizationId),
                    (challengeId, seen, files) -> List.of());
        }
    }

    private static String fixture(String name) {
        try (InputStream stream = PublicationRuntimeDigestHttpTest.class
                .getResourceAsStream("/composition/" + name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static HttpHeaders service() {
        return service(OWNER);
    }

    private static HttpHeaders service(UUID organization) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "motor");
        headers.add(IdentityHeaders.SERVICE_SCOPES, SCOPE);
        headers.add("X-Delegated-User", "prof-1");
        headers.add(IdentityHeaders.ORGANIZATION_ID, organization.toString());
        return headers;
    }

    private ResultActions freezeAs(UUID organization) throws Exception {
        return mockMvc.perform(post("/api/practical-challenge/publications/freeze?organization_id=" + organization)
                .headers(service(organization)).contentType(MediaType.APPLICATION_JSON).content(BODY));
    }

    private static void configure(boolean enabled, MockEnvironment environment) {
        PublicationProperties properties = new PublicationProperties();
        properties.setFreezeEnabled(enabled);
        PROPERTIES.set(properties);
        ENVIRONMENT.set(environment);
        STORE.saved.set(null);
    }

    private ResultActions freeze() throws Exception {
        return mockMvc.perform(post(PATH).headers(service()).contentType(MediaType.APPLICATION_JSON).content(BODY));
    }

    @Test
    void theDefaultConfigurationFreezesNothing() throws Exception {
        configure(false, new MockEnvironment().withProperty("app.assessment.stack.toolchain-alias", "maven")
                .withProperty("app.assessment.stack.image", "maven@" + DIGEST));

        freeze().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.diagnostics[0].code").value("PUBLICATION_FREEZE_DISABLED"))
                .andExpect(jsonPath("$.publication").doesNotExist());
    }

    @Test
    void enabledWithoutAnyVerifiedDigestIsRefusedFailClosed() throws Exception {
        configure(true, new MockEnvironment());

        freeze().andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.diagnostics[0].code").value("RUNTIME_DIGEST_UNVERIFIED"))
                .andExpect(jsonPath("$.publication").doesNotExist());
    }

    @Test
    void aMalformedStackImageIsRefusedFailClosed() throws Exception {
        configure(true, new MockEnvironment().withProperty("app.assessment.stack.toolchain-alias", "maven")
                .withProperty("app.assessment.stack.image", "maven:3.9"));

        freeze().andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.diagnostics[0].code").value("RUNTIME_DIGEST_UNVERIFIED"));
    }

    @Test
    void aPinnedStackImageFreezesWithItsDigestAndAReplayIsStable() throws Exception {
        configure(true, new MockEnvironment().withProperty("app.assessment.stack.toolchain-alias", "maven")
                .withProperty("app.assessment.stack.image", "maven@" + DIGEST));

        freeze().andExpect(status().isCreated())
                .andExpect(jsonPath("$.publication.runtime_digests[0].runtime_ref").value("java"))
                .andExpect(jsonPath("$.publication.runtime_digests[0].runtime_digest").value(DIGEST));
        freeze().andExpect(status().isOk())
                .andExpect(jsonPath("$.publication.runtime_digests[1].runtime_digest").value(DIGEST));
        assertThat(PROPERTIES.get().getRuntimeDigests()).isEmpty();
    }

    @Test
    void aForeignOrganizationCannotFreezeNorReplayAnotherOrganizationsPublication() throws Exception {
        configure(true, new MockEnvironment().withProperty("app.assessment.stack.toolchain-alias", "maven")
                .withProperty("app.assessment.stack.image", "maven@" + DIGEST));
        freeze().andExpect(status().isCreated());
        StoredPublication owned = STORE.saved.get();

        // Same operation and draft_revision: without the tenant check this would replay the owner's publication.
        freezeAs(FOREIGN).andExpect(status().isNotFound()).andExpect(jsonPath("$.publication").doesNotExist());
        assertThat(STORE.saved.get()).isSameAs(owned);

        configure(true, new MockEnvironment().withProperty("app.assessment.stack.toolchain-alias", "maven")
                .withProperty("app.assessment.stack.image", "maven@" + DIGEST));
        freezeAs(FOREIGN).andExpect(status().isNotFound());
        assertThat(STORE.saved.get()).isNull();
    }

    /** Keeps the newest publication of the one challenge these tests publish. */
    private static final class InMemoryStore implements PublicationStore {

        private final AtomicReference<StoredPublication> saved = new AtomicReference<>();

        @Override
        public Optional<StoredPublication> findByOperation(String challengeId, String operationId) {
            return Optional.ofNullable(saved.get()).filter(item -> item.operationId().equals(operationId));
        }

        @Override
        public Optional<StoredPublication> findLatest(String challengeId) {
            return Optional.ofNullable(saved.get());
        }

        @Override
        public List<StoredPublication> findAll(String challengeId) {
            return findLatest(challengeId).stream().toList();
        }

        @Override
        public StoredPublication save(StoredPublication publication) {
            saved.set(publication);
            return publication;
        }
    }
}
