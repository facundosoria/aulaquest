package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterialsQuery;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorMaterialsUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Material list and {@code document_ids} selection of the HTTP tutor adapter. */
class HttpTutorMaterialsClientTest {

    private static final String INTERACTIONS_PATH = "/api/llm/tutor/interactions";
    private static final String CONVERSATIONS_PATH = "/api/llm/tutor/conversations";
    private static final String MATERIALS_PATH = "/api/llm/tutor/materials";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String CHALLENGE_ID = "c937b369-6e98-4433-94be-c3bc40908841";
    private static final String COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String LEARNER_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String SECTION_ID = "5a1f4c52-0a4d-4a39-9d38-7a1d9a2f9c11";
    private static final String CONVERSATION_ID = "349f7278-563e-45e6-8013-60158b129a65";
    private static final String INTERACTIONS_URL = INTERACTIONS_PATH + "?organization_id=" + ORGANIZATION;

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private HttpTutorMessageClient client;
    private PersistedOrganizationLookup organizations;
    private AtomicReference<String> serviceToken;

    @BeforeEach
    void buildsTheClient() {
        wireMock.resetAll();
        RestClient http = RestClient.builder().baseUrl(wireMock.baseUrl())
                .requestFactory(new SimpleClientHttpRequestFactory()).build();
        serviceToken = new AtomicReference<>("token-1");
        ServiceTokenClient tokenClient = new ServiceTokenClient(
                (audience, scopes, actor, organizationId) -> serviceToken.get());
        TutorClientProperties properties = new TutorClientProperties(INTERACTIONS_PATH, CONVERSATIONS_PATH,
                MATERIALS_PATH, "llm-service", "llm.tutor.interact", Duration.ofSeconds(1), Duration.ofSeconds(30));
        organizations = mock(PersistedOrganizationLookup.class);
        when(organizations.ofAttemptInChallenge(ATTEMPT_ID, CHALLENGE_ID)).thenReturn(Optional.of(ORGANIZATION));
        client = new HttpTutorMessageClient(http, tokenClient, properties, organizations);
    }

    @Test
    void listsTheMaterialOfTheSectionWithTheOrganizationAndTheDelegatedLearner() {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH))
                .withQueryParam("organization_id", equalTo(ORGANIZATION.toString()))
                .withQueryParam("course_cohort_id", equalTo(COHORT_ID))
                .withQueryParam("learner_id", equalTo(LEARNER_ID))
                .withQueryParam("course_section_id", equalTo(SECTION_ID))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .willReturn(okJson("""
                        {"items":[{"id":"doc-1","name":"Unit 1 slides"},{"id":"doc-2","name":"Lab guide"}]}
                        """)));

        List<TutorMaterial> materials = client.listMaterials(query(SECTION_ID));

        assertThat(materials).containsExactly(new TutorMaterial("doc-1", "Unit 1 slides"),
                new TutorMaterial("doc-2", "Lab guide"));
    }

    @Test
    void omitsTheSectionWhenTheAttemptHasNone() {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).willReturn(okJson("{\"items\":[]}")));

        assertThat(client.listMaterials(query(null))).isEmpty();

        wireMock.verify(getRequestedFor(urlPathEqualTo(MATERIALS_PATH))
                .withQueryParam("course_cohort_id", equalTo(COHORT_ID))
                .withoutQueryParam("course_section_id"));
    }

    @Test
    void retriesAnUnauthorizedListOnceWithAFreshToken() {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).inScenario("materials")
                .whenScenarioStateIs(Scenario.STARTED)
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .willSetStateTo("retry")
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).inScenario("materials")
                .whenScenarioStateIs("retry")
                .willReturn(okJson("{\"items\":[{\"id\":\"doc-1\",\"name\":\"Slides\"}]}")));

        assertThat(client.listMaterials(query(null))).containsExactly(new TutorMaterial("doc-1", "Slides"));
        assertThat(wireMock.getAllServeEvents()).hasSize(2);
    }

    @Test
    void failsClosedWhenTheUnauthorizedRetryIsUnauthorizedAgain() {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> client.listMaterials(query(null)))
                .isInstanceOf(TutorServiceUnavailableException.class);
        assertThat(wireMock.getAllServeEvents()).hasSize(2);
    }

    @ParameterizedTest
    @CsvSource({
        "400,organization-malformed",
        "400,invalid-cohort",
        "500,internal-error",
        "502,bad-gateway"
    })
    void turnsEveryProviderRejectionIntoAControlledUnavailableError(int status, String code) {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"code\":\"" + code + "\",\"private\":\"detail\"}")));

        assertThatThrownBy(() -> client.listMaterials(query(null)))
                .isInstanceOf(TutorServiceUnavailableException.class)
                .hasMessage("The tutor material could not be listed")
                .satisfies(failure -> assertThat(failure.getMessage()).doesNotContain("detail"));
        assertThat(wireMock.getAllServeEvents()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
        "404,NOT_FOUND,cohort-not-found",
        "403,FORBIDDEN,organization-mismatch",
        "403,FORBIDDEN,missing-scope",
        "503,UNAVAILABLE,organization-unverifiable"
    })
    void keepsNotFoundForbiddenAndUnavailableAsControlledStatuses(int status,
            TutorMaterialsUnavailableException.Reason reason, String code) {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"code\":\"" + code + "\",\"private\":\"detail\"}")));

        assertThatThrownBy(() -> client.listMaterials(query(null)))
                .isInstanceOfSatisfying(TutorMaterialsUnavailableException.class, failure -> {
                    assertThat(failure.getReason()).isEqualTo(reason);
                    assertThat(failure.getMessage()).isEqualTo("The tutor material could not be listed")
                            .doesNotContain("detail").doesNotContain(code);
                });
        assertThat(wireMock.getAllServeEvents()).hasSize(1);
    }

    @Test
    void keepsTheStatusOfTheRetryWhenTheFreshTokenIsAnsweredWithNotFound() {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).inScenario("materials-404")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retry")
                .willReturn(aResponse().withStatus(401)));
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).inScenario("materials-404")
                .whenScenarioStateIs("retry")
                .willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.listMaterials(query(null)))
                .isInstanceOfSatisfying(TutorMaterialsUnavailableException.class,
                        failure -> assertThat(failure.getReason())
                                .isEqualTo(TutorMaterialsUnavailableException.Reason.NOT_FOUND));
    }

    @Test
    void rejectsAnUnreadableMaterialListAsAProviderFailure() {
        wireMock.stubFor(get(urlPathEqualTo(MATERIALS_PATH)).willReturn(okJson("{}")));

        assertThatThrownBy(() -> client.listMaterials(query(null)))
                .isInstanceOf(TutorProviderContractException.class);
    }

    @Test
    void neverReachesTheNetworkWithoutAPersistedOrganizationOrAUuidSection() {
        when(organizations.ofAttemptInChallenge(ATTEMPT_ID, CHALLENGE_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> client.listMaterials(query(null)))
                .isInstanceOf(TutorProviderContractException.class);

        when(organizations.ofAttemptInChallenge(ATTEMPT_ID, CHALLENGE_ID)).thenReturn(Optional.of(ORGANIZATION));
        assertThatThrownBy(() -> client.listMaterials(query("not-a-uuid")))
                .isInstanceOf(TutorProviderContractException.class);

        assertThat(wireMock.getAllServeEvents()).isEmpty();
    }

    @Test
    void sendsTheSelectedDocumentsWithTheInteraction() {
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson(reply())));

        TutorMessage response = client.sendMessage(command(List.of("doc-1", "doc-2")));

        assertThat(response.message()).isEqualTo("Use the guide.");
        wireMock.verify(postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.document_ids[0]", equalTo("doc-1")))
                .withRequestBody(matchingJsonPath("$.document_ids[1]", equalTo("doc-2"))));
    }

    @Test
    void sendsTheSectionAndTheSelectedDocumentsTogether() {
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson(reply())));

        client.sendMessage(command(List.of("doc-1")).withCourseSectionId(SECTION_ID));

        wireMock.verify(postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(matchingJsonPath("$.course_section_id", equalTo(SECTION_ID)))
                .withRequestBody(matchingJsonPath("$.document_ids[0]", equalTo("doc-1"))));
    }

    @Test
    void omitsDocumentIdsWhenTheLearnerPickedNothing() {
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(okJson(reply())));

        client.sendMessage(command(null));

        wireMock.verify(postRequestedFor(urlEqualTo(INTERACTIONS_URL))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.notMatching(".*document_ids.*")));
    }

    @Test
    void reportsARejectedSelectionAsAControlledError() {
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(aResponse().withStatus(422)));

        assertThatThrownBy(() -> client.sendMessage(command(List.of("gone"))))
                .isInstanceOf(TutorDocumentSelectionInvalidException.class);
    }

    @Test
    void keepsAnUnprocessableReplyWithoutSelectionAsAnUnavailableProvider() {
        wireMock.stubFor(post(urlEqualTo(INTERACTIONS_URL)).willReturn(aResponse().withStatus(422)));

        assertThatThrownBy(() -> client.sendMessage(command(null)))
                .isInstanceOf(TutorServiceUnavailableException.class)
                .isNotInstanceOf(TutorDocumentSelectionInvalidException.class);
    }

    private TutorMaterialsQuery query(String section) {
        return new TutorMaterialsQuery(ATTEMPT_ID, CHALLENGE_ID, COHORT_ID, LEARNER_ID, section);
    }

    private TutorMessageCommand command(List<String> documentIds) {
        return new TutorMessageCommand(ATTEMPT_ID, CHALLENGE_ID, COHORT_ID, LEARNER_ID,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, TutorRiskLevel.MEDIUM, "Which guide?", null, null,
                null, null, documentIds);
    }

    private String reply() {
        return "{\"message\":\"Use the guide.\",\"state\":\"completed\",\"conversacion_id\":\""
                + CONVERSATION_ID + "\"}";
    }
}
