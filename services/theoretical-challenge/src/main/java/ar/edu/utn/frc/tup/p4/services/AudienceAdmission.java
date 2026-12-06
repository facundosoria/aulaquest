package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.audience.ChallengeAudienceResponse;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * QA H-07: quienes pueden abrir un desafio con audiencia restringida, para que el seguimiento no cuente como
 * pendiente a quien no le corresponde. La regla es la del arranque ({@link StudentAudienceGate}): los alumnos
 * sueltos y los de la cohorte que estan en alguno de los grupos.
 */
final class AudienceAdmission {

    private AudienceAdmission() {
    }

    /**
     * Los alumnos admitidos por la audiencia.
     *
     * @param roster   el roster de la cohorte, si Cursos lo dio
     * @param groups   los grupos de la audiencia
     * @param students los alumnos sueltos de la audiencia
     * @return los alumnos admitidos; sin roster, solo los sueltos
     */
    static List<UUID> admitted(final Optional<CohortRoster> roster,
                               final List<ChallengeAudienceResponse.Group> groups,
                               final List<ChallengeAudienceResponse.Student> students) {
        final Set<UUID> admitted = new LinkedHashSet<>();
        students.forEach(student -> admitted.add(student.id()));
        if (groups.isEmpty() || roster.isEmpty()) {
            return List.copyOf(admitted);
        }
        final Set<UUID> groupIds = new HashSet<>();
        groups.forEach(group -> groupIds.add(group.id()));
        roster.get().groupIdsByStudent().forEach((student, memberOf) -> {
            if (memberOf.stream().anyMatch(groupIds::contains)) {
                admitted.add(student);
            }
        });
        return List.copyOf(admitted);
    }
}
