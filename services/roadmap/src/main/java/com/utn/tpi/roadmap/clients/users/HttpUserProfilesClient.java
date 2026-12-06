package com.utn.tpi.roadmap.clients.users;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Reads full individual profiles and delegates rankings to the batch client.
 * Separate caches preserve full-profile fields absent from mini profiles.
 */
@Slf4j
public final class HttpUserProfilesClient implements UserProfilesClient {

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Tenant-scoped ranking profile lookup. */
    private final BatchUserProfilesClient batchProfiles;

    /** Configuración del cliente. */
    private final UserProfilesProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Perfiles ya consultados: encontrados o ausentes, cada uno con su TTL. */
    private final Cache<UUID, Optional<UserProfile>> cache;

    /** Última falla de Users: no se reintenta hasta que venza. */
    private final Cache<Boolean, String> failures;

    /** Reloj de las cachés y del tope de tiempo por consulta. */
    private final Ticker clock;

    /** Hasta cuándo no se vuelve a pedir el token con legajo; nulo si se puede pedir. */
    private final AtomicReference<Long> legajoOnHoldUntil = new AtomicReference<>();

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param profilesProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpUserProfilesClient(RestClient.Builder clientBuilder, UserProfilesProperties profilesProperties,
                                  TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, profilesProperties, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con reloj configurable para pruebas.
     * @param clientBuilder constructor de {@link RestClient}
     * @param profilesProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de la caché
     */
    public HttpUserProfilesClient(RestClient.Builder clientBuilder, UserProfilesProperties profilesProperties,
                                  TechnicalTokenProvider technicalTokenProvider, Ticker ticker) {
        this.restClient = clientBuilder.build();
        this.properties = profilesProperties;
        this.batchProfiles = new BatchUserProfilesClient(restClient, profilesProperties, technicalTokenProvider, ticker);
        this.tokenProvider = technicalTokenProvider;
        this.clock = ticker;
        this.cache = Caffeine.newBuilder()
                .expireAfter(new ProfileExpiry(profilesProperties.cache().ttl(),
                        profilesProperties.cache().missingTtl()))
                .maximumSize(profilesProperties.cache().maxSize())
                .ticker(ticker)
                .build();
        this.failures = Caffeine.newBuilder()
                .expireAfterWrite(profilesProperties.cache().failureTtl())
                .maximumSize(1)
                .ticker(ticker)
                .build();
    }

    @Override
    public Optional<UserProfile> profileOf(UUID userId) {
        String recentFailure = failures.getIfPresent(Boolean.TRUE);
        if (recentFailure != null) {
            throw new UserProfilesUnavailableException(recentFailure, null);
        }
        try {
            return cache.get(userId, this::fetch);
        } catch (UserProfilesUnavailableException e) {
            // Se avisa una vez por ventana de falla, no en cada consulta del ranking.
            log.warn("Perfiles de Users no disponibles; no se reintenta por {}: {}",
                    properties.cache().failureTtl(), e.getMessage());
            failures.put(Boolean.TRUE, e.getMessage());
            throw e;
        }
    }

    /** Returns cached mini profiles and loads missing ids in bounded batches. */
    @Override
    public Map<UUID, UserProfile> profilesOf(List<UUID> userIds) {
        return batchProfiles.profilesOf(userIds);
    }

    private Optional<UserProfile> fetch(UUID userId) {
        String accessToken = technicalToken();
        ProfileResponse response;
        try {
            response = restClient.get()
                    .uri(properties.baseUrl() + properties.path(), userId)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(ProfileResponse.class);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw new UserProfilesUnavailableException("Users no respondió el perfil: " + e.getMessage(), e);
        }
        if (response == null) {
            throw new UserProfilesUnavailableException("Users devolvió el perfil vacío", null);
        }
        if (isBlank(response.firstNames()) || isBlank(response.lastNames())) {
            // Perfil incompleto de este alumno: como el 404, no afecta al resto del ranking.
            log.warn("Users devolvió el perfil de {} sin nombre o apellido; sale con seudónimo", userId);
            return Optional.empty();
        }
        return Optional.of(new UserProfile(userId, response.firstNames(), response.lastNames(),
                response.fileNumber(), response.avatarUrl()));
    }

    private String technicalToken() {
        String audience = properties.token().audience();
        try {
            String withLegajo = tokenWithLegajo(audience);
            return withLegajo == null ? tokenProvider.requireToken(audience, properties.token().scope()) : withLegajo;
        } catch (TechnicalTokenUnavailableException e) {
            throw new UserProfilesUnavailableException("No hay token técnico para Users: " + e.getMessage(), e);
        }
    }

    /**
     * Token con el scope del legajo además del de perfil. Si Users lo rechaza
     * (400: scope no otorgado), no se vuelve a pedir por
     * {@code cache.missing-ttl}. Una falla de red no suspende el legajo.
     * @param audience audience de Users
     * @return el token, o nulo si hay que pedir el perfil sin legajo
     */
    private String tokenWithLegajo(String audience) {
        String optional = properties.token().optionalScope();
        Long onHoldUntil = legajoOnHoldUntil.get();
        if (isBlank(optional) || onHoldUntil != null && clock.read() - onHoldUntil < 0) {
            return null;
        }
        try {
            return tokenProvider.requireToken(audience, properties.token().scope() + ' ' + optional);
        } catch (TechnicalTokenUnavailableException e) {
            if (!(e.getCause() instanceof HttpClientErrorException)) {
                throw e;
            }
            log.warn("Users rechazó el token con {}; los perfiles se piden sin legajo por {}: {}",
                    optional, properties.cache().missingTtl(), e.getMessage());
            legajoOnHoldUntil.set(clock.read() + properties.cache().missingTtl().toNanos());
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Expira cada entrada según el resultado: TTL normal si Users encontró el
     * perfil y TTL corto si respondió que no existe.
     */
    private static final class ProfileExpiry implements Expiry<UUID, Optional<UserProfile>> {

        /** Vida de un perfil encontrado, en nanosegundos. */
        private final long profileTtlNanos;

        /** Vida del "Users no lo tiene", en nanosegundos. */
        private final long missingTtlNanos;

        /**
         * @param profileTtl vida de un perfil encontrado
         * @param missingTtl vida del 404
         */
        private ProfileExpiry(Duration profileTtl, Duration missingTtl) {
            this.profileTtlNanos = profileTtl.toNanos();
            this.missingTtlNanos = missingTtl.toNanos();
        }

        @Override
        public long expireAfterCreate(UUID key, Optional<UserProfile> value, long currentTime) {
            return value.isPresent() ? profileTtlNanos : missingTtlNanos;
        }

        @Override
        public long expireAfterUpdate(UUID key, Optional<UserProfile> value, long currentTime,
                                      long currentDuration) {
            return currentDuration;
        }

        @Override
        public long expireAfterRead(UUID key, Optional<UserProfile> value, long currentTime,
                                    long currentDuration) {
            return currentDuration;
        }
    }

    /**
     * Perfil de Users ({@code ProfileResponse}); solo lo que Roadmap usa. Los
     * nombres del wire (snake_case) se fijan con {@code @JsonProperty}.
     * @param firstNames nombres
     * @param lastNames apellidos
     * @param fileNumber legajo; solo viaja con el scope que lo habilita
     * @param avatarUrl URL firmada del avatar
     */
    private record ProfileResponse(@JsonProperty("first_names") String firstNames,
                                   @JsonProperty("last_names") String lastNames,
                                   @JsonProperty("legajo") String fileNumber,
                                   @JsonProperty("avatar_url") String avatarUrl) {
    }
}
