package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.ReadDeadline;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Cliente HTTP de las comisiones de Courses, por el Gateway y con token técnico
 * de servicio (HT-10, T-10.2; acta {@code docs/contracts/courses-grupos-t-10-1.md}).
 * Lee las comisiones de la cohorte (§3.1) y, por lote, las de cada alumno desde
 * el listado paginado de participantes (§3.2). Una respuesta incompleta nunca se
 * interpreta como "sin comisiones": se informa como indisponibilidad.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpCourseGroupsClient implements CourseGroupsClient {

    /** Rol con el que Courses identifica a un alumno en el listado. */
    private static final String STUDENT_ROLE = "STUDENT";

    /** Única matrícula que cuenta: Courses solo evalúa restricciones para validadas (acta §4). */
    private static final String VALIDATED_STATUS = "VALIDATED";

    /** Orden estable de las comisiones, por nombre. */
    private static final Comparator<CourseGroup> BY_NAME =
            Comparator.comparing(CourseGroup::name, String.CASE_INSENSITIVE_ORDER);

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final CourseGroupsProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param groupsProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCourseGroupsClient(RestClient.Builder clientBuilder,
                                  CourseGroupsProperties groupsProperties,
                                  TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = clientBuilder.build();
        this.properties = groupsProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public List<CourseGroup> groupsOf(UUID courseCohortId) {
        String accessToken = technicalToken(properties.groupsTokenScope());
        GroupItem[] response = read(courseCohortId, "las comisiones", () -> restClient.get()
                .uri(properties.baseUrl() + properties.groupsPath() + "?organization_id={organizationId}",
                        courseCohortId, OrganizationContext.requireCurrent())
                .accept(MediaType.APPLICATION_JSON)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(GroupItem[].class));
        if (response == null) {
            throw invalidResponse("Courses devolvió las comisiones sin cuerpo", courseCohortId);
        }
        return Arrays.stream(response)
                .filter(item -> item != null && item.id() != null)
                .map(HttpCourseGroupsClient::toGroup)
                .sorted(BY_NAME)
                .toList();
    }

    @Override
    public Map<UUID, List<CourseGroup>> groupsByStudent(UUID courseCohortId) {
        String accessToken = technicalToken(properties.participantsTokenScope());
        Map<UUID, Map<UUID, CourseGroup>> byStudent = new LinkedHashMap<>();
        for (ParticipantItem participant : allParticipants(courseCohortId, accessToken)) {
            if (isValidatedStudent(participant)) {
                collectGroups(participant, byStudent);
            }
        }
        Map<UUID, List<CourseGroup>> result = new LinkedHashMap<>();
        byStudent.forEach((studentId, groups) ->
                result.put(studentId, groups.values().stream().sorted(BY_NAME).toList()));
        return Collections.unmodifiableMap(result);
    }

    /**
     * Suma las comisiones de una fila a las del alumno, sin duplicar: Courses
     * puede repetir a un alumno entre páginas si el listado cambia mientras se lee.
     * @param participant fila de un alumno validado
     * @param byStudent comisiones acumuladas por alumno
     */
    private static void collectGroups(ParticipantItem participant, Map<UUID, Map<UUID, CourseGroup>> byStudent) {
        Map<UUID, CourseGroup> groups =
                byStudent.computeIfAbsent(participant.userId(), studentId -> new LinkedHashMap<>());
        for (GroupItem item : Objects.requireNonNullElse(participant.groups(), List.<GroupItem>of())) {
            if (item != null && item.id() != null) {
                groups.putIfAbsent(item.id(), toGroup(item));
            }
        }
    }

    /**
     * Recorre todas las páginas del listado de alumnos de la cohorte.
     * @param courseCohortId cohorte consultada
     * @param accessToken token técnico ya emitido
     * @return los participantes de todas las páginas
     */
    private List<ParticipantItem> allParticipants(UUID courseCohortId, String accessToken) {
        ReadDeadline deadline = ReadDeadline.after(properties.totalTimeout());
        List<ParticipantItem> participants = new ArrayList<>();
        Integer totalPages = null;
        int pageNumber = 0;
        while (totalPages == null || pageNumber < totalPages) {
            if (pageNumber >= properties.maxPages()) {
                throw invalidResponse("Courses excedió el máximo de páginas de participantes", courseCohortId);
            }
            if (pageNumber > 0 && deadline.expired()) {
                throw invalidResponse("Courses superó el tiempo total de lectura de participantes", courseCohortId);
            }
            ParticipantPage page = fetchPage(courseCohortId, accessToken, pageNumber);
            if (page == null || page.content() == null || page.totalPages() == null || page.totalPages() < 0) {
                throw invalidResponse("Courses devolvió una página de participantes sin metadatos", courseCohortId);
            }
            totalPages = page.totalPages();
            participants.addAll(page.content());
            pageNumber++;
        }
        return participants;
    }

    /**
     * Pide una página de alumnos. El filtro se llama {@code role}: con otro nombre
     * Courses lo ignora y devuelve también al cuerpo docente (acta §3.2).
     * @param courseCohortId cohorte consultada
     * @param accessToken token técnico ya emitido
     * @param pageNumber página, base 0
     * @return la página devuelta por Courses
     */
    private ParticipantPage fetchPage(UUID courseCohortId, String accessToken, int pageNumber) {
        return read(courseCohortId, "los participantes", () -> restClient.get()
                .uri(properties.baseUrl() + properties.participantsPath()
                                + "?role={role}&page={page}&size={size}&organization_id={organizationId}",
                        courseCohortId, STUDENT_ROLE, pageNumber, properties.pageSize(),
                        OrganizationContext.requireCurrent())
                .accept(MediaType.APPLICATION_JSON)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(ParticipantPage.class));
    }

    /**
     * Ejecuta una lectura y traduce sus fallos: 404 es cohorte inexistente y
     * cualquier otro error es indisponibilidad explícita.
     * @param courseCohortId cohorte consultada
     * @param what qué se estaba leyendo, para el log
     * @param call llamada a Courses
     * @param <T> tipo de la respuesta
     * @return la respuesta de Courses
     */
    private <T> T read(UUID courseCohortId, String what, Supplier<T> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException.NotFound e) {
            // La cohorte no existe: no es una caída.
            throw new ApiException(HttpStatus.NOT_FOUND, e, "course.cohort-not-found", courseCohortId);
        } catch (RestClientException e) {
            log.warn("Courses no respondió {} de la cohorte {}: {}", what, courseCohortId, e.getMessage());
            throw new GroupsUnavailableException(e);
        }
    }

    /**
     * Indica si la fila es una matrícula validada de un alumno con usuario.
     * Courses lista matrículas en cualquier estado.
     * @param participant fila del listado
     * @return true si sus comisiones cuentan para Roadmap
     */
    private static boolean isValidatedStudent(ParticipantItem participant) {
        return participant != null && participant.userId() != null
                && STUDENT_ROLE.equalsIgnoreCase(participant.role())
                && VALIDATED_STATUS.equalsIgnoreCase(participant.status());
    }

    /**
     * Mapea una comisión del wire al modelo interno.
     * @param item comisión devuelta por Courses
     * @return la comisión, con nombre nunca nulo
     */
    private static CourseGroup toGroup(GroupItem item) {
        return new CourseGroup(item.id(), item.name() == null ? "" : item.name().trim());
    }

    /**
     * Informa una respuesta que no cumple el contrato como indisponibilidad.
     * @param message qué falló
     * @param courseCohortId cohorte consultada
     * @return el error a lanzar
     */
    private GroupsUnavailableException invalidResponse(String message, UUID courseCohortId) {
        log.warn("{} para la cohorte {}", message, courseCohortId);
        return new GroupsUnavailableException(new IllegalStateException(message));
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @param scope scope del endpoint que se va a llamar
     * @return access token no vacío
     */
    private String technicalToken(String scope) {
        try {
            return tokenProvider.requireToken(properties.tokenAudience(), scope);
        } catch (TechnicalTokenUnavailableException e) {
            throw new GroupsUnavailableException(e);
        }
    }

    /**
     * Página de participantes de Courses ({@code CohortParticipantPageResponse}).
     * El payload externo viaja en snake_case: se fija cada nombre con
     * {@code @JsonProperty} para no depender de ninguna estrategia global de Jackson.
     * @param content participantes de la página
     * @param totalPages cantidad total de páginas
     */
    private record ParticipantPage(@JsonProperty("content") List<ParticipantItem> content,
                                   @JsonProperty("total_pages") Integer totalPages) {
    }

    /**
     * Participante de Courses; solo los campos que Roadmap usa.
     * @param userId alumno (nuestro {@code studentId}); nulo si todavía no tiene usuario
     * @param role rol dentro de la cohorte
     * @param status estado de la matrícula
     * @param groups comisiones activas de la matrícula
     */
    private record ParticipantItem(@JsonProperty("user_id") UUID userId,
                                   @JsonProperty("role") String role,
                                   @JsonProperty("status") String status,
                                   @JsonProperty("groups") List<GroupItem> groups) {
    }

    /**
     * Comisión de Courses ({@code CohortGroupDto}); solo los campos que Roadmap usa.
     * @param id identificador
     * @param name nombre visible
     */
    private record GroupItem(@JsonProperty("id") UUID id, @JsonProperty("name") String name) {
    }
}
