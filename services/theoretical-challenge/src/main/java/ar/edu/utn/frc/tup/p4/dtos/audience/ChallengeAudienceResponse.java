package ar.edu.utn.frc.tup.p4.dtos.audience;

import ar.edu.utn.frc.tup.p4.models.AudienceMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: la audiencia de un desafio, tal como la ve el profesor.
 *
 * @param mode      {@code ALL} si el desafio es para todos, {@code RESTRICTED} si tiene reglas
 * @param groups    los grupos de la audiencia, con su nombre de Cursos (nulo si Cursos ya no lo tiene)
 * @param students  los alumnos sueltos de la audiencia
 * @param updatedBy quien cambio la audiencia por ultima vez, o nulo si nunca se cambio
 * @param updatedAt cuando la cambio por ultima vez, o nulo si nunca se cambio
 * @param admittedStudentIds QA H-07: los alumnos que pueden abrirlo (sueltos o por grupo); nulo solo si es para
 *                           todos; sin roster de la cohorte entran solo los alumnos sueltos
 */
@Schema(description = "Audiencia de un desafio: para todos, o solo los grupos y alumnos indicados")
public record ChallengeAudienceResponse(
        @Schema(description = "ALL si es para todos; RESTRICTED si tiene reglas")
        AudienceMode mode,
        @Schema(description = "Grupos de la cohorte que pueden abrir el desafio")
        List<Group> groups,
        @Schema(description = "Alumnos sueltos que pueden abrir el desafio")
        List<Student> students,
        @JsonProperty("updated_by")
        @Schema(description = "Quien cambio la audiencia por ultima vez; nulo si nunca se cambio")
        String updatedBy,
        @JsonProperty("updated_at")
        @Schema(description = "Cuando se cambio la audiencia por ultima vez; nulo si nunca se cambio")
        Instant updatedAt,
        @JsonProperty("admitted_student_ids")
        @Schema(description = "Alumnos que pueden abrir el desafio, sueltos o por grupo. Nulo solo si es para "
                + "todos; sin roster de la cohorte entran solo los alumnos sueltos, y vacio si nadie entra")
        List<UUID> admittedStudentIds) {

    /**
     * Un grupo de la audiencia.
     *
     * @param id   el grupo en Cursos
     * @param name su nombre, o nulo si Cursos ya no lo tiene
     */
    @Schema(description = "Grupo de la cohorte")
    public record Group(UUID id, String name) {
    }

    /**
     * Un alumno suelto de la audiencia.
     *
     * @param id el alumno
     */
    @Schema(description = "Alumno suelto de la cohorte")
    public record Student(UUID id) {
    }
}
