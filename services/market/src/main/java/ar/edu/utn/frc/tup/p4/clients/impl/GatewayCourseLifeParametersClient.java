package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.configs.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Duration;

/**
 * Reads a cohort's effective PAR-12 through the Gateway.
 * Courses owns the defaults and overrides. Each purchase reads it afresh,
 * with no static fallback when the answer is unavailable or invalid.
 */
@Component
public class GatewayCourseLifeParametersClient {

    /** Parameter whose value defines initial and maximum lives. */
    private static final String PARAMETER_KEY = "PAR-12";

    /** Reader kept separate from Spring's Jackson 3 HTTP converter. */
    private static final ObjectMapper READER = new ObjectMapper();

    /** Gateway client with bounded timeouts and the parameter-read service token. */
    private final RestClient restClient;

    /** Effective parameter route below the configured Courses prefix. */
    private final String parameterPath;

    /**
     * Builds a Courses parameter reader without changing the shared Gateway client.
     * @param gatewayRestClient shared Gateway transport and trace propagation
     * @param properties Courses route prefix and timeouts
     * @param tokenInterceptor token restricted to course.parameters.read
     */
    public GatewayCourseLifeParametersClient(
            @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
            CourseClientProperties properties,
            @Qualifier(ServiceTokenConfig.COURSE_PARAMETERS_TOKEN_INTERCEPTOR)
                    ClientHttpRequestInterceptor tokenInterceptor) {
        SimpleClientHttpRequestFactory factory = new NoRedirectRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = gatewayRestClient.mutate().requestFactory(factory)
                .requestInterceptor(tokenInterceptor).build();
        this.parameterPath = properties.getBasePath() + "/course-cohorts/{id}/parameters/PAR-12";
    }

    /**
     * Returns the effective maximum of this cohort, including a zero-life maximum.
     * The cohort is read in the caller's organization, sent as {@code organization_id}
     * like the other Cursos calls; without it Cursos would answer for its default one.
     * @param courseId cohort whose effective PAR-12 is requested
     * @return nonnegative maximum, validated against the returned initial lives
     * @throws CourseServiceUnavailableException when Courses cannot prove the limit
     */
    public int getMaxLives(String courseId) {
        try {
            if (courseId == null || courseId.isBlank()) {
                throw new IllegalArgumentException("Cohort identifier is required");
            }
            String body = restClient.get()
                    .uri(builder -> GatewayCourseCohortClient.withOrganization(builder.path(parameterPath))
                            .build(courseId))
                    .accept(MediaType.APPLICATION_JSON).retrieve()
                    .onStatus(status -> !HttpStatus.OK.isSameCodeAs(status), (request, response) -> {
                        throw new CourseServiceUnavailableException();
                    }).body(String.class);
            return readMaxLives(body, courseId);
        } catch (RuntimeException | JsonProcessingException ex) {
            throw new CourseServiceUnavailableException("No se pudo consultar el límite de vidas del curso. "
                    + "No se te cobró nada. Intentá nuevamente más tarde.", ex);
        }
    }

    /**
     * Validates the same effective-value contract consumed by Accounting.
     * @param body Courses response body
     * @param courseId requested cohort
     * @return validated maximum
     * @throws JsonProcessingException when the body is not JSON
     */
    private static int readMaxLives(String body, String courseId) throws JsonProcessingException {
        JsonNode response = body == null ? null : READER.readTree(body);
        if (response == null || !response.isObject()
                || !PARAMETER_KEY.equalsIgnoreCase(response.path("key").asText())
                || !courseId.equalsIgnoreCase(response.path("course_cohort_id").asText())) {
            throw new IllegalArgumentException("Courses did not return PAR-12 for the requested cohort");
        }
        int initialLives = nonnegativeInteger(response.path("value").path("initial_lives"));
        int maxLives = nonnegativeInteger(response.path("value").path("max_lives"));
        if (initialLives > maxLives) {
            throw new IllegalArgumentException("PAR-12 initial_lives exceeds max_lives");
        }
        return maxLives;
    }

    /**
     * Rejects missing, fractional, negative or out-of-range parameter values.
     * @param value numeric JSON field
     * @return validated integer
     */
    private static int nonnegativeInteger(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw new IllegalArgumentException("PAR-12 lives must be nonnegative integers");
        }
        return value.intValue();
    }

    /** Prevents sending a service token to a redirected destination. */
    private static final class NoRedirectRequestFactory extends SimpleClientHttpRequestFactory {
        /** {@inheritDoc} */
        @Override
        protected void prepareConnection(HttpURLConnection connection, String method) throws IOException {
            super.prepareConnection(connection, method);
            connection.setInstanceFollowRedirects(false);
        }
    }
}
