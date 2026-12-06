package com.utn.tpi.roadmap.clients.users;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl gateway URL
 * @param path individual profile path
 * @param timeout request timeout
 * @param token service audience and scopes
 * @param cache cache lifetime, size and request budget
 * @param mode HTTP or stub mode
 */
@Validated
@ConfigurationProperties(prefix = "app.clients.user-profiles")
public record UserProfilesProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/users/profile/{userId}") String path,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue Token token,
        @NotNull @DefaultValue Cache cache,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /**
     * En modo {@code http} exige audience y scope del token de servicio: sin
     * alguno de los dos no se puede emitir ni audienciar la llamada.
     */
    public UserProfilesProperties {
        if (mode == ClientMode.HTTP && (isBlank(token.audience()) || isBlank(token.scope()) || isBlank(token.miniScope()))) {
            throw new IllegalArgumentException(
                    "app.clients.user-profiles: en modo http hacen falta "
                            + "app.clients.user-profiles.token.audience y "
                            + "app.clients.user-profiles.token.scope y token.mini-scope (T-24.3, #473)");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Token técnico con el que Roadmap lee perfiles.
     * @param audience servicio destino; {@code users-service}
     * @param scope scope obligatorio: el de perfil
     * @param miniScope dedicated batch mini-profile scope
     * @param optionalScope scope del legajo; si Users no lo otorga, el perfil
     *     se pide igual, sin legajo
     */
    public record Token(String audience, String scope, String optionalScope,
                        @NotBlank @DefaultValue("users.profile.mini.read") String miniScope) {

        /** Uses canonical record binding despite the compatibility constructor. */
        @ConstructorBinding
        public Token {
        }

        /** Preserves construction with the default batch scope.
         * @param targetAudience target audience
         * @param requiredScope full-profile scope
         * @param fileNumberScope optional file-number scope
         */
        public Token(String targetAudience, String requiredScope, String fileNumberScope) {
            this(targetAudience, requiredScope, fileNumberScope, "users.profile.mini.read");
        }
    }

    /**
     * Caché de perfiles y tiempos de espera.
     * @param ttl vida de cada perfil; menor a la hora que vale el avatar firmado
     * @param missingTtl vida, más corta, del "Users no lo tiene" (404)
     * @param maxSize tope de entradas en cada caché
     * @param loadBudget tope de tiempo por consulta para pedir lo que falta
     * @param failureTtl tiempo sin reintentar después de una falla de Users
     */
    public record Cache(@NotNull @DefaultValue("30m") Duration ttl,
                        @NotNull @DefaultValue("5m") Duration missingTtl,
                        @Positive @DefaultValue("5000") int maxSize,
                        @NotNull @DefaultValue("5s") Duration loadBudget,
                        @NotNull @DefaultValue("30s") Duration failureTtl) {

        /** Vida de la URL firmada del avatar en Users: la caché tiene que vencer antes. */
        private static final Duration AVATAR_URL_LIFE = Duration.ofHours(1);

        /** Exige duraciones positivas y una caché más corta que el avatar firmado. */
        public Cache {
            requirePositive(ttl, "ttl");
            requirePositive(missingTtl, "missing-ttl");
            requirePositive(loadBudget, "load-budget");
            requirePositive(failureTtl, "failure-ttl");
            if (ttl != null && ttl.compareTo(AVATAR_URL_LIFE) >= 0) {
                throw new IllegalArgumentException("app.clients.user-profiles.cache.ttl tiene que ser menor "
                        + "a 1h: es lo que vale la URL firmada del avatar (T-24.3)");
            }
        }

        private static void requirePositive(Duration value, String name) {
            if (value != null && (value.isZero() || value.isNegative())) {
                throw new IllegalArgumentException(
                        "app.clients.user-profiles.cache." + name + " tiene que ser mayor a cero (T-24.3)");
            }
        }
    }
}
