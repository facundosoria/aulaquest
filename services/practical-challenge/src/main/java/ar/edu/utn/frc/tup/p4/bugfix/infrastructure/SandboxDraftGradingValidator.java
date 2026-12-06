package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.bugfix.application.DraftGradingValidator;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.UUID;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

/** Uses Sandbox's canonical schema, suite and 100-point validation without saving. */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
public final class SandboxDraftGradingValidator implements DraftGradingValidator {

    /** Gateway client with bounded timeouts. */
    private final RestClient http;
    /** Shared service credentials and token cache. */
    private final ServiceTokenClient tokens;
    /** Sandbox audience and scope. */
    private final SandboxClientProperties properties;
    /** Gateway-relative canonical validation path. */
    private final String path;

    /**
     * Creates the read-only grading adapter.
     * @param client gateway HTTP client
     * @param tokenClient shared service token client
     * @param clientProperties Sandbox audience and scope
     * @param validationPath canonical validation endpoint
     */
    public SandboxDraftGradingValidator(RestClient client, ServiceTokenClient tokenClient,
            SandboxClientProperties clientProperties,
            @Value("${app.engine.sandbox-client.grading-validation-path:/api/sandbox/grading/config/validate}")
            String validationPath) {
        http = client;
        tokens = tokenClient;
        properties = clientProperties;
        path = validationPath;
    }

    /** {@inheritDoc} */
    @Override
    public void validate(String gradingConfig) {
        validate(gradingConfig, currentOrganization());
    }

    @Override
    public void validate(String gradingConfig, UUID organizationId) {
        try {
            ValidationResponse result = http.post().uri(path + "?organization_id={organizationId}", organizationId)
                    .headers(headers -> headers.setBearerAuth(tokens.token(properties.getAudience(),
                            properties.getScope(), organizationId)))
                    .contentType(MediaType.APPLICATION_JSON).body(Map.of("grading_config", gradingConfig))
                    .retrieve().body(ValidationResponse.class);
            if (result == null || !result.valid()) {
                throw new IllegalStateException("Sandbox returned no valid grading confirmation");
            }
        } catch (HttpClientErrorException rejected) {
            if (rejected.getStatusCode().value() == HttpStatus.UNPROCESSABLE_CONTENT.value()
                    || rejected.getStatusCode().value() == HttpStatus.BAD_REQUEST.value()) {
                throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID,
                        "Invalid tests/grading.yml: validate its schema, suites, selectors and 100-point total", rejected);
            }
            if (rejected.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()
                    || rejected.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                tokens.invalidate(properties.getAudience(), properties.getScope(), organizationId);
            }
            throw unavailable(rejected);
        } catch (RestClientException | IllegalStateException failure) {
            throw unavailable(failure);
        }
    }

    private static BugFixBaselineException unavailable(Throwable cause) {
        return new BugFixBaselineException(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE,
                "Draft grading validation is unavailable; retry when Sandbox is available. Nothing was saved", cause);
    }

    private static UUID currentOrganization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            try {
                return UUID.fromString(attributes.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID));
            } catch (IllegalArgumentException | NullPointerException invalid) {
                throw new IllegalStateException("A valid X-Organization-Id is required for Sandbox calls", invalid);
            }
        }
        throw new IllegalStateException("An organization is required for Sandbox calls");
    }

    /**
     * Canonical successful validation response; warnings do not affect validity.
     * @param valid true only when Sandbox accepted the complete grading contract
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ValidationResponse(boolean valid) { }
}
