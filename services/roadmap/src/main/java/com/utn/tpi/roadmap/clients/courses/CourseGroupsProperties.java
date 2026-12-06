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
 * Configuración del cliente de comisiones de Courses (HT-10, T-10.2).
 * @param baseUrl URL del Gateway; nunca se le pega directo a Courses
 * @param groupsPath path de las comisiones, con {@code {courseCohortId}}
 * @param participantsPath path de los participantes, con {@code {courseCohortId}}
 * @param pageSize tamaño de página de participantes; Courses acepta hasta 100
 * @param maxPages tope de páginas que recorre una lectura; corta un {@code total_pages} absurdo
 * @param timeout espera máxima por llamada
 * @param totalTimeout tiempo total de una lectura paginada; al vencer es indisponibilidad
 * @param tokenAudience servicio destino del token técnico; {@code course-service}
 * @param groupsTokenScope scope del listado de comisiones (acta T-10.1 §6.2)
 * @param participantsTokenScope scope del listado de participantes (acta T-10.1 §6.2)
 * @param mode {@code http} contra Courses o {@code stub} (doble de tests)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.course-groups")
public record CourseGroupsProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/course/course-cohorts/{courseCohortId}/groups") String groupsPath,
        @NotBlank @DefaultValue("/api/course/course-cohorts/{courseCohortId}/participants") String participantsPath,
        @Positive @Max(CourseGroupsProperties.MAX_PAGE_SIZE) @DefaultValue("100") int pageSize,
        @Positive @DefaultValue("100") int maxPages,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue("8s") Duration totalTimeout,
        String tokenAudience,
        String groupsTokenScope,
        String participantsTokenScope,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /** Página más grande que acepta el listado de participantes de Courses. */
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * En modo {@code http} exige la audience y los dos scopes del token de
     * servicio: sin alguno no se puede emitir ni audienciar la llamada.
     */
    public CourseGroupsProperties {
        if (mode == ClientMode.HTTP
                && (isBlank(tokenAudience) || isBlank(groupsTokenScope) || isBlank(participantsTokenScope))) {
            throw new IllegalArgumentException(
                    "app.clients.course-groups: en modo http hacen falta "
                            + "app.clients.course-groups.token-audience, "
                            + "app.clients.course-groups.groups-token-scope y "
                            + "app.clients.course-groups.participants-token-scope (T-10.2)");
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
