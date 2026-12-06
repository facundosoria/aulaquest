package ar.edu.utn.frc.tup.p4.dtos.audience;

import ar.edu.utn.frc.tup.p4.models.AudienceMode;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Etapa 1 de la audiencia: el conjunto completo de grupos y alumnos que pueden abrir el desafio.
 *
 * <p>Reemplaza la audiencia entera. El {@code mode} separa "Todos" de "Solo algunos":</p>
 * <ul>
 *   <li>{@link AudienceMode#ALL}: el desafio es para todos; no admite grupos ni alumnos.</li>
 *   <li>{@link AudienceMode#RESTRICTED}: hace falta al menos un grupo o alumno; con listas vacias se rechaza (422).</li>
 *   <li>Sin {@code mode} (compatibilidad): dos listas vacias = para todos; con datos = restringido.</li>
 * </ul>
 *
 * <p>Una lista nula, o con solo nulos, cuenta como vacia.</p>
 *
 * @param mode     la forma de la audiencia; opcional
 * @param groups   los grupos de la cohorte del desafio
 * @param students los alumnos de la cohorte del desafio; un alumno puede estar tambien en alguno de los grupos
 */
@Schema(description = "Nueva audiencia del desafio; reemplaza la anterior. mode ALL = para todos (sin grupos ni "
        + "alumnos); mode RESTRICTED = solo los elegidos, al menos uno")
public record UpdateChallengeAudienceRequest(
        @Schema(description = "ALL = para todos; RESTRICTED = solo los grupos y alumnos elegidos. Si no viene, "
                + "se infiere de las listas (vacias = para todos)")
        AudienceMode mode,
        @Schema(description = "Ids de los grupos de la cohorte del desafio")
        List<UUID> groups,
        @Schema(description = "Ids de los alumnos de la cohorte del desafio")
        List<UUID> students) {

    /**
     * Para "para todos" no se mandan grupos ni alumnos: si vienen, el pedido es contradictorio y se rechaza con 400.
     *
     * @return {@code true} salvo que el modo sea ALL y haya algun grupo o alumno
     */
    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "mode: para todos no se envian grupos ni alumnos; para restringir usa RESTRICTED")
    public boolean isAllWithoutRules() {
        return mode != AudienceMode.ALL || (isEmpty(groups) && isEmpty(students));
    }

    private static boolean isEmpty(final List<UUID> ids) {
        return ids == null || ids.stream().allMatch(Objects::isNull);
    }
}
