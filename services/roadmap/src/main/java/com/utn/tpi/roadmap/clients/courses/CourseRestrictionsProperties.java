package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.ZoneId;

/**
 * Configuración del cliente de restricciones de sección y de actividad de
 * Courses (HU-44, T-44.1 y T-44.3).
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param path path de la restricción de sección con {@code {courseSectionId}}
 * @param activitiesPath path de la restricción de actividad con {@code {courseActivityId}}
 * @param timeout espera máxima por llamada
 * @param tokenAudience servicio destino del token técnico; {@code course-service}
 * @param tokenScope scope de ambos endpoints (acta T-10.1 §6.2)
 * @param mode {@code http} contra Courses o {@code stub} (doble de tests)
 * @param dateZone zona con la que se interpretan las condiciones {@code DATE} de Courses
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.course-restrictions")
public record CourseRestrictionsProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/course/course-sections/{courseSectionId}/restrictions") String path,
        @NotBlank @DefaultValue("/api/course/course-activities/{courseActivityId}/restrictions")
        String activitiesPath,
        @NotNull @DefaultValue("2s") Duration timeout,
        String tokenAudience,
        String tokenScope,
        @NotNull @DefaultValue("http") ClientMode mode,
        @NotBlank @DefaultValue("America/Argentina/Buenos_Aires") String dateZone) {

    /**
     * En modo {@code http} exige el par audience/scope del token de servicio:
     * sin alguno de los dos no se puede emitir ni audienciar la llamada.
     */
    public CourseRestrictionsProperties {
        if (mode == ClientMode.HTTP && (isBlank(tokenAudience) || isBlank(tokenScope))) {
            throw new IllegalArgumentException(
                    "app.clients.course-restrictions: en modo http hacen falta "
                            + "app.clients.course-restrictions.token-audience y "
                            + "app.clients.course-restrictions.token-scope (T-44.1)");
        }
    }

    /**
     * Zona con la que se interpretan las condiciones {@code DATE}: normaliza el
     * offset del wire y computa el "ahora" de la evaluación.
     * @return la zona configurada
     */
    public ZoneId zone() {
        return ZoneId.of(dateZone);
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
