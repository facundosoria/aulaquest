package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pasos BDD para el procesamiento de resultados del motor de desafíos (HU3-T03.5).
 * Ejecuta contra H2 y verifica la consistencia de datos exclusivamente mediante SQL
 * directo con JdbcTemplate (sin repositorios JPA en las aserciones).
 */
public class ChallengeResultBddSteps {

    /** Constraint UNIQUE sobre event_id definida en V10__name_xp_movement_event_id_unique.sql. */
    private static final String UNIQUE_EVENT_ID_CONSTRAINT = "uq_xp_movement_event_id";

    @Autowired
    private ProgressService progressService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    @Autowired
    private GraphService graphService;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private RoadmapEventListener listener;

    /** Confirmación manual: en pasos directos el error handler no corre. */
    private final Acknowledgment ack = () -> {
    };

    private UUID courseId;
    private UUID studentId;
    private UUID challengeId;
    private UUID nodeId;
    private UUID otherNodeId;
    private UUID successorNodeId;
    private UUID sectionId;
    private UUID eventId;
    private UUID newEventId;
    private Exception lastException;

    private long previousXpMovementCount;
    private long previousCompletedNodeCount;
    private long previousNodeUnlockCount;
    private long previousTotalXp;

    /**
     * Inicializa el estado aislado para cada escenario.
     */
    @Before
    public void setUp() {
        listener = new RoadmapEventListener(progressService, objectMapper, messageSource);
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        nodeId = null;
        otherNodeId = null;
        successorNodeId = null;
        sectionId = null;
        eventId = UUID.randomUUID();
        newEventId = null;
        lastException = null;
        previousXpMovementCount = 0;
        previousCompletedNodeCount = 0;
        previousNodeUnlockCount = 0;
        previousTotalXp = 0;
    }

    /**
     * Prepara el curso con un nodo de desafío y un sucesor condicionado por prerrequisito.
     */
    @Dado("un alumno inscripto en un curso con un nodo de desafío y un sucesor condicionado")
    public void enrolledStudentWithChallengeAndSuccessor() {
        setupGraph(true);
        enrollStudent(courseId, studentId);
    }

    /**
     * Prepara el curso con un nodo de desafío sin sucesor.
     */
    @Dado("un alumno inscripto en un curso con un nodo de desafío")
    public void enrolledStudentWithChallenge() {
        setupGraph(false);
        enrollStudent(courseId, studentId);
    }

    /**
     * Prepara el curso con el mismo desafío repetido en dos nodos de la misma sección.
     * Sirve para el caso CA4: el cierre con {@code nodeId} debe resolver el nodo emisor
     * y no caer en {@code node.challenge-ambiguous}.
     */
    @Dado("un alumno inscripto en un curso con el mismo desafío repetido en dos nodos")
    public void enrolledStudentWithSameChallengeInTwoNodes() {
        SectionResponse section = graphService.createSection(courseId, new SectionRequest("BDD Ambiguous", 1));
        sectionId = section.id();
        nodeId = graphService.createNode(sectionId,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Nodo Desafío A",1,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        otherNodeId = graphService.createNode(sectionId,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Nodo Desafío B",2,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        enrollStudent(courseId, studentId);
    }

    /**
     * Registra un resultado aprobado previo para el desafío y captura el estado de las tablas.
     */
    @Dado("un resultado previo aprobado ya registrado para ese desafío")
    public void previousApprovedResultRegistered() {
        UUID priorEventId = UUID.randomUUID();
        String json = completedJson(priorEventId, courseId, studentId, challengeId,
                250L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
        listener.onChallengeClosureEvent(json, ack);
        assertEquals(1L, countXpMovementsByEventId(priorEventId),
                "El resultado previo debe haberse registrado en xp_movement");

        previousXpMovementCount = countXpMovementsByStudent(studentId);
        previousCompletedNodeCount = countCompletedNodes(studentId, nodeId);
        previousNodeUnlockCount = countNodeUnlocks(studentId, successorNodeId);
        previousTotalXp = getStudentTotalXp(courseId, studentId);
    }

    /**
     * Registra un resultado inicial en base de datos para probar la constraint UNIQUE por JDBC.
     */
    @Dado("un evento de resultado ya registrado en la base de datos")
    public void resultEventAlreadyInDatabase() {
        setupGraph(false);
        enrollStudent(courseId, studentId);
        String json = completedJson(eventId, courseId, studentId, challengeId,
                100L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
        listener.onChallengeClosureEvent(json, ack);
        assertEquals(1L, countXpMovementsByEventId(eventId),
                "El evento inicial debe existir en xp_movement");
    }

    /**
     * Emite un resultado aprobado con el puntaje de XP indicado.
     * @param xp cantidad de XP otorgada
     */
    @Cuando("el motor emite un resultado aprobado con {long} XP")
    public void emitApprovedResult(long xp) {
        String json = completedJson(eventId, courseId, studentId, challengeId,
                xp, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
        try {
            listener.onChallengeClosureEvent(json, ack);
        } catch (Exception ex) {
            lastException = ex;
        }
    }

    /**
     * Emite un resultado desaprobado con el puntaje de XP indicado.
     * @param xp cantidad de XP otorgada
     */
    @Cuando("el motor emite un resultado desaprobado con {long} XP")
    public void emitDisapprovedResult(long xp) {
        String json = completedJson(eventId, courseId, studentId, challengeId,
                xp, true, "DISAPPROVE", "\"2026-09-24T12:00:00Z\"");
        try {
            listener.onChallengeClosureEvent(json, ack);
        } catch (Exception ex) {
            lastException = ex;
        }
    }

    /**
     * Emite el mismo evento aprobado N veces simulando replay / duplicación at-least-once.
     * @param repetitions cantidad de retransmisiones
     */
    @Cuando("el motor emite el mismo resultado aprobado {int} veces")
    public void emitSameApprovedResultMultipleTimes(int repetitions) {
        String json = completedJson(eventId, courseId, studentId, challengeId,
                250L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
        for (int i = 0; i < repetitions; i++) {
            try {
                listener.onChallengeClosureEvent(json, ack);
            } catch (Exception ex) {
                lastException = ex;
            }
        }
    }

    /**
     * Emite un resultado con un event_id nuevo sobre un nodo que ya fue superado previamente.
     */
    @Cuando("el motor emite un nuevo resultado para el nodo ya superado")
    public void emitNewResultForAlreadyPassedNode() {
        newEventId = UUID.randomUUID();
        String json = completedJson(newEventId, courseId, studentId, challengeId,
                250L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
        try {
            listener.onChallengeClosureEvent(json, ack);
        } catch (Exception ex) {
            lastException = ex;
        }
    }

    /**
     * Emite el cierre v3 (topic {@code challenges.events}) del primer nodo como aprobado,
     * incluyendo su {@code nodeId} en el payload (D-EVCIERRE-02).
     * @param xp cantidad de XP otorgada
     */
    @Cuando("el motor cierra el primer nodo como aprobado con {long} XP")
    public void emitClosureForFirstNode(long xp) {
        String json = challengeClosureJson(eventId, courseId, studentId, challengeId, nodeId, xp, "APPROVED");
        try {
            listener.onChallengeClosureEvent(json, ack);
        } catch (Exception ex) {
            lastException = ex;
        }
    }

    /**
     * Envía un evento con un defecto o inconsistencia específica al listener.
     * @param defect nombre del defecto a simular
     */
    @Cuando("el listener recibe un evento con el defecto {string}")
    public void receiveDefectiveEvent(String defect) {
        String json = buildDefectiveJson(defect);
        try {
            listener.onChallengeClosureEvent(json, ack);
        } catch (Exception ex) {
            lastException = ex;
        }
    }

    /**
     * Ejecuta una inserción JDBC directa con un event_id ya existente para verificar la constraint UNIQUE.
     */
    @Cuando("se intenta insertar directamente por JDBC otra fila en xp_movement con el mismo event_id")
    public void tryDirectJdbcInsertWithDuplicateEventId() {
        try {
            jdbcTemplate.update(
                    "INSERT INTO xp_movement (id, event_id, course_cohort_id, student_id, challenge_id, "
                    + "section_id, xp, recorded_at, organization_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(),
                    eventId,
                    courseId,
                    studentId,
                    challengeId,
                    sectionId,
                    100L,
                    OffsetDateTime.now(),
                    TestOrganization.ID);
        } catch (Exception ex) {
            lastException = ex;
        }
    }

    /**
     * Verifica mediante SQL directo que exista 1 fila en xp_movement para el event_id.
     */
    @Entonces("se registra 1 fila en xp_movement para el evento")
    public void oneRowInXpMovementForEvent() {
        assertEquals(1L, countXpMovementsByEventId(eventId),
                "Debe registrarse exactamente 1 fila en xp_movement para el event_id");
    }

    /**
     * Verifica que solo exista 1 fila en xp_movement para el event_id en casos de replay.
     */
    @Entonces("se registra 1 sola fila en xp_movement para el evento")
    public void exactlyOneRowInXpMovementForEvent() {
        assertEquals(1L, countXpMovementsByEventId(eventId),
                "El replay no debe duplicar la fila en xp_movement");
    }

    /**
     * Verifica el total_xp del alumno en student_course por SQL directo.
     * @param expectedXp total de XP esperado
     */
    @Entonces("el total_xp del alumno es {long}")
    public void studentTotalXpIs(long expectedXp) {
        assertEquals(expectedXp, getStudentTotalXp(courseId, studentId),
                "El total_xp en student_course no coincide");
    }

    /**
     * Verifica por SQL directo que exista 1 registro en completed_node.
     * @param expectedCount cantidad esperada
     */
    @Entonces("existe {int} registro en completed_node para el alumno y nodo")
    public void completedNodeExists(int expectedCount) {
        assertEquals((long) expectedCount, countCompletedNodes(studentId, nodeId),
                "El conteo de completed_node debe ser " + expectedCount);
    }

    /**
     * Verifica por SQL directo que exista exactamente 1 registro en completed_node.
     */
    @Entonces("se registra 1 sola fila en completed_node para el alumno y nodo")
    public void exactlyOneCompletedNode() {
        assertEquals(1L, countCompletedNodes(studentId, nodeId),
                "Debe existir exactamente 1 fila en completed_node");
    }

    /**
     * Verifica por SQL directo el registro de node_unlock con su origen y unlocked_by_event_id.
     * @param expectedOrigin origen esperado (ej. PROGRESS)
     */
    @Entonces("el nodo sucesor tiene un registro en node_unlock con origen {string} y evento causante")
    public void successorHasNodeUnlock(String expectedOrigin) {
        assertEquals(1L, countNodeUnlocks(studentId, successorNodeId),
                "Debe existir exactamente 1 registro en node_unlock para el sucesor");
        String origin = jdbcTemplate.queryForObject(
                "SELECT origin FROM node_unlock WHERE student_id = ? AND node_id = ?",
                String.class,
                studentId, successorNodeId);
        assertEquals(expectedOrigin, origin, "El origen del desbloqueo debe ser " + expectedOrigin);
        UUID causeEventId = jdbcTemplate.queryForObject(
                "SELECT unlocked_by_event_id FROM node_unlock WHERE student_id = ? AND node_id = ?",
                UUID.class,
                studentId, successorNodeId);
        assertEquals(eventId, causeEventId,
                "El unlocked_by_event_id debe ser el event_id del resultado procesado");
    }

    /**
     * Verifica por SQL directo que no exista registro en completed_node.
     */
    @Entonces("no existe registro en completed_node para el alumno y nodo")
    public void noCompletedNode() {
        assertEquals(0L, countCompletedNodes(studentId, nodeId),
                "No debe existir registro en completed_node");
    }

    /**
     * CA4: el cierre con {@code nodeId} completa el nodo emisor y deja intacto el otro
     * nodo que comparte el mismo desafío.
     */
    @Entonces("se completa el nodo del evento y el otro nodo queda sin completar")
    public void onlyTheEventNodeIsCompleted() {
        assertNull(lastException, () -> "No debía lanzarse excepción pero se produjo: " + lastException);
        assertEquals(1L, countCompletedNodes(studentId, nodeId),
                "El nodo emisor del evento debe quedar completado");
        assertEquals(0L, countCompletedNodes(studentId, otherNodeId),
                "El otro nodo con el mismo desafío no debe completarse");
    }

    /**
     * Verifica por SQL directo que no exista registro en node_unlock para el sucesor.
     */
    @Entonces("no existe registro en node_unlock para el sucesor")
    public void noNodeUnlockForSuccessor() {
        assertEquals(0L, countNodeUnlocks(studentId, successorNodeId),
                "No debe existir registro en node_unlock");
    }

    /**
     * Verifica que el procesamiento no haya arrojado ninguna excepción no controlada.
     */
    @Entonces("no se produce ninguna excepción")
    public void noExceptionThrown() {
        assertNull(lastException,
                () -> "No debía lanzarse excepción pero se produjo: " + lastException);
    }

    /**
     * Verifica por SQL directo que no haya filas duplicadas en node_unlock.
     */
    @Entonces("no hay filas duplicadas en node_unlock para el sucesor")
    public void noDuplicateNodeUnlocks() {
        assertEquals(1L, countNodeUnlocks(studentId, successorNodeId),
                "Debe haber exactamente 1 fila en node_unlock sin duplicaciones");
    }

    /**
     * Verifica que total_xp coincida con la sumatoria directa del ledger de xp_movement.
     */
    @Entonces("el total_xp del alumno es igual a la suma del ledger de xp_movement")
    public void totalXpEqualsLedgerSum() {
        long totalXp = getStudentTotalXp(courseId, studentId);
        long ledgerSum = getXpMovementLedgerSum(courseId, studentId);
        assertEquals(ledgerSum, totalXp,
                "El total_xp del estudiante debe ser idéntico a la suma de xp_movement");
    }

    /**
     * Verifica que la repetición quede en el ledger con XP 0 y sin otros cambios (#270).
     */
    @Entonces("se registra el movimiento con XP 0 y el resto de las tablas no cambia")
    public void repeatStoredWithZeroXp() {
        assertEquals(1L, countXpMovementsByEventId(newEventId),
                "La repetición debe quedar registrada con su event_id");
        assertEquals(0L, jdbcTemplate.queryForObject(
                "SELECT xp FROM xp_movement WHERE event_id = ?", Long.class, newEventId),
                "La repetición de un nodo aprobado no da XP");
        assertEquals(previousXpMovementCount + 1, countXpMovementsByStudent(studentId),
                "Solo se suma el movimiento de la repetición");
        assertEquals(previousCompletedNodeCount, countCompletedNodes(studentId, nodeId),
                "El conteo de completed_node no debe cambiar");
        assertEquals(previousNodeUnlockCount, countNodeUnlocks(studentId, successorNodeId),
                "El conteo de node_unlock no debe cambiar");
        assertEquals(previousTotalXp, getStudentTotalXp(courseId, studentId),
                "El total_xp del alumno no debe cambiar");
    }

    /**
     * Verifica que el comportamiento coincida con lo esperado (sin excepción o no reintentable).
     * @param behavior comportamiento esperado ("sin excepcion" o "excepcion no reintentable")
     */
    @Entonces("el procesamiento resulta en el comportamiento esperado {string}")
    public void processingResultMatches(String behavior) {
        if ("sin excepcion".equalsIgnoreCase(behavior)) {
            assertNull(lastException,
                    () -> "Se esperaba ejecución sin excepción pero se produjo: " + lastException);
        } else if ("excepcion no reintentable".equalsIgnoreCase(behavior)) {
            assertNotNull(lastException, "Se esperaba una excepción");
            assertTrue(lastException instanceof NonRetryableEventException,
                    () -> "Se esperaba NonRetryableEventException pero fue: " + lastException);
        } else {
            fail("Comportamiento esperado no reconocido: " + behavior);
        }
    }

    /**
     * Verifica por SQL directo que no se hayan insertado nuevas filas en ninguna de las tablas.
     */
    @Entonces("no se registran filas nuevas en xp_movement, completed_node ni node_unlock")
    public void noNewRowsRegistered() {
        assertEquals(0L, countXpMovementsByEventId(eventId),
                "No debe haberse insertado movimiento para el event_id");
        assertEquals(0L, countXpMovementsByStudent(studentId),
                "No debe haber movimientos para el estudiante");
        if (nodeId != null) {
            assertEquals(0L, countCompletedNodes(studentId, nodeId),
                    "No debe haber registros en completed_node");
        }
        if (successorNodeId != null) {
            assertEquals(0L, countNodeUnlocks(studentId, successorNodeId),
                    "No debe haber registros en node_unlock");
        }
        assertEquals(0L, getStudentTotalXp(courseId, studentId),
                "El total_xp del alumno debe mantenerse en 0");
    }

    /**
     * Verifica que la inserción directa falle específicamente por violación de la constraint
     * uq_xp_movement_event_id definida en la migración V10.
     */
    @Entonces("la inserción falla con una violación de integridad de datos")
    public void insertFailsWithDataIntegrityViolation() {
        assertNotNull(lastException, "La inserción debía fallar con excepción");
        assertTrue(lastException instanceof DataIntegrityViolationException,
                () -> "Se esperaba DataIntegrityViolationException pero fue: " + lastException);

        DataIntegrityViolationException dive = (DataIntegrityViolationException) lastException;
        Throwable specificCause = dive.getMostSpecificCause();
        assertNotNull(specificCause, "La excepción debe tener una causa específica");
        String message = specificCause.getMessage();
        assertNotNull(message, "El mensaje de la causa específica no debe ser nulo");
        assertTrue(message.toUpperCase(Locale.ROOT).contains(UNIQUE_EVENT_ID_CONSTRAINT.toUpperCase(Locale.ROOT)),
                () -> "El mensaje de la causa específica debe mencionar la constraint "
                        + UNIQUE_EVENT_ID_CONSTRAINT + " pero fue: " + message);
    }

    /**
     * Verifica que el conteo en xp_movement para el event_id siga siendo el esperado.
     * @param expectedCount cantidad esperada de filas (ej. 1)
     */
    @Entonces("la cantidad de filas en xp_movement para ese event_id sigue siendo {int}")
    public void rowCountInXpMovementRemains(int expectedCount) {
        assertEquals((long) expectedCount, countXpMovementsByEventId(eventId),
                "La cantidad de filas en xp_movement debe mantenerse en " + expectedCount);
    }

    private void setupGraph(boolean withSuccessor) {
        SectionResponse section = graphService.createSection(courseId, new SectionRequest("BDD Section", 1));
        sectionId = section.id();
        nodeId = graphService.createNode(sectionId,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Nodo Desafío",1,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        if (withSuccessor) {
            successorNodeId = graphService.createNode(sectionId,
                    new NodeRequest(NodeType.THEORETICAL_CHALLENGE,"Nodo Sucesor",2,UUID.randomUUID(),false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
            NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
            edge.setNodeId(successorNodeId);
            edge.setPrerequisiteNodeId(nodeId);
            prerequisites.save(edge);
        }
    }

    private void enrollStudent(UUID course, UUID student) {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(course);
        entity.setStudentId(student);
        entity.setActive(true);
        entity.setLives(3);
        entity.setTotalXp(0L);
        studentCourses.save(entity);
    }

    private long countXpMovementsByEventId(UUID event) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM xp_movement WHERE event_id = ?",
                Long.class,
                event);
        return count != null ? count : 0L;
    }

    private long countXpMovementsByStudent(UUID student) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM xp_movement WHERE student_id = ?",
                Long.class,
                student);
        return count != null ? count : 0L;
    }

    private long countCompletedNodes(UUID student, UUID node) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM completed_node WHERE student_id = ? AND node_id = ?",
                Long.class,
                student, node);
        return count != null ? count : 0L;
    }

    private long countNodeUnlocks(UUID student, UUID node) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM node_unlock WHERE student_id = ? AND node_id = ?",
                Long.class,
                student, node);
        return count != null ? count : 0L;
    }

    private long getStudentTotalXp(UUID course, UUID student) {
        List<Long> results = jdbcTemplate.query(
                "SELECT total_xp FROM student_course WHERE course_cohort_id = ? AND student_id = ?",
                (rs, rowNum) -> rs.getLong("total_xp"),
                course, student);
        return results.isEmpty() ? 0L : results.getFirst();
    }

    private long getXpMovementLedgerSum(UUID course, UUID student) {
        Long sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(xp), 0) FROM xp_movement WHERE course_cohort_id = ? AND student_id = ?",
                Long.class,
                course, student);
        return sum != null ? sum : 0L;
    }

    private String buildDefectiveJson(String defect) {
        String valid = completedJson(eventId, courseId, studentId, challengeId,
                250L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
        return switch (defect) {
            case "json ilegible" -> "esto no es JSON";
            case "envelope incompleto" -> valid.replace("\"event_id\"", "\"removed_event_id\"");
            case "event_type desconocido" -> valid.replace("CHALLENGE_COMPLETED", "SOMETHING_ELSE");
            case "falta status" -> valid.replace("\"status\"", "\"removed_status\"");
            case "falta xp" -> valid.replace("\"xp\"", "\"removed_xp\"");
            case "xp string" -> valid.replace("\"xp\": 250", "\"xp\": \"250\"");
            case "xp float" -> valid.replace("\"xp\": 250", "\"xp\": 2.5");
            case "id_user tipo erroneo" -> valid.replace(studentId.toString(), "abc");
            case "timestamp epoch" -> valid.replace("\"timestamp\": \"2026-09-24T12:00:00Z\"",
                    "\"timestamp\": 1758715200");
            case "timestamp sin offset" -> valid.replace("2026-09-24T12:00:00Z", "2026-09-24T12:00:00");
            case "alumno no inscripto" -> completedJson(eventId, courseId, UUID.randomUUID(), challengeId,
                    250L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
            case "challenge sin nodo" -> completedJson(eventId, courseId, studentId, UUID.randomUUID(),
                    250L, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
            default -> throw new IllegalArgumentException("Defecto no soportado: " + defect);
        };
    }

    /**
     * Construye el JSON del evento de cierre v3 ({@code challenges.events}) con
     * {@code nodeId} en el payload, según {@code docs/contracts/motor-desafios-evento-cierre.md}.
     * @param event eventId del envelope
     * @param course curso / cohorte
     * @param student estudiante
     * @param challenge desafío del motor
     * @param node nodo de Roadmap resuelto por el evento
     * @param xp XP otorgada por el intento
     * @param status estado del resultado ({@code APPROVED}/{@code DISAPPROVE})
     * @return el JSON del evento
     */
    private String challengeClosureJson(UUID event, UUID course, UUID student, UUID challenge,
                                        UUID node, long xp, String status) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "CHALLENGE_COMPLETED",
                  "event_version": 1,
                  "timestamp": "2026-09-24T12:00:00Z",
                  "producer": "tema-03-challenges-service",
                  "payload": {
                    "resources": {
                      "coins": 0.00,
                      "xp": %d,
                      "add_live": false,
                      "subtract_live": false,
                      "active_item": []
                    },
                    "id_user": "%s",
                    "id_course": "%s",
                    "id_node": "%s",
                    "id_attempt": "%s",
                    "challenge_id": "%s",
                    "challenge_version": 1,
                    "challenge_type": "NORMAL",
                    "content_type": "PRACTICAL",
                    "difficulty": "MEDIUM",
                    "mandatory": true,
                    "performed_by_user_id": "%s",
                    "performed_by_role": "STUDENT",
                    "result": {
                      "status": "%s",
                      "score": 90,
                      "completed_at": "2026-09-24T12:00:00Z",
                      "late": false,
                      "attempt_number": 1,
                      "resolution_time": 10.0,
                      "started_at": "2026-09-24T11:59:00Z",
                      "submitted_at": "2026-09-24T12:00:00Z",
                      "approval_threshold": 60,
                      "max_attempts": 3,
                      "last_attempt": false,
                      "closure_reason": null,
                      "closure_detail": null
                    }
                  }
                }
                """.formatted(event, xp, student, course, node, UUID.randomUUID(), challenge, student, status);
    }

    private String completedJson(UUID event, UUID course, UUID student, UUID challenge,
                                 long xp, boolean subtractLive, String status, String completedAtRaw) {
        return """
                {
                  "event_id": "%s", "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                  "timestamp": "2026-09-24T12:00:00Z", "producer": "tema-03-challenges-service",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "challenge_id": "%s",
                    "resources": {"xp": %d, "subtract_live": %s},
                    "result": {"status": "%s", "score": 85, "attempt_number": 1, "completed_at": %s}
                  }
                }
                """.formatted(event, UUID.randomUUID(), student, course, challenge, xp, subtractLive, status, completedAtRaw);
    }
}
