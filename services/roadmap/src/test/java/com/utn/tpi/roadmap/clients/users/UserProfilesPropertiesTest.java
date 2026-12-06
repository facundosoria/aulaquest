package com.utn.tpi.roadmap.clients.users;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.HashMap;
import java.util.Map;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/** Configuración del cliente de perfiles de Users (HU-24, T-24.3). */
class UserProfilesPropertiesTest {

    @Test
    @DisplayName("en modo http exige la audience y el scope del token de servicio")
    void httpModeNeedsAudienceAndScope() {
        assertThatIllegalArgumentException().isThrownBy(() -> properties(ClientMode.HTTP, "", "users.profile.read"))
                .withMessageContaining("app.clients.user-profiles.token.audience");
        assertThatIllegalArgumentException().isThrownBy(() -> properties(ClientMode.HTTP, "users-service", " "))
                .withMessageContaining("app.clients.user-profiles.token.scope");
    }

    @Test
    @DisplayName("en modo stub no hace falta token: los tests no llaman a Users")
    void stubModeNeedsNoToken() {
        assertThat(properties(ClientMode.STUB, null, null).mode()).isEqualTo(ClientMode.STUB);
    }

    @Test
    @DisplayName("en modo http con audience y scope queda lista")
    void httpModeWithTokenIsValid() {
        UserProfilesProperties valid =
                properties(ClientMode.HTTP, "users-service", "users.profile.read");

        assertThat(valid.token().scope()).isEqualTo("users.profile.read");
        assertThat(valid.token().optionalScope()).isEqualTo("users.legajo.read");
    }

    @Test
    @DisplayName("las duraciones de la caché tienen que ser positivas: un tope en cero dejaría todo con seudónimo")
    void cacheDurationsMustBePositive() {
        Duration ok = Duration.ofSeconds(5);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfilesProperties.Cache(ok, ok, 100, Duration.ZERO, ok))
                .withMessageContaining("cache.load-budget");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfilesProperties.Cache(ok, ok, 100, ok, Duration.ofSeconds(-1)))
                .withMessageContaining("cache.failure-ttl");
    }

    @Test
    @DisplayName("la caché tiene que vencer antes que la URL firmada del avatar, que vale una hora")
    void cacheTtlMustBeShorterThanTheSignedAvatarUrl() {
        Duration ok = Duration.ofSeconds(5);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfilesProperties.Cache(Duration.ofHours(1), ok, 100, ok, ok))
                .withMessageContaining("cache.ttl");
    }

    @Test
    void bindsBatchDefaultsAndOverridesWithoutChangingIndividualScopes() {
        Map<String, String> values = new HashMap<>();
        values.put("app.clients.user-profiles.base-url", "http://gateway");
        values.put("app.clients.user-profiles.token.audience", "users-service");
        values.put("app.clients.user-profiles.token.scope", "users.profile.read");
        Binder binder = new Binder(new MapConfigurationPropertySource(values));
        UserProfilesProperties defaults = binder.bind("app.clients.user-profiles",
                Bindable.of(UserProfilesProperties.class)).get();
        assertThat(defaults.token().miniScope()).isEqualTo("users.profile.mini.read");
        values.put("app.clients.user-profiles.token.mini-scope", "custom.mini.read");
        UserProfilesProperties overrides = new Binder(new MapConfigurationPropertySource(values))
                .bind("app.clients.user-profiles", Bindable.of(UserProfilesProperties.class)).get();
        assertThat(overrides.token().miniScope()).isEqualTo("custom.mini.read");
        assertThat(overrides.token().scope()).isEqualTo("users.profile.read");
    }

    private static UserProfilesProperties properties(ClientMode mode, String audience, String scope) {
        return new UserProfilesProperties("http://gateway", "/api/users/profile/{userId}", Duration.ofSeconds(2),
                new UserProfilesProperties.Token(audience, scope, "users.legajo.read"),
                new UserProfilesProperties.Cache(Duration.ofMinutes(30), Duration.ofMinutes(5), 100,
                        Duration.ofSeconds(5), Duration.ofSeconds(30)), mode);
    }
}
