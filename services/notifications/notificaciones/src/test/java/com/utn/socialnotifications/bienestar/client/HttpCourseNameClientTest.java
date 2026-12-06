package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class HttpCourseNameClientTest {

    private static final String BASE_URL = "http://gateway.test/api/course";
    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.cohorts.read";
    private static final UUID COURSE_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private ServiceTokenProvider tokenProvider;
    private HttpCourseNameClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        tokenProvider = mock(ServiceTokenProvider.class);
        client = new HttpCourseNameClient(BASE_URL, AUDIENCE, SCOPE, restTemplate, tokenProvider);
    }

    @Test
    void readsTheVisibleCourseName() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(BASE_URL + "/course-cohorts/" + COURSE_ID + "?organization_id=" + Organizations.ORG_A))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\","
                                + "\"course_base_name\":\"Programación IV\",\"status\":\"ACTIVE\"}"));

        Optional<String> result = client.courseName(COURSE_ID, Organizations.ORG_A);

        assertThat(result).contains("Programación IV");
        server.verify();
    }

    @Test
    void aMissingCourseIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(BASE_URL + "/course-cohorts/" + COURSE_ID + "?organization_id=" + Organizations.ORG_A))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.courseName(COURSE_ID, Organizations.ORG_A)).isEmpty();
        server.verify();
    }

    @Test
    void aMissingScopeIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(BASE_URL + "/course-cohorts/" + COURSE_ID + "?organization_id=" + Organizations.ORG_A))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(client.courseName(COURSE_ID, Organizations.ORG_A)).isEmpty();
        server.verify();
    }

    @Test
    void aMalformedBodyIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(BASE_URL + "/course-cohorts/" + COURSE_ID + "?organization_id=" + Organizations.ORG_A))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("not-json"));

        assertThat(client.courseName(COURSE_ID, Organizations.ORG_A)).isEmpty();
        server.verify();
    }
}
