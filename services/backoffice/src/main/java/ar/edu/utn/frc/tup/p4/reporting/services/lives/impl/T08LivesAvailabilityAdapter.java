package ar.edu.utn.frc.tup.p4.reporting.services.lives.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.reporting.configs.t08.T08ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesIds;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.LivesLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesLookupPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

// Only a 401 renews the token, once (ServiceTokenInterceptor); a 403 is a
// service failure at once. Nothing is thrown: every
// outcome is a LivesLookup. The body is read here, not bound to a DTO, so a
// string or decimal current_lives is refused instead of coerced. The logs
// carry only the status and the exception class: never the body of T08 nor
// the URL with the ids.
/**
 * Lives of one student read from accounting-service (T08) through the Gateway
 * with GET {lives-path}: 200 FOUND, 404 of T08 NO_ACCOUNT, 400/409/422 or an
 * unusable 200 STUDENT_REJECTED, anything else SERVICE_UNAVAILABLE.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "reporting.t08-lives.enabled", havingValue = "true")
public class T08LivesAvailabilityAdapter implements StudentLivesLookupPort {

    /** Error codes of T08 that mean there is no account (yet) in the cohort. */
    static final Set<String> NO_ACCOUNT_CODES =
            Set.of("ACCOUNTING_ACCOUNT_NOT_FOUND", "ACCOUNTING_ACCOUNT_PROVISIONING");

    /** Statuses that reject one student, not the service. */
    static final Set<Integer> STUDENT_STATUSES = Set.of(HttpStatus.BAD_REQUEST.value(),
            HttpStatus.CONFLICT.value(), HttpStatus.UNPROCESSABLE_ENTITY.value());

    /** Largest body read from T08, in bytes; the answer is a few dozens. */
    static final int MAX_BODY_BYTES = 8_192;

    /** Client to T08 with the lives scope, injected by bean name. */
    private final RestClient t08LivesRestClient;

    /** Settings of the T08 client: path and scope of the lives read. */
    private final T08ClientProperties properties;

    /** Reader of the body of T08. */
    private final ObjectMapper objectMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public LivesLookup lookUp(String courseId, String studentId) {
        if (!LivesIds.isValidCourse(courseId) || !LivesIds.isValid(studentId)) {
            log.warn("Lives not asked to T08: an id does not match the allowed pattern");
            return LivesLookup.studentRejected();
        }
        try {
            return t08LivesRestClient.get()
                    .uri(properties.getLivesPath(), courseId, studentId)
                    .exchange((request, response) -> classify(response.getStatusCode(), body(response)));
        } catch (RestClientException | ServiceTokenException failure) {
            log.warn("T08 lives read failed: {}", failure.getClass().getSimpleName());
            return LivesLookup.serviceUnavailable();
        }
    }

    /**
     * Turns the answer of T08 into a lookup.
     *
     * @param status status of the answer
     * @param body body as JSON, null when empty or not JSON
     * @return the lookup
     */
    private LivesLookup classify(HttpStatusCode status, JsonNode body) {
        if (status.is2xxSuccessful()) {
            JsonNode lives = body == null ? null : body.get("current_lives");
            if (lives == null || !lives.isIntegralNumber() || !lives.canConvertToInt() || lives.intValue() < 0) {
                log.warn("T08 answered {} without a valid current_lives", status.value());
                return LivesLookup.studentRejected();
            }
            return LivesLookup.found(lives.intValue());
        }
        if (HttpStatus.NOT_FOUND.isSameCodeAs(status)) {
            JsonNode code = body == null ? null : body.get("code");
            if (code != null && code.isTextual() && NO_ACCOUNT_CODES.contains(code.asText())) {
                return LivesLookup.noAccount();
            }
            log.warn("T08 answered 404 without an account code: check the path {}{} and the Gateway route",
                    properties.getBasePath(), properties.getLivesPath());
            return LivesLookup.serviceUnavailable();
        }
        if (STUDENT_STATUSES.contains(status.value())) {
            log.warn("T08 rejected the lives read of one student with {}", status.value());
            return LivesLookup.studentRejected();
        }
        log.warn("T08 answered the lives read with {}: check the scope {} if it is 401 or 403",
                status.value(), properties.getLivesScope());
        return LivesLookup.serviceUnavailable();
    }

    /**
     * Reads the body as JSON, up to the size limit.
     *
     * @param response the answer of T08
     * @return the JSON, or null when empty, too large or not JSON
     * @throws IOException when the connection fails while reading
     */
    private JsonNode body(ClientHttpResponse response) throws IOException {
        byte[] bytes;
        try (InputStream stream = response.getBody()) {
            bytes = stream.readNBytes(MAX_BODY_BYTES);
        }
        if (bytes.length == 0 || bytes.length == MAX_BODY_BYTES) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(new String(bytes, StandardCharsets.UTF_8));
            return node != null && node.isObject() ? node : null;
        } catch (JsonProcessingException notJson) {
            return null;
        }
    }
}
