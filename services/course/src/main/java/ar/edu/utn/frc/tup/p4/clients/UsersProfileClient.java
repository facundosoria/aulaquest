package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Llamada micro-a-micro a users-service, siempre por el gateway: pedir el token
 * y usarlo. Nunca directo al micro destino, porque es el gateway el que valida
 * la identidad. El audience lo deriva users-service del scope via su catalogo;
 * si no coincide exacto responde 400, y es un solo audience por token.
 */
@Component
public class UsersProfileClient {

    /** Logger instance for external client calls. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UsersProfileClient.class);

    /**
     * Tamano maximo de lote para consultar perfiles por emails: el maximo que
     * acepta users-service, asi una cohorte entera (350 como mucho) va en una llamada.
     */
    private static final int BATCH_SIZE = 500;

    /** Scopes del catalogo: leer perfiles y consultar el padron por email. */
    private static final List<String> PROFILE_SCOPES = List.of("users.profile.read", "users.roster.read");

    /** Cliente apuntado al gateway, con propagacion de traza. */
    private final RestClient http;

    /** Tokens de servicio, uno por scope. */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokens;

    /**
     * Crea el cliente.
     *
     * @param gatewayRestClient cliente cuyo baseUrl es el gateway
     * @param serviceTokens proveedor de tokens de servicio
     */
    public UsersProfileClient(RestClient gatewayRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokens) {
        this.http = gatewayRestClient;
        this.tokens = serviceTokens;
    }

    /**
     * Lee el perfil de una persona en users-service.
     *
     * @param userId identificador de la persona
     * @return perfil devuelto por users-service
     */
    public Object fetchProfile(String userId) {
        return fetchProfile(userId, OrganizationScope.current());
    }

    /** Reads a profile in the organization that owns the related course resource.
     * @param userId user identifier
     * @param organizationId organization that owns the course resource
     * @return profile returned by Users
     */
    public Object fetchProfile(String userId, UUID organizationId) {
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        String token = serviceToken(organizationId);
        return http.get()
                .uri("/api/users/profile/{id}?organization_id={org}", userId, organizationId)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(Object.class);
    }

    /**
     * Lee en lote los perfiles de personas en users-service a partir de sus emails,
     * en la organizacion activa; sin organizacion la consulta se rechaza.
     *
     * @param emails lista de emails institucionales a consultar
     * @return lista de perfiles devueltos por users-service
     */
    public List<UserBatchRosterResponseDto> fetchProfilesByEmails(List<String> emails) {
        return fetchProfilesByEmails(emails, OrganizationScope.current());
    }

    /**
     * Reads a bounded batch of profiles inside one organization.
     * @param emails institutional emails to look up
     * @param organizationId organization used for the lookup
     * @return profiles returned by users-service
     */
    public List<UserBatchRosterResponseDto> fetchProfilesByEmails(List<String> emails, UUID organizationId) {
        if (emails == null || emails.isEmpty()) {
            return List.of();
        }
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        String token = serviceToken(organizationId);
        List<UserBatchRosterResponseDto> combined = new ArrayList<>();
        for (int i = 0; i < emails.size(); i += BATCH_SIZE) {
            List<String> chunk = emails.subList(i, Math.min(emails.size(), i + BATCH_SIZE));
            fetchChunk(chunk, organizationId, token, combined);
        }
        return combined;
    }

    /**
     * Reads names and institutional emails by account id within one organization.
     * Unknown, deleted, or cross-organization accounts are omitted.
     * @param userIds account ids to look up
     * @param organizationId organization the accounts must belong to
     * @return at most one row per distinct id
     */
    public List<UserRosterByIdDto> fetchRosterByIds(Collection<UUID> userIds, UUID organizationId) {
        List<UUID> ids = userIds == null ? List.of()
                : userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        String token = serviceToken(organizationId);
        List<UserRosterByIdDto> combined = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            List<UUID> chunk = ids.subList(i, Math.min(ids.size(), i + BATCH_SIZE));
            fetchRosterChunk(chunk, organizationId, token, combined);
        }
        return combined;
    }

    private void fetchRosterChunk(List<UUID> chunk, UUID organizationId, String token,
                                  List<UserRosterByIdDto> accumulator) {
        try {
            UserRosterByIdDto[] response = http.post()
                    .uri("/api/users/roster/by-ids?organization_id={org}", organizationId)
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("user_ids", chunk))
                    .retrieve()
                    .body(UserRosterByIdDto[].class);
            if (response != null) {
                Collections.addAll(accumulator, response);
            }
        } catch (RestClientException ex) {
            LOGGER.warn("Error fetching roster entries by ids from users-service: {}", ex.getMessage());
        }
    }

    private String serviceToken(UUID organizationId) {
        try {
            return tokens.token("users-service", PROFILE_SCOPES, null, organizationId);
        } catch (ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Users service is not available", exception);
        }
    }

    private void fetchChunk(List<String> chunk, UUID organizationId, String token,
                            List<UserBatchRosterResponseDto> accumulator) {
        try {
            UserBatchRosterResponseDto[] response = http.post()
                    .uri("/api/users/by-emails/contextual?organization_id={org}", organizationId)
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("emails", chunk))
                    .retrieve()
                    .body(UserBatchRosterResponseDto[].class);
            if (response != null) {
                Collections.addAll(accumulator, response);
            }
        } catch (Exception ex) {
            LOGGER.warn("Error fetching batch user profiles by emails from users-service: {}", ex.getMessage());
        }
    }

    /**
     * Reads the institutional email of a person in the active organization.
     *
     * @param userId person identifier
     * @return the email, or empty when Users does not return it
     */
    public Optional<String> fetchEmail(String userId) {
        return fetchEmail(userId, OrganizationScope.current());
    }

    /**
     * Reads an institutional email from the organization owning the course resource.
     * Uses the roster-by-id route; the profile route hides email from services.
     * @param userId user identifier
     * @param organizationId organization that owns the course resource
     * @return email, or empty when Users does not return it
     */
    public Optional<String> fetchEmail(String userId, UUID organizationId) {
        if (userId == null) {
            return Optional.empty();
        }
        UUID id;
        try {
            id = UUID.fromString(userId);
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
        return fetchRosterByIds(List.of(id), organizationId).stream()
                .filter(row -> row.found() && id.equals(row.userId()) && StringUtils.hasText(row.email()))
                .map(row -> row.email().trim())
                .findFirst();
    }

    /**
     * Reads the caller's email with the caller's own session: a service
     * token never sees a student's email, but anyone can read their own
     * account in any organization. Failures just yield no email.
     *
     * @return the caller's email, or empty without a session or an answer
     */
    public Optional<String> fetchOwnEmail() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return Optional.empty();
        }
        HttpServletRequest request = attributes.getRequest();
        String cookie = request.getHeader(HttpHeaders.COOKIE);
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(cookie) && !StringUtils.hasText(authorization)) {
            return Optional.empty();
        }
        try {
            return emailOf(http.get()
                    .uri("/api/users/me")
                    .headers(headers -> {
                        if (StringUtils.hasText(cookie)) {
                            headers.set(HttpHeaders.COOKIE, cookie);
                        }
                        if (StringUtils.hasText(authorization)) {
                            headers.set(HttpHeaders.AUTHORIZATION, authorization);
                        }
                    })
                    .retrieve()
                    .body(Object.class));
        } catch (RestClientException exception) {
            LOGGER.warn("Could not read the caller's own account from users-service: {}", exception.getMessage());
            return Optional.empty();
        }
    }

    private static Optional<String> emailOf(Object profile) {
        if (profile instanceof Map<?, ?> fields) {
            for (String key : List.of("email", "institutional_email", "institutionalEmail")) {
                if (fields.get(key) instanceof String email && !email.isBlank()) {
                    return Optional.of(email.trim());
                }
            }
        }
        return Optional.empty();
    }
}
