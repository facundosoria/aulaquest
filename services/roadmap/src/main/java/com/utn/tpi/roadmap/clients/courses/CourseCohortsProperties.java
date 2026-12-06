package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración del listado de cohortes de un docente en Courses (F-05).
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param path path del listado, sin identificador
 * @param status estado de cohorte pedido; ACTIVE para el alcance vigente
 * @param pageSize tamaño de la única página que se lee; Courses acepta hasta 100
 * @param timeout espera máxima por llamada
 * @param cacheTtl vigencia de la foto de cohortes del docente
 * @param tokenAudience servicio destino del token técnico; course-service
 * @param tokenScope scope del listado de cohortes; course.enrollment.read
 * @param mode {@code http} contra Courses o {@code stub} (doble de tests)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.course-cohorts")
public record CourseCohortsProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/course/course-cohorts") String path,
        @NotBlank @DefaultValue("ACTIVE") String status,
        @Positive @Max(CourseCohortsProperties.MAX_PAGE_SIZE) @DefaultValue("100") int pageSize,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue("30s") Duration cacheTtl,
        String tokenAudience,
        String tokenScope,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /** Página más grande que acepta el listado de cohortes de Courses. */
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * En modo {@code http} exige el par audience/scope del token de servicio.
     */
    public CourseCohortsProperties {
        if (mode == ClientMode.HTTP && (isBlank(tokenAudience) || isBlank(tokenScope))) {
            throw new IllegalArgumentException(
                    "app.clients.course-cohorts: en modo http hacen falta "
                            + "app.clients.course-cohorts.token-audience y "
                            + "app.clients.course-cohorts.token-scope (F-05)");
        }
    }

    /**
     * Indica si un valor es nulo o solo espacios.
     * @param value valor a revisar
     * @return true si está ausente o en blanco
     */
    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
