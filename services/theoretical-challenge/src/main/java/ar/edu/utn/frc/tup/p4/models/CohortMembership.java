package ar.edu.utn.frc.tup.p4.models;

import java.util.UUID;

/**
 * HU23: un usuario pertenece a una cohorte, con este rol y estos permisos, segun el Tema 02 (Cursos).
 *
 * <p>Solo existe si pertenece: que no pertenezca, o que la cohorte no exista, lo dice
 * {@code G02Port} con un {@code Optional} vacio.</p>
 *
 * @param cohortId la cohorte consultada
 * @param role     el rol del usuario en la cohorte
 * @param canRead  si puede leer el contenido de la cohorte
 * @param canWrite si puede modificarlo
 */
public record CohortMembership(UUID cohortId, CohortRole role, boolean canRead, boolean canWrite) {

    /**
     * Si puede modificar el contenido del curso (cuestionarios y banco). Es el unico predicado de escritura de
     * contenido: lo usan {@code CourseBankGuard} y la vista previa de la audiencia, para que no puedan divergir. Un
     * profesor de solo lectura no escribe aunque Cursos le marque {@code canWrite}.
     *
     * @return {@code true} si tiene escritura y su rol no es de solo lectura
     */
    public boolean canWriteContent() {
        return canWrite && role != CohortRole.PROFESSOR_READ_ONLY;
    }
}
