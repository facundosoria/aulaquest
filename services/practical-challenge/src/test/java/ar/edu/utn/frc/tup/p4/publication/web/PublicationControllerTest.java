package ar.edu.utn.frc.tup.p4.publication.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService.Answer;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationFreezeService.Outcome;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.FrozenComponent;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Service-only gate, status mapping and snake_case wire contract of the freeze endpoint. */
@WebMvcTest(PublicationController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class})
class PublicationControllerTest {

    private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final String BARE_PATH = "/api/practical-challenge/publications/freeze";
    private static final String PATH = BARE_PATH + "?organization_id=" + ORG;
    private static final String SCOPE = "MS, practical-challenge.publication.freeze";
    private static final Pattern NOT_SNAKE = Pattern.compile("\"[a-z0-9_]*[A-Z][A-Za-z0-9_]*\"\\s*:");
    private static final String BODY = "{\"challenge_id\": \"c1\", \"operation_id\": \"op-1\","
            + " \"draft_revision\": \"draft-1\", \"requested_by\": \"prof-1\"}";

    @Autowired
    private MockMvc mockMvc;

    /** Enables the web security the production configuration builds on. */
    @TestConfiguration
    @EnableWebSecurity
    static class Wiring {
    }

    @MockitoBean
    private PublicationFreezeService freezes;

    private static HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "motor");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add("X-Delegated-User", "prof-1");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORG.toString());
        return headers;
    }

    private static HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "prof-1");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORG.toString());
        return headers;
    }

    private static StoredPublication stored() {
        PublicationSnapshot snapshot = new PublicationSnapshot("c1", "draft-1", "a".repeat(40), "b".repeat(40),
                UUID.fromString("00000000-0000-0000-0000-000000000001"), "1".repeat(64), "2".repeat(64),
                "3".repeat(64), List.of(new FrozenComponent("api", "spring-boot", "java", "sha256:" + "d".repeat(64),
                        "BACKEND", ".", null, null)), "4".repeat(64));
        return new StoredPublication("op-1", "f".repeat(64), snapshot, Instant.parse("2026-10-28T00:00:00Z"));
    }

    @Test
    void onlyAServiceWithTheFreezeScopeReachesTheService() throws Exception {
        mockMvc.perform(post(PATH).headers(user("PROFESSOR")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(PATH).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(PATH).headers(service("MS")).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is4xxClientError());

        verifyNoInteractions(freezes);
    }

    @Test
    void aDelegatedActorThatIsNotTheRequestedProfessorIsForbiddenBeforeTheService() throws Exception {
        HttpHeaders other = service(SCOPE);
        other.set("X-Delegated-User", "prof-2");
        HttpHeaders absent = service(SCOPE);
        absent.remove("X-Delegated-User");
        HttpHeaders blank = service(SCOPE);
        blank.set("X-Delegated-User", " ");

        for (HttpHeaders headers : List.of(other, absent, blank)) {
            mockMvc.perform(post(PATH).headers(headers).contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isForbidden());
        }

        verifyNoInteractions(freezes);
    }

    @Test
    void theExplicitOrganizationSelectorIsRequiredAndMustBeAUuid() throws Exception {
        mockMvc.perform(post(BARE_PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isBadRequest());
        mockMvc.perform(post(BARE_PATH + "?organization_id=acme").headers(service(SCOPE))
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isBadRequest());

        verifyNoInteractions(freezes);
    }

    @Test
    void aFrozenPublicationIs201WithItsIdentityInSnakeCase() throws Exception {
        when(freezes.freeze("c1", "op-1", "draft-1", "prof-1", ORG))
                .thenReturn(new Answer(Outcome.FROZEN, stored(), List.of()));

        String json = mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON)
                .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FROZEN"))
                .andExpect(jsonPath("$.publication.publication_id").isNotEmpty())
                .andExpect(jsonPath("$.publication.publication_revision").value("4".repeat(64)))
                .andExpect(jsonPath("$.publication.main_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.publication.tests_sha").value("b".repeat(40)))
                .andExpect(jsonPath("$.publication.ledger_version_id")
                        .value("00000000-0000-0000-0000-000000000001"))
                .andExpect(jsonPath("$.publication.composition_sha256").value("1".repeat(64)))
                .andExpect(jsonPath("$.publication.evaluation_sha256").value("3".repeat(64)))
                .andExpect(jsonPath("$.publication.runtime_digests[0].component_id").value("api"))
                .andExpect(jsonPath("$.publication.runtime_digests[0].runtime_digest")
                        .value("sha256:" + "d".repeat(64)))
                .andExpect(jsonPath("$.diagnostics").isEmpty())
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
        verify(freezes).freeze("c1", "op-1", "draft-1", "prof-1", ORG);
    }

    @Test
    void aReplayIs200WithTheSamePublicationIdAsTheFirstAnswer() throws Exception {
        when(freezes.freeze("c1", "op-1", "draft-1", "prof-1", ORG)).thenReturn(
                new Answer(Outcome.FROZEN, stored(), List.of()), new Answer(Outcome.REPLAYED, stored(), List.of()));

        String first = mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String replay = mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REPLAYED"))
                .andReturn().getResponse().getContentAsString();

        assertThat(idOf(replay)).isEqualTo(idOf(first));
    }

    @Test
    void conflictRejectionAndDisabledMapToTheirStatusesWithDiagnosticsAndNoPublication() throws Exception {
        when(freezes.freeze("c1", "op-1", "draft-1", "prof-1", ORG)).thenReturn(
                refused(Outcome.CONFLICT, "OPERATION_REUSED"), refused(Outcome.REJECTED, "BASELINE_STALE"),
                refused(Outcome.DISABLED, "PUBLICATION_FREEZE_DISABLED"));

        mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.status").value("CONFLICT"))
                .andExpect(jsonPath("$.diagnostics[0].code").value("OPERATION_REUSED"))
                .andExpect(jsonPath("$.publication").doesNotExist());
        mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.diagnostics[0].code").value("BASELINE_STALE"));
        mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.diagnostics[0].code").value("PUBLICATION_FREEZE_DISABLED"));
    }

    @Test
    void aRefusalLogsItsDiagnosticCodesSoTheReasonSurvivesInTheLogs() throws Exception {
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(PublicationController.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(freezes.freeze("c1", "op-1", "draft-1", "prof-1", ORG))
                    .thenReturn(refused(Outcome.REJECTED, "COMPOSITION_NOT_PUBLISHABLE"));

            mockMvc.perform(post(PATH).headers(service(SCOPE)).contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isUnprocessableEntity());

            assertThat(appender.list).extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                    .containsExactly("PUBLICATION_FREEZE_REFUSED challengeId=c1 outcome=REJECTED "
                            + "diagnostics=COMPOSITION_NOT_PUBLISHABLE");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void everyWireComponentDeclaresItsSnakeCaseName() throws Exception {
        for (Class<?> type : List.of(FreezePublicationRequest.class, FreezePublicationResponse.class,
                FreezePublicationResponse.PublicationView.class, FreezePublicationResponse.RuntimeDigestView.class,
                FreezePublicationResponse.DiagnosticView.class)) {
            for (RecordComponent component : type.getRecordComponents()) {
                var property = type.getMethod(component.getName())
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(property).as(type.getSimpleName() + "." + component.getName()).isNotNull();
                assertThat(property.value()).matches("[a-z0-9]+(_[a-z0-9]+)*");
            }
        }
    }

    private static Answer refused(Outcome outcome, String code) {
        return new Answer(outcome, null, List.of(new PublicationDiagnostic(code, null, "safe text")));
    }

    private static String idOf(String json) {
        var matcher = Pattern.compile("\"publication_id\":\"([^\"]+)\"").matcher(json);
        assertThat(matcher.find()).as(json).isTrue();
        return matcher.group(1);
    }
}
