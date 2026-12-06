package ar.edu.utn.frc.tup.p4.community.integration.courses;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente HTTP hacia tpi-course a traves del gateway. Expone la membresia de
 * un usuario en una cohorte (con caché Caffeine por cohorte+usuario, TTL
 * configurable) y los datos basicos de la cohorte para el alta de la
 * comunidad (sin caché, se consulta una sola vez por creacion). El color de
 * la cohorte, que el docente elige en los settings de tpi-course, se guarda
 * en una caché con el mismo TTL y se actualiza en cada consulta de la cohorte.
 *
 * <p>Politica de errores (D10/HU-C1.1): un 404 de tpi-course se propaga como
 * {@code CommunityException.notFound}; un 5xx, un timeout o un fallo al
 * obtener el token de servicio se propaga como
 * {@code CommunityException.serviceUnavailable} (503 con retry-after), de modo
 * que la capa superior no confunda "dependencia caida" con "no es miembro".
 * Las respuestas de error no se cachean.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CourseClient {

    /** Audiencia esperada por tpi-course en el token de servicio. */
    static final String AUDIENCE = "course-service";

    /** Scope de catalogo para leer membresia de cursos. */
    static final String ENROLLMENT_SCOPE = "course.enrollment.read";

    /** Query parameter that scopes a Course call to an organization. */
    private static final String ORGANIZATION_PARAM = "organization_id";

    /** Logger del cliente. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseClient.class);

    /** Segundos sugeridos en el header retry-after cuando tpi-course esta caido. */
    private static final int RETRY_AFTER_SECONDS = 30;

    /** Mensaje de detalle (client-safe) cuando tpi-course no responde. */
    private static final String COURSE_UNAVAILABLE_DETAIL =
            "El servicio de cursos no esta disponible. Intente de nuevo mas tarde.";

    /** Cohort roles of tpi-course that can manage reports. */
    private static final List<String> REPORT_MANAGER_ROLES = List.of("PROFESSOR", "GESTOR");

    /** Status of a teaching staff participant that was not withdrawn from the cohort. */
    private static final String ACTIVE_PARTICIPANT = "ACTIVE";

    /** Largest page the participants endpoint of tpi-course accepts. */
    private static final int PARTICIPANTS_PAGE_SIZE = 100;

    /** Cliente HTTP para consultar tpi-course a traves del gateway. */
    private final RestClient restClient;

    /** Shared provider for organization-scoped Course service tokens. */
    private final ServiceTokenProvider serviceTokenProvider;

    /** Organization policy used to scope membership requests. */
    private final OrganizationPolicy organizationPolicy;

    /** Caché de membresias por cohorte y usuario. */
    private final Cache<MembershipKey, CohortMembership> membershipCache;

    /** Caché del color de cada cohorte; el vacio significa que no tiene color. */
    private final Cache<CohortColorKey, Optional<String>> colorCache;

    /**
     * Constructor con inyeccion de dependencias.
     *
     * @param gatewayRestClient cliente HTTP hacia el gateway
     * @param pServiceTokenProvider shared provider for service tokens
     * @param ttl duracion de vida de cada entrada de las cachés de membresias y de color
     * @param pOrganizationPolicy policy used to scope membership requests
     */
    @Autowired
    public CourseClient(final RestClient gatewayRestClient,
            final ServiceTokenProvider pServiceTokenProvider,
            @Value("${app.cache.membership-ttl:3m}") final Duration ttl,
            final OrganizationPolicy pOrganizationPolicy) {
        this.restClient = gatewayRestClient;
        this.serviceTokenProvider = pServiceTokenProvider;
        this.organizationPolicy = pOrganizationPolicy;
        this.membershipCache = Caffeine.newBuilder()
                .expireAfterWrite(ttl)
                .build();
        this.colorCache = Caffeine.newBuilder()
                .expireAfterWrite(ttl)
                .build();
    }

    /**
     * Creates a client with the default organization policy for direct callers.
     * @param gatewayRestClient client whose base URL is the gateway
     * @param pServiceTokenProvider shared token provider
     * @param ttl membership cache lifetime
     */
    public CourseClient(final RestClient gatewayRestClient,
            final ServiceTokenProvider pServiceTokenProvider, final Duration ttl) {
        this(gatewayRestClient, pServiceTokenProvider, ttl, new OrganizationPolicy());
    }

    /**
     * Devuelve la membresia del usuario en la cohorte, usando la caché local
     * (clave cohorte+usuario). El rol nulo significa que el usuario no es
     * miembro; un 404 de tpi-course se propaga como {@code notFound} y un
     * 5xx/timeout/fallo de token como {@code serviceUnavailable}. Las
     * excepciones no se cachean: la proxima llamada reintenta.
     *
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     * @return la membresia (posiblemente sin rol)
     */
    public CohortMembership getMembership(final UUID cohortId, final UUID userId) {
        return getMembership(cohortId, userId, organizationPolicy.forCurrentRequest());
    }

    /**
     * Returns cohort membership scoped to the supplied organization.
     * @param cohortId identifier of the cohort
     * @param userId identifier of the person
     * @param organizationId trusted organization from the caller context
     * @return the membership, possibly without a role
     */
    public CohortMembership getMembership(final UUID cohortId, final UUID userId, final UUID organizationId) {
        final UUID resolvedOrganizationId = organizationPolicy.require(organizationId);
        return membershipCache.get(new MembershipKey(resolvedOrganizationId, cohortId, userId),
                key -> fetchMembership(key.organizationId(), key.cohortId(), key.userId()));
    }

    /**
     * Consulta los datos basicos de una cohorte de curso (sin caché, pensado
     * para el alta de la comunidad). Mapea 404 y 5xx igual que
     * {@link #getMembership(UUID, UUID)}. De paso deja el color de la cohorte
     * en la caché, para que {@link #getCohortColor(UUID, UUID)} no repita la consulta.
     *
     * @param cohortId identificador de la cohorte
     * @return los datos basicos de la cohorte
     */
    public CourseCohort getCohort(final UUID cohortId) {
        return getCohort(cohortId, organizationPolicy.forCurrentRequest());
    }

    /**
     * Returns cohort data for the supplied organization.
     * @param cohortId identifier of the cohort
     * @param organizationId trusted organization from the caller or event
     * @return the course cohort
     */
    public CourseCohort getCohort(final UUID cohortId, final UUID organizationId) {
        final UUID resolvedOrganizationId = organizationPolicy.require(organizationId);
        try {
            CourseCohort response = mapCourseErrors(restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/course/course-cohorts/{cohortId}")
                            .queryParam(ORGANIZATION_PARAM, resolvedOrganizationId)
                            .build(cohortId))
                    .header("Authorization", "Bearer " + serviceToken(resolvedOrganizationId))
                    .retrieve(), cohortId)
                    .body(CourseCohort.class);
            if (response == null) {
                LOG.warn("tpi-course devolvio cuerpo vacio para la cohorte {}", cohortId);
                throw unavailable();
            }
            colorCache.put(new CohortColorKey(resolvedOrganizationId, cohortId), Optional.ofNullable(response.color()));
            return response;
        } catch (RestClientException | IllegalStateException ex) {
            LOG.warn("Fallo la consulta de cohorte en tpi-course para {}: {}", cohortId, ex.getMessage());
            CommunityException cause = unavailable();
            cause.initCause(ex);
            throw cause;
        }
    }

    /**
     * Returns the cohort color using its persisted owner organization.
     * Decoration only: failures return empty and are not cached.
     * @param cohortId cohort identifier
     * @param organizationId trusted owner organization
     * @return the color, or empty when it is unavailable
     */
    public Optional<String> getCohortColor(final UUID cohortId, final UUID organizationId) {
        try {
            // Best-effort decoration: a missing organization is also "no color".
            final UUID resolvedOrganizationId = organizationPolicy.require(organizationId);
            final Optional<String> cached = colorCache.getIfPresent(new CohortColorKey(resolvedOrganizationId, cohortId));
            if (cached != null) {
                return cached;
            }
            return Optional.ofNullable(getCohort(cohortId, resolvedOrganizationId).color());
        } catch (CommunityException ex) {
            LOG.warn("No se pudo leer el color de la cohorte {}: {}", cohortId, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Invalida la entrada de caché de una membresia. Lo usan los eventos de
     * challenges cuando cambia el estado del curso, para que la proxima
     * consulta vaya de nuevo a tpi-course.
     *
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     */
    public void invalidateMembership(final UUID cohortId, final UUID userId) {
        membershipCache.asMap().keySet().removeIf(key -> key.cohortId().equals(cohortId)
                && key.userId().equals(userId));
    }

    /**
     * Invalidates one organization's cached membership after its course event.
     * @param cohortId cohort identifier
     * @param userId user identifier
     * @param organizationId trusted owner organization from the event
     */
    public void invalidateMembership(final UUID cohortId, final UUID userId, final UUID organizationId) {
        membershipCache.invalidate(new MembershipKey(organizationPolicy.require(organizationId), cohortId, userId));
    }

    /**
     * Lists the teaching staff that can manage reports in a cohort: the active
     * {@code PROFESSOR} and {@code GESTOR} participants (not read-only ones).
     * Not cached; it runs when a cohort's pending queue stops being empty.
     *
     * @param cohortId cohort identifier
     * @param organizationId owner organization
     * @return the distinct user identifiers of the staff
     */
    public Set<UUID> getActiveReportManagers(final UUID cohortId, final UUID organizationId) {
        final UUID resolvedOrganizationId = organizationPolicy.require(organizationId);
        final Set<UUID> managers = new LinkedHashSet<>();
        for (final String role : REPORT_MANAGER_ROLES) {
            int page = 0;
            ParticipantPage participants;
            do {
                participants = fetchParticipants(resolvedOrganizationId, cohortId, role, page);
                participants.content().stream()
                        .filter(participant -> ACTIVE_PARTICIPANT.equals(participant.status()))
                        .map(Participant::userId)
                        .forEach(managers::add);
                page++;
            } while (page < participants.totalPages());
        }
        return managers;
    }

    private ParticipantPage fetchParticipants(final UUID organizationId, final UUID cohortId,
            final String role, final int page) {
        try {
            final ParticipantPage response = mapCourseErrors(restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/course/course-cohorts/{cohortId}/participants")
                            .queryParam(ORGANIZATION_PARAM, organizationId)
                            .queryParam("role", role)
                            .queryParam("page", page)
                            .queryParam("size", PARTICIPANTS_PAGE_SIZE)
                            .build(cohortId))
                    .header("Authorization", "Bearer " + serviceToken(organizationId))
                    .retrieve(), cohortId)
                    .body(ParticipantPage.class);
            if (response == null || response.content() == null) {
                LOG.warn("tpi-course devolvio cuerpo vacio para los participantes de {}", cohortId);
                throw unavailable();
            }
            return response;
        } catch (RestClientException | IllegalStateException ex) {
            LOG.warn("Fallo la consulta de participantes en tpi-course para {}: {}", cohortId, ex.getMessage());
            final CommunityException cause = unavailable();
            cause.initCause(ex);
            throw cause;
        }
    }

    /**
     * Consulta la membresia directamente a tpi-course (sin caché).
     *
     * @param organizationId identificador de la organización
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     * @return la membresia devuelta por el curso
     */
    private CohortMembership fetchMembership(final UUID organizationId, final UUID cohortId, final UUID userId) {
        try {
            CohortMembership response = mapCourseErrors(restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/course/course-cohorts/{cohortId}/membership")
                            .queryParam("user_id", userId)
                            .queryParam(ORGANIZATION_PARAM, organizationId)
                            .build(cohortId))
                    .header("Authorization", "Bearer " + serviceToken(organizationId))
                    .retrieve(), cohortId)
                    .body(CohortMembership.class);
            if (response == null) {
                LOG.warn("tpi-course devolvio cuerpo vacio para la membresia de {} en {}", userId, cohortId);
                throw unavailable();
            }
            return response;
        } catch (RestClientException | IllegalStateException ex) {
            LOG.warn("Fallo la consulta de membresia en tpi-course para cohortId {} y userId {}: {}",
                    cohortId, userId, ex.getMessage());
            CommunityException cause = unavailable();
            cause.initCause(ex);
            throw cause;
        }
    }

    /**
     * Mapea los status de error de tpi-course a excepciones de negocio: un 404
     * se propaga como {@code notFound} y cualquier otro 4xx o 5xx como
     * {@code serviceUnavailable}, de modo que "dependencia caida" nunca se
     * confunda con "no es miembro".
     *
     * @param spec especificacion de respuesta con la consulta ya armada
     * @param cohortId identificador de la cohorte (para el mensaje del 404)
     * @return la misma especificacion, con los manejores de error registrados
     */
    private RestClient.ResponseSpec mapCourseErrors(final RestClient.ResponseSpec spec, final UUID cohortId) {
        return spec
                .onStatus(HttpStatusCode::is4xxClientError, (request, response) -> {
                    if (response.getStatusCode().isSameCodeAs(org.springframework.http.HttpStatus.NOT_FOUND)) {
                        throw CommunityException.notFound("La cohorte " + cohortId + " no existe");
                    }
                    throw unavailable();
                })
                .onStatus(HttpStatusCode::is5xxServerError, (request, response) -> {
                    throw unavailable();
                });
    }

    /**
     * Obtiene (o reutiliza cacheado) el token de servicio para tpi-course.
     * Cualquier falla del proveedor termina en el mapeo 503 de quien llama.
     *
     * @param organizationId organización a la que se acota el token
     * @return el token de servicio
     */
    private String serviceToken(final UUID organizationId) {
        try {
            final String token = serviceTokenProvider.token(
                    AUDIENCE, List.of(ENROLLMENT_SCOPE), null, organizationId);
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("The shared Course service token is blank");
            }
            return token;
        } catch (final RuntimeException exception) {
            throw new IllegalStateException("The shared Course service token is unavailable", exception);
        }
    }

    /**
     * Construye la excepcion 503 con retry-after estandar.
     *
     * @return la excepcion de dependencia no disponible
     */
    private static CommunityException unavailable() {
        return CommunityException.serviceUnavailable(COURSE_UNAVAILABLE_DETAIL, RETRY_AFTER_SECONDS, "courses");
    }

    /**
     * Page of the participants of a cohort; the rest of the fields are ignored.
     *
     * @param content {@code content}
     * @param totalPages {@code total_pages}
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ParticipantPage(
            @JsonProperty("content") List<Participant> content,
            @JsonProperty("total_pages") int totalPages) {
    }

    /**
     * Participant of a cohort. Only the identifier and status are read, so the
     * name and email that tpi-course also returns never reach this service's model.
     *
     * @param userId {@code user_id}
     * @param status {@code status}
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Participant(
            @JsonProperty("user_id") UUID userId,
            @JsonProperty("status") String status) {
    }

    /**
     * Respuesta minima del contrato de membresia de tpi-course. El campo
     * {@code can_write} se ignora deliberadamente: los permisos efectivos se
     * calculan en la capa de negocio (T2), no se leen del curso.
     *
     * @param courseCohortId {@code course_cohort_id}
     * @param cohortStatus {@code cohort_status}
     * @param role rol efectivo del usuario, o {@code null} si no es miembro
     * @param canRead {@code can_read}
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CohortMembership(
            @JsonProperty("course_cohort_id") UUID courseCohortId,
            @JsonProperty("cohort_status") String cohortStatus,
            @JsonProperty("role") String role,
            @JsonProperty("can_read") Boolean canRead) {
    }

    /**
     * Datos básicos de una cohorte de curso, usados al crear la comunidad y
     * para leer su nombre visible y color. Los {@code settings} se leen como
     * {@code Object} para que un formato inesperado no impida el alta.
     *
     * @param courseBaseId {@code course_base_id}
     * @param courseBaseName {@code course_base_name}
     * @param status {@code status} de la cohorte en el curso
     * @param organizationId {@code organization_id} owner of the cohort, when provided by Courses
     * @param settings {@code settings}, documento libre con el color que elige el docente
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CourseCohort(
            @JsonProperty("course_base_id") UUID courseBaseId,
            @JsonProperty("course_base_name") String courseBaseName,
            @JsonProperty("status") String status,
            @JsonProperty("organization_id") UUID organizationId,
            @JsonProperty("settings") Object settings) {

        /** Color valido: {@code #} y seis digitos hexadecimales, igual que la paleta del front. */
        private static final Pattern HEX_COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");

        /**
         * Creates a response with the owner organization and without settings.
         * @param pCourseBaseId {@code course_base_id}
         * @param pCourseBaseName {@code course_base_name}
         * @param pStatus {@code status} de la cohorte en el curso
         * @param pOrganizationId {@code organization_id} owner of the cohort
         */
        public CourseCohort(final UUID pCourseBaseId, final String pCourseBaseName, final String pStatus,
                final UUID pOrganizationId) {
            this(pCourseBaseId, pCourseBaseName, pStatus, pOrganizationId, null);
        }

        /**
         * Creates a response with settings and without a known organization.
         * @param pCourseBaseId {@code course_base_id}
         * @param pCourseBaseName {@code course_base_name}
         * @param pStatus {@code status} de la cohorte en el curso
         * @param pSettings {@code settings}, documento libre con el color
         */
        public CourseCohort(final UUID pCourseBaseId, final String pCourseBaseName, final String pStatus,
                final Object pSettings) {
            this(pCourseBaseId, pCourseBaseName, pStatus, null, pSettings);
        }

        /**
         * Creates a response compatible with the pre-organization contract.
         * @param pCourseBaseId course identifier
         * @param pCourseBaseName course display name
         * @param pStatus cohort status
         */
        public CourseCohort(final UUID pCourseBaseId, final String pCourseBaseName, final String pStatus) {
            this(pCourseBaseId, pCourseBaseName, pStatus, null, null);
        }

        /**
         * Color que el docente eligio en los settings ({@code settings.color}).
         *
         * @return el color {@code #RRGGBB}, o {@code null} si falta o no es un hexadecimal valido
         */
        public String color() {
            if (settings instanceof Map<?, ?> map
                    && map.get("color") instanceof String raw
                    && HEX_COLOR.matcher(raw).matches()) {
                return raw;
            }
            return null;
        }

        /**
         * Nombre que la cohorte muestra al alumno, o {@code null} si no está disponible.
         *
         * @return {@code settings.display_name}, o {@code null}
         */
        public String displayName() {
            if (settings instanceof CohortSettings cohortSettings) {
                return cohortSettings.displayName();
            }
            return settings instanceof Map<?, ?> map && map.get("display_name") instanceof String raw
                    ? raw : null;
        }

    }

    /**
     * Cohort settings used by tests and typed callers.
     *
     * @param displayName optional student-facing cohort name
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CohortSettings(@JsonProperty("display_name") String displayName) {
    }

    /**
     * Clave de la caché de membresias: cohorte + usuario.
     *
     * @param organizationId organización de la cohorte
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     */
    private record MembershipKey(UUID organizationId, UUID cohortId, UUID userId) {
    }

    /**
     * Organization-scoped cache key for a cohort's decorative color.
     *
     * @param organizationId organization owning the cohort
     * @param cohortId cohort identifier
     */
    private record CohortColorKey(UUID organizationId, UUID cohortId) {
    }
}
