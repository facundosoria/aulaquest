package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios del ejemplo de los profes (HT-20, T-20.3): reglas de
 * unidad (secciones 1 a 5) y regla de nodo {@code A y (B o C)}. El profesor
 * arma todo por la API; «completar una unidad» es superar sus nodos
 * obligatorios, y cada resultado se verifica en el gate que consulta el Motor
 * y en el avance que ve el alumno, que tienen que coincidir.
 */
public class GateReglasCombinadasBddSteps {

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas con su XP. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Nodos superados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Catálogo del Motor: publica los desafíos del profesor. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Accounting guionado, con vidas de sobra salvo que el escenario diga otra cosa. */
    @Autowired
    private InventoryHttpScenario inventory;

    /** Llamadas HTTP del escenario. */
    private GateReglasBddHttp http;

    /** Profesor dueño de la cohorte y de los desafíos. */
    private UUID professorId;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Unidades del escenario por número. */
    private final Map<Integer, UUID> sections = new HashMap<>();

    /** Desafío obligatorio de cada unidad, por número. */
    private final Map<Integer, UUID> challenges = new HashMap<>();

    /** Nodos con nombre del escenario de nodos (A, B, C, X). */
    private final Map<String, UUID> namedNodes = new HashMap<>();

    /** Nodos que el alumno ya superó. */
    private final Set<UUID> passed = new HashSet<>();

    /** Prepara datos y dobles independientes por escenario. */
    @Before
    public void setUp() {
        professorId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        http = new GateReglasBddHttp(MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(),
                courseId, professorId);
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        motorCatalog.setOwner(professorId);
        inventory.reset();
        sections.clear();
        challenges.clear();
        namedNodes.clear();
        passed.clear();
    }

    /**
     * Crea las unidades 1 a N, cada una con un desafío obligatorio.
     * @param last número de la última unidad
     * @throws Exception si falla el alta
     */
    @Dado("un roadmap de los profes con las secciones 1 a {int}, cada una con un desafío obligatorio")
    public void roadmapWithSections(int last) throws Exception {
        for (int number = 1; number <= last; number++) {
            sectionOf(number);
        }
    }

    /**
     * Matricula al alumno activo; va después de las reglas, que congelan lo ya alcanzado.
     */
    @Dado("un alumno inscripto en el roadmap de los profes")
    public void enrolledStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /**
     * Una unidad depende de otra.
     * @param section unidad que exige
     * @param required unidad requerida
     * @throws Exception si falla el PATCH
     */
    @Dado("la sección {int} exige la sección {int}")
    public void sectionRequiresOne(int section, int required) throws Exception {
        saveSectionRules(section, "AND", required);
    }

    /**
     * Una unidad exige dos (AND).
     * @param section unidad que exige
     * @param first primera unidad requerida
     * @param second segunda unidad requerida
     * @throws Exception si falla el PATCH
     */
    @Dado("la sección {int} exige las secciones {int} y {int}")
    public void sectionRequiresBoth(int section, int first, int second) throws Exception {
        saveSectionRules(section, "AND", first, second);
    }

    /**
     * Una unidad exige una de dos (OR).
     * @param section unidad que exige
     * @param first una unidad requerida
     * @param second la otra unidad requerida
     * @throws Exception si falla el PATCH
     */
    @Dado("la sección {int} exige la sección {int} o la sección {int}")
    public void sectionRequiresEither(int section, int first, int second) throws Exception {
        saveSectionRules(section, "OR", first, second);
    }

    /**
     * «Todo lo anterior»: AND con todas las unidades previas.
     * @param section unidad que exige
     * @throws Exception si falla el PATCH
     */
    @Dado("la sección {int} exige todas las anteriores")
    public void sectionRequiresAllPrevious(int section) throws Exception {
        int[] previous = new int[section - 1];
        for (int index = 0; index < previous.length; index++) {
            previous[index] = index + 1;
        }
        saveSectionRules(section, "AND", previous);
    }

    /**
     * Una unidad con requisito de otra unidad y de XP mínimo, en un grupo AND.
     * @param section unidad que exige
     * @param required unidad requerida
     * @param minXp XP mínimo del alumno
     * @throws Exception si falla el PATCH
     */
    @Dado("la sección {int} exige la sección {int} y {long} XP como mínimo")
    public void sectionRequiresOneAndXp(int section, int required, long minXp) throws Exception {
        String leaf = "{\"element_id\":\"" + sectionOf(required) + "\"}";
        String body = "{\"rule\":{\"op\":\"AND\",\"min_xp\":" + minXp + ",\"operands\":[" + leaf + "]}}";
        http.patchSectionRules(sectionOf(section), body).andExpect(status().isOk());
    }

    /**
     * Da de baja una unidad.
     * @param section número de la unidad
     * @throws Exception si falla la baja
     */
    @Dado("la sección {int} se da de baja")
    public void sectionIsDeleted(int section) throws Exception {
        http.deleteSection(sectionOf(section));
        sections.remove(section);
        challenges.remove(section);
    }

    /**
     * Un alumno supera la unidad.
     * @param section número de la unidad
     */
    @Cuando("el alumno completa la sección {int}")
    public void studentCompletesSection(int section) {
        pass(challengeOf(section));
    }

    /**
     * Un alumno supera dos unidades.
     * @param first una unidad
     * @param second la otra unidad
     */
    @Cuando("el alumno completa las secciones {int} y {int}")
    public void studentCompletesTwoSections(int first, int second) {
        pass(challengeOf(first));
        pass(challengeOf(second));
    }

    /**
     * Un alumno supera tres unidades.
     * @param first una unidad
     * @param second otra unidad
     * @param third la tercera unidad
     */
    @Cuando("el alumno completa las secciones {int}, {int} y {int}")
    public void studentCompletesThreeSections(int first, int second, int third) {
        studentCompletesTwoSections(first, second);
        pass(challengeOf(third));
    }

    /**
     * El alumno llega a cierto XP acumulado en el curso.
     * @param xp XP total del alumno
     */
    @Cuando("el alumno llega a {long} XP")
    public void studentReachesXp(long xp) {
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow();
        state.setTotalXp(xp);
        studentCourses.save(state);
    }

    /**
     * Gate y avance coinciden en que la unidad está abierta.
     * @param section número de la unidad
     * @throws Exception si falla una consulta
     */
    @Entonces("la sección {int} queda habilitada")
    public void sectionIsEnabled(int section) throws Exception {
        assertDecision(challengeOf(section), null);
    }

    /**
     * Gate y avance coinciden en el motivo del bloqueo de la unidad.
     * @param section número de la unidad
     * @param reason motivo publicado
     * @throws Exception si falla una consulta
     */
    @Entonces("la sección {int} sigue bloqueada por {string}")
    public void sectionIsBlocked(int section, String reason) throws Exception {
        assertDecision(challengeOf(section), reason);
    }

    /**
     * La unidad bloqueada, sin importar el motivo exacto, lo está en el gate y en el avance.
     * @param section número de la unidad
     * @throws Exception si falla una consulta
     */
    @Entonces("la sección {int} sigue bloqueada")
    public void sectionIsStillBlocked(int section) throws Exception {
        UUID node = challengeOf(section);
        Map<String, Object> gate = http.gate(studentId, node);
        Map<String, Object> progress = http.progressOf(studentId, node);
        assertEquals(false, gate.get("eligible"));
        assertEquals("locked", progress.get("status"));
        assertEquals(gate.get("reason"), progress.get("block_reason"));
    }

    /**
     * Recorre todos los desafíos pendientes: el gate y el avance dicen lo mismo.
     * @throws Exception si falla una consulta
     */
    @Entonces("el gate y el avance coinciden en todas las secciones")
    public void gateAndProgressAgreeEverywhere() throws Exception {
        assertAgreementOn(new ArrayList<>(challenges.values()));
    }

    /**
     * Crea una unidad con los nodos A, B, C y X donde X exige {@code A y (B o C)}.
     * @throws Exception si falla el alta o el PATCH
     */
    @Dado("una unidad con los nodos A, B, C y X, donde X exige A y \\(B o C\\)")
    public void unitWithNestedRule() throws Exception {
        createNamedNodes("A", "B", "C", "X");
        String rule = "{\"op\":\"AND\",\"operands\":[" + leaf("A") + ",{\"op\":\"OR\",\"operands\":["
                + leaf("B") + "," + leaf("C") + "]}]}";
        http.patchNodeRules(namedNodes.get("X"), "{\"rule\":" + rule + "}").andExpect(status().isOk());
    }

    /**
     * El alumno supera los nodos nombrados por letra; {@code "ninguno"} no supera nada.
     * @param names letras mayúsculas de los nodos, por ejemplo {@code "A y B"}
     */
    @Cuando("el alumno supera los nodos {string}")
    public void studentPassesNodes(String names) {
        for (char letter : names.toCharArray()) {
            if (Character.isUpperCase(letter)) {
                pass(namedNodes.get(String.valueOf(letter)));
            }
        }
    }

    /**
     * Gate y avance responden lo mismo sobre X: habilitado o con un motivo.
     * @param expected {@code habilitado} o el motivo de bloqueo
     * @throws Exception si falla una consulta
     */
    @Entonces("el gate del Motor y el avance del alumno informan {string} para X")
    public void gateAndProgressReport(String expected) throws Exception {
        assertDecision(namedNodes.get("X"), "habilitado".equals(expected) ? null : expected);
    }

    /**
     * El avance dice qué le falta a X con la regla escrita en letras, o que no le falta nada.
     * @param expected lo que falta, por ejemplo {@code "B o C"}, o {@code nada}
     * @throws Exception si falla una consulta
     */
    @Entonces("el avance del alumno dice que para X le falta {string}")
    @SuppressWarnings("unchecked")
    public void progressTellsWhatXMisses(String expected) throws Exception {
        Map<String, Object> progress = http.progressOf(studentId, namedNodes.get("X"));
        Map<String, Object> missing = (Map<String, Object>) progress.get("missing");
        assertEquals(expected, missing == null ? "nada" : describe(missing, false));
        assertFalse(progress.containsKey("unit_missing"));
    }

    /** Escribe el faltante con las letras de los nodos: elementos, XP y grupos unidos por su operador. */
    @SuppressWarnings("unchecked")
    private String describe(Map<String, Object> gap, boolean wrap) {
        List<Object> elements = (List<Object>) gap.get("missing_elements");
        List<Map<String, Object>> groups = (List<Map<String, Object>>) gap.get("missing_groups");
        long xp = ((Number) gap.get("missing_xp")).longValue();
        int count = elements.size() + groups.size() + (xp > 0 ? 1 : 0);
        List<String> parts = new ArrayList<>();
        elements.forEach(id -> parts.add(letterOf(id.toString())));
        groups.forEach(group -> parts.add(describe(group, count > 1)));
        if (xp > 0) {
            parts.add(xp + " XP");
        }
        String joined = String.join("AND".equals(gap.get("op")) ? " y " : " o ", parts);
        return wrap && count > 1 ? "(" + joined + ")" : joined;
    }

    private String letterOf(String nodeId) {
        return namedNodes.entrySet().stream()
                .filter(entry -> entry.getValue().toString().equals(nodeId))
                .map(Map.Entry::getKey).findFirst().orElseThrow();
    }

    private void saveSectionRules(int section, String mode, int... required) throws Exception {
        List<String> ids = new ArrayList<>();
        for (int number : required) {
            ids.add("\"" + sectionOf(number) + "\"");
        }
        String body = "{\"mode\":\"" + mode + "\",\"prerequisite_section_ids\":[" + String.join(",", ids) + "]}";
        ResultActions response = http.patchSectionRules(sectionOf(section), body);
        response.andExpect(status().isOk());
    }

    private UUID sectionOf(int number) throws Exception {
        UUID existing = sections.get(number);
        if (existing != null) {
            return existing;
        }
        UUID section = http.createSection("Sección " + number, number);
        sections.put(number, section);
        challenges.put(number, newChallenge(section, 1));
        return section;
    }

    private UUID challengeOf(int number) {
        return challenges.get(number);
    }

    private void createNamedNodes(String... names) throws Exception {
        UUID section = http.createSection("Unidad de nodos", 1);
        int order = 1;
        for (String name : names) {
            namedNodes.put(name, newChallenge(section, order++));
        }
    }

    private UUID newChallenge(UUID section, int order) throws Exception {
        UUID challengeId = UUID.randomUUID();
        motorCatalog.publish(challengeId, NodeType.PRACTICAL_CHALLENGE, professorId);
        return http.createChallenge(section, order, challengeId);
    }

    private String leaf(String name) {
        return "{\"element_id\":\"" + namedNodes.get(name) + "\"}";
    }

    private void pass(UUID nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(nodeId).build());
        passed.add(nodeId);
    }

    /** Un nodo pendiente: gate y avance dan la misma decisión y el mismo motivo. */
    private void assertDecision(UUID nodeId, String reason) throws Exception {
        Map<String, Object> gate = http.gate(studentId, nodeId);
        Map<String, Object> progress = http.progressOf(studentId, nodeId);
        if (reason == null) {
            assertEquals(true, gate.get("eligible"));
            assertNull(gate.get("reason"));
            assertEquals("enabled", progress.get("status"));
            assertNull(progress.get("block_reason"));
        } else {
            assertEquals(false, gate.get("eligible"));
            assertEquals(reason, gate.get("reason"));
            assertEquals("locked", progress.get("status"));
            assertEquals(reason, progress.get("block_reason"));
        }
    }

    private void assertAgreementOn(List<UUID> nodes) throws Exception {
        for (UUID node : nodes) {
            if (passed.contains(node)) {
                continue;
            }
            Map<String, Object> gate = http.gate(studentId, node);
            Map<String, Object> progress = http.progressOf(studentId, node);
            assertEquals(gate.get("eligible"), "enabled".equals(progress.get("status")), "nodo " + node);
            assertEquals(gate.get("reason"), progress.get("block_reason"), "nodo " + node);
        }
    }
}
