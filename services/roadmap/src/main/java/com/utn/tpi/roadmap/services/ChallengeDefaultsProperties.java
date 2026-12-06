package com.utn.tpi.roadmap.services;

import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Valores por defecto de los parámetros de desafío que Roadmap publicaba al Motor
 * (HU-41, T-41.2). Desde el gate v1.15 el resolver ya no los aplica: reemplazaban la
 * versión anclada del desafío y un nodo sin override debe viajar {@code null}. La clase
 * y sus claves se conservan por compatibilidad de despliegue; hoy no tiene consumidores,
 * así que se puede retirar cuando no queden despliegues con las claves.
 *
 * <p>Son defaults locales y operativos de Roadmap: no son claves PAR de Backoffice
 * ni reproducen la curva de niveles (PAR-09). El XP base no viaja: lo resuelve
 * Motor con PAR-01. Si un valor queda ausente, el parámetro viaja {@code null}
 * y la decisión final vuelve a ser del Motor.
 *
 * @param allowedRetries intentos permitidos por defecto, mayor o igual a 0; {@code null} = sin default
 * @param timeLimitMinutes tiempo límite por defecto en minutos, mayor o igual a 0; {@code null} = sin default
 */
@Validated
@ConfigurationProperties(prefix = "app.challenge.defaults")
@SuppressWarnings("PMD.CommentSize")
public record ChallengeDefaultsProperties(
        @PositiveOrZero Integer allowedRetries,
        @PositiveOrZero Integer timeLimitMinutes) {
}
