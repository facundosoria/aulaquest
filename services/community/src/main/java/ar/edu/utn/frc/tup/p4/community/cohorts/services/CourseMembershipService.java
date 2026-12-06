package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Adaptador HTTP de la membresia administrada por tpi-course. Delega la
 * consulta (y su caché de membresia) en {@link CourseClient}, que ademas
 * mapea los errores del curso a excepciones de negocio: un 404 se propaga
 * como tal y un 5xx o timeout como {@code serviceUnavailable}, en lugar de
 * confundirlos con "el usuario no es miembro".
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseMembershipService implements CohortMembershipPort {

    /** Cliente de tpi-course con caché de membresia. */
    private final CourseClient courseClient;

    /**
     * Constructor con inyeccion de dependencias.
     *
     * @param pCourseClient cliente de tpi-course
     */
    public CourseMembershipService(final CourseClient pCourseClient) {
        this.courseClient = pCourseClient;
    }

    /**
     * Consulta el rol del usuario en la cohorte. Un {@code role} nulo o en
     * blanco significa que no es miembro (se devuelve vacio); un 404 de course
     * se propaga como {@code notFound} y un 5xx/timeout/fallo de token como
     * {@code serviceUnavailable}, para que la capa superior no lo trate como
     * ausencia de membresia.
     *
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     * @return rol vigente o vacio cuando no pertenece
     */
    @Override
    public Optional<String> findRole(final UUID cohortId, final UUID userId) {
        final String role = courseClient.getMembership(cohortId, userId).role();
        return role == null || role.isBlank() ? Optional.empty() : Optional.of(role);
    }

    /**
     * Invalida la entrada de caché de membresía en {@link CourseClient}.
     *
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     */
    @Override
    public void invalidateMembership(final UUID cohortId, final UUID userId) {
        courseClient.invalidateMembership(cohortId, userId);
    }

    /** {@inheritDoc} */
    @Override
    public void invalidateMembership(final UUID cohortId, final UUID userId, final UUID organizationId) {
        courseClient.invalidateMembership(cohortId, userId, organizationId);
    }
}
