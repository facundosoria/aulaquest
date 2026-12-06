package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Asks users-service about the device a student confirms attendance from. Same way in as
 * {@link UsersProfileClient}: always through the gateway, with a service token. The suspicion
 * alerts only warn the professor, so any failure here answers empty and never stops a student.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class UsersDeviceSignalsClient {

    /** Logger instance for external client calls. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UsersDeviceSignalsClient.class);

    /** Scope del catalogo que habilita leer las senales de dispositivo. */
    private static final String DEVICE_SCOPE = "users.attendance-device.read";

    /** Cliente apuntado al gateway. */
    private final RestClient http;

    /** Tokens de servicio, uno por scope. */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokens;

    /**
     * Crea el cliente.
     *
     * @param gatewayRestClient cliente cuyo baseUrl es el gateway
     * @param serviceTokens proveedor de tokens de servicio
     */
    public UsersDeviceSignalsClient(RestClient gatewayRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokens) {
        this.http = gatewayRestClient;
        this.tokens = serviceTokens;
    }

    /**
     * Pide las senales de dispositivo de un alumno.
     *
     * @param request alumno, dispositivo, sesion y alumnos ya presentes en la clase
     * @return las senales, o vacio si users-service no pudo responder
     */
    public Optional<DeviceSignalsResponseDto> fetch(DeviceSignalsRequestDto request) {
        return fetch(request, OrganizationScope.current());
    }

    /** Reads device signals in the organization that owns the attendance request.
     * @param request student, device, session, and attendees
     * @param organizationId organization that owns the attendance request
     * @return the normalized signals, or empty when unavailable
     */
    public Optional<DeviceSignalsResponseDto> fetch(DeviceSignalsRequestDto request, UUID organizationId) {
        try {
            if (organizationId == null) {
                throw new IllegalArgumentException("organization_id is required to read device signals");
            }
            DeviceSignalsResponseDto response = http.post()
                    .uri("/api/users/attendance/device-signals?organization_id={organizationId}", organizationId)
                    .header("Authorization", "Bearer "
                            + tokens.token("users-service", List.of(DEVICE_SCOPE), null, organizationId))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(DeviceSignalsResponseDto.class);
            return Optional.ofNullable(response).map(DeviceSignalsResponseDto::normalized);
        } catch (RuntimeException ex) {
            // Never the request: it carries the device id.
            LOGGER.warn("Device signals unavailable, the device alerts are skipped: {}", ex.getMessage());
            return Optional.empty();
        }
    }
}
