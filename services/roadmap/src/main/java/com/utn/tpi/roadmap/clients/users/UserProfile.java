package com.utn.tpi.roadmap.clients.users;

import java.util.UUID;

/**
 * Perfil de Users que Roadmap muestra en el ranking del profesor (T-24.3).
 * @param id usuario
 * @param firstNames nombres
 * @param lastNames apellidos
 * @param fileNumber legajo; null si el token no tiene el scope que lo habilita
 * @param avatarUrl URL firmada del avatar, de vida corta; null si no tiene
 */
public record UserProfile(UUID id, String firstNames, String lastNames, String fileNumber, String avatarUrl) {
}
