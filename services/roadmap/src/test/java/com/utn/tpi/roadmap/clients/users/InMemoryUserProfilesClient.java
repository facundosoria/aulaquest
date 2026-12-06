package com.utn.tpi.roadmap.clients.users;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Doble en memoria de los perfiles de Users (HU-24, T-24.3). Vive en
 * {@code src/test} y solo se publica con {@code app.clients.user-profiles.mode=stub}.
 * Arranca sin perfiles: un usuario no registrado responde como el 404 de
 * Users. Cada test registra los que necesita y puede simular la caída.
 */
public final class InMemoryUserProfilesClient implements UserProfilesClient {

    /** Perfiles registrados. */
    private final Map<UUID, UserProfile> profiles = new ConcurrentHashMap<>();

    /** Si Users no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Llamadas recibidas, para verificar que no se insiste tras una caída. */
    private final AtomicInteger calls = new AtomicInteger();

    @Override
    public Optional<UserProfile> profileOf(UUID userId) {
        calls.incrementAndGet();
        if (unavailable.get()) {
            throw new UserProfilesUnavailableException("Users no responde (doble)", null);
        }
        return Optional.ofNullable(profiles.get(userId));
    }

    /**
     * Registra el perfil que Users devolverá.
     * @param profile perfil del usuario
     */
    public void register(UserProfile profile) {
        profiles.put(profile.id(), profile);
    }

    /**
     * Simula que Users no responde.
     * @param down true para que las próximas llamadas fallen
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /**
     * Llamadas recibidas desde el último reset.
     * @return cantidad de consultas de perfil
     */
    public int calls() {
        return calls.get();
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        profiles.clear();
        unavailable.set(false);
        calls.set(0);
    }
}
