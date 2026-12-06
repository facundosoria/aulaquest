package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.configs.EngineClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** El primer reclamo de un desafio le cree al Motor, no al pedido del docente. */
class EngineChallengeClientTest {

    private static final String TOKEN = "token-de-servicio";
    private static final UUID CHALLENGE = UUID.fromString("8f14e45f-ceea-467a-9a36-dedd4b3b7e11");
    private static final String AUTHOR = "60000000-0000-4000-8000-000000000003";
    private static final String OTHER_TEACHER = "60000000-0000-4000-8000-000000000004";
    private static final UUID COHORT = UUID.fromString("70000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_COHORT = UUID.fromString("70000000-0000-4000-8000-000000000002");
    private static final String URL = "https://gateway.test/api/engine-challenge/challenges/" + CHALLENGE
            + "/theoretical-authoring-context?organization_id=" + TestOrganizations.PRIMARY;
    private static final EngineClientProperties PROPERTIES = new EngineClientProperties(
            URI.create("https://gateway.test"), Duration.ofMillis(300), Duration.ofSeconds(1),
            "/api/engine-challenge/challenges/{id}/theoretical-authoring-context", "engine-challenge-service",
            "challenges.catalog.read");

    private MockRestServiceServer server;
    private EngineChallengeClient client;

    @BeforeEach
    void aClientAgainstTheGateway() {
        final RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token("engine-challenge-service", List.of("challenges.catalog.read"), null,
                TestOrganizations.PRIMARY)).thenReturn(TOKEN);
        client = new EngineChallengeClient(builder.baseUrl("https://gateway.test").build(), tokens, PROPERTIES);
    }

    @Test
    @DisplayName("El curso sale del Motor aunque el front no lo mande, con el token de servicio del contrato")
    void theCohortComesFromTheEngine() {
        server.expect(requestTo(URL)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(context("THEORETICAL", "\"" + COHORT + "\""), MediaType.APPLICATION_JSON));

        assertThat(client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, OTHER_TEACHER, null))
                .isEqualTo(COHORT);
        server.verify();
    }

    @Test
    @DisplayName("Pedir el curso que tiene el desafio en el Motor se acepta")
    void theSameCohortIsAccepted() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("THEORETICAL", "\"" + COHORT + "\""), MediaType.APPLICATION_JSON));

        assertThat(client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, OTHER_TEACHER, COHORT))
                .isEqualTo(COHORT);
    }

    @Test
    @DisplayName("Un docente de otro curso no ata el desafio a su curso: 409 course_cohort_mismatch")
    void anotherCohortIsAConflict() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("THEORETICAL", "\"" + COHORT + "\""), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, OTHER_TEACHER,
                OTHER_COHORT)).isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH));
    }

    @Test
    @DisplayName("Un desafio sin curso en el Motor lo compone solo su autor")
    void aChallengeWithoutCohortBelongsToItsAuthor() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("THEORETICAL", "null"), MediaType.APPLICATION_JSON));

        assertThat(client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, null)).isNull();
    }

    @Test
    @DisplayName("Un desafio sin curso en el Motor responde 404 a otro docente")
    void aChallengeWithoutCohortIsNotFoundForAnotherTeacher() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("THEORETICAL", "null"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, OTHER_TEACHER, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Un desafio sin curso no se puede atar a un curso, ni siquiera por su autor")
    void aChallengeWithoutCohortCannotBeBoundToOne() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("THEORETICAL", "null"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH));
    }

    @Test
    @DisplayName("Un id que el Motor no conoce, de otra organizacion o archivado responde 404")
    void anUnknownChallengeIsNotFound() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Si el Motor falla no se acepta por defecto: 503, con el estado del Motor (issue #196)")
    void anEngineFailureIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withServerError());

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(ex.params()).containsEntry("dependency", "engine")
                            .containsEntry(EngineChallengeClient.UPSTREAM_STATUS, 500);
                });
    }

    @Test
    @DisplayName("Si el Motor rechaza nuestro token tampoco se acepta: 503, y el 403 queda a la vista (issue #196)")
    void aRejectedTokenIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(ex.params()).containsEntry(EngineChallengeClient.UPSTREAM_STATUS, 403);
                });
    }

    @Test
    @DisplayName("Issue #196: una respuesta inutilizable es 503 sin upstreamStatus: el Motor respondio 200")
    void anUnusableAnswerHasNoUpstreamStatus() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("PRACTICAL", "\"" + COHORT + "\""), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.params()).containsOnlyKeys("dependency"));
    }

    @Test
    @DisplayName("Una respuesta de otro tipo de desafio no se puede usar: 503")
    void aPracticalAnswerIsUnavailable() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess(context("PRACTICAL", "\"" + COHORT + "\""), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("Issue #196: si Identidad no emite el token no se llama al Motor: 503 sin upstreamStatus")
    void aTokenIdentityDoesNotIssueIsUnavailableWithoutCallingTheEngine() {
        final RestClient.Builder builder = RestClient.builder();
        final MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        final ServiceTokenProvider refusing = mock(ServiceTokenProvider.class);
        when(refusing.token("engine-challenge-service", List.of("challenges.catalog.read"), null,
                TestOrganizations.PRIMARY)).thenThrow(new ServiceTokenUnavailableException());
        final EngineChallengeClient withoutToken = new EngineChallengeClient(
                builder.baseUrl("https://gateway.test").build(), refusing, PROPERTIES);

        assertThatThrownBy(() -> withoutToken.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(ex.params()).containsOnlyKeys("dependency");
                });
        untouched.verify();
    }

    @Test
    @DisplayName("Issue #196: si el Motor no responde (conexion), 503 sin upstreamStatus: no hubo respuesta")
    void aConnectionFailureHasNoUpstreamStatus() {
        server.expect(requestTo(URL)).andRespond(request -> {
            throw new IOException("Connection refused");
        });

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE);
                    assertThat(ex.params()).containsOnlyKeys("dependency");
                });
    }

    @Test
    @DisplayName("Un 200 sin cuerpo no confirma nada: 503")
    void anEmptyAnswerIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess());

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("El contexto de otro desafio no confirma este: 503")
    void anotherChallengeIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess(context(UUID.randomUUID().toString(), AUTHOR,
                "THEORETICAL", "\"" + COHORT + "\""), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, COHORT))
                .isInstanceOfSatisfying(TheoryException.class,
                        ex -> assertThat(ex.code()).isEqualTo(TheoryErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("Sin curso y sin autor en el Motor nadie lo compone: 404")
    void aChallengeWithoutCohortNorAuthorIsNotFound() {
        server.expect(requestTo(URL)).andRespond(withSuccess(context(CHALLENGE.toString(), null, "THEORETICAL",
                "null"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.confirmFirstClaim(TestOrganizations.PRIMARY, CHALLENGE, AUTHOR, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("requireDraft accepts a DRAFT challenge")
    void aDraftChallengePassesTheAgentCheck() {
        server.expect(requestTo(URL)).andRespond(withSuccess(context("THEORETICAL", "null"), MediaType.APPLICATION_JSON));

        client.requireDraft(TestOrganizations.PRIMARY, CHALLENGE);

        server.verify();
    }

    @Test
    @DisplayName("requireDraft rejects PUBLISHED, ARCHIVED, unknown and missing states with 409")
    void aChallengeThatIsNotDraftIsAConflict() {
        for (final String status : List.of("\"PUBLISHED\"", "\"ARCHIVED\"", "\"SOMETHING\"", "null")) {
            server.reset();
            server.expect(requestTo(URL)).andRespond(withSuccess(
                    context("THEORETICAL", "null").replace("\"DRAFT\"", status), MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> client.requireDraft(TestOrganizations.PRIMARY, CHALLENGE))
                    .isInstanceOfSatisfying(TheoryException.class, rejected -> {
                        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(rejected.getReason()).contains("agent.challenge_not_draft");
                    });
        }
    }

    @Test
    @DisplayName("requireDraft fails closed with 503 when the Engine is down, and never assumes DRAFT")
    void anUnreachableEngineFailsClosed() {
        server.expect(requestTo(URL)).andRespond(withServerError());

        assertThatThrownBy(() -> client.requireDraft(TestOrganizations.PRIMARY, CHALLENGE))
                .isInstanceOfSatisfying(TheoryException.class,
                        rejected -> assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("requireDraft answers 404 for an unknown challenge")
    void anUnknownChallengeIsNotFoundForTheAgentCheck() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.requireDraft(TestOrganizations.PRIMARY, CHALLENGE))
                .isInstanceOfSatisfying(TheoryException.class,
                        rejected -> assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    /**
     * La forma de {@code PracticalAuthoringContextResponse} del Motor, la misma en las dos rutas de autoria.
     *
     * @param type   el tipo del desafio
     * @param cohort el valor JSON de course_cohort_id
     * @return el cuerpo de la respuesta
     */
    private static String context(final String type, final String cohort) {
        return context(CHALLENGE.toString(), AUTHOR, type, cohort);
    }

    /**
     * El contexto con desafio y autor elegidos.
     *
     * @param challenge el challenge_id
     * @param author    el author_id, o null
     * @param type      el tipo del desafio
     * @param cohort    el valor JSON de course_cohort_id
     * @return el cuerpo de la respuesta
     */
    private static String context(final String challenge, final String author, final String type,
                                  final String cohort) {
        final String authorJson = author == null ? "null" : "\"" + author + "\"";
        return "{\"challenge_id\":\"" + challenge + "\",\"author_id\":" + authorJson + ",\"type\":\"" + type
                + "\",\"status\":\"DRAFT\",\"title\":\"Quiz\",\"difficulty\":\"BASIC\",\"current_version\":1,"
                + "\"course_cohort_id\":" + cohort + "}";
    }
}
