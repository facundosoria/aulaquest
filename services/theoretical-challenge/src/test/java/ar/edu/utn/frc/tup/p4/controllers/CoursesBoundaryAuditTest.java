package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.configs.CoursesCircuitBreakerProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientConfig;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.services.CoursesCallGuard;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Profile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SEG-04/05: traduccion real del cliente y su breaker hasta la respuesta HTTP. */
class CoursesBoundaryAuditTest {
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final CoursesClientProperties properties = new CoursesClientProperties(URI.create("http://courses.test"),
            Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(30));
    private final CircuitBreaker breaker = new CoursesClientConfig().coursesCircuitBreaker(properties,
            new CoursesCircuitBreakerProperties(50, 4), registry);

    @ParameterizedTest
    @CsvSource({"60,60", "0,30", "-1,30", "malformed,30", "9223372036854775808,30"})
    void SEG04_rateLimitBecomesUnavailableWithoutRetry(final String remoteWait, final String expectedWait) throws Exception {
        final RestClient.Builder builder = RestClient.builder().baseUrl("http://courses.test");
        final MockRestServiceServer remote = MockRestServiceServer.bindTo(builder).build();
        remote.expect(requestTo("http://courses.test/membership"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", remoteWait));
        final CoursesCallGuard guard = new CoursesCallGuard(properties, breaker, mock(ServiceTokenProvider.class), registry);
        final var mvc = MockMvcBuilders.standaloneSetup(new Probe(guard, builder.build()))
                .setControllerAdvice(new ApiExceptionHandler(Clock.systemUTC(), registry)).build();
        mvc.perform(get("/probe")).andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", expectedWait))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("courses"));
        remote.verify();
        assertThat(breaker.getMetrics().getNumberOfBufferedCalls()).isZero();
    }

    @Test
    void SEG05_tokenFailureDoesNotCountAsSuccessOrFailure() {
        final ServiceTokenProvider tokens = (audience, scopes, behalf, organization) -> {
            throw new ServiceTokenUnavailableException();
        };
        final CoursesCallGuard guard = new CoursesCallGuard(properties, breaker, tokens, registry);
        assertThatThrownBy(() -> guard.call(new ServiceTokenGrant("courses-service", "course.enrollment.read"),
                UUID.randomUUID(), token -> "no se debe llamar"))
                .isInstanceOf(CoursesUnavailableException.class);
        assertThat(breaker.getMetrics().getNumberOfBufferedCalls()).isZero();
        assertThat(breaker.getMetrics().getNumberOfSuccessfulCalls()).isZero();
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Profile("courses-boundary-probe")
    @RestController
    static class Probe {
        private final CoursesCallGuard guard;
        private final RestClient client;

        Probe(final CoursesCallGuard callGuard, final RestClient restClient) {
            guard = callGuard;
            client = restClient;
        }

        @GetMapping("/probe")
        String membership() {
            return guard.call(() -> client.get().uri("/membership").retrieve().body(String.class));
        }
    }
}
