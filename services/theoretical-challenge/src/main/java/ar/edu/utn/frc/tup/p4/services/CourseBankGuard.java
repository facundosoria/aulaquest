package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.security.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * HU111 - Solo un docente del curso usa el banco de ese curso.
 *
 * <p>La pertenencia la decide Cursos (Tema 02) por {@link G02Port}, en cada pedido: no se confia en
 * que el front solo muestre el tab a los docentes. Docente es {@code PROFESSOR}, {@code PROFESSOR_READ_ONLY}
 * o {@code GESTOR}, el mismo equipo docente que muestra el curso y el mismo criterio que usa la composicion
 * con cohorte (HU51, {@code CourseCohortBinding}). Ver el banco alcanza con ser docente; cargarle preguntas
 * pide ademas el permiso de escritura que da Cursos.</p>
 *
 * <p>Los cuestionarios (los metodos {@code requireContent*}) no revelan que existen: quien no es docente del
 * curso recibe 404, y 403 solo quien lo ve y no puede escribir o corregir. El banco del curso sigue en 403.</p>
 *
 * <p>Si Cursos no responde, {@link G02Port} ya corta con 503: el banco de un curso no funciona sin
 * su curso, y nunca se toma la falla como un "si".</p>
 *
 * <p>Issue #169: tambien decide quien lee el resumen de Teoricos de una cohorte
 * ({@link #requireCohortSummaryReader}), para que todas las reglas que dependen de Cursos esten en un lugar.</p>
 */
@Component
@RequiredArgsConstructor
public class CourseBankGuard {

    /** El rechazo, con el parametro que lo causa como lo lee {@code parseBackendError}. */
    public static final String REJECTION = "cohortId: item.course.not_teacher";

    /** Issue #169: el 404 del resumen, el mismo para una cohorte inexistente y una de otra organizacion. */
    public static final String NO_COHORT = "no existe la cohorte";

    /** Issue #169: el 403 del resumen, para quien ve la cohorte y no es docente de ella. */
    public static final String NOT_COHORT_TEACHER = "cohortId: no es docente de la cohorte";

    /** Issue #169: el 401 del resumen, si el gateway manda un {@code X-User-Id} que no es un UUID. */
    public static final String INVALID_CALLER = "X-User-Id: no es un UUID";

    /** Los roles de Cursos que son docentes del curso. */
    private static final Set<CohortRole> TEACHERS =
            Set.of(CohortRole.PROFESSOR, CohortRole.PROFESSOR_READ_ONLY, CohortRole.GESTOR);

    /** Issue #169: los roles de plataforma que leen el resumen de cualquier cohorte de su organizacion. */
    private static final Set<String> ORGANIZATION_READERS = Set.of(
            GatewayIdentityFilter.ROLE_PREFIX + Permissions.ADMIN,
            GatewayIdentityFilter.ROLE_PREFIX + Permissions.GESTOR);

    /** La pertenencia a la cohorte, segun Cursos. */
    private final G02Port courses;

    /**
     * Issue #169 - Exige poder leer el resumen de Teoricos de la cohorte, con lo acordado con Backoffice.
     *
     * <ul>
     *   <li>todos, ADMIN y GESTOR incluidos, pasan por Cursos ({@link G02Port#lookup}) para validar la cohorte, asi
     *       que todos pueden recibir el 404 y el 503;</li>
     *   <li>una cohorte de otra organizacion o inexistente da el mismo 404: Cursos responde 404 en los dos casos y
     *       aca se arma un unico cuerpo, para no revelar que ids existen;</li>
     *   <li>lee un docente de la cohorte ({@code PROFESSOR}, {@code PROFESSOR_READ_ONLY} o {@code GESTOR} asignado,
     *       con lectura), o un ADMIN o GESTOR de plataforma aunque no este asignado;</li>
     *   <li>cualquier otro de la misma organizacion recibe 403.</li>
     * </ul>
     *
     * <p>Cohorte archivada: Cursos la sigue respondiendo con sus asignaciones (archivar cambia el estado, no la baja
     * logica de la cohorte ni de los docentes), asi que aplican las mismas reglas.</p>
     *
     * @param organizationId HU112: la organizacion de quien llama, que Cursos usa para responder 404 a una ajena
     * @param cohortId       la cohorte
     * @param userId         quien llama, como lo identifica el gateway
     * @throws ResponseStatusException 401 si {@code userId} no es un UUID; 404 si la cohorte no existe o es de otra
     *                                 organizacion
     * @throws TheoryException         403 si la cohorte existe y quien llama no la puede leer
     */
    public void requireCohortSummaryReader(final UUID organizationId, final UUID cohortId, final String userId) {
        // El gateway manda el sub del token, que es un UUID: otro valor es una identidad rota, no una cohorte
        // inexistente, y no hay a quien preguntarle a Cursos.
        final UUID user = asUuid(userId).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_CALLER));
        final CohortLookup lookup = courses.lookup(organizationId, cohortId, user);
        if (!lookup.found()) {
            throw noCohort();
        }
        final boolean teacher = lookup.membership()
                .filter(membership -> TEACHERS.contains(membership.role()) && membership.canRead())
                .isPresent();
        if (!teacher && !readsTheWholeOrganization()) {
            throw new TheoryException(TheoryErrorCode.FORBIDDEN, NOT_COHORT_TEACHER);
        }
    }

    private static boolean readsTheWholeOrganization() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ORGANIZATION_READERS::contains);
    }

    private static ResponseStatusException noCohort() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, NO_COHORT);
    }

    /**
     * Exige que el profesor sea docente del curso para ver su banco.
     *
     * @param organizationId HU112: the professor's organization, sent to Courses so a cohort of another one is a 404
     * @param cohortId el curso
     * @param userId   el profesor, como lo identifica el gateway
     * @throws TheoryException 403 si no es docente del curso, o el curso no existe o no esta activo
     */
    public void requireReader(final UUID organizationId, final UUID cohortId, final String userId) {
        teacherMembership(organizationId, cohortId, userId).orElseThrow(CourseBankGuard::rejected);
    }

    /**
     * Exige que el profesor sea docente del curso y pueda escribir en el, para cargarle preguntas.
     *
     * @param organizationId HU112: the professor's organization, sent to Courses so a cohort of another one is a 404
     * @param cohortId el curso
     * @param userId   el profesor, como lo identifica el gateway
     * @throws TheoryException 403 si no es docente del curso con escritura
     */
    public void requireWriter(final UUID organizationId, final UUID cohortId, final String userId) {
        // PROFESSOR o GESTOR con escritura, como CourseCohortBinding (HU51): solo lectura no carga nunca.
        teacherMembership(organizationId, cohortId, userId)
                .filter(membership -> membership.canWriteContent())
                .orElseThrow(CourseBankGuard::rejected);
    }

    /**
     * Exige un profesor del curso con escritura para asentar notas.
     * @param organizationId HU112: organizacion del contenido de la entrega
     * @param cohortId curso de la entrega
     * @param userId identidad del gateway
     */
    public void requireCorrector(final UUID organizationId, final UUID cohortId, final String userId) {
        teacherMembership(organizationId, cohortId, userId)
                .filter(membership -> membership.role() == CohortRole.PROFESSOR && membership.canWrite())
                .orElseThrow(CourseBankGuard::rejected);
    }

    /**
     * Lee un cuestionario del curso: quien no es docente del curso no se entera de que existe (404).
     * @param organizationId organizacion del cuestionario
     * @param cohortId curso del cuestionario
     * @param userId identidad del gateway
     */
    public void requireContentReader(final UUID organizationId, final UUID cohortId, final String userId) {
        teacherMembership(organizationId, cohortId, userId).orElseThrow(CourseBankGuard::hidden);
    }

    /**
     * Edita un cuestionario del curso: 404 para quien no lo ve, 403 para quien lo ve pero no escribe.
     * @param organizationId organizacion del cuestionario
     * @param cohortId curso del cuestionario
     * @param userId identidad del gateway
     */
    public void requireContentWriter(final UUID organizationId, final UUID cohortId, final String userId) {
        requireContent(organizationId, cohortId, userId,
                membership -> membership.canWriteContent());
    }

    /**
     * Asienta notas de un cuestionario del curso: 404 para quien no lo ve, 403 para quien no corrige.
     * @param organizationId organizacion del cuestionario
     * @param cohortId curso del cuestionario
     * @param userId identidad del gateway
     */
    public void requireContentCorrector(final UUID organizationId, final UUID cohortId, final String userId) {
        requireContent(organizationId, cohortId, userId,
                membership -> membership.role() == CohortRole.PROFESSOR && membership.canWrite());
    }

    /**
     * Lee una pregunta del banco de su curso: quien no es docente del curso no se entera de que existe.
     * @param organizationId organizacion de la pregunta
     * @param cohortId curso de la pregunta
     * @param userId identidad del gateway
     * @param hidden el rechazo para quien no es docente del curso
     */
    public void requireItemReader(final UUID organizationId, final UUID cohortId, final String userId,
                                  final Supplier<? extends RuntimeException> hidden) {
        teacherMembership(organizationId, cohortId, userId).orElseThrow(hidden);
    }

    /**
     * Edita o da de baja una pregunta del banco de su curso: 404 para quien no la ve, 403 para quien la ve y no escribe.
     * @param organizationId organizacion de la pregunta
     * @param cohortId curso de la pregunta
     * @param userId identidad del gateway
     * @param hidden el rechazo para quien no es docente del curso
     */
    public void requireItemWriter(final UUID organizationId, final UUID cohortId, final String userId,
                                  final Supplier<? extends RuntimeException> hidden) {
        requireWith(organizationId, cohortId, userId,
                membership -> membership.canWriteContent(), hidden);
    }

    private void requireContent(final UUID organizationId, final UUID cohortId, final String userId,
                                final Predicate<CohortMembership> allowed) {
        requireWith(organizationId, cohortId, userId, allowed, CourseBankGuard::hidden);
    }

    private void requireWith(final UUID organizationId, final UUID cohortId, final String userId,
                             final Predicate<CohortMembership> allowed,
                             final Supplier<? extends RuntimeException> hidden) {
        final CohortMembership membership = teacherMembership(organizationId, cohortId, userId).orElseThrow(hidden);
        if (!allowed.test(membership)) {
            throw rejected();
        }
    }

    /**
     * Rol validado que se registra en el historial del cuestionario.
     * @param organizationId HU112: organizacion del cuestionario
     * @param cohortId curso del cuestionario
     * @param userId identidad del gateway
     * @return rol del curso
     */
    public CohortRole roleOf(final UUID organizationId, final UUID cohortId, final String userId) {
        return teacherMembership(organizationId, cohortId, userId).orElseThrow(CourseBankGuard::rejected).role();
    }

    private Optional<CohortMembership> teacherMembership(final UUID organizationId, final UUID cohortId,
                                                         final String userId) {
        // El gateway manda el sub del token, que es un UUID; otro valor no puede pertenecer a ningun curso.
        final Optional<UUID> user = asUuid(userId);
        if (user.isEmpty()) {
            return Optional.empty();
        }
        return courses.membershipOf(organizationId, cohortId, user.get())
                .filter(membership -> TEACHERS.contains(membership.role()) && membership.canRead());
    }

    private static Optional<UUID> asUuid(final String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException notUuid) {
            return Optional.empty();
        }
    }

    private static ResponseStatusException hidden() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido");
    }

    private static TheoryException rejected() {
        return new TheoryException(TheoryErrorCode.FORBIDDEN, REJECTION);
    }
}
