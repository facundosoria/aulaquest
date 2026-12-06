package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies effective parameter reads do not reuse the enrollment-only token. */
class CourseParametersTokenConfigTest {

    @Test
    void requestsTheParameterReadScopeForTheConfiguredCoursesAudience() throws IOException {
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setCourseAudience("configured-course-service");
        when(TokenStubs.token(provider, "configured-course-service", "course.parameters.read")).thenReturn("parameter-token");
        var interceptor = new ServiceTokenConfig().courseParametersServiceTokenInterceptor(provider, properties);
        var request = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://localhost/parameters/PAR-12"));

        try (var response = interceptor.intercept(request, new byte[0], (sent, body) -> {
            assertThat(sent.getHeaders().getFirst("Authorization")).isEqualTo("Bearer parameter-token");
            return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
        })) {
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        }

        TokenStubs.token(verify(provider), "configured-course-service", "course.parameters.read");
    }
}
