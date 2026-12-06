package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;

import java.util.Optional;
import java.util.UUID;

/**
 * HU23: lo que el servicio le pregunta al Tema 02 (Grupo 02, Cursos y Matricula).
 *
 * <p>Es el puerto hacia otro grupo que pide la regla de la frontera ({@code CONTRIBUTING.md} §7): las
 * cohortes y las inscripciones no se modelan aca, se consultan. La implementacion sale por el gateway
 * con el token de servicio propio, y cualquier falla termina en 503: el puerto nunca contesta "si" sin
 * que Cursos lo haya dicho.</p>
 */
public interface G02Port {

    /**
     * Si un usuario pertenece a una cohorte, y con que rol.
     *
     * <p>Que la cohorte no exista o este inactiva da lo mismo que no pertenecer: para autorizar, las dos
     * cosas son un "no".</p>
     *
     * <p>Si no se pudo confirmar (Cursos no respondio a tiempo, fallo, respondio algo que no se puede usar,
     * o no hubo token) tira {@code CoursesUnavailableException}, que responde 503 con {@code Retry-After}:
     * nunca devuelve una pertenencia supuesta.</p>
     *
     * @param organizationId HU112: the organization of the caller; Courses answers 404 for a cohort of another one
     * @param cohortId la cohorte
     * @param userId   el usuario, tal como lo identifica la plataforma
     * @return su pertenencia, o vacio si no pertenece o la cohorte no existe o no esta activa
     */
    default Optional<CohortMembership> membershipOf(UUID organizationId, UUID cohortId, UUID userId) {
        return lookup(organizationId, cohortId, userId).membership();
    }

    /**
     * Issue #169: lo mismo que {@link #membershipOf}, pero separando si la cohorte existe.
     *
     * <p>Sirve para responder 404 cuando la cohorte no existe o es de otra organizacion, y 403 solo cuando
     * existe y el usuario no es miembro. Falla igual que {@link #membershipOf}: nunca supone una
     * respuesta.</p>
     *
     * @param organizationId HU112: the organization of the caller; Courses answers 404 for a cohort of another one
     * @param cohortId la cohorte
     * @param userId   el usuario, tal como lo identifica la plataforma
     * @return si la cohorte existe y, si el usuario es miembro, su pertenencia
     */
    CohortLookup lookup(UUID organizationId, UUID cohortId, UUID userId);

    /**
     * Etapa 1 de la audiencia: los grupos de una cohorte y sus alumnos, segun Cursos.
     *
     * <p>Sale por el gateway con el token de servicio de la pertenencia, y se recuerda un rato por cohorte
     * (la propiedad {@code app.clients.courses.roster.cache-ttl}). Una cohorte que no existe o no esta activa
     * responde vacio y no se recuerda. Cualquier falla de Cursos termina en 503, igual que la pertenencia.</p>
     *
     * @param organizationId la organizacion de quien consulta, para el token
     * @param cohortId       la cohorte, que sale del contenido del desafio y nunca de un pedido
     * @return el roster, o vacio si Cursos no tiene la cohorte
     */
    Optional<CohortRoster> rosterOf(UUID organizationId, UUID cohortId);
}
