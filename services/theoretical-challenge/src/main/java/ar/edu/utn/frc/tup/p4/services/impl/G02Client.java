package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.CoursesMembershipProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesRosterProperties;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortGroupResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortMembershipResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortParticipantPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.CohortParticipantResponse;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidCoursesResponseException;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import ar.edu.utn.frc.tup.p4.services.CoursesCallGuard;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HU23: consulta al Tema 02 por el gateway si un usuario pertenece a una cohorte.
 *
 * <p>Pide {@code GET /api/course/course-cohorts/{cohortId}/membership?user_id=} con el token de servicio
 * propio ({@code course.enrollment.read}, audiencia {@code course-service}). La llamada pasa por
 * {@link CoursesCallGuard}: tiempos limite, breaker, metrica, renovacion del token ante un 401 y 503 ante
 * cualquier falla. La respuesta se recuerda durante el pedido HTTP ({@link RequestMemo}); una falla no.</p>
 *
 * <p>Como interpreta lo que responde Cursos ({@code tpi-course}, {@code develop}, {@code 25b876f}):</p>
 * <ul>
 *   <li>200 con {@code role}: pertenece, con ese rol y esos permisos ({@link CohortLookup#member});</li>
 *   <li>200 con {@code role} en null: la cohorte existe y no pertenece ({@link CohortLookup#outsider});</li>
 *   <li>404: la cohorte no existe, no esta activa o es de otra organizacion ({@link CohortLookup#missing}).
 *       {@code membershipOf} lo trata igual que no pertenecer; {@code lookup} lo separa (issue #169). No es
 *       una falla de Cursos: no cuenta para el breaker ni para la metrica;</li>
 *   <li>200 sin cuerpo, sin los campos obligatorios, con un permiso en null, con un rol desconocido o con
 *       otra cohorte: no se puede usar, y es 503 por {@code invalid_response}.</li>
 * </ul>
 *
 * <p>Etapa 1 de la audiencia: {@link #rosterOf} pide los grupos y los alumnos de una cohorte con el mismo token
 * ({@code GET .../groups} y {@code GET .../participants?role=STUDENT}, paginado de a cien, pagina base cero). Una
 * cohorte que no existe responde vacio y no se recuerda. El roster se recuerda {@code cacheTtl} por cohorte y
 * organizacion ({@link CohortRosterCache}). Los endpoints no reciben organizacion: la cohorte sale siempre de
 * nuestro contenido, nunca de un pedido. El token sobre estos dos endpoints se verifico solo por codigo, no en
 * vivo.</p>
 */
@Slf4j
@Component
public final class G02Client implements G02Port {

    /** El rol de un alumno en el participants de Cursos. */
    private static final String STUDENT_ROLE = "STUDENT";

    /** La variable del path con el id de la cohorte, la misma en todos los endpoints de Cursos. */
    private static final String COHORT_VAR = "cohortId";

    /** Cuantos participantes por pagina pedimos: el maximo que acepta Cursos. */
    private static final int ROSTER_PAGE_SIZE = 100;

    /** El cliente hacia Cursos, apuntado al gateway. */
    private final RestClient restClient;

    /** Tiempos limite, breaker, metrica y token. */
    private final CoursesCallGuard guard;

    /** El path de la consulta. */
    private final String path;

    /** El token que pide la consulta. */
    private final ServiceTokenGrant grant;

    /** El path de los grupos, con la cohorte. */
    private final String groupsPath;

    /** El path de los participantes, con el rol y la pagina. */
    private final String participantsPath;

    /** La cache corta de los rosters. */
    private final CohortRosterCache rosterCache;

    /**
     * Crea el cliente del puerto.
     *
     * @param client     el cliente {@code coursesRestClient}
     * @param callGuard  el guardian de las llamadas a Cursos
     * @param membership el path, la audiencia y el scope de la consulta; el token del roster es el mismo
     * @param roster     los paths del roster y el tiempo que se recuerda
     * @param clock      el reloj de la aplicacion, para vencer la cache
     */
    public G02Client(@Qualifier("coursesRestClient") final RestClient client, final CoursesCallGuard callGuard,
                     final CoursesMembershipProperties membership, final CoursesRosterProperties roster,
                     final Clock clock) {
        this.restClient = client;
        this.guard = callGuard;
        // HU112: a service token carries no organization, so Courses requires it as a query parameter and
        // answers 404 for a cohort of another organization: that is the cohort-to-organization anchor.
        this.path = membership.path() + "?user_id={userId}&organization_id={organizationId}";
        this.grant = membership.grant();
        this.groupsPath = roster.groupsPath();
        this.participantsPath = roster.participantsPath() + "?role={role}&page={page}&size={size}";
        this.rosterCache = new CohortRosterCache(clock, roster.cacheTtl());
    }

    @Override
    public CohortLookup lookup(final UUID organizationId, final UUID cohortId, final UUID userId) {
        Objects.requireNonNull(organizationId, "organizationId");
        Objects.requireNonNull(cohortId, "cohortId");
        Objects.requireNonNull(userId, "userId");
        // Un listado o una correccion pregunta lo mismo varias veces: se le pregunta a Cursos una vez por pedido.
        // Una falla (503) no se recuerda: la excepcion sale y la proxima pregunta vuelve a Cursos.
        // membershipOf deriva de aca, asi que las dos preguntas comparten el mismo recuerdo.
        return RequestMemo.of(List.of(organizationId, cohortId, userId),
                () -> fetch(organizationId, cohortId, userId));
    }

    @Override
    public Optional<CohortRoster> rosterOf(final UUID organizationId, final UUID cohortId) {
        Objects.requireNonNull(organizationId, "organizationId");
        Objects.requireNonNull(cohortId, "cohortId");
        final CohortRosterCache.Key key = new CohortRosterCache.Key(organizationId, cohortId);
        final Optional<CohortRoster> cached = rosterCache.get(key);
        if (cached.isPresent()) {
            return cached;
        }
        final CohortRoster roster;
        try {
            roster = guard.call(grant, organizationId, token -> readRoster(token, cohortId));
        } catch (HttpClientErrorException.NotFound ex) {
            log.debug("[HU23] Cursos respondio 404 al roster: la cohorte no existe o no esta activa");
            return Optional.empty();
        }
        rosterCache.put(key, roster);
        return Optional.of(roster);
    }

    private CohortLookup fetch(final UUID organizationId, final UUID cohortId, final UUID userId) {
        final CohortMembershipResponse response;
        try {
            response = guard.call(grant, organizationId, token -> read(token, organizationId, cohortId, userId));
        } catch (HttpClientErrorException.NotFound ex) {
            log.debug("[HU23] Cursos respondio 404: la cohorte no existe, no esta activa o es de otra organizacion");
            return CohortLookup.missing();
        }
        if (response.role() == null) {
            return CohortLookup.outsider();
        }
        return CohortLookup.member(
                new CohortMembership(cohortId, response.role(), response.canRead(), response.canWrite()));
    }

    private CohortMembershipResponse read(final String token, final UUID organizationId, final UUID cohortId,
                                          final UUID userId) {
        final CohortMembershipResponse response = restClient.get()
                .uri(path, Map.of(COHORT_VAR, cohortId, "userId", userId, "organizationId", organizationId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(CohortMembershipResponse.class);
        if (response == null) {
            throw new InvalidCoursesResponseException("Cursos respondio la pertenencia sin cuerpo");
        }
        if (!cohortId.equals(response.courseCohortId())) {
            throw new InvalidCoursesResponseException("Cursos respondio la pertenencia de otra cohorte");
        }
        // required = true solo exige que la clave venga, no que tenga valor: un null en un permiso no
        // confirma nada, y desempaquetarlo despues seria un 500 que ni el breaker ni la metrica verian.
        if (response.canRead() == null || response.canWrite() == null) {
            throw new InvalidCoursesResponseException("Cursos respondio la pertenencia con un permiso en null");
        }
        return response;
    }

    /**
     * Arma el roster de una cohorte: sus grupos y todos sus alumnos con sus grupos.
     *
     * @param token    el token de servicio
     * @param cohortId la cohorte
     * @return el roster
     */
    private CohortRoster readRoster(final String token, final UUID cohortId) {
        final List<CohortGroup> groups = readGroups(token, cohortId);
        final Map<UUID, Set<UUID>> groupIdsByStudent = new HashMap<>();
        for (int page = 0; ; page++) {
            final CohortParticipantPageResponse body = restClient.get()
                    .uri(participantsPath, Map.of(COHORT_VAR, cohortId, "role", STUDENT_ROLE, "page", page,
                            "size", ROSTER_PAGE_SIZE))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(CohortParticipantPageResponse.class);
            if (body == null || body.content() == null || body.totalPages() == null) {
                throw new InvalidCoursesResponseException("Cursos respondio los participantes sin pagina");
            }
            for (final CohortParticipantResponse participant : body.content()) {
                addStudent(participant, groupIdsByStudent);
            }
            if (page + 1 >= body.totalPages() || body.content().isEmpty()) {
                break;
            }
        }
        return new CohortRoster(groups, groupIdsByStudent);
    }

    private List<CohortGroup> readGroups(final String token, final UUID cohortId) {
        final CohortGroupResponse[] body = restClient.get()
                .uri(groupsPath, Map.of(COHORT_VAR, cohortId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(CohortGroupResponse[].class);
        if (body == null) {
            throw new InvalidCoursesResponseException("Cursos respondio los grupos sin cuerpo");
        }
        final List<CohortGroup> groups = new ArrayList<>();
        for (final CohortGroupResponse group : body) {
            if (group == null || group.id() == null
                    || (group.courseCohortId() != null && !cohortId.equals(group.courseCohortId()))) {
                throw new InvalidCoursesResponseException("Cursos respondio un grupo que no se puede usar");
            }
            groups.add(new CohortGroup(group.id(), group.name()));
        }
        return groups;
    }

    /**
     * Suma un participante al roster si es alumno. Un participante que no es alumno se ignora, aunque Cursos
     * lo haya devuelto por el filtro de rol.
     *
     * @param participant       el participante de la pagina
     * @param groupIdsByStudent el roster en armado
     */
    private static void addStudent(final CohortParticipantResponse participant,
                                   final Map<UUID, Set<UUID>> groupIdsByStudent) {
        if (!STUDENT_ROLE.equals(participant.role())) {
            return;
        }
        if (participant.userId() == null) {
            throw new InvalidCoursesResponseException("Cursos respondio un alumno sin user_id");
        }
        final Set<UUID> groupIds = groupIdsByStudent.computeIfAbsent(participant.userId(), id -> new HashSet<>());
        if (participant.groups() != null) {
            for (final CohortGroupResponse group : participant.groups()) {
                if (group == null || group.id() == null) {
                    throw new InvalidCoursesResponseException("Cursos respondio el grupo de un alumno sin id");
                }
                groupIds.add(group.id());
            }
        }
    }
}
