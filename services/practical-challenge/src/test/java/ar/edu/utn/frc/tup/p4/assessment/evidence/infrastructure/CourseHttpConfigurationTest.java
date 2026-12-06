package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.config.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CourseHttpConfigurationTest {

    @Test
    void courseRestClientPropagatesTheRequestId() {
        RestClient.Builder builder = mock(RestClient.Builder.class, RETURNS_SELF);
        ServiceClientProperties serviceProperties =
                new ServiceClientProperties("http://gateway.test", "practical-challenge-service", "");
        TeachingMembershipProperties courseProperties = new TeachingMembershipProperties(
                "/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}",
                "course-service", "course.teaching-membership.read", Duration.ofSeconds(2), Duration.ofSeconds(3));

        new CourseHttpConfiguration().courseRestClient(builder, serviceProperties, courseProperties);

        verify(builder).requestInterceptor(any(RequestIdPropagationInterceptor.class));
    }
}
