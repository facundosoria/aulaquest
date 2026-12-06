package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorAiEvidenceRecorder;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorInteractionStore;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorMessageService;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorReferenceSolutionResolver;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorTranscriptService;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.web.TutorMessageController;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real tutor reservation and execution through MVC, gateway identity and the authorization starter. */
@WebMvcTest(TutorMessageController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        TutorMessageService.class, TutorInteractionStore.class})
class TutorOrganizationHttpTest {
    private static final UUID USER = UUID.fromString("70000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("70000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("70000000-0000-4000-8000-000000000003");
    private static final String ATTEMPT = "attempt";
    private static final String CONTENT = "How do I start?";
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @Autowired private TutorInteractionStore store;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private AttemptJpaRepository attempts;
    @MockitoBean private TutorInteractionRepository interactions;
    @MockitoBean private PracticalChallengeCatalog catalog;
    @MockitoBean private TutorMessageClient client;
    @MockitoBean private TutorTranscriptService transcripts;
    @MockitoBean private TutorReferenceSolutionResolver references;
    @MockitoBean private TutorAiEvidenceRecorder evidence;
    @MockitoBean private EntityManager entityManager;
    @MockitoBean private ar.edu.utn.frc.tup.p4.tutor.application.TutorHintLadder hintLadder;
    @MockitoBean private ar.edu.utn.frc.tup.p4.tutor.application.TutorChallengeContextBuilder challengeContext;
    private Map<UUID, TutorInteractionEntity> records;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration {
        @Bean Clock clock() { return Clock.systemUTC(); }
    }

    @BeforeEach
    void setup() {
        org.mockito.Mockito.when(hintLadder.decide(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new ar.edu.utn.frc.tup.p4.tutor.application.TutorHintLadder.Decision(1, 0, false));
        authz.setMode(AuthzProperties.Mode.ON);
        mode(MultiOrgMode.ON);
        records = new HashMap<>();
        when(attempts.findByIdWithChallengeForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt(OWN, USER.toString())));
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(OWN, USER.toString())));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt(OWN, USER.toString())));
        when(interactions.findById(any())).thenAnswer(call -> Optional.ofNullable(records.get(call.getArgument(0))));
        when(interactions.findByIdForUpdate(any())).thenAnswer(call -> Optional.ofNullable(records.get(call.getArgument(0))));
        when(interactions.saveAndFlush(any())).thenAnswer(call -> {
            TutorInteractionEntity row = call.getArgument(0);
            records.put(row.getId(), row);
            return row;
        });
        when(interactions.save(any())).thenAnswer(call -> call.getArgument(0));
        when(catalog.typeOf(any())).thenReturn(ChallengeType.BUG_HUNTING);
        when(references.resolve(any())).thenAnswer(call -> call.getArgument(0));
        when(client.sendMessage(any(), any())).thenReturn(new TutorMessage("Check the base case.", TutorState.COMPLETED, "conversation"));
    }

    @Test
    void ownOrganizationCanReserveCallProviderAndRecordTranscript() throws Exception {
        mvc.perform(request(OWN)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Check the base case."));
        assertThat(records).hasSize(1);
        verify(client).sendMessage(any(), any());
        verify(transcripts).appendExchange(any(), any(), any());
    }

    @Test
    void foreignAndMissingAttemptsHaveTheSameProblemBeforeReservation() throws Exception {
        String foreign = mvc.perform(request(FOREIGN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(endsWith("/route-not-found"))).andReturn().getResponse().getContentAsString();
        when(attempts.findByIdWithChallengeForUpdate(ATTEMPT)).thenReturn(Optional.empty());
        String missing = mvc.perform(request(OWN)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(foreign.replaceAll("\"timestamp\":\"[^\"]*\"", ""))
                .isEqualTo(missing.replaceAll("\"timestamp\":\"[^\"]*\"", ""));
        assertNoEffects();
    }

    @Test
    void missingOrganizationIsDeniedBeforeReservation() throws Exception {
        authz.setMode(AuthzProperties.Mode.OFF);
        mvc.perform(request(null)).andExpect(status().isForbidden());
        assertNoEffects();
    }

    @Test
    void organizationIsRevalidatedBeforeProviderExecution() throws Exception {
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(FOREIGN, USER.toString())));
        mvc.perform(request(OWN)).andExpect(status().isNotFound());
        verifyNoInteractions(client, references, transcripts, evidence);
    }

    @Test
    void organizationIsRevalidatedBeforeTranscriptMutation() throws Exception {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt(FOREIGN, USER.toString())));
        mvc.perform(request(OWN)).andExpect(status().isNotFound());
        verify(client).sendMessage(any(), any());
        verifyNoInteractions(transcripts);
        verify(interactions, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(MultiOrgMode.class)
    void ownershipRemainsRequiredInEveryMode(MultiOrgMode mode) throws Exception {
        mode(mode);
        when(attempts.findByIdWithChallengeForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt(OWN, "another-student")));
        mvc.perform(request(OWN)).andExpect(status().isForbidden());
        assertNoEffects();
    }

    @ParameterizedTest
    @EnumSource(value = MultiOrgMode.class, names = {"OFF", "SHADOW"})
    void offAndShadowRetainLegacyAccess(MultiOrgMode mode) throws Exception {
        mode(mode);
        mvc.perform(request(FOREIGN)).andExpect(status().isNotFound());
        verifyNoInteractions(client, transcripts, references, evidence);
    }

    @ParameterizedTest
    @EnumSource(MultiOrgMode.class)
    void completedReplayStillChecksThePersistedOrganization(MultiOrgMode mode) {
        mode(mode);
        var request = new TutorInteractionRequest(ATTEMPT, USER.toString(), CONTENT, UUID.randomUUID(), null, null);
        var command = new TutorMessageCommand(ATTEMPT, "challenge", null, USER.toString(), ChallengeType.BUG_HUNTING,
                TutorRiskLevel.HIGH, CONTENT, "conversation", null);
        var row = new TutorInteractionEntity(request, command);
        row.complete(new TutorMessage("Stored answer", TutorState.COMPLETED, "conversation"));
        records.put(row.getId(), row);
        var servlet = new MockHttpServletRequest();
        servlet.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        servlet.addHeader(IdentityHeaders.USER_ID, USER.toString());
        servlet.addHeader(IdentityHeaders.ORGANIZATION_ID, FOREIGN.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(servlet));
        try {
            assertThatThrownBy(() -> store.reserve(request)).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> store.execute(request)).isInstanceOf(ResourceNotFoundException.class);
            servlet.removeHeader(IdentityHeaders.ORGANIZATION_ID);
            servlet.addHeader(IdentityHeaders.ORGANIZATION_ID, OWN.toString());
            store.reserve(request);
            assertThat(store.execute(request).replay().message()).isEqualTo("Stored answer");
            verifyNoInteractions(client, transcripts, references, evidence);
            verify(interactions, never()).saveAndFlush(any());
            verify(interactions, never()).save(any());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private void assertNoEffects() {
        assertThat(records).isEmpty();
        verify(interactions, never()).saveAndFlush(any());
        verify(interactions, never()).save(any());
        verifyNoInteractions(client, references, transcripts, evidence);
    }

    private void mode(MultiOrgMode mode) {
        when(organizations.enforced()).thenReturn(mode == MultiOrgMode.ON);
        when(organizations.shadow()).thenReturn(mode == MultiOrgMode.SHADOW);
    }

    private AttemptEntity attempt(UUID organization, String owner) {
        return AttemptEntity.builder().id(ATTEMPT).studentId(owner).organizationId(organization)
                .llmAllowed(true)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").build()).build();
    }

    private MockHttpServletRequestBuilder request(UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization == null ? OWN : organization,
                1, Set.of("practical-challenge.tutor.write")));
        var request = post("/api/practical-challenge/attempts/" + ATTEMPT + "/tutor/messages")
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"" + CONTENT + "\"}")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, USER.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
        return organization == null ? request : request.header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }
}
