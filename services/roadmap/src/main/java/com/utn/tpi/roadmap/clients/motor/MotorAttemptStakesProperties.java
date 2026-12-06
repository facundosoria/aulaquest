package com.utn.tpi.roadmap.clients.motor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Ruta, scope y timeout de la consulta "¿el próximo intento arriesga una vida?"
 * del Motor (tpi-engine-challenge#538). La base, la audience y el modo son los
 * del cliente del catálogo ({@link MotorCatalogProperties}).
 * @param path ruta con {@code {courseId}} y {@code {studentId}}
 * @param scope scope del token de servicio
 * @param timeout espera máxima de la respuesta
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.clients.motor.attempt-stakes")
public record MotorAttemptStakesProperties(
        @NotBlank @DefaultValue("/api/engine-challenge/courses/{courseId}/students/{studentId}/next-attempt-stakes")
        String path,
        @NotBlank @DefaultValue("engine-challenge.attempt.stakes.read") String scope,
        @NotNull @DefaultValue("2s") Duration timeout) {
}
