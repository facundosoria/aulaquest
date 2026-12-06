package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RankingService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.XpScope;
import com.utn.tpi.roadmap.services.XpScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-17.3 (HT-17, DEC-017 P2): un curso con dos roadmaps. En modo COURSE el XP
 * de los dos va a un solo total ({@code total_xp}); en modo ROADMAP cada uno
 * tiene el suyo (suma del ledger), con su nivel y su ranking, y no suma al
 * curso. Hasta T-19.4 el resultado del Motor se ubica en el roadmap principal:
 * para registrar XP en cada roadmap por el camino real, el test lo hace
 * principal antes de cada resultado. Base real compartida: cada caso usa su curso.
 */
@SpringBootTest
class ProgressScopeTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private RankingService rankingService;

    @Autowired
    private XpScopeService xpScopes;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private XpMovementRepository movements;

    /** Dueño de la cohorte: solo {@link #professor} en {@link #course}. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Curva PAR-09 de Backoffice: nivel 2 desde 250 XP, nivel 3 desde 600. */
    @MockitoBean
    private ParCatalogClient pars;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID stranger = UUID.randomUUID();

    private final UUID ana = UUID.randomUUID();

    private final UUID beto = UUID.randomUUID();

    private final UUID outsider = UUID.randomUUID();

    /** R1 "Programación": el principal. */
    private UUID r1;

    /** R2 "Repaso": el segundo roadmap del curso. */
    private UUID r2;

    private UUID r1Section;

    private UUID r2Section;

    /** Curso con R1 y R2, cada uno con una unidad; Ana y Beto inscriptos. */
    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(professor, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        when(pars.levelCurve()).thenReturn(List.of(new ParLevel(1, 0), new ParLevel(2, 250), new ParLevel(3, 600)));

        r1Section = graphService.createSection(course, new SectionRequest("Programación", 1)).id();
        r1 = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
        RoadmapEntity second = new RoadmapEntity();
        second.setCourseCohortId(course);
        second.setName("Repaso");
        r2 = roadmaps.saveAndFlush(second).getId();
        r2Section = graphService.createSection(RoadmapRef.of(second), new SectionRequest("Repaso", 1)).id();
        enroll(ana);
        enroll(beto);
    }

    /** COURSE: Ana gana 300 en R1 y 100 en R2; el curso suma 400 y cada movimiento sabe su roadmap. */
    @Test
    void inCourseModeBothRoadmapsAddToASingleTotal() {
        pass(r1, r1Section, ana, 300);
        pass(r2, r2Section, ana, 100);

        assertEquals(400, totalXp(ana));
        assertEquals(Map.of(r1, 300L, r2, 100L), ledgerByRoadmap(ana));
        assertEquals(400, xpScopes.xpOf(scopeOf(r2), enrollment(ana)));
        assertEquals(400, xpScopes.xpOf(scopeOf(r1), enrollment(ana)));
    }

    /** COURSE: el nivel y el ranking de cualquiera de los dos roadmaps son los del curso. */
    @Test
    void inCourseModeLevelAndRankingByRoadmapMatchTheCourse() throws Exception {
        pass(r1, r1Section, ana, 300);
        pass(r2, r2Section, beto, 100);
        RequestPostProcessor asAna = actingAs(Roles.STUDENT, ana);
        RequestPostProcessor asProfessor = actingAs(Roles.COURSE_PROFESSOR, professor);

        for (UUID roadmap : List.of(r1, r2)) {
            assertEquals(ok(API + "/courses/" + course + "/students/me/level", asAna),
                    ok(API + "/roadmaps/" + roadmap + "/students/me/level", asAna));
            assertEquals(ok(API + "/courses/" + course + "/students/" + beto + "/level", asProfessor),
                    ok(API + "/roadmaps/" + roadmap + "/students/" + beto + "/level", asProfessor));
            assertEquals(ok(API + "/courses/" + course + "/ranking", asAna),
                    ok(API + "/roadmaps/" + roadmap + "/ranking", asAna));
            assertEquals(ok(API + "/courses/" + course + "/ranking", asProfessor),
                    ok(API + "/roadmaps/" + roadmap + "/ranking", asProfessor));
        }
    }

    /** ROADMAP: R2 tiene su propio XP y no suma al curso; R1 (COURSE) sigue siendo el curso. */
    @Test
    void inRoadmapModeEachRoadmapKeepsItsOwnXp() throws Exception {
        setScope(r2, ProgressScope.ROADMAP);
        pass(r1, r1Section, ana, 300);
        pass(r2, r2Section, ana, 100);
        pass(r2, r2Section, beto, 700);

        assertEquals(300, totalXp(ana));
        assertEquals(0, totalXp(beto));
        assertEquals(Map.of(r1, 300L, r2, 100L), ledgerByRoadmap(ana));

        RequestPostProcessor asAna = actingAs(Roles.STUDENT, ana);
        read(API + "/courses/" + course + "/students/me/level", asAna)
                .andExpect(jsonPath("$.data.total_xp").value(300))
                .andExpect(jsonPath("$.data.level").value(2));
        read(API + "/roadmaps/" + r2 + "/students/me/level", asAna)
                .andExpect(jsonPath("$.data.total_xp").value(100))
                .andExpect(jsonPath("$.data.level").value(1));
        read(API + "/roadmaps/" + r2 + "/students/" + beto + "/level", actingAs(Roles.ADMIN, stranger))
                .andExpect(jsonPath("$.data.total_xp").value(700))
                .andExpect(jsonPath("$.data.level").value(3));
        assertEquals(ok(API + "/courses/" + course + "/students/me/level", asAna),
                ok(API + "/roadmaps/" + r1 + "/students/me/level", asAna));
    }

    /** ROADMAP: el ranking de R2 ordena por su XP; el del curso no incluye el XP de R2. */
    @Test
    void inRoadmapModeTheRankingsAreSeparate() throws Exception {
        setScope(r2, ProgressScope.ROADMAP);
        pass(r1, r1Section, ana, 300);
        pass(r2, r2Section, ana, 100);
        pass(r2, r2Section, beto, 700);
        RequestPostProcessor asProfessor = actingAs(Roles.COURSE_PROFESSOR, professor);

        read(API + "/courses/" + course + "/ranking", asProfessor)
                .andExpect(jsonPath("$.data.rows[0].student_id").value(ana.toString()))
                .andExpect(jsonPath("$.data.rows[0].xp_total").value(300))
                .andExpect(jsonPath("$.data.rows[1].student_id").value(beto.toString()))
                .andExpect(jsonPath("$.data.rows[1].xp_total").value(0));
        read(API + "/roadmaps/" + r2 + "/ranking", asProfessor)
                .andExpect(jsonPath("$.data.rows[0].student_id").value(beto.toString()))
                .andExpect(jsonPath("$.data.rows[0].xp_total").value(700))
                .andExpect(jsonPath("$.data.rows[0].stats.level").value(3))
                .andExpect(jsonPath("$.data.rows[1].student_id").value(ana.toString()))
                .andExpect(jsonPath("$.data.rows[1].xp_total").value(100));
        read(API + "/roadmaps/" + r2 + "/ranking", actingAs(Roles.STUDENT, beto))
                .andExpect(jsonPath("$.data.me.position").value(1))
                .andExpect(jsonPath("$.data.me.xp_total").value(700));
        assertEquals(ok(API + "/courses/" + course + "/ranking", asProfessor),
                ok(API + "/roadmaps/" + r1 + "/ranking", asProfessor));
    }

    /**
     * ROADMAP: el desempate por ejercicios cuenta solo los de R2; en el curso,
     * solo los de los roadmaps COURSE.
     */
    @Test
    void inRoadmapModeTheExercisesTiebreakCountsOnlyThatRoadmap() {
        setScope(r2, ProgressScope.ROADMAP);
        pass(r1, r1Section, ana, 0);
        pass(r1, r1Section, ana, 0);
        pass(r2, r2Section, ana, 50);
        pass(r2, r2Section, beto, 50);
        pass(r2, r2Section, beto, 0);

        assertEquals(Map.of(ana, 1, beto, 2), completedExercises(rankingService.staffViewIn(scopeOf(r2))));
        assertEquals(Map.of(ana, 2, beto, 0), completedExercises(rankingService.staffView(course)));
    }

    /**
     * COURSE → ROADMAP rige hacia adelante (RF-CFG-06): lo ganado en COURSE
     * queda en el curso y el XP propio de R2 arranca en 0. Sin doble conteo.
     */
    @Test
    void switchingToRoadmapModeStartsItsOwnXpFromZero() {
        pass(r2, r2Section, ana, 100);

        setScope(r2, ProgressScope.ROADMAP);
        assertEquals(0, xpScopes.xpOf(scopeOf(r2), enrollment(ana)));
        pass(r2, r2Section, ana, 40);

        assertEquals(100, totalXp(ana));
        assertEquals(40, xpScopes.xpOf(scopeOf(r2), enrollment(ana)));
        assertEquals(Map.of(r2, 140L), ledgerByRoadmap(ana));
    }

    /** #270: repetir un nodo aprobado en modo ROADMAP no suma al XP propio del roadmap. */
    @Test
    void inRoadmapModeRepeatingAPassedNodeAddsNoXp() {
        setScope(r2, ProgressScope.ROADMAP);
        ChallengeResult result = pass(r2, r2Section, ana, 100);
        progressService.recordResult(UUID.randomUUID(), result);

        assertEquals(0, totalXp(ana));
        assertEquals(100, xpScopes.xpOf(scopeOf(r2), enrollment(ana)));
        assertEquals(Map.of(r2, 100L), ledgerByRoadmap(ana));
    }

    /**
     * ROADMAP → COURSE rige hacia adelante: lo propio no pasa al curso y lo
     * nuevo suma al curso. El ranking del roadmap vuelve a ser el del curso.
     */
    @Test
    void switchingBackToCourseModeKeepsTheOwnXpOutOfTheCourse() {
        setScope(r2, ProgressScope.ROADMAP);
        pass(r2, r2Section, ana, 100);

        setScope(r2, ProgressScope.COURSE);
        pass(r2, r2Section, ana, 40);

        assertEquals(40, totalXp(ana));
        assertEquals(40, xpScopes.xpOf(scopeOf(r2), enrollment(ana)));
        assertEquals(Map.of(r2, 140L), ledgerByRoadmap(ana));
        assertEquals(40, rankingService.staffViewIn(scopeOf(r2)).rows().stream()
                .filter(row -> row.studentId().equals(ana)).findFirst().orElseThrow().xpTotal());

        setScope(r2, ProgressScope.ROADMAP);
        assertEquals(100, xpScopes.xpOf(scopeOf(r2), enrollment(ana)));
    }

    /** Rutas nuevas: sin acceso al curso, el mismo 403 que por curso. */
    @Test
    void newRoutesAreDeniedLikeTheCourseRoutes() throws Exception {
        RequestPostProcessor notEnrolled = actingAs(Roles.STUDENT, outsider);
        RequestPostProcessor notOwner = actingAs(Roles.COURSE_PROFESSOR, stranger);

        read(API + "/courses/" + course + "/students/me/level", notEnrolled).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + r2 + "/students/me/level", notEnrolled).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + r2 + "/ranking", notEnrolled).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + r2 + "/students/" + ana + "/level", notOwner).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + r2 + "/ranking", notOwner).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + r2 + "/students/" + ana + "/level", actingAs(Roles.STUDENT, ana))
                .andExpect(status().isForbidden());
    }

    /** Rutas nuevas: roadmap inexistente, 404 roadmap.not-found-by-id. */
    @Test
    void newRoutesAnswerNotFoundForAMissingRoadmap() throws Exception {
        UUID missing = UUID.randomUUID();
        String detail = "El roadmap " + missing + " no existe.";

        read(API + "/roadmaps/" + missing + "/students/me/level", actingAs(Roles.STUDENT, ana))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value(detail));
        read(API + "/roadmaps/" + missing + "/students/" + ana + "/level", actingAs(Roles.ADMIN, professor))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value(detail));
        read(API + "/roadmaps/" + missing + "/ranking", actingAs(Roles.COURSE_PROFESSOR, professor))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value(detail));
    }

    /**
     * Registra un resultado aprobado en un desafío nuevo de la unidad. El
     * roadmap pasa a ser el principal: hasta T-19.4 el resultado se ubica ahí.
     */
    private ChallengeResult pass(UUID roadmapId, UUID sectionId, UUID student, long xp) {
        makePrimary(roadmapId);
        UUID challenge = UUID.randomUUID();
        UUID node = graphService.createNode(sectionId, new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"d-" + challenge,1,challenge,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        ChallengeResult result = new ChallengeResult(course, student, challenge, xp, false, true, node, null, null);
        progressService.recordResult(UUID.randomUUID(), result);
        return result;
    }

    private void makePrimary(UUID roadmapId) {
        RoadmapEntity current = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        if (current.getId().equals(roadmapId)) {
            return;
        }
        current.setPrimary(false);
        roadmaps.saveAndFlush(current);
        RoadmapEntity target = roadmaps.findById(roadmapId).orElseThrow();
        target.setPrimary(true);
        roadmaps.saveAndFlush(target);
    }

    /** Sin endpoint para el modo (HU-57, T-57.x): se fija directo en la entidad. */
    private void setScope(UUID roadmapId, ProgressScope scope) {
        RoadmapEntity roadmap = roadmaps.findById(roadmapId).orElseThrow();
        roadmap.setProgressScope(scope);
        roadmaps.saveAndFlush(roadmap);
    }

    private XpScope scopeOf(UUID roadmapId) {
        return xpScopes.scopeOf(RoadmapRef.of(roadmaps.findById(roadmapId).orElseThrow()));
    }

    private Map<UUID, Long> ledgerByRoadmap(UUID student) {
        return movements.findByStudentIdAndCourseCohortId(student, course, Pageable.unpaged()).stream()
                .collect(Collectors.groupingBy(XpMovementEntity::getRoadmapId,
                        Collectors.summingLong(XpMovementEntity::getXp)));
    }

    private static Map<UUID, Integer> completedExercises(StaffRankingView view) {
        return view.rows().stream()
                .collect(Collectors.toMap(RankingRow::studentId, row -> row.stats().completedExercises()));
    }

    private long totalXp(UUID student) {
        return enrollment(student).getTotalXp();
    }

    private StudentCourseEntity enrollment(UUID student) {
        return studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
    }

    private void enroll(UUID student) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    private ResultActions read(String path, RequestPostProcessor who) throws Exception {
        return mvc.perform(get(path).with(who));
    }

    /**
     * Cuerpo de una respuesta 200, sin el sobre (su timestamp cambia en cada pedido).
     * @param path ruta
     * @param who identidad del Gateway
     * @return el {@code data} de la respuesta
     * @throws Exception si falla el pedido
     */
    /**
     * Cuerpo {@code data} de una respuesta 200, sin {@code generated_at} ni
     * {@code roadmap_id} (T-45.11): el momento difiere entre dos pedidos y cada
     * ruta por roadmap informa su propio id.
     */
    private Object ok(String path, RequestPostProcessor who) throws Exception {
        Object data = JsonPath.read(read(path, who).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(), "$.data");
        if (data instanceof Map<?, ?> map) {
            map.remove("generated_at");
            map.remove("roadmap_id");
        }
        return data;
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }
}
