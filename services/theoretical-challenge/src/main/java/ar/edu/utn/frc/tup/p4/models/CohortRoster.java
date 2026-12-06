package ar.edu.utn.frc.tup.p4.models;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Etapa 1 de la audiencia: los grupos de una cohorte y los alumnos que la integran, segun Cursos.
 *
 * <p>Solo lleva alumnos ({@code STUDENT}): el profesor no entra en una audiencia. Un usuario que no esta en
 * {@code groupIdsByStudent} no es alumno de la cohorte.</p>
 *
 * @param groups            los grupos de la cohorte
 * @param groupIdsByStudent cada alumno de la cohorte, con los ids de sus grupos (vacio si no tiene grupo)
 */
public record CohortRoster(List<CohortGroup> groups, Map<UUID, Set<UUID>> groupIdsByStudent) {

    /**
     * Copia las colecciones para que el roster sea inmutable y se pueda compartir por la cache.
     *
     * @param groups            los grupos
     * @param groupIdsByStudent los grupos de cada alumno
     */
    public CohortRoster {
        Objects.requireNonNull(groups, "groups");
        Objects.requireNonNull(groupIdsByStudent, "groupIdsByStudent");
        groups = List.copyOf(groups);
        groupIdsByStudent = groupIdsByStudent.entrySet().stream().collect(
                Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
    }

    /**
     * Si el usuario es alumno de la cohorte.
     *
     * @param studentId el alumno, como lo identifica la plataforma
     * @return {@code true} si esta en el roster como alumno
     */
    public boolean hasStudent(final UUID studentId) {
        return groupIdsByStudent.containsKey(studentId);
    }

    /**
     * Los grupos del alumno.
     *
     * @param studentId el alumno
     * @return los ids de sus grupos; vacio si no es alumno de la cohorte o no tiene grupo
     */
    public Set<UUID> groupIdsOf(final UUID studentId) {
        return groupIdsByStudent.getOrDefault(studentId, Set.of());
    }
}
