package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración del cliente de parámetros efectivos de Courses.
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param path path con {@code {courseCohortId}}
 * @param timeout espera máxima por llamada
 * @param tokenAudience servicio destino del token técnico
 * @param tokenScope scope acordado con Courses
 * @param mode {@code http} contra Courses o {@code stub}
 * @param cacheTtl vigencia de la caché por cohorte
 * @param cacheSize cantidad máxima de cohortes cacheadas
 */
@Validated
@ConfigurationProperties(prefix = "app.clients.course-parameters")
@SuppressWarnings("PMD.CommentSize")
public record CourseParametersProperties(
        @NotBlank String baseUrl,
        @NotBlank String path,
        @NotNull Duration timeout,
        @NotBlank String tokenAudience,
        @NotBlank String tokenScope,
        @NotNull ClientMode mode,
        @NotNull Duration cacheTtl,
        @Positive int cacheSize) {
}
