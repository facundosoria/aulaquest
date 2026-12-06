package ar.edu.utn.frc.tup.p4.community.support.courses;

import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Servidor HTTP embebido que simula a tpi-course detrás del gateway: los datos
 * básicos de una cohorte (usados al dar de alta la comunidad) y la membresía de
 * un usuario en esa cohorte (usada para resolver el rol efectivo).
 *
 * <p>Se usa en los IT de permisos por rol (HU-C1.1-T6) para ejercitar el camino
 * HTTP real —token de servicio, caché de membresía y mapeo de errores de
 * {@code CourseClient}— en lugar de mockear {@code CohortMembershipPort}.
 * Una membresía sin rol se responde 200 con {@code role} nulo, que es lo que
 * {@code CourseMembershipService} traduce a "sin membresía"; un 404 queda para
 * una cohorte desconocida por el curso.
 *
 * <p>Registra todas las peticiones recibidas y las cuenta por cohorte y por
 * membresía, para poder afirmar si el servicio llamó (o no) al curso.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CloseResource"})
public class CourseCatalogSimulator implements AutoCloseable {

    /** Nombre por defecto de la cohorte simulada. */
    public static final String DEFAULT_COURSE_BASE_NAME = "Comunidad Simulada 2026";

    /** Prefijo de las rutas de cohortes de tpi-course detrás del gateway. */
    private static final String BASE_PATH = "/api/course/course-cohorts/";

    /** Sufijo de la consulta de membresía de una cohorte. */
    private static final String MEMBERSHIP_SUFFIX = "/membership";

    /** Cuerpo problem+json devuelto cuando no hay stub para la petición. */
    private static final String NOT_FOUND_BODY = """
            {
              "type": "https://tpi.utn.frc/errors/not-found",
              "title": "Course cohort not found",
              "status": 404
            }
            """;

    /** Servidor embebido en un puerto libre de loopback. */
    private final HttpServer server;

    /** Puerto asignado por el sistema operativo. */
    private final int port;

    /** Respuestas stubeadas por cohorte. */
    private final Map<UUID, MockResponse> cohortStubs = new ConcurrentHashMap<>();

    /** Respuestas stubeadas por membresía (cohorte + usuario). */
    private final Map<String, MockResponse> membershipStubs = new ConcurrentHashMap<>();

    /** Peticiones recibidas por cohorte. */
    private final Map<UUID, AtomicInteger> cohortRequestCounts = new ConcurrentHashMap<>();

    /** Peticiones recibidas por membresía (cohorte + usuario). */
    private final Map<String, AtomicInteger> membershipRequestCounts = new ConcurrentHashMap<>();

    /** Peticiones recibidas, en orden de llegada. */
    private final List<RecordedRequest> recordedRequests = new CopyOnWriteArrayList<>();

    /** Fuerza 500 en toda petición mientras esté activo. */
    private final AtomicBoolean globalServerError = new AtomicBoolean(false);

    /**
     * Registro inmutable de una petición HTTP recibida.
     *
     * @param method método HTTP
     * @param path ruta completa invocada
     * @param authorization cabecera Authorization recibida
     * @param query query string recibido, o {@code null} si no hubo
     */
    public record RecordedRequest(String method, String path, String authorization, String query) { }

    private record MockResponse(int statusCode, String responseBody) { }

    /** Levanta el servidor en un puerto libre de loopback, sin arrancarlo aún. */
    public CourseCatalogSimulator() {
        try {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.port = this.server.getAddress().getPort();
            this.server.createContext(BASE_PATH, new CourseHandler());
            this.server.setExecutor(null);
        } catch (final IOException e) {
            throw new IllegalStateException("No se pudo iniciar el servidor simulador de tpi-course", e);
        }
    }

    /** Arranca el servidor a atender peticiones. */
    public void start() {
        server.start();
    }

    /** Detiene el servidor sin esperar peticiones en vuelo. */
    public void stop() {
        server.stop(0);
    }

    @Override
    public void close() {
        stop();
    }

    /** Descarta los stubs, los contadores y las peticiones registradas. */
    public void reset() {
        cohortStubs.clear();
        membershipStubs.clear();
        cohortRequestCounts.clear();
        membershipRequestCounts.clear();
        recordedRequests.clear();
        globalServerError.set(false);
    }

    /**
     * URL base del gateway simulado.
     *
     * @return la URL base para {@code app.gateway-url}
     */
    public String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    /**
     * Puerto asignado por el sistema operativo.
     *
     * @return el puerto del servidor embebido
     */
    public int port() {
        return port;
    }

    /**
     * Stubea los datos básicos de una cohorte.
     *
     * @param cohortId cohorte consultada
     * @param courseBaseId curso base de la cohorte
     * @param name nombre del curso base
     * @param status estado de la cohorte en el curso
     */
    public void stubCohort(final UUID cohortId, final UUID courseBaseId, final String name,
            final String status) {
        cohortStubs.put(cohortId, new MockResponse(200, cohortBody(cohortId, courseBaseId, name, status)));
    }

    /**
     * Stubea una cohorte ACTIVA con el nombre por defecto.
     *
     * @param cohortId cohorte consultada
     * @param courseBaseId curso base de la cohorte
     */
    public void stubActiveCohort(final UUID cohortId, final UUID courseBaseId) {
        stubCohort(cohortId, courseBaseId, DEFAULT_COURSE_BASE_NAME, "ACTIVE");
    }

    /**
     * Stubea una cohorte desconocida por el curso.
     *
     * @param cohortId cohorte consultada
     */
    public void stubCohortNotFound(final UUID cohortId) {
        cohortStubs.put(cohortId, new MockResponse(404, NOT_FOUND_BODY));
    }

    /**
     * Stubea la membresía de un usuario en una cohorte.
     *
     * @param cohortId cohorte consultada
     * @param userId usuario consultado
     * @param role rol efectivo devuelto por el curso
     */
    public void stubMembership(final UUID cohortId, final UUID userId, final String role) {
        membershipStubs.put(membershipKey(cohortId, userId),
                new MockResponse(200, membershipBody(cohortId, role)));
    }

    /**
     * Stubea que el usuario no es miembro: el curso responde 200 con rol nulo.
     *
     * @param cohortId cohorte consultada
     * @param userId usuario consultado
     */
    public void stubNonMember(final UUID cohortId, final UUID userId) {
        stubMembership(cohortId, userId, null);
    }

    /**
     * Hace fallar toda petición con 500 mientras esté activo.
     *
     * @param enabled true para simular el curso caído
     */
    public void setGlobalServerError(final boolean enabled) {
        globalServerError.set(enabled);
    }

    /**
     * Cantidad de consultas de datos de cohorte recibidas.
     *
     * @param cohortId cohorte consultada
     * @return cantidad de peticiones para esa cohorte
     */
    public int getCohortRequestCount(final UUID cohortId) {
        final AtomicInteger count = cohortRequestCounts.get(cohortId);
        return count == null ? 0 : count.get();
    }

    /**
     * Cantidad de consultas de membresía recibidas.
     *
     * @param cohortId cohorte consultada
     * @param userId usuario consultado
     * @return cantidad de peticiones para esa membresía
     */
    public int getMembershipRequestCount(final UUID cohortId, final UUID userId) {
        final AtomicInteger count = membershipRequestCounts.get(membershipKey(cohortId, userId));
        return count == null ? 0 : count.get();
    }

    /**
     * Cantidad total de peticiones recibidas.
     *
     * @return total de peticiones registradas
     */
    public int getTotalRequestCount() {
        return recordedRequests.size();
    }

    /**
     * Peticiones recibidas, en orden de llegada.
     *
     * @return la lista inmutable de peticiones
     */
    public List<RecordedRequest> getRecordedRequests() {
        return Collections.unmodifiableList(recordedRequests);
    }

    private static String membershipKey(final UUID cohortId, final UUID userId) {
        return cohortId + "|" + userId;
    }

    private static String cohortBody(final UUID cohortId, final UUID courseBaseId, final String name,
            final String status) {
        return String.format("""
                {
                  "course_cohort_id": "%s",
                  "course_base_id": "%s",
                  "course_base_name": "%s",
                  "status": "%s"
                }
                """, cohortId, courseBaseId, name, status);
    }

    private static String membershipBody(final UUID cohortId, final String role) {
        final String roleJson = role == null ? "null" : "\"" + role + "\"";
        return String.format("""
                {
                  "course_cohort_id": "%s",
                  "cohort_status": "ACTIVE",
                  "role": %s,
                  "can_read": %s
                }
                """, cohortId, roleJson, role != null);
    }

    private static UUID parseUuid(final String value) {
        try {
            return UUID.fromString(value);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    private static UUID queryUuid(final String rawQuery, final String parameter) {
        if (rawQuery == null) {
            return null;
        }
        for (final String pair : rawQuery.split("&")) {
            final int separator = pair.indexOf('=');
            if (separator > 0 && parameter.equals(pair.substring(0, separator))) {
                return parseUuid(pair.substring(separator + 1));
            }
        }
        return null;
    }

    private class CourseHandler implements HttpHandler {

        @Override
        public void handle(final HttpExchange exchange) throws IOException {
            final String path = exchange.getRequestURI().getPath();
            recordedRequests.add(new RecordedRequest(
                    exchange.getRequestMethod(),
                    path,
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestURI().getRawQuery()));

            if (globalServerError.get()) {
                sendResponse(exchange, 500, "{\"status\":500,\"title\":\"Global Course Fault\"}");
                return;
            }

            final String rest = path.substring(BASE_PATH.length());
            if (rest.endsWith(MEMBERSHIP_SUFFIX)) {
                handleMembership(exchange, rest.substring(0, rest.length() - MEMBERSHIP_SUFFIX.length()),
                        exchange.getRequestURI().getRawQuery());
            } else {
                handleCohort(exchange, rest);
            }
        }

        private void handleCohort(final HttpExchange exchange, final String idString) throws IOException {
            final UUID cohortId = parseUuid(idString);
            if (cohortId == null) {
                sendResponse(exchange, 400, "{\"status\":400,\"title\":\"Invalid cohort id\"}");
                return;
            }
            cohortRequestCounts.computeIfAbsent(cohortId, key -> new AtomicInteger(0)).incrementAndGet();
            final MockResponse stub = cohortStubs.get(cohortId);
            final UUID requestedOrganization = queryUuid(exchange.getRequestURI().getRawQuery(), "organization_id");
            if (stub == null || !TestOrganizations.ORGANIZATION_ID.equals(requestedOrganization)) {
                sendResponse(exchange, 404, NOT_FOUND_BODY);
            } else {
                sendResponse(exchange, stub.statusCode(), stub.responseBody());
            }
        }

        private void handleMembership(final HttpExchange exchange, final String idString, final String rawQuery)
                throws IOException {
            final UUID cohortId = parseUuid(idString);
            final UUID userId = queryUuid(rawQuery, "user_id");
            if (cohortId == null || userId == null) {
                sendResponse(exchange, 400, "{\"status\":400,\"title\":\"Invalid membership query\"}");
                return;
            }
            membershipRequestCounts
                    .computeIfAbsent(membershipKey(cohortId, userId), key -> new AtomicInteger(0))
                    .incrementAndGet();
            final MockResponse stub = membershipStubs.get(membershipKey(cohortId, userId));
            if (stub == null) {
                sendResponse(exchange, 404, NOT_FOUND_BODY);
            } else {
                sendResponse(exchange, stub.statusCode(), stub.responseBody());
            }
        }

        private void sendResponse(final HttpExchange exchange, final int code, final String body)
                throws IOException {
            final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(code, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }
}
