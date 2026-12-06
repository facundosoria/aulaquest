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
 * Configuración del cliente de secciones de Courses.
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param path path con {@code {courseCohortId}}
 * @param pageSize tamaño de página; Courses acepta hasta 50
 * @param maxPages tope de páginas que recorre una lectura; corta un {@code totalPages} absurdo
 * @param timeout espera máxima por llamada
 * @param totalTimeout tiempo total de una lectura paginada; al vencer es indisponibilidad
 * @param tokenAudience servicio destino del token técnico; default {@code course-service}
 * @param tokenScope scope acordado con Courses; default {@code course.sections.read}
 * @param mode {@code http} contra Courses o {@code stub} (sin secciones remotas)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.course-sections")
public record CourseSectionsProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/course/course-cohorts/{courseCohortId}/sections") String path,
        @Positive @Max(CourseSectionsProperties.MAX_PAGE_SIZE) @DefaultValue("50") int pageSize,
        @Positive @DefaultValue("100") int maxPages,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue("8s") Duration totalTimeout,
        String tokenAudience,
        String tokenScope,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /** Página más grande que acepta el listado de secciones de Courses. */
    public static final int MAX_PAGE_SIZE = 50;

    /**
     * En modo {@code http} exige el par audience/scope del token de servicio:
     * sin alguno de los dos no se puede emitir ni audienciar la llamada (P-11.5).
     */
    public CourseSectionsProperties {
        if (mode == ClientMode.HTTP && (isBlank(tokenAudience) || isBlank(tokenScope))) {
            throw new IllegalArgumentException(
                    "app.clients.course-sections: en modo http hacen falta "
                            + "app.clients.course-sections.token-audience y "
                            + "app.clients.course-sections.token-scope (P-11.5)");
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
