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

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Cliente HTTP del lote de participantes de Courses, por el Gateway y con token
 * técnico de servicio (HU-48, T9; acta {@code docs/contracts/courses-grupos-t-10-1.md}
 * §3.2). Lee el listado paginado una vez y se queda con los {@code studentId}
 * de matrícula validada, sin una llamada por alumno. Una lectura parcial nunca
 * se interpreta como "cohorte sin alumnos": se informa como indisponibilidad.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpCourseParticipantsClient implements CourseParticipantsClient {

    /** Rol con el que Courses identifica a un alumno en el listado. */
    private static final String STUDENT_ROLE = "STUDENT";

    /** Única matrícula que cuenta: Courses lista matrículas en cualquier estado. */
    private static final String VALIDATED_STATUS = "VALIDATED";

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final CourseParticipantsProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param participantsProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCourseParticipantsClient(RestClient.Builder clientBuilder,
                                        CourseParticipantsProperties participantsProperties,
                                        TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = clientBuilder.build();
        this.properties = participantsProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public Set<UUID> validatedStudentIds(UUID courseCohortId) {
        ReadDeadline deadline = ReadDeadline.after(properties.totalTimeout());
        String accessToken = technicalToken();
        Set<UUID> studentIds = new LinkedHashSet<>();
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
            collectValidatedStudents(page.content(), studentIds);
            pageNumber++;
        }
        return studentIds;
    }

    @Override
    public Set<UUID> assignedProfessorIds(UUID courseCohortId) {
        ReadDeadline deadline = ReadDeadline.after(properties.totalTimeout());
        String accessToken = technicalToken();
        Set<UUID> professorIds = new LinkedHashSet<>();
        Integer totalPages = null;
        int pageNumber = 0;
        while (totalPages == null || pageNumber < totalPages) {
            if (pageNumber >= properties.maxPages()) {
                throw invalidResponse("Courses excedió el máximo de páginas de participantes", courseCohortId);
            }
            if (pageNumber > 0 && deadline.expired()) {
                throw invalidResponse("Courses superó el tiempo total de lectura de participantes", courseCohortId);
            }
            ParticipantPage page = fetchProfessorsPage(courseCohortId, accessToken, pageNumber);
            if (page == null || page.content() == null || page.totalPages() == null || page.totalPages() < 0) {
                throw invalidResponse("Courses devolvió una página de participantes sin metadatos", courseCohortId);
            }
            totalPages = page.totalPages();
            collectProfessors(page.content(), professorIds);
            pageNumber++;
        }
        return professorIds;
    }

    /**
     * Suma los alumnos de validados de una página. Courses puede repetir a un
     * alumno entre páginas si el listado cambia mientras se lee: el {@code Set}
     * lo deduplica sin una segunda pasada.
     * @param content filas de la página
     * @param studentIds alumnos acumulados
     */
    private static void collectValidatedStudents(List<ParticipantItem> content, Set<UUID> studentIds) {
        for (ParticipantItem participant : content) {
            if (isValidatedStudent(participant)) {
                studentIds.add(participant.userId());
            }
        }
    }

    /**
     * Suma los profesores activos de una página.
     * @param content filas de la página
     * @param professorIds profesores acumulados
     */
    private static void collectProfessors(List<ParticipantItem> content, Set<UUID> professorIds) {
        for (ParticipantItem participant : content) {
            if (isProfessor(participant)) {
                professorIds.add(participant.userId());
            }
        }
    }

    /**
     * Valida si un participante es un docente activo de la cohorte.
     * Courses lista miembros con rol PROFESSOR; se excluyen estados de baja o inactivos.
     * @param participant fila del listado
     * @return true si es docente asignado
     */
    private static boolean isProfessor(ParticipantItem participant) {
        if (participant == null || participant.userId() == null) {
            return false;
        }
        if (!"PROFESSOR".equalsIgnoreCase(participant.role())) {
            return false;
        }
        if (participant.status() == null) {
            return true;
        }
        String s = participant.status().toUpperCase(Locale.ROOT);
        return !"WITHDRAWN".equals(s) && !"INACTIVE".equals(s) && !"CANCELLED".equals(s);
    }

    /**
     * Pide una página de alumnos. El filtro se llama {@code role}: con otro
     * nombre Courses lo ignora y devuelve también al cuerpo docente (acta §3.2).
     * @param courseCohortId cohorte consultada
     * @param accessToken token técnico ya emitido
     * @param pageNumber página, base 0
     * @return la página devuelta por Courses
     */
    private ParticipantPage fetchPage(UUID courseCohortId, String accessToken, int pageNumber) {
        return read(courseCohortId, "los participantes", () -> restClient.get()
                .uri(properties.baseUrl() + properties.path()
                                + "?role={role}&page={page}&size={size}&organization_id={organizationId}",
                        courseCohortId, STUDENT_ROLE, pageNumber, properties.pageSize(),
                        OrganizationContext.requireCurrent())
                .accept(MediaType.APPLICATION_JSON)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(ParticipantPage.class));
    }

    /**
     * Pide una página de profesores.
     * @param courseCohortId cohorte consultada
     * @param accessToken token técnico ya emitido
     * @param pageNumber página, base 0
     * @return la página devuelta por Courses
     */
    private ParticipantPage fetchProfessorsPage(UUID courseCohortId, String accessToken, int pageNumber) {
        return read(courseCohortId, "los profesores", () -> restClient.get()
                .uri(properties.baseUrl() + properties.path()
                                + "?role=PROFESSOR&page={page}&size={size}&organization_id={organizationId}",
                        courseCohortId, pageNumber, properties.pageSize(),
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
            throw new ParticipantsUnavailableException(e);
        }
    }

    /**
     * Indica si la fila es una matrícula validada de un alumno con usuario.
     * @param participant fila del listado
     * @return true si la matrícula cuenta para Roadmap
     */
    private static boolean isValidatedStudent(ParticipantItem participant) {
        return participant != null && participant.userId() != null
                && STUDENT_ROLE.equalsIgnoreCase(participant.role())
                && VALIDATED_STATUS.equalsIgnoreCase(participant.status());
    }

    /**
     * Informa una respuesta que no cumple el contrato como indisponibilidad.
     * @param message qué falló
     * @param courseCohortId cohorte consultada
     * @return el error a lanzar
     */
    private ParticipantsUnavailableException invalidResponse(String message, UUID courseCohortId) {
        log.warn("{} para la cohorte {}", message, courseCohortId);
        return new ParticipantsUnavailableException(new IllegalStateException(message));
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            return tokenProvider.requireToken(properties.tokenAudience(), properties.tokenScope());
        } catch (TechnicalTokenUnavailableException e) {
            throw new ParticipantsUnavailableException(e);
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
     */
    private record ParticipantItem(@JsonProperty("user_id") UUID userId,
                                   @JsonProperty("role") String role,
                                   @JsonProperty("status") String status) {
    }
}
