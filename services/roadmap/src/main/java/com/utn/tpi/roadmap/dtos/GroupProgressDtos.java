package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/**
 * Avance de los alumnos de una comisión, para el profesor (HU-45, T-45.2).
 */
@SuppressWarnings("PMD.CommentSize")
public interface GroupProgressDtos {

    /**
     * Comisión consultada.
     * @param id identificador estable de la comisión en Courses
     * @param name nombre visible, por ejemplo 2W1
     */
    @Schema(name = "GroupProgressGroup")
    record GroupRef(UUID id, @Schema(example = "2W1") String name) {
    }

    /**
     * Avance de un alumno dentro de la comisión consultada.
     * @param studentId alumno
     * @param xpTotal XP de la cohorte: es la misma en todas sus comisiones
     * @param completedNodes nodos superados entre los que ve en esta comisión
     * @param totalNodes nodos que ve en esta comisión; puede variar entre alumnos
     */
    @Schema(name = "GroupProgressStudent", description = "total_nodes es propio de cada alumno: con "
            + "restricciones que exigen varias comisiones, dos alumnos de la misma comisión pueden ver "
            + "unidades distintas")
    record StudentRow(@JsonProperty("student_id") UUID studentId,
                      @Schema(example = "1250") @JsonProperty("xp_total") long xpTotal,
                      @Schema(example = "12") @JsonProperty("completed_nodes") int completedNodes,
                      @Schema(example = "20") @JsonProperty("total_nodes") int totalNodes) {
    }

    /**
     * Avance de la comisión; con page/size, students trae solo esa página.
     * Los campos de paginación solo viajan cuando el cliente pidió size.
     * Los tres agregados se calculan sobre toda la comisión, no sobre la página.
     * @param group comisión consultada
     * @param totalStudents alumnos de la comisión
     * @param averageProgress promedio de avance de la comisión, en porcentaje entero de 0 a 100;
     *     los alumnos sin nodos a la vista no entran en el promedio
     * @param averageXp promedio de XP de la cohorte entre los alumnos de la comisión, redondeado
     * @param studentsWithoutProgress alumnos de la comisión sin ningún nodo superado
     * @param students filas de la página pedida
     * @param page página pedida (0-based), o null sin paginar
     * @param size tamaño de página efectivo, o null sin paginar
     * @param totalElements total de alumnos de la comisión, o null sin paginar
     * @param totalPages páginas totales para el tamaño pedido, o null sin paginar
     */
    @Schema(name = "GroupProgressView", description = "Avance de cada alumno de una comisión")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @SuppressWarnings("PMD.CommentSize")
    record GroupProgressView(GroupRef group, @JsonProperty("total_students") int totalStudents,
                             @Schema(example = "62", description = "Porcentaje entero de 0 a 100, sobre toda la "
                                     + "comisión") @JsonProperty("average_progress") int averageProgress,
                             @Schema(example = "1150", description = "XP promedio de la cohorte, sobre toda la "
                                     + "comisión") @JsonProperty("average_xp") long averageXp,
                             @Schema(example = "4", description = "Alumnos sin nodos superados, sobre toda la "
                                     + "comisión") @JsonProperty("students_without_progress") int studentsWithoutProgress,
                             List<StudentRow> students,
                             @Schema(example = "0") @JsonProperty("page") Integer page,
                             @Schema(example = "20") @JsonProperty("size") Integer size,
                             @Schema(example = "240") @JsonProperty("total_elements") Integer totalElements,
                             @Schema(example = "12") @JsonProperty("total_pages") Integer totalPages) {
    }
}
