package ar.edu.utn.frc.tup.p4.platform.stubs;

import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CallbackTriggerRequest;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CorrectionRequest;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CorrectionResultRequest;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Development stub for the correction service.
 *
 * <p>It stays disabled unless {@code challenge.stubs.enabled=true}.
 */
@RestController
@Profile("dev & !prod")
@ConditionalOnProperty(name = "challenge.stubs.enabled", havingValue = "true")
public class CorrectionStubController {

    /** HMAC algorithm used by the callback signature. */
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    /** Correction requests waiting for a callback trigger. */
    private final Map<UUID, CorrectionRequest> pendingRequests = new ConcurrentHashMap<>();

    /** HTTP client used to call the Challenge callback. */
    private final RestTemplate restTemplate;

    /** Mapper that creates the bytes sent and signed. */
    private final ObjectMapper objectMapper;

    /** Callback URL template with an {@code %s} attempt ID placeholder. */
    @Value("${challenge.stubs.correction.callback-url:http://localhost:${server.port:8080}/api/intentos/%s/resultado}")
    private String callbackUrlTemplate;

    /** Shared secret used to sign callbacks. */
    @Value("${challenge.stubs.correction.signature-secret:demo-oV7NwnNJZD}")
    private String signatureSecret;

    /**
     * Creates the stub with the application JSON mapper.
     *
     * @param mapper mapper used for callback serialization
     */
    public CorrectionStubController(ObjectMapper mapper) {
        this.restTemplate = new RestTemplate();
        this.objectMapper = mapper;
    }

    /**
     * Stores a correction request until its callback is triggered.
     *
     * @param request correction request
     * @return 202 when stored, or 409 when it is already pending
     */
    @PostMapping("/correccion/enviar")
    public ResponseEntity<Void> submitForCorrection(
            @Valid @RequestBody CorrectionRequest request) {
        CorrectionRequest previous = pendingRequests.putIfAbsent(request.attemptId(), request);
        if (previous != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        return ResponseEntity.accepted().build();
    }

    /**
     * Sends a manually triggered correction result.
     *
     * @param attemptId attempt receiving the result
     * @param trigger score values to send
     * @return callback response, or 404 when no request is pending
     */
    @PostMapping("/stubs/correccion/disparar/{intentoId}")
    public ResponseEntity<String> triggerCallback(
            @PathVariable("intentoId") UUID attemptId, @Valid @RequestBody CallbackTriggerRequest trigger) {
        CorrectionRequest request = pendingRequests.get(attemptId);
        if (request == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body("No correction request is pending for attempt " + attemptId);
        }

        CorrectionResultRequest result = new CorrectionResultRequest(
                trigger.score(), trigger.aiUsageScore(), request.idempotencyKey(),
                OffsetDateTime.now(), trigger.complexity());

        byte[] body = serialize(result);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Correction-Signature", sign(body));
        HttpEntity<byte[]> httpRequest = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<String> response = restTemplate.postForEntity(
                    callbackUrlTemplate.formatted(attemptId), httpRequest, String.class);
            if (response.getStatusCode().is2xxSuccessful()) {
                pendingRequests.remove(attemptId, request);
            }
            return ResponseEntity.status(response.getStatusCode()).body(response.getBody());
        } catch (RestClientException e) {
            HttpStatusCode status = extractStatus(e);
            return ResponseEntity.status(status)
                    .body("The Challenge callback has not responded yet (expected until G09-HU08): "
                            + e.getMessage());
        }
    }

    private HttpStatusCode extractStatus(RestClientException e) {
        if (e instanceof HttpStatusCodeException statusException) {
            return statusException.getStatusCode();
        }
        return HttpStatus.BAD_GATEWAY;
    }

    private byte[] serialize(CorrectionResultRequest result) {
        try {
            return objectMapper.writeValueAsBytes(result);
        } catch (JacksonException e) {
            throw new IllegalStateException("Could not serialize the correction callback", e);
        }
    }

    private String sign(byte[] body) {
        return sign(body, signatureSecret);
    }

    static String sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] signature = mac.doFinal(body);
            return HexFormat.of().formatHex(signature);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Could not sign the correction callback", e);
        }
    }
}
