package com.utn.tpi.roadmap.e2e;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * E2E del flujo completo contra un micro desplegado (caja negra por Gateway,
 * sin mocks de runtime). Recorre: login/2FA de profesor y alumno, whoami,
 * alta de sección y nodo de desafío desde el pool, publicación de
 * {@code STUDENT_ENROLLED} y {@code CHALLENGE_COMPLETED} (v3) por Kafka, y la
 * verificación de progreso, nivel y ranking.
 *
 * <p>Se ejecuta solo con el perfil {@code -Pe2e} (tag {@code e2e}). Sin las
 * variables {@code E2E_*} el escenario se salta, no falla. Contrato de entorno
 * y forma de correrlo: {@code docs/E2E-FLUJO-COMPLETO.md}.
 */
@Tag("e2e")
@DisplayName("E2E flujo completo: editor + eventos Kafka + progreso")
class FlujoCompletoE2ETest {

    /** Productor del Motor de Desafíos que filtra el listener de cierre (v3). */
    private static final String CHALLENGE_PRODUCER = "tema-03-challenges-service";

    /** Tope de espera a que Kafka se refleje en el progreso. */
    private static final Duration AWAIT = Duration.ofSeconds(90);

    /** Intervalo entre sondeos del progreso. */
    private static final long POLL_MS = 2000L;

    /** Cliente HTTP contra el Gateway. */
    private E2ERest rest;

    /** Cohortes y credenciales del escenario. */
    private String courseId;

    /** Broker de Kafka donde corre el micro desplegado. */
    private String bootstrap;

    /** Topics del bus. */
    private String coursesTopic;

    /** Topic del Motel de desafíos. */
    private String challengesTopic;

    /** Productores esperados por cada topic. */
    private String coursesProducer;

    /** Productor del cierre de intento (filtrado por el listener). */
    private String challengeProducer;

    /** XP que otorga el intento publicado. */
    private long xp;

    /** Cookies de sesión y alumno del escenario. */
    private String professorCookie;

    /** Cookie del alumno. */
    private String studentCookie;

    /** Alumno del escenario. */
    private String studentId;

    /** Prepara cliente, entorno y sesiones; sin entorno, salta el escenario. */
    @BeforeEach
    void setUp() {
        String gateway = E2EEnvironment.firstRequired("E2E_GATEWAY", "GATEWAY_URL");
        courseId = E2EEnvironment.required("E2E_COURSE_ID");
        bootstrap = E2EEnvironment.required("E2E_KAFKA_BOOTSTRAP");
        coursesTopic = E2EEnvironment.get("E2E_COURSES_TOPIC", "courses.events");
        challengesTopic = E2EEnvironment.get("E2E_CHALLENGES_TOPIC", "challenges.events");
        coursesProducer = E2EEnvironment.get("E2E_COURSES_PRODUCER", "tema-02-courses-service");
        challengeProducer = E2EEnvironment.get("E2E_CHALLENGES_PRODUCER", CHALLENGE_PRODUCER);
        xp = Long.parseLong(E2EEnvironment.get("E2E_XP", "250"));
        rest = new E2ERest(gateway);
        professorCookie = E2EAuth.cookieFor(rest, "PROFESSOR");
        studentCookie = E2EAuth.cookieFor(rest, "STUDENT");
        studentId = E2EEnvironment.get("E2E_STUDENT_ID");
    }

    @Test
    @DisplayName("Recorre el flujo completo y verifica progreso, nivel y ranking")
    void flujoCompleto() throws InterruptedException {
        // (1) whoami: profesor y alumno.
        String professorId = whoami(professorCookie, "PROFESSOR");
        assertThat(professorId).isNotBlank();
        String whoamiStudent = whoami(studentCookie, "STUDENT");
        if (studentId == null) {
            studentId = whoamiStudent;
        } else {
            assertThat(studentId).isEqualTo(whoamiStudent);
        }

        // (2) editor: pool -> sección -> nodo de desafío.
        String challengeId = poolChallengeId();
        String suffix = Long.toString(System.currentTimeMillis());
        rest.cookie(professorCookie);
        E2ERest.Response section = rest.post("/api/roadmap/courses/" + courseId + "/sections",
                E2EJson.stringify(Map.of("name", "E2E Unidad " + suffix, "sort_order", 1)));
        assertThat(section.status()).as("alta de sección: %s", section.body()).isEqualTo(201);
        String sectionId = E2EJson.text(E2EJson.data(E2EJson.parse(section.body())), "id");
        assertThat(sectionId).isNotBlank();

        Map<String, Object> node = new LinkedHashMap<>();
        node.put("type", "PRACTICAL_CHALLENGE");
        node.put("name", "E2E Práctica " + suffix);
        node.put("sort_order", 1);
        node.put("challenge_id", challengeId);
        node.put("mandatory", true);
        node.put("difficulty", "MEDIUM");
        E2ERest.Response created = rest.post("/api/roadmap/sections/" + sectionId + "/nodes",
                E2EJson.stringify(node));
        assertThat(created.status()).as("alta de nodo: %s", created.body()).isEqualTo(201);
        JsonNode nodeData = E2EJson.data(E2EJson.parse(created.body()));
        String nodeId = E2EJson.text(nodeData, "id");
        assertThat(nodeId).isNotBlank();
        String nodeChallengeId = E2EJson.text(nodeData, "challenge_id");
        if (nodeChallengeId == null) {
            nodeChallengeId = challengeId;
        }

        long baseline = xpOf(studentId);

        // (3) y (4) eventos del bus: matrícula y cierre de intento aprobado.
        try (E2EKafka kafka = new E2EKafka(bootstrap)) {
            Map<String, Object> enrolled = new LinkedHashMap<>();
            enrolled.put("courseCohortId", courseId);
            enrolled.put("studentId", studentId);
            kafka.publish(coursesTopic, studentId,
                    E2EKafka.envelope("STUDENT_ENROLLED", coursesProducer, enrolled));

            kafka.publish(challengesTopic, studentId,
                    E2EKafka.envelope("CHALLENGE_COMPLETED", challengeProducer,
                            closurePayload(studentId, nodeId, nodeChallengeId)));
        }

        // (5) verificación: progreso, nivel y ranking.
        JsonNode progress = awaitCompletion(studentId, nodeId, baseline + xp);
        JsonNode nodeProgress = findNode(progress.path("nodes"), nodeId);
        assertThat(nodeProgress).as("el nodo creado aparece en el progreso").isNotNull();
        assertThat(E2EJson.text(nodeProgress, "status")).isEqualTo("completed");
        long totalXp = E2EJson.longOrDefault(progress, "xp_total", 0);
        assertThat(totalXp).isGreaterThanOrEqualTo(baseline + xp);

        rest.cookie(studentCookie);
        E2ERest.Response level = rest.get("/api/roadmap/courses/" + courseId + "/students/me/level");
        assertThat(level.status()).as("nivel: %s", level.body()).isEqualTo(200);
        JsonNode levelData = E2EJson.data(E2EJson.parse(level.body()));
        assertThat(E2EJson.longOrDefault(levelData, "total_xp", -1)).isEqualTo(totalXp);
        assertThat(levelData.path("level").asInt()).isGreaterThanOrEqualTo(1);

        rest.cookie(professorCookie);
        E2ERest.Response ranking = rest.get("/api/roadmap/courses/" + courseId + "/ranking");
        assertThat(ranking.status()).as("ranking: %s", ranking.body()).isEqualTo(200);
        JsonNode rankingData = E2EJson.data(E2EJson.parse(ranking.body()));
        assertThat(E2EJson.text(rankingData, "role")).isEqualTo("STAFF");
        JsonNode row = findRankingRow(rankingData.path("rows"), studentId);
        assertThat(row).as("el alumno aparece en el ranking").isNotNull();
        assertThat(E2EJson.longOrDefault(row, "xp_total", -1)).isEqualTo(totalXp);
    }

    /**
     * @param cookie sesión de persona
     * @param expectedRole rol esperado de la cuenta
     * @return el id del usuario autenticado
     */
    private String whoami(String cookie, String expectedRole) {
        rest.cookie(cookie);
        E2ERest.Response response = rest.get("/api/users/me");
        assertThat(response.status()).as("whoami %s: %s", expectedRole, response.body()).isEqualTo(200);
        JsonNode body = E2EJson.data(E2EJson.parse(response.body()));
        String id = E2EJson.text(body, "id");
        assertThat(id).isNotBlank();
        String role = E2EJson.text(body, "role");
        if (role != null) {
            assertThat(role).isEqualTo(expectedRole);
        }
        return id;
    }

    /**
     * @return un desafío del pool del profesor, o el fallback {@code E2E_CHALLENGE_ID}
     */
    private String poolChallengeId() {
        rest.cookie(professorCookie);
        String configured = E2EEnvironment.get("E2E_CHALLENGE_POOL_TYPE", "PRACTICAL");
        E2ERest.Response response = challengePool(configured);
        if (response.status() == 400) {
            response = challengePool("PRACTICAL".equals(configured) ? "PRACTICAL_CHALLENGE" : "PRACTICAL");
        }
        if (response.status() == 200) {
            JsonNode pool = E2EJson.data(E2EJson.parse(response.body()));
            if (pool.isArray() && pool.size() > 0) {
                String id = E2EJson.text(pool.path(0), "challenge_id");
                if (id != null) {
                    return id;
                }
            }
        }
        String fallback = E2EEnvironment.get("E2E_CHALLENGE_ID");
        assumeTrue(fallback != null, "Pool vacío o no disponible (HTTP " + response.status()
                + ") y sin E2E_CHALLENGE_ID para el nodo");
        return fallback;
    }

    private E2ERest.Response challengePool(String type) {
        return rest.get("/api/roadmap/courses/" + courseId + "/challenge-pool?type=" + type);
    }

    /**
     * @param id alumno
     * @return su XP acumulado; 0 si el progreso todavía no es legible
     */
    private long xpOf(String id) {
        rest.cookie(professorCookie);
        E2ERest.Response response = rest.get(progressPath(id));
        if (response.status() != 200) {
            return 0L;
        }
        return E2EJson.longOrDefault(E2EJson.data(E2EJson.parse(response.body())), "xp_total", 0L);
    }

    /**
     * Sondea el progreso hasta que el nodo esté completado y el XP alcance lo esperado.
     * @param id alumno
     * @param nodeId nodo recién creado
     * @param expectedXp XP mínimo esperado
     * @return el último progreso leído
     */
    private JsonNode awaitCompletion(String id, String nodeId, long expectedXp) throws InterruptedException {
        long deadline = System.nanoTime() + AWAIT.toNanos();
        JsonNode last = null;
        while (System.nanoTime() < deadline) {
            rest.cookie(professorCookie);
            E2ERest.Response response = rest.get(progressPath(id));
            if (response.status() == 200) {
                last = E2EJson.data(E2EJson.parse(response.body()));
                JsonNode node = findNode(last.path("nodes"), nodeId);
                boolean completed = node != null && "completed".equals(E2EJson.text(node, "status"));
                if (completed && E2EJson.longOrDefault(last, "xp_total", 0) >= expectedXp) {
                    return last;
                }
            }
            Thread.sleep(POLL_MS);
        }
        assertThat(last).as("El progreso no reflejó el evento de cierre dentro de %s", AWAIT).isNotNull();
        return last;
    }

    private String progressPath(String id) {
        return "/api/roadmap/courses/" + courseId + "/students/" + id + "/progress";
    }

    private static JsonNode findNode(JsonNode nodes, String nodeId) {
        for (int i = 0; i < nodes.size(); i++) {
            JsonNode candidate = nodes.path(i);
            if (nodeId.equals(E2EJson.text(candidate, "node_id"))) {
                return candidate;
            }
        }
        return null;
    }

    private static JsonNode findRankingRow(JsonNode rows, String id) {
        for (int i = 0; i < rows.size(); i++) {
            JsonNode candidate = rows.path(i);
            if (id.equals(E2EJson.text(candidate, "student_id"))) {
                return candidate;
            }
        }
        return null;
    }

    private Map<String, Object> closurePayload(String id, String nodeId, String challengeId) {
        Instant now = Instant.now();
        Map<String, Object> resources = new LinkedHashMap<>();
        resources.put("coins", 0.0);
        resources.put("xp", xp);
        resources.put("addLive", false);
        resources.put("subtractLive", false);
        resources.put("activeItem", List.of());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "APPROVED");
        result.put("score", 100);
        result.put("completedAt", now.toString());
        result.put("late", false);
        result.put("attemptNumber", 1);
        result.put("resolutionTime", 120.0);
        result.put("startedAt", now.minusSeconds(120).toString());
        result.put("submittedAt", now.toString());
        result.put("approvalThreshold", 60);
        result.put("maxAttempts", 3);
        result.put("lastAttempt", false);
        result.put("closureReason", null);
        result.put("closureDetail", null);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("resources", resources);
        payload.put("userId", id);
        payload.put("courseId", courseId);
        payload.put("nodeId", nodeId);
        payload.put("attemptId", UUID.randomUUID().toString());
        payload.put("challengeId", challengeId);
        payload.put("challengeVersion", 1);
        payload.put("challengeType", "NORMAL");
        payload.put("contentType", "PRACTICAL");
        payload.put("difficulty", "MEDIUM");
        payload.put("mandatory", true);
        payload.put("performedByUserId", id);
        payload.put("performedByRole", "STUDENT");
        payload.put("result", result);
        return payload;
    }
}
