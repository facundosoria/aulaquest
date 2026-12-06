package com.utn.tpi.roadmap.clients.motor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Ruta, scope y timeout de las notas del Motor. La base, la audience y el
 * modo son los del cliente del catálogo ({@link MotorCatalogProperties}); el
 * timeout es propio porque el Motor calcula las notas con todos los intentos
 * del curso.
 * @param path ruta con {@code {courseId}}
 * @param scope scope del token de servicio
 * @param timeout espera máxima de la respuesta
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.clients.motor.grades")
public record MotorGradesProperties(
        @NotBlank @DefaultValue("/api/engine-challenge/courses/{courseId}/grades") String path,
        @NotBlank @DefaultValue("grades.roster.read") String scope,
        @NotNull @DefaultValue("5s") Duration timeout) {
}
