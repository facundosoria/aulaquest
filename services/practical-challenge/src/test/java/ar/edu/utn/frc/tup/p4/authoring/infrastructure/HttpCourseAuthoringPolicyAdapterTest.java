package ar.edu.utn.frc.tup.p4.authoring.infrastructure;

import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationTestSupport;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.http.HttpClient;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HTTP contract of the course authoring policy adapter: strict flags, UUID and
 * media type, one-shot 401 refresh, fail-closed statuses, and no positive cache.
 */
class HttpCourseAuthoringPolicyAdapterTest {

    private static final String COHORT = "01890ef0-7f90-4000-8000-000000000001";
    private static final String OTHER_COHORT = "01890ef0-7f90-4000-8000-000000000002";
    private static final String PATH = "/api/course/course-cohorts/" + COHORT;
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final String REQUEST_URL = PATH + "?organization_id=" + ORGANIZATION;
    private static final String REDIRECTED = "/redirected";
    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.cohorts.read";
    private static final String DETAIL = "The course authoring policy cannot be confirmed";
    private static final String JSON = "application/json";
    private static final String TOKEN_ONE = "token-1";
    private static final String TOKEN_TWO = "token-2";
    private static final String TRUE = "true";
    private static final String FALSE = "false";
    private static final String NULL = "null";
    private static final String ZERO = "0";
    private static final String ONE = "1";
    private static final String EMPTY_ARRAY = "[]";
    private static final String EMPTY_OBJECT = "{}";
    private static final String STRING_TRUE = quoted(TRUE);
    private static final String STRING_FALSE = quoted(FALSE);
    private static final String NOT_A_UUID = "not-a-uuid";
    private static final String INVALID_UUID = quoted(NOT_A_UUID);
    private static final String ID_PREFIX = "{\"id\":";
    private static final String AI_PREFIX = ",\"ai_enabled\":";
    private static final String AUTHORING_PREFIX = ",\"authoring_enabled\":";
    private static final String VALID = body(quoted(COHORT), TRUE, TRUE);
    private static final String BOTH_FALSE = body(quoted(COHORT), FALSE, FALSE);
    private static final String VALID_FULL_COHORT = ID_PREFIX + quoted(COHORT) + ",\"name\":\"2026\","
            + "\"status\":\"ACTIVE\",\"calibration_status\":\"APPROVED\",\"course_id\":\"course-1\""
            + AI_PREFIX + TRUE + AUTHORING_PREFIX + TRUE + "}";

    @RegisterExtension
    static final WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private HttpCourseAuthoringPolicyAdapter adapter;

    @BeforeEach
    void setUp() {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build());
        RestClient gateway = RestClient.builder()
                .baseUrl(WIRE_MOCK.baseUrl())
                .requestFactory(requestFactory)
                .build();
        adapter = new HttpCourseAuthoringPolicyAdapter(gateway, tokens,
                CohortOrganizationTestSupport.resolved());
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn(TOKEN_ONE, TOKEN_TWO);
    }

    @Test
    void authorizesOnlyWhenBothFlagsAreLiteralTrueAndTheUuidMatches() {
        stubOk(VALID_FULL_COHORT);

        adapter.requireAuthoringEnabled(COHORT);

        WIRE_MOCK.verify(getRequestedFor(urlEqualTo(REQUEST_URL))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN_ONE))
                .withHeader("Accept", containing(JSON))
                .withoutHeader("X-User-Id")
                .withoutHeader("X-User-Roles")
                .withoutHeader("X-Service-Id")
                .withoutHeader("X-Service-Scopes")
                .withRequestBody(absent()));
        verify(tokens).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void sendsTheCohortOrganizationBecauseCoursesScopesTheServicePrincipalByQueryParameter() {
        RestClient gateway = RestClient.builder().baseUrl(WIRE_MOCK.baseUrl()).build();
        adapter = new HttpCourseAuthoringPolicyAdapter(gateway, tokens, cohortId -> ORGANIZATION);
        WIRE_MOCK.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", JSON).withBody(VALID)));

        adapter.requireAuthoringEnabled(COHORT);

        WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo(PATH + "?organization_id=" + ORGANIZATION)));
    }

    @Test
    void preservesOrganizationResolutionFailureWithASafePublicDetailBeforeAnyHttpCall() {
        IllegalStateException failure = new IllegalStateException("internal organization lookup failed");
        RestClient gateway = RestClient.builder().baseUrl(WIRE_MOCK.baseUrl()).build();
        adapter = new HttpCourseAuthoringPolicyAdapter(gateway, tokens, cohortId -> {
            throw failure;
        });

        assertThatThrownBy(() -> adapter.requireAuthoringEnabled(COHORT))
                .isInstanceOf(AuthoringException.class)
                .hasMessage(DETAIL)
                .hasCause(failure);

        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(PATH)));
        verifyNoInteractions(tokens);
    }

    @Test
    void blocksTheThreeDisabledCombinations() {
        stubOk(body(quoted(COHORT), TRUE, FALSE));
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.resetMappings();
        stubOk(body(quoted(COHORT), FALSE, TRUE));
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.resetMappings();
        stubOk(BOTH_FALSE);
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
    }

    @Test
    void blocksAnAnswerMissingAnyRequiredMember() {
        List<String> bodies = List.of(
                "{\"ai_enabled\":" + TRUE + AUTHORING_PREFIX + TRUE + "}",
                ID_PREFIX + quoted(COHORT) + AUTHORING_PREFIX + TRUE + "}",
                ID_PREFIX + quoted(COHORT) + AI_PREFIX + TRUE + "}");
        for (String body : bodies) {
            WIRE_MOCK.resetMappings();
            stubOk(body);
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
        }
    }

    @Test
    void blocksAnAnswerWithANullRequiredMember() {
        List<String> bodies = List.of(
                body(NULL, TRUE, TRUE),
                body(quoted(COHORT), NULL, TRUE),
                body(quoted(COHORT), TRUE, NULL));
        for (String body : bodies) {
            WIRE_MOCK.resetMappings();
            stubOk(body);
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
        }
    }

    @Test
    void blocksEveryNonLiteralBooleanRepresentation() {
        List<String> values = List.of(STRING_TRUE, STRING_FALSE, ZERO, ONE, EMPTY_ARRAY, EMPTY_OBJECT, NULL);
        for (String value : values) {
            WIRE_MOCK.resetMappings();
            stubOk(body(quoted(COHORT), value, TRUE));
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

            WIRE_MOCK.resetMappings();
            stubOk(body(quoted(COHORT), TRUE, value));
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
        }
    }

    @Test
    void blocksAMismatchedOrMalformedCohortIdInTheAnswer() {
        List<String> values = List.of(quoted(OTHER_COHORT), INVALID_UUID, quoted("1-1-1-1-1"),
                "42", NULL, EMPTY_ARRAY, EMPTY_OBJECT);
        for (String value : values) {
            WIRE_MOCK.resetMappings();
            stubOk(body(value, TRUE, TRUE));
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
        }
    }

    @Test
    void acceptsTheSameUuidInUpperCase() {
        stubOk(body(quoted(COHORT.toUpperCase(Locale.ROOT)), TRUE, TRUE));

        adapter.requireAuthoringEnabled(COHORT);
    }

    @Test
    void blocksAnInvalidInputCohortIdBeforeAnyCall() {
        for (String value : Arrays.asList(null, "", " ", NOT_A_UUID, "1-1-1-1-1")) {
            assertBlocked(() -> adapter.requireAuthoringEnabled(value));
        }
        WIRE_MOCK.verify(0, getRequestedFor(urlEqualTo(REQUEST_URL)));
        verify(tokens, never()).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void blocksMalformedOrNonObjectBodies() {
        List<String> bodies = List.of("", "{malformed", EMPTY_ARRAY, TRUE, quoted("ok"),
                ID_PREFIX + quoted(COHORT) + "}", VALID + EMPTY_OBJECT,
                ID_PREFIX + quoted(COHORT) + AI_PREFIX + TRUE + AI_PREFIX + TRUE
                        + AUTHORING_PREFIX + TRUE + "}");
        for (String body : bodies) {
            WIRE_MOCK.resetMappings();
            stubOk(body);
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
        }
    }

    @Test
    void blocksAnIncompatibleOrMissingMediaType() {
        stub(200, "text/plain", VALID);
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.resetMappings();
        stub(200, "application/problem+json", VALID);
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.resetMappings();
        stub(200, "application/*", VALID);
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.resetMappings();
        stub(200, "application", VALID);
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.resetMappings();
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).willReturn(aResponse().withStatus(200).withBody(VALID)));
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
    }

    @Test
    void acceptsNormalMediaTypeParameters() {
        stub(200, "application/json;charset=UTF-8", VALID);

        adapter.requireAuthoringEnabled(COHORT);
    }

    @Test
    void blocksEveryStatusOtherThanExactlyTwoHundred() {
        List<Integer> statuses = List.of(201, 202, 400, 403, 404, 429, 500, 503);
        for (int status : statuses) {
            WIRE_MOCK.resetMappings();
            stub(status, JSON, VALID);
            assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
        }
        WIRE_MOCK.verify(statuses.size(), getRequestedFor(urlEqualTo(REQUEST_URL)));
        verify(tokens, never()).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void blocksAnEmptyTwoHundredFourAnswer() {
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).willReturn(aResponse().withStatus(204)));

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));
    }

    @Test
    void doesNotFollowARedirect() {
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).willReturn(aResponse().withStatus(302)
                .withHeader("Location", REDIRECTED)));
        WIRE_MOCK.stubFor(get(urlEqualTo(REDIRECTED)).willReturn(okJson(VALID)));

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo(REQUEST_URL)));
        WIRE_MOCK.verify(0, getRequestedFor(urlEqualTo(REDIRECTED)));
    }

    @Test
    void refreshesTheTokenOnceAfterTheFirstUnauthorized() {
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).inScenario("retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("fresh")
                .willReturn(aResponse().withStatus(401)));
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).inScenario("retry")
                .whenScenarioStateIs("fresh")
                .willReturn(okJson(VALID)));

        adapter.requireAuthoringEnabled(COHORT);

        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
        WIRE_MOCK.verify(2, getRequestedFor(urlEqualTo(REQUEST_URL)));
        WIRE_MOCK.verify(getRequestedFor(urlEqualTo(REQUEST_URL))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN_ONE)));
        WIRE_MOCK.verify(getRequestedFor(urlEqualTo(REQUEST_URL))
                .withHeader("Authorization", equalTo("Bearer " + TOKEN_TWO)));
    }

    @Test
    void stopsAfterTheSecondUnauthorized() {
        stub(401, JSON, "{}");

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
        WIRE_MOCK.verify(2, getRequestedFor(urlEqualTo(REQUEST_URL)));
    }

    @Test
    void failsClosedWhenTheFirstTokenCannotBeObtained() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenThrow(new ResourceAccessException("token down"));

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.verify(0, getRequestedFor(urlEqualTo(REQUEST_URL)));
        verify(tokens, never()).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void failsClosedWhenTheTokenProviderRejectsAnArgument() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenThrow(new IllegalArgumentException("invalid audience"));

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.verify(0, getRequestedFor(urlEqualTo(REQUEST_URL)));
        verify(tokens, never()).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }

    @Test
    void failsClosedWhenTheTokenCacheCannotBeInvalidated() {
        doThrow(new IllegalStateException("cache failure")).when(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        stub(401, JSON, "{}");

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        verify(tokens).token(AUDIENCE, SCOPE, ORGANIZATION);
        WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo(REQUEST_URL)));
    }

    @Test
    void failsClosedWhenTheTokenIsBlank() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn(" ");

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.verify(0, getRequestedFor(urlEqualTo(REQUEST_URL)));
    }

    @Test
    void failsClosedWhenTheRefreshedTokenCannotBeObtained() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn(TOKEN_ONE)
                .thenThrow(new ResourceAccessException("token down"));
        stub(401, JSON, "{}");

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
        WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo(REQUEST_URL)));
    }

    @Test
    void failsClosedOnATransportFailure() {
        RestClient brokenGateway = RestClient.builder()
                .baseUrl(WIRE_MOCK.baseUrl())
                .requestFactory((uri, method) -> {
                    throw new IOException("connection reset");
                })
                .build();
        adapter = new HttpCourseAuthoringPolicyAdapter(brokenGateway, tokens,
                CohortOrganizationTestSupport.resolved());

        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.verify(0, getRequestedFor(urlEqualTo(REQUEST_URL)));
    }

    @Test
    void aLaterFalseBlocksWithoutPositiveCache() {
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).inScenario("cache")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("second")
                .willReturn(okJson(VALID)));
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).inScenario("cache")
                .whenScenarioStateIs("second")
                .willReturn(okJson(body(quoted(COHORT), TRUE, FALSE))));

        adapter.requireAuthoringEnabled(COHORT);
        assertBlocked(() -> adapter.requireAuthoringEnabled(COHORT));

        WIRE_MOCK.verify(2, getRequestedFor(urlEqualTo(REQUEST_URL)));
        verify(tokens, times(2)).token(AUDIENCE, SCOPE, ORGANIZATION);
    }

    private static String body(String idJson, String aiEnabledJson, String authoringEnabledJson) {
        return ID_PREFIX + idJson + AI_PREFIX + aiEnabledJson + AUTHORING_PREFIX + authoringEnabledJson + "}";
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }

    private static void stubOk(String body) {
        stub(200, JSON, body);
    }

    private static void stub(int status, String contentType, String body) {
        WIRE_MOCK.stubFor(get(urlEqualTo(REQUEST_URL)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", contentType).withBody(body)));
    }

    private static void assertBlocked(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(AuthoringException.class, failure -> {
            assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(failure.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE);
            assertThat(failure.getMessage()).isEqualTo(DETAIL);
        });
    }
}
