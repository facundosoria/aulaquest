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
 * Configuración del cliente del lote de participantes de Courses
 * (fallback pull de matrícula, HU-48 T9).
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param path path de los participantes, con {@code {courseCohortId}}
 * @param pageSize tamaño de página; Courses acepta hasta 100
 * @param maxPages tope de páginas que recorre una lectura; corta un {@code total_pages} absurdo
 * @param timeout espera máxima por llamada
 * @param totalTimeout tiempo total de una lectura paginada; al vencer es indisponibilidad
 * @param snapshotTtl vigencia de la foto de matrículas; evita repetir el pull de una cohorte
 * @param tokenAudience servicio destino del token técnico; {@code course-service}
 * @param tokenScope scope del listado de participantes; {@code course.enrollment.read}
 * @param mode {@code http} contra Courses o {@code stub} (doble de tests)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.course-participants")
public record CourseParticipantsProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/course/course-cohorts/{courseCohortId}/participants") String path,
        @Positive @Max(CourseParticipantsProperties.MAX_PAGE_SIZE) @DefaultValue("100") int pageSize,
        @Positive @DefaultValue("100") int maxPages,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue("8s") Duration totalTimeout,
        @NotNull @DefaultValue("30s") Duration snapshotTtl,
        String tokenAudience,
        String tokenScope,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /** Página más grande que acepta el listado de participantes de Courses. */
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * En modo {@code http} exige la audience y el scope del token de servicio:
     * sin alguno no se puede emitir ni audienciar la llamada (P-11.5).
     */
    public CourseParticipantsProperties {
        if (mode == ClientMode.HTTP && (isBlank(tokenAudience) || isBlank(tokenScope))) {
            throw new IllegalArgumentException(
                    "app.clients.course-participants: en modo http hacen falta "
                            + "app.clients.course-participants.token-audience y "
                            + "app.clients.course-participants.token-scope (HU-48 T9)");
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
