package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración del cliente de material de Courses por lote (P-11.6).
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param path path con {@code {courseCohortId}}
 * @param cohortContentsPath path al listado de contenidos propios de la cohorte
 * @param timeout espera máxima por llamada
 * @param tokenAudience servicio destino del token técnico; course-service
 * @param tokenScope scope acordado con Courses para actividades; course.activities.read
 * @param tokenScopeContents scope acordado con Courses para contenidos propios; course.contents.read
 * @param mode {@code http} contra Courses o {@code stub} (sin material remoto)
 * @param stubUnavailable {@code true} simula que Courses no responde (solo stub)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.course-materials")
public record CoursesMaterialProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/course/course-cohorts/{courseCohortId}/activities") String path,
        @NotBlank @DefaultValue("/api/course/course-cohorts/{courseCohortId}/contents") String cohortContentsPath,
        @NotNull @DefaultValue("2s") Duration timeout,
        String tokenAudience,
        String tokenScope,
        @NotBlank @DefaultValue("course.contents.read") String tokenScopeContents,
        @NotNull @DefaultValue("http") ClientMode mode,
        @DefaultValue("false") boolean stubUnavailable) {

    /**
     * En modo {@code http} exige la audience y los dos scopes del token de servicio:
     * sin alguno no se puede emitir ni audienciar la llamada (P-11.6).
     */
    public CoursesMaterialProperties {
        if (mode == ClientMode.HTTP && (isBlank(tokenAudience) || isBlank(tokenScope) || isBlank(tokenScopeContents))) {
            throw new IllegalArgumentException(
                    "app.clients.course-materials: en modo http hacen falta "
                            + "app.clients.course-materials.token-audience, "
                            + "app.clients.course-materials.token-scope y "
                            + "app.clients.course-materials.token-scope-contents (P-11.6)");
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
