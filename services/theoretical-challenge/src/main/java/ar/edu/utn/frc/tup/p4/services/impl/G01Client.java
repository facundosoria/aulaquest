package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.UsersClientProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.dtos.users.PublicProfileResponse;
import ar.edu.utn.frc.tup.p4.dtos.users.UserByIdResponse;
import ar.edu.utn.frc.tup.p4.dtos.users.UsersByIdsRequest;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.services.G01Port;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Arrays;
import java.util.Objects;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * HU115: consulta el nombre publico del alumno a Usuarios por el gateway.
 *
 * <p>Sigue {@code users-service-http-contract} v2 de SkillHub: {@code GET /api/users/profile/{id}} con un token
 * de servicio {@code users.profile.read} para la audiencia {@code users-service}. El path y el token salen de
 * {@link UsersClientProperties}. Si Usuarios no responde o el token no se emite, el nombre queda vacio y la
 * revision sigue funcionando.</p>
 *
 * <p>Los nombres de varias personas salen de un solo {@code POST /api/users/by-ids?organization_id=}, con un token
 * {@code users.directory.by-ids}: encuentra cuentas en cualquier estado, asi que un docente dado de baja sigue
 * teniendo nombre.</p>
 */
@Slf4j
@Component
public final class G01Client implements G01Port {

    /** Cliente HTTP hacia Usuarios por el gateway, con sus propios tiempos limite. */
    private final RestClient restClient;
    /** Emisor del token propio del servicio. */
    private final ServiceTokenProvider tokens;
    /** Path del perfil publico detras del gateway. */
    private final String profilePath;
    /** Audiencia y scope del token para consultar perfiles. */
    private final ServiceTokenGrant profileGrant;
    /** Path de los nombres por lote detras del gateway. */
    private final String byIdsPath;
    /** Audiencia y scope del token del pedido por lote. */
    private final ServiceTokenGrant byIdsGrant;

    /** Cuantos ids acepta Usuarios por pedido. */
    private static final int MAX_IDS = 200;

    /**
     * Crea el cliente del puerto.
     *
     * @param client      cliente HTTP hacia Usuarios
     * @param tokenProvider proveedor compartido de tokens de servicio
     * @param properties  path, audiencia y scope del contrato de Usuarios
     */
    public G01Client(@Qualifier("usersRestClient") final RestClient client,
                     final ServiceTokenProvider tokenProvider,
                     final UsersClientProperties properties) {
        this.restClient = client;
        this.tokens = tokenProvider;
        this.profilePath = UriComponentsBuilder.fromUriString(properties.profilePath())
                .queryParam("organization_id", "{organizationId}").build().toUriString();
        this.profileGrant = properties.grant();
        this.byIdsPath = properties.byIdsPath();
        this.byIdsGrant = properties.byIdsGrant();
    }

    @Override
    public Optional<String> displayNameOf(final UUID organizationId, final String userId) {
        try {
            final String token = tokens.token(profileGrant.audience(), List.of(profileGrant.scope()), null,
                    organizationId);
            final PublicProfileResponse response = restClient.get()
                    .uri(profilePath, Map.of("id", userId, "organizationId", organizationId))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(PublicProfileResponse.class);
            return response == null ? Optional.empty()
                    : Optional.ofNullable(joinNames(response.firstNames(), response.lastNames()));
        } catch (ServiceTokenUnavailableException | RestClientException failure) {
            log.debug("[HU115] No se pudo consultar el nombre publico en Usuarios: {}",
                    failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public Map<String, String> displayNamesOf(final UUID organizationId, final Collection<String> userIds) {
        // Un id que no es UUID haria rechazar el lote entero: queda sin nombre, como uno no encontrado.
        final Map<String, String> originals = new LinkedHashMap<>();
        for (final String userId : userIds) {
            asUuid(userId).ifPresent(id -> originals.putIfAbsent(id.toString(), userId));
        }
        final Map<String, String> names = new HashMap<>();
        if (organizationId == null || originals.isEmpty()) {
            return names;
        }
        final List<UUID> ids = originals.keySet().stream().map(UUID::fromString).toList();
        try {
            final String token = tokens.token(byIdsGrant.audience(), List.of(byIdsGrant.scope()), null,
                    organizationId);
            for (int from = 0; from < ids.size(); from += MAX_IDS) {
                for (final UserByIdResponse row : batch(organizationId, token,
                        ids.subList(from, Math.min(from + MAX_IDS, ids.size())))) {
                    final String name = fullName(row);
                    final String original = asUuid(row.userId()).map(UUID::toString).map(originals::get).orElse(null);
                    if (name != null && original != null) {
                        names.put(original, name);
                    }
                }
            }
        } catch (ServiceTokenException | ServiceTokenUnavailableException | RestClientException failure) {
            log.debug("[HU115] No se pudieron consultar los nombres por lote en Usuarios: {}",
                    failure.getClass().getSimpleName());
        }
        return names;
    }

    /**
     * Un lote de hasta {@code MAX_IDS} ids. Vive aparte del recorrido para no armar el pedido dentro del ciclo.
     *
     * @param organizationId la organizacion de los usuarios
     * @param token          el token del servicio
     * @param ids            los ids del lote
     * @return las filas que respondio Usuarios; ninguna si no respondio cuerpo
     */
    private List<UserByIdResponse> batch(final UUID organizationId, final String token, final List<UUID> ids) {
        final UserByIdResponse[] rows = restClient.post()
                .uri(uri -> uri.path(byIdsPath).queryParam("organization_id", organizationId).build())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(new UsersByIdsRequest(ids))
                .retrieve().body(UserByIdResponse[].class);
        return rows == null ? List.of() : Arrays.stream(rows).filter(Objects::nonNull).toList();
    }

    private static Optional<UUID> asUuid(final String userId) {
        try {
            return userId == null ? Optional.empty() : Optional.of(UUID.fromString(userId));
        } catch (IllegalArgumentException notUuid) {
            return Optional.empty();
        }
    }

    private static String fullName(final UserByIdResponse row) {
        return row.found() ? joinNames(row.firstNames(), row.lastNames()) : null;
    }

    /**
     * Nombres y apellidos de Usuarios en un solo nombre mostrado, igual en el perfil y en el lote.
     *
     * @param firstNames los nombres, o null
     * @param lastNames  los apellidos, o null
     * @return el nombre armado, o null si no hay ninguna parte con texto
     */
    private static String joinNames(final String firstNames, final String lastNames) {
        final String name = Stream.of(firstNames, lastNames).filter(part -> part != null && !part.isBlank())
                .map(String::strip).collect(Collectors.joining(" "));
        return name.isEmpty() ? null : name;
    }
}
