package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class HttpCourseLifeParametersClientTest {

    private static final UUID COURSE = UUID.fromString("14c280e7-0000-0000-0000-000000000001");
    private static final UUID ORGANIZATION = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final String BASE_URL = "http://gateway.test/api/course";
    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.parameters.read";
    private static final String URL = BASE_URL + "/course-cohorts/" + COURSE + "/parameters/PAR-12"
            + "?organization_id=" + ORGANIZATION;

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private ServiceTokenProvider tokenProvider;
    private HttpCourseLifeParametersClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        tokenProvider = mock(ServiceTokenProvider.class);
        client = new HttpCourseLifeParametersClient(BASE_URL, AUDIENCE, SCOPE, restTemplate, tokenProvider);
    }

    @Test
    void readsTheEffectiveCeilingOfTheCourse() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"course_cohort_id\":\"" + COURSE + "\",\"key\":\"PAR-12\","
                                + "\"value\":{\"initial_lives\":3,\"max_lives\":5},"
                                + "\"mode\":\"OVERRIDDEN\",\"configuration_revision\":4}"));

        Optional<Integer> result = client.maxLives(COURSE, ORGANIZATION);

        assertThat(result).contains(5);
        server.verify();
    }

    @Test
    void acceptsAZeroCeiling() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"key\":\"PAR-12\",\"value\":{\"initial_lives\":0,\"max_lives\":0}}"));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).contains(0);
        server.verify();
    }

    @Test
    void anUnauthorizedAnswerIsEmptyAndTheTokenIsNotRenewed() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
        verify(tokenProvider, times(1)).token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION);
    }

    @Test
    void theTokenAndTheComparativeQueryCarryTheOrganizationOfTheCourse() {
        final UUID other = UUID.fromString("0b000000-0000-4000-8000-00000000000b");
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, other)).thenReturn("token-b");
        server.expect(requestTo(BASE_URL + "/course-cohorts/" + COURSE + "/parameters/PAR-12"
                        + "?organization_id=" + other))
                .andExpect(header("Authorization", "Bearer token-b"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"key\":\"PAR-12\",\"value\":{\"initial_lives\":1,\"max_lives\":2}}"));

        assertThat(client.maxLives(COURSE, other)).contains(2);
        server.verify();
        verify(tokenProvider, never()).token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION);
    }

    @Test
    void aMissingParameterIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
    }

    @Test
    void aForbiddenAnswerIsEmpty() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
    }

    @Test
    void anInvalidValueIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"key\":\"PAR-12\",\"value\":{\"initial_lives\":3,\"max_lives\":\"many\"}}"));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
    }

    @Test
    void aValueWithoutMaxLivesIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"key\":\"PAR-12\",\"value\":{\"initial_lives\":3}}"));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
    }

    @Test
    void aMalformedBodyIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenReturn("token");
        server.expect(requestTo(URL))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("not-json"));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
    }

    @Test
    void aTokenFailureIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, ORGANIZATION)).thenThrow(new IllegalStateException("token down"));

        assertThat(client.maxLives(COURSE, ORGANIZATION)).isEmpty();
        server.verify();
    }
}
