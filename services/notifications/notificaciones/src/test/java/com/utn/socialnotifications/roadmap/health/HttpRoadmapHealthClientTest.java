package com.utn.socialnotifications.roadmap.health;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class HttpRoadmapHealthClientTest {

    private static final String BASE_URL = "http://gateway.test/api/roadmap";
    private static final String AUDIENCE = "roadmap-service";
    private static final UUID ORGANIZATION = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID COURSE_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID STUDENT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private ServiceTokenProvider tokenProvider;
    private HttpRoadmapHealthClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        tokenProvider = mock(ServiceTokenProvider.class);
        client = new HttpRoadmapHealthClient(BASE_URL, AUDIENCE, restTemplate, tokenProvider);
    }

    @Test
    void mapsTheEnvelopeAndPreservesNullableValues() {
        when(tokenProvider.token(AUDIENCE, List.of(HttpRoadmapHealthClient.SCOPE_HEALTH_READ), null, ORGANIZATION))
                .thenReturn("token");
        server.expect(requestTo(BASE_URL + "/courses/" + COURSE_ID + "/students/" + STUDENT_ID
                        + "/health"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                                {"data":{"student_id":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
                                  "course_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                                  "roadmap_id":"cccccccc-cccc-cccc-cccc-cccccccccccc",
                                  "progress":{"completed_nodes":7,"total_nodes":10,"progress_pct":70.0},
                                  "xp":{"total":180,"level":4,"current_level_xp":30,
                                    "next_level_xp":200,"xp_to_next_level":20,"max_level":false},
                                  "lives":null,"streak":null,
                                  "generated_at":"2026-01-02T03:04:05Z"},
                                 "message":null,"success":true,"timestamp":"2026-01-02T03:04:06Z"}
                                """));

        final RoadmapHealthResponse response = client.getHealth(COURSE_ID, ORGANIZATION, STUDENT_ID);

        assertThat(response.xp().total()).isEqualTo(180);
        assertThat(response.xp().level()).isEqualTo(4);
        assertThat(response.progress().completedNodes()).isEqualTo(7);
        assertThat(response.lives()).isNull();
        assertThat(response.streak()).isNull();
        assertThat(response.generatedAt()).isEqualTo(Instant.parse("2026-01-02T03:04:05Z"));
        server.verify();
    }

    @Test
    void doesNotRetryForbiddenScopeFailure() {
        when(tokenProvider.token(AUDIENCE, List.of(HttpRoadmapHealthClient.SCOPE_HEALTH_READ), null, ORGANIZATION))
                .thenReturn("token");
        server.expect(requestTo(BASE_URL + "/courses/" + COURSE_ID + "/students/" + STUDENT_ID
                        + "/health"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.getHealth(COURSE_ID, ORGANIZATION, STUDENT_ID))
                .isInstanceOf(org.springframework.web.client.HttpClientErrorException.class);

        server.verify();
    }

    @Test
    void rejectsAnUnsuccessfulEnvelope() {
        when(tokenProvider.token(AUDIENCE, List.of(HttpRoadmapHealthClient.SCOPE_HEALTH_READ), null, ORGANIZATION))
                .thenReturn("token");
        server.expect(requestTo(BASE_URL + "/courses/" + COURSE_ID + "/students/" + STUDENT_ID
                        + "/health"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"data\":null,\"message\":\"not found\",\"success\":false}"));

        assertThatThrownBy(() -> client.getHealth(COURSE_ID, ORGANIZATION, STUDENT_ID))
                .isInstanceOf(RoadmapHealthException.class);

        server.verify();
    }

    @Test
    void autowiredConstructorUsesRestTemplateBuilder() {
        final RestTemplateBuilder builder = new RestTemplateBuilder();
        final HttpRoadmapHealthClient autowiredClient = new HttpRoadmapHealthClient(
                BASE_URL, AUDIENCE, 1500L, builder, tokenProvider);
        assertThat(autowiredClient).isNotNull();
    }
}
