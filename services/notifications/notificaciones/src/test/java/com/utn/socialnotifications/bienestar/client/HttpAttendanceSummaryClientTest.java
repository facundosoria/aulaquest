package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.utn.socialnotifications.bienestar.port.AttendanceSummary;
import com.utn.socialnotifications.support.Organizations;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class HttpAttendanceSummaryClientTest {

    private static final String BASE_URL = "http://gateway.test/api/course";
    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.attendance.read";
    private static final UUID COURSE_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID STUDENT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final LocalDate FROM = LocalDate.of(2026, 10, 14);
    private static final LocalDate TO = LocalDate.of(2026, 10, 20);

    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private ServiceTokenProvider tokenProvider;
    private HttpAttendanceSummaryClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        tokenProvider = mock(ServiceTokenProvider.class);
        client = new HttpAttendanceSummaryClient(BASE_URL, AUDIENCE, SCOPE, restTemplate, tokenProvider);
    }

    @Test
    void mapsTheAttendanceSummary() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(url()))
                .andExpect(header("Authorization", "Bearer token"))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                                {"course_cohort_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                                 "student_id":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
                                 "from":"2026-10-14","to":"2026-10-20",
                                 "present":11.5,"total":12,"attendance_percent":95.83}
                                """));

        Optional<AttendanceSummary> result = client.summary(COURSE_ID, Organizations.ORG_A, STUDENT_ID, FROM, TO);

        assertThat(result).contains(new AttendanceSummary(11.5, 12, 95.83));
        server.verify();
    }

    @Test
    void aMissingRosterEntryIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.summary(COURSE_ID, Organizations.ORG_A, STUDENT_ID, FROM, TO)).isEmpty();
        server.verify();
    }

    @Test
    void aMissingScopeIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(client.summary(COURSE_ID, Organizations.ORG_A, STUDENT_ID, FROM, TO)).isEmpty();
        server.verify();
    }

    @Test
    void aServerFailureIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(url())).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThat(client.summary(COURSE_ID, Organizations.ORG_A, STUDENT_ID, FROM, TO)).isEmpty();
        server.verify();
    }

    @Test
    void aMalformedBodyIsAnEmptyAnswer() {
        when(tokenProvider.token(AUDIENCE, List.of(SCOPE), null, Organizations.ORG_A)).thenReturn("token");
        server.expect(requestTo(url()))
                .andRespond(withStatus(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("not-json"));

        assertThat(client.summary(COURSE_ID, Organizations.ORG_A, STUDENT_ID, FROM, TO)).isEmpty();
        server.verify();
    }

    private static String url() {
        return BASE_URL + "/course-cohorts/" + COURSE_ID + "/attendance/students/" + STUDENT_ID
                + "/summary?organization_id=" + Organizations.ORG_A + "&from=" + FROM + "&to=" + TO;
    }
}
