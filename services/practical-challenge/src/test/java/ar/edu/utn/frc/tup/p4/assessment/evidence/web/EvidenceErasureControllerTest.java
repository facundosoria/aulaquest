package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceErasureService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceErasureRepository;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.OrganizationProperties;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real gateway filter and method security, with the actual reason validation service. */
@WebMvcTest(value = EvidenceErasureController.class, properties = "app.organization.multi-org-mode=on")
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EvidenceErasureService.class, EvidenceExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class})
class EvidenceErasureControllerTest {

    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID EVENT = UUID.randomUUID();
    private static final UUID AUDIT = UUID.randomUUID();
    private static final String ACTOR = "30000000-0000-4000-8000-000000000002";
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final UUID FOREIGN_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final String REASON = "CREDENTIAL_EXPOSURE";
    private static final String BODY = "{\"reason\":\"" + REASON + "\"}";
    private static final String URL = "/api/practical-challenge/assessment/attempts/" + ATTEMPT
            + "/evidence/events/" + EVENT + "/erasure";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private EvidenceErasureService service;

    @Autowired
    private AuthzProperties authzProperties;

    @MockitoBean
    private AttemptJpaRepository attempts;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private EvidenceErasureRepository repository;

    /** Enables the Boot 4 security web slice, including method authorization. */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties(OrganizationProperties.class)
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void providesTheTargetAttempt() {
        when(attempts.findById(ATTEMPT.toString())).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT.toString()).organizationId(ORGANIZATION).build()));
    }

    @AfterEach
    void restoresTheAuthorizationMode() {
        authzProperties.setMode(AuthzProperties.Mode.OFF);
        SecurityContextHolder.clearContext();
    }

    @Test
    void usesTheAuthenticatedActorAndReturnsTheAuditReference() throws Exception {
        when(repository.erase(ATTEMPT, EVENT, ACTOR, REASON)).thenReturn(AUDIT);
        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.erased").value(true))
                .andExpect(jsonPath("$.erasure_event_id").value(AUDIT.toString()));
        verify(repository).erase(ATTEMPT, EVENT, ACTOR, REASON);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR", "ROLE_ADMIN", ""})
    void refusesEveryIdentityWithoutTheExactAdminRole(String role) throws Exception {
        mvc.perform(post(URL).headers(user(role)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({"OFF,service", "SHADOW,service", "ON,service",
            "OFF,assessment", "SHADOW,assessment", "ON,assessment"})
    void refusesExcludedPrincipalsInEveryAuthorizationMode(AuthzProperties.Mode mode, String principalType)
            throws Exception {
        authzProperties.setMode(mode);
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        headers.add(IdentityHeaders.SERVICE_ID, "assessment-service");
        headers.add(IdentityHeaders.ATTEMPT_ID, ATTEMPT.toString());
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,ADMIN,ROLE_ADMIN");
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, "ADMIN,ROLE_ADMIN");

        mvc.perform(post(URL).headers(headers).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(repository);
    }

    @Test
    void protectsTheServiceFromNonAdminCallers() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "assessment-service", null, List.of(new SimpleGrantedAuthority("ROLE_MS"))));

        assertThrows(AccessDeniedException.class, () -> service.erase(ATTEMPT, EVENT, ACTOR, REASON));

        verifyNoInteractions(repository);
    }

    @Test
    void stillRequiresThePermissionForAnAdminWhenAuthorizationIsOn() throws Exception {
        authzProperties.setMode(AuthzProperties.Mode.ON);
        UUID actorId = UUID.fromString(ACTOR);
        when(permissionSource.load(actorId)).thenReturn(new PermissionSnapshot(actorId, ORGANIZATION, 1, Set.of()));

        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void hidesForeignAndMissingAttemptsWithoutErasingEvidence(boolean missing) throws Exception {
        when(attempts.findById(ATTEMPT.toString())).thenReturn(missing ? Optional.empty()
                : Optional.of(AttemptEntity.builder().id(ATTEMPT.toString())
                        .organizationId(FOREIGN_ORGANIZATION).build()));

        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/route-not-found"));

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {
        mvc.perform(post(URL).header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reason\":null}", "{\"reason\":\"\"}", "{\"reason\":\"   \"}",
            "{\"reason\":\"SECRET_CANARY\"}"})
    void rejectsMissingOrUnsafeReasonsWithoutEchoingTheInput(String body) throws Exception {
        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(content().string(not(containsString("SECRET_CANARY"))));
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERSONAL_DATA_EXPOSURE", "SENSITIVE_DATA_EXPOSURE"})
    void acceptsTheOtherControlledReasons(String reason) throws Exception {
        when(repository.erase(ATTEMPT, EVENT, ACTOR, reason)).thenReturn(AUDIT);
        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + reason + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void mapsAnUnknownEventToNotFound() throws Exception {
        when(repository.erase(ATTEMPT, EVENT, ACTOR, REASON))
                .thenThrow(new EvidenceEventNotFoundException(EVENT.toString()));
        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ALREADY_ERASED", "NOT_ERASABLE"})
    void mapsProtectedTargetsToConflict(String code) throws Exception {
        when(repository.erase(ATTEMPT, EVENT, ACTOR, REASON))
                .thenThrow(new EvidenceErasureException(EvidenceErasureException.Code.valueOf(code)));
        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void reportsRetainedAuditAndFailedClearingWithoutDatabaseDetails() throws Exception {
        when(repository.erase(ATTEMPT, EVENT, ACTOR, REASON))
                .thenThrow(new EvidenceErasureException(EvidenceErasureException.Code.CLEARING_FAILED));
        mvc.perform(post(URL).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/erasure-failed"));
    }

    private HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, ACTOR);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
