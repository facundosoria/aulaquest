package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The Courses parameters call always names the organization and never parses the body with the
 * Spring 7 Jackson 3 converter: the client reads it as text and builds the tree with Jackson 2.
 */
class HttpCourseParametersClientTest {

    /** Cohort used by the cases that get a Courses response. */
    private static final UUID COHORT_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private final HttpCourseParametersClient client = new HttpCourseParametersClient(RestClient.builder(),
            new CourseParametersProperties("http://gateway", "/api/course/{courseCohortId}/parameters",
                    Duration.ofSeconds(2), "course-service", "courses.parameters.read", ClientMode.HTTP,
                    Duration.ofSeconds(30), 10),
            target -> "technical-token");

    @Test
    void withoutOrganizationItFailsBeforeCallingCourses() {
        assertThatThrownBy(() -> client.forCourse(UUID.randomUUID())).isInstanceOf(IllegalStateException.class);
    }

    private static RestClient.Builder jacksonThreeBuilder() {
        return RestClient.builder().messageConverters(converters -> {
            converters.clear();
            converters.add(new StringHttpMessageConverter());
            converters.add(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()));
        });
    }

    private static HttpCourseParametersClient clientFor(RestClient.Builder builder) {
        return new HttpCourseParametersClient(builder,
                new CourseParametersProperties("http://gateway", "/api/course/{courseCohortId}/parameters",
                        Duration.ofSeconds(2), "course-service", "courses.parameters.read", ClientMode.HTTP,
                        Duration.ofSeconds(30), 10), target -> "technical-token");
    }

    private static String parametersUrl() {
        return "http://gateway/api/course/" + COHORT_ID + "/parameters?organization_id=" + TestOrganization.ID;
    }

    @Test
    @ExtendWith(BoundTestOrganization.class)
    void readsEffectiveParametersWithTheConfiguredJacksonConverter() {
        RestClient.Builder builder = jacksonThreeBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String responseBody = """
                {
                  "course_cohort_id": "%s",
                  "parameters": {
                    "PAR-01": {"value": {"easy": 10, "medium": 20, "hard": 30, "custom": 40}},
                    "PAR-09": {"value": [{"level": 1, "xpRequired": 0}, {"level": 2, "xpRequired": 100}]},
                    "PAR-13": {"value": 3},
                    "PAR-20": {"value": 24}
                  }
                }
                """.formatted(COHORT_ID);
        server.expect(requestTo(parametersUrl()))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

        EffectiveCourseParameters result = clientFor(builder).forCourse(COHORT_ID);

        assertThat(result.courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(result.difficultyOptions()).containsEntry("easy", 10).containsEntry("custom", 40);
        assertThat(result.levelCurve()).containsExactly(new ParLevel(1, 0), new ParLevel(2, 100));
        assertThat(result.maxRetries()).isEqualTo(3);
        assertThat(result.resolutionTimeHours()).isEqualTo(24);
        assertThat(result.difficultyCatalogAvailable()).isTrue();
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "{not json"})
    @ExtendWith(BoundTestOrganization.class)
    void anEmptyOrMalformedBodyMeansCoursesIsUnavailable(String responseBody) {
        RestClient.Builder builder = jacksonThreeBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(parametersUrl()))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> clientFor(builder).forCourse(COHORT_ID))
                .isInstanceOf(CourseParametersUnavailableException.class);
        server.verify();
    }

    @Test
    @ExtendWith(BoundTestOrganization.class)
    void aNonSuccessFromCoursesMeansCoursesIsUnavailable() {
        RestClient.Builder builder = jacksonThreeBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(parametersUrl()))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> clientFor(builder).forCourse(COHORT_ID))
                .isInstanceOf(CourseParametersUnavailableException.class);
        server.verify();
    }
}
