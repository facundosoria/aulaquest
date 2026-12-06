package com.utn.tpi.roadmap.clients.users;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Read-only Users profiles; HTTP ranking lookups use tenant-scoped batches. */
public interface UserProfilesClient {

    /**
     * Perfil de un usuario.
     * @param userId usuario consultado
     * @return el perfil; vacío si Users no lo encontró
     * @throws UserProfilesUnavailableException si Users no responde o la rechaza
     */
    Optional<UserProfile> profileOf(UUID userId);

    /**
     * Perfiles de varios usuarios. Nunca falla: ante la primera
     * indisponibilidad deja de preguntar y devuelve lo que ya tiene.
     * @param userIds usuarios consultados
     * @return perfil por usuario; sin entrada si no se encontró o no se pudo leer
     */
    default Map<UUID, UserProfile> profilesOf(List<UUID> userIds) {
        return profilesWhile(userIds, () -> true);
    }

    /**
     * Pide perfiles de a uno mientras {@code keepAsking} lo permita y Users
     * responda. Es el único lugar que corta en la primera falla.
     * @param userIds usuarios consultados
     * @param keepAsking falso cuando hay que dejar de pedir (tope de tiempo)
     * @return perfil por usuario leído hasta el corte
     */
    default Map<UUID, UserProfile> profilesWhile(List<UUID> userIds, BooleanSupplier keepAsking) {
        Map<UUID, UserProfile> known = new HashMap<>();
        try {
            for (UUID userId : userIds) {
                if (!keepAsking.getAsBoolean()) {
                    break;
                }
                profileOf(userId).ifPresent(profile -> known.put(userId, profile));
            }
            return known;
        } catch (UserProfilesUnavailableException unavailable) {
            return known;
        }
    }
}
