package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.accounting.InMemoryLostLivesClient;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.dtos.RankingSettings.Rules;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingZone;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.CourseRankingSettingsRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * HU-24 (T-24.2): ranking de la cohorte sobre las matrículas reales (H2 con
 * Flyway). Cubre el orden por XP, las zonas con y sin el mínimo de
 * inscriptos y que solo cuentan las matrículas activas de esa cohorte.
     * T-24.1: la vista del alumno solo lleva la identidad de las filas visibles.
 * T-25.3: desempate por ejercicios superados y puesto compartido.
 * T-25.1: desempate por cantidad de insignias, antes que los ejercicios.
 * T-25.5: nivel, datos de desempate y criterio en cada fila.
 */
@SpringBootTest
class RankingServiceTest {

    /** Servicio bajo prueba. */
    @Autowired
    private RankingService ranking;

    @Autowired
    private InMemoryLostLivesClient accounting;

    /** Matrículas reales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Catálogo de insignias real. */
    @Autowired
    private BadgeRepository badges;

    /** Insignias otorgadas reales. */
    @Autowired
    private BadgeAwardRepository badgeAwards;

    /** Nodos superados reales. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Alta y baja de nodos del grafo. */
    @Autowired
    private GraphService graph;

    /** Mapper de la aplicación, para mirar el JSON que sale. */
    @Autowired
    private ObjectMapper objectMapper;

    /** Configuración global real para probar la celebración pública del podio. */
    @Autowired
    private com.utn.tpi.roadmap.repositories.StudentGlobalAvatarRepository globalAvatars;

    /** Roadmaps vigentes reales. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Movimientos de XP reales. */
    @Autowired
    private XpMovementRepository movements;

    /** Acceso directo para fijar el momento de los movimientos. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Visibilidad guardada por cohorte. */
    @Autowired
    private CourseRankingSettingsRepository rankingSettings;

    /** Guardado de los ajustes: la visibilidad y el orden del roadmap principal. */
    @Autowired
    private CourseRankingSettingsService settingsService;

    /** Permiso adicional requerido cuando cambia el orden oficial. */
    @MockitoBean
    private RoadmapAuthorizationService authorization;

    /** Curva PAR-09 de Backoffice, simulada: el nivel 2 arranca en 500. */
    @MockitoBean
    private ParCatalogClient pars;

    /** Cohorte del escenario, distinta en cada test. */
    private final UUID cohort = UUID.randomUUID();

    @BeforeEach
    void levelCurve() {
        accounting.reset();
        when(pars.levelCurve()).thenReturn(List.of(new ParLevel(1, 0), new ParLevel(2, 500), new ParLevel(3, 1000)));
    }

    @AfterEach
    void resetAccounting() {
        accounting.reset();
    }

    @Test
    void settingsRowsAreIsolatedByOrganizationAndCohort() {
        UUID otherOrganization = UUID.randomUUID();
        rankingSettings.saveVisibility(cohort, RankingVisibility.FULL);

        OrganizationContext.withOrganization(otherOrganization, () -> {
            assertTrue(rankingSettings.findVisibility(cohort).isEmpty());
            rankingSettings.saveVisibility(cohort, RankingVisibility.COMPACT);
            assertEquals(RankingVisibility.COMPACT, rankingSettings.findVisibility(cohort).orElseThrow());
        });

        assertEquals(RankingVisibility.FULL, rankingSettings.findVisibility(cohort).orElseThrow());
    }

    @Test
    void previewAndSavedVisibilityOnlyExposeTheAllowedRows() throws Exception {
        createNodes(cohort, 1, true);
        List<UUID> students = new ArrayList<>();
        for (int xp = 1200; xp >= 100; xp -= 100) {
            students.add(enroll(cohort, xp, true));
        }
        UUID me = students.get(5);
        XpScope scope = XpScope.ofCourse(cohort);
        RankingSettings full = new RankingSettings(RankingVisibility.FULL, RankingOrder.XP);
        RankingSettings compact = RankingSettings.DEFAULT;
        RankingPageRequest firstPage = RankingPageRequest.of(0, 2, null, null, null);

        assertEquals(RankingVisibility.COMPACT, ranking.configuredStudentView(scope, me, null, null).visibility());
        assertEquals(RankingVisibility.FULL, ranking.preview(cohort, me, full).visibility());
        assertTrue(rankingSettings.findVisibility(cohort).isEmpty());

        rankingSettings.saveVisibility(cohort, RankingVisibility.FULL);
        StudentRankingView published = ranking.configuredStudentView(scope, me, null, firstPage);
        assertEquals(RankingVisibility.FULL, rankingSettings.findVisibility(cohort).orElseThrow());
        assertEquals(students.subList(0, 2), published.list().stream().map(RankingRow::studentId).toList());
        assertEquals(12, published.paging().totalElements());

        rankingSettings.saveVisibility(cohort, compact.visibility());
        StudentRankingView restricted = ranking.configuredStudentView(scope, me, null, null);
        assertEquals(students.subList(4, 7), restricted.list().stream().map(RankingRow::studentId).toList());
        assertEquals(restricted.list(), restricted.top3());
        StudentRankingView first = ranking.configuredStudentView(scope, students.getFirst(), null, null);
        assertEquals(students.subList(0, 3), first.list().stream().map(RankingRow::studentId).toList());
        StudentRankingView last = ranking.configuredStudentView(scope, students.getLast(), null, null);
        assertEquals(students.subList(9, 12), last.list().stream().map(RankingRow::studentId).toList());
        assertNull(restricted.cutoffs().p90());
        assertEquals(100, restricted.cutoffs().p10().xpTotal());
        assertFalse(objectMapper.writeValueAsString(restricted).contains(students.get(0).toString()));
    }

    @Test
    void savingTheSettingsMovesTheOrderOfThePrimaryRoadmapAndTheStudentFollowsIt() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setName("Roadmap-Order-Source");
        roadmap.setPrimary(true);
        UUID roadmapId = roadmaps.saveAndFlush(roadmap).getId();
        UUID student = enroll(cohort, 100, true);
        enroll(cohort, 50, true);
        assertEquals(RankingOrder.XP, ranking.settingsOf(cohort).order());

        RankingSettings saved = settingsService.save(cohort,
                new RankingSettings(RankingVisibility.FULL, RankingOrder.SCORE));

        assertEquals(RankingVisibility.FULL, saved.visibility());
        assertEquals(RankingOrder.SCORE, saved.order());
        assertEquals(Rules.DEFAULT, saved.rules());
        assertEquals(RankingOrder.SCORE, roadmaps.findById(roadmapId).orElseThrow().getRankingOrder());
        assertEquals(RankingOrder.SCORE, ranking.settingsOf(cohort).order());
        assertEquals(RankingOrder.SCORE,
                ranking.configuredStudentView(XpScope.ofCourse(cohort), student, null, null).rankingOrder());
    }

    @Test
    void keepsDifferentPeerFieldsForCompactAndFullViews() {
        RankingSettings requested = new RankingSettings(RankingVisibility.COMPACT, RankingOrder.XP,
                Set.of(RankingSettings.RankingField.NAME),
                Set.of(RankingSettings.RankingField.NAME, RankingSettings.RankingField.XP), Rules.DEFAULT);

        settingsService.save(cohort, requested);

        assertEquals(requested, ranking.settingsOf(cohort));
        assertEquals(requested.compactHiddenFields(),
                ranking.hiddenFieldsOf(cohort, RankingVisibility.COMPACT));
        assertEquals(Set.of(RankingSettings.RankingField.XP),
                ranking.hiddenFieldsOf(cohort, RankingVisibility.FULL));
    }

    @Test
    void scoreRequiresPrimaryAndDoesNotSaveVisibilityWhenMissing() {
        UUID student = enroll(cohort, 100, true);
        RankingSettings score = new RankingSettings(RankingVisibility.FULL, RankingOrder.SCORE);
        ApiException error = assertThrows(ApiException.class, () -> settingsService.save(cohort,
                score));
        ApiException previewError = assertThrows(ApiException.class, () -> ranking.preview(cohort, student, score));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("ranking.order-requires-primary", error.getMessageKey());
        assertEquals(error.getStatusCode(), previewError.getStatusCode());
        assertEquals(error.getMessageKey(), previewError.getMessageKey());
        assertTrue(rankingSettings.findVisibility(cohort).isEmpty());
        RankingSettings saved = settingsService.save(cohort, new RankingSettings(RankingVisibility.FULL, RankingOrder.XP));
        assertEquals(RankingVisibility.FULL, saved.visibility());
        assertEquals(RankingOrder.XP, saved.order());
        assertEquals(Rules.DEFAULT, saved.rules());
    }

    @Test
    void archivedCourseRejectsVisibilityOnlyChanges() {
        RoadmapEntity primary = new RoadmapEntity();
        primary.setCourseCohortId(cohort);
        primary.setName("Archived ranking");
        primary.setPrimary(true);
        primary.setArchived(true);
        roadmaps.saveAndFlush(primary);

        ApiException error = assertThrows(ApiException.class, () -> settingsService.save(cohort,
                new RankingSettings(RankingVisibility.FULL, RankingOrder.XP)));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("course.archived", error.getMessageKey());
        assertTrue(rankingSettings.findVisibility(cohort).isEmpty());
    }

    @Test
    void denialOfRoadmapWriteDoesNotChangeVisibilityOrOrder() {
        RoadmapEntity primary = new RoadmapEntity();
        primary.setCourseCohortId(cohort);
        primary.setName("Ranking permissions");
        primary.setPrimary(true);
        roadmaps.saveAndFlush(primary);
        doThrow(new AccessDeniedException("Denied")).when(authorization).requireCourseRoadmapsWrite();

        assertThrows(AccessDeniedException.class, () -> settingsService.save(cohort,
                new RankingSettings(RankingVisibility.FULL, RankingOrder.SCORE)));

        RankingSettings unchanged = ranking.settingsOf(cohort);
        assertEquals(RankingVisibility.COMPACT, unchanged.visibility());
        assertEquals(RankingOrder.XP, unchanged.order());
        assertEquals(Rules.DEFAULT, unchanged.rules());
        assertEquals(RankingVisibility.FULL, settingsService.save(cohort,
                new RankingSettings(RankingVisibility.FULL, RankingOrder.XP)).visibility());
    }

    @Test
    void scoreCutoffsFollowScoreInsteadOfXpAndKeepMissingScoresNull() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setName("Roadmap-Score-Cutoffs");
        roadmap.setPrimary(true);
        roadmap.setRankingOrder(RankingOrder.SCORE);
        UUID roadmapId = roadmaps.saveAndFlush(roadmap).getId();
        createNodes(cohort, 1, true);
        UUID firstByXp = enroll(cohort, 1000, true);
        UUID firstByScore = enroll(cohort, 100, true);
        recordMovement(cohort, roadmapId, firstByXp, UUID.randomUUID(), 1000, 50);
        recordMovement(cohort, roadmapId, firstByScore, UUID.randomUUID(), 100, 95);
        for (int xp = 10; xp <= 80; xp += 10) {
            UUID student = enroll(cohort, xp, true);
            if (xp < 80) {
                recordMovement(cohort, roadmapId, student, UUID.randomUUID(), xp, xp / 10);
            }
        }

        // Sin ajustes guardados: el alumno ordena como el roadmap principal, no por XP.
        assertTrue(rankingSettings.findVisibility(cohort).isEmpty());
        StudentRankingView result = ranking.configuredStudentView(XpScope.ofCourse(cohort), firstByScore, null, null);
        assertEquals(RankingOrder.SCORE, result.rankingOrder());
        assertEquals(1, result.me().position());
        assertNull(result.cutoffs().p90());
        assertEquals(10, result.cutoffs().p10().position());
        assertNull(result.cutoffs().p10().stats().avgScore());
        var cutoffJson = objectMapper.valueToTree(result.cutoffs().p10());
        assertFalse(cutoffJson.has("xp_total"));
        assertFalse(cutoffJson.has("student_id"));
        assertFalse(cutoffJson.path("stats").has("badges"));
    }

    @Test
    @DisplayName("El ranking local para insignias mantiene las zonas basadas en XP")
    void twelveEnrolledHaveZones() {
        for (int xp = 100; xp <= 1200; xp += 100) {
            enroll(cohort, xp, true);
        }

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(12, rows.size());
        assertEquals(1200, rows.get(0).totalXp());
        assertEquals(1, rows.get(0).position());
        assertEquals(RankingZone.P90, rows.get(0).zone());
        assertEquals(100, rows.get(0).percentile());
        assertEquals(RankingZone.NONE, rows.get(1).zone());
        assertEquals(100, rows.get(11).totalXp());
        assertEquals(12, rows.get(11).position());
        assertEquals(RankingZone.P10, rows.get(11).zone());
    }

    @Test
    @DisplayName("9 inscriptos: puestos sin zonas")
    void nineEnrolledHaveNoZones() {
        for (int xp = 10; xp <= 90; xp += 10) {
            enroll(cohort, xp, true);
        }

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(9, rows.size());
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9), rows.stream().map(RankingEntry::position).toList());
        assertTrue(rows.stream().allMatch(row -> row.zone() == RankingZone.NONE));
    }

    @Test
    @DisplayName("No cuentan las matrículas inactivas ni las de otra cohorte")
    void onlyActiveEnrollmentsOfTheCohortCount() {
        UUID active = enroll(cohort, 300, true);
        enroll(cohort, 900, false);
        enroll(UUID.randomUUID(), 500, true);

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(1, rows.size());
        assertEquals(active, rows.get(0).studentId());
        assertEquals(1, rows.get(0).position());
    }

    @Test
    @DisplayName("Cohorte sin inscriptos: lista vacía")
    void emptyCohortHasNoRows() {
        assertTrue(ranking.localRankingOf(cohort).isEmpty());
    }

    @Test
    @DisplayName("Alumno en un grupo de 12: su fila, puestos cercanos y cortes anónimos")
    void studentViewWithTwelveEnrolled() {
        createNodes(cohort, 1, true);
        List<UUID> byXpAscending = enrollTwelve();
        UUID fifth = byXpAscending.get(7);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), fifth, null, null);

        assertEquals("STUDENT", view.role());
        assertEquals(12, view.totalEnrolled());
        assertEquals(fifth, view.me().studentId());
        assertEquals(5, view.me().position());
        assertEquals(List.of(4, 5, 6), view.top3().stream().map(RankingRow::position).toList());
        assertTrue(view.bottom3().isEmpty());
        assertNull(view.cutoffs().p90());
        assertEquals(12, view.cutoffs().p10().position());
        assertEquals(3, view.list().size());
        assertTrue(view.availableGroups().isEmpty());
        assertEquals(fifth, view.list().get(1).studentId());
    }

    @Test
    @DisplayName("El JSON de la vista compacta excluye los IDs fuera de los puestos cercanos")
    void studentViewNeverLeaksStudentsOutsideTheVisibleRows() throws Exception {
        List<UUID> students = enrollTwelve();
        UUID me = students.get(3);
        UUID neighbor = students.get(4);
        globalAvatars.save(com.utn.tpi.roadmap.entities.StudentGlobalAvatarEntity.builder()
                .studentId(neighbor).avatar("{\"character_class\":\"Mage\"}")
                .updatedAt(Instant.now()).build());

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);
        String json = objectMapper.writeValueAsString(view);

        List<UUID> visible = students.subList(2, 5);
        for (UUID student : students) {
            assertEquals(visible.contains(student), json.contains(student.toString()));
        }
        assertEquals(view.list(), view.top3());
        RankingRow neighborRow = view.list().stream()
                .filter(row -> neighbor.equals(row.studentId())).findFirst().orElseThrow();
        assertEquals(java.util.Map.of("character_class", "Mage"), neighborRow.celebrationAvatar());
        assertTrue(view.bottom3().isEmpty());
    }

    @Test
    void podiumPublishesOnlyThePublicAvatarOfVisibleStudents() throws Exception {
        UUID winner = enroll(cohort, 900, true);
        UUID me = enroll(cohort, 500, true);
        rankingSettings.saveVisibility(cohort, RankingVisibility.FULL);
        globalAvatars.save(com.utn.tpi.roadmap.entities.StudentGlobalAvatarEntity.builder()
                .studentId(winner).avatar("{\"dance_id\":\"thriller\",\"character_class\":\"Mage\","
                        + "\"privateNote\":\"must-stay-private\"}")
                .updatedAt(Instant.now()).build());

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);
        assertEquals("thriller", view.top3().getFirst().celebrationDance());
        assertEquals(java.util.Map.of("character_class", "Mage"), view.top3().getFirst().celebrationAvatar());
        String json = objectMapper.writeValueAsString(view);
        assertTrue(json.contains("\"celebration_dance\":\"thriller\""));
        assertTrue(json.contains("\"celebration_avatar\":{\"character_class\":\"Mage\"}"));
        assertFalse(json.contains("must-stay-private"));
        assertEquals(winner, view.top3().getFirst().studentId());
    }

    @Test
    @DisplayName("Alumno en un grupo de 8: puestos sin cortes")
    void studentViewBelowTheMinimumHasNoCutoffs() {
        UUID me = enroll(cohort, 500, true);
        for (int xp = 10; xp <= 70; xp += 10) {
            enroll(cohort, xp, true);
        }

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);

        assertNull(view.cutoffs());
        assertEquals(1, view.me().position());
        assertEquals(RankingZone.NONE, view.me().zone());
        assertEquals(8, view.totalEnrolled());
    }

    @Test
    @DisplayName("Cohorte de 2: la vista compacta no se pasa del total")
    void podiumIsCappedByTheCohortSize() {
        UUID me = enroll(cohort, 20, true);
        enroll(cohort, 10, true);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);

        assertEquals(2, view.top3().size());
        assertTrue(view.bottom3().isEmpty());
    }

    @Test
    @DisplayName("Un alumno sin matrícula activa en la cohorte recibe 403")
    void studentNotEnrolledIsForbidden() {
        enroll(cohort, 100, true);
        UUID inactive = enroll(cohort, 900, false);

        ApiException outsider = assertThrows(ApiException.class,
                () -> ranking.configuredStudentView(XpScope.ofCourse(cohort), UUID.randomUUID(), null, null));
        ApiException dropped = assertThrows(ApiException.class, () -> ranking.configuredStudentView(XpScope.ofCourse(cohort), inactive, null, null));

        assertEquals(HttpStatus.FORBIDDEN, outsider.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, dropped.getStatusCode());
    }

    @Test
    @DisplayName("El profesor ve a los 12 con su id y los puestos de corte")
    void staffViewIsIdentified() {
        List<UUID> byXpAscending = enrollTwelve();

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals("STAFF", view.role());
        assertEquals(12, view.rows().size());
        assertTrue(view.rows().stream().allMatch(row -> row.studentId() != null));
        assertEquals(byXpAscending.get(11), view.rows().get(0).studentId());
        assertNotNull(view.cutoffs());
        assertEquals(0, view.cutoffs().p90());
        assertEquals(12, view.cutoffs().p10());
        assertEquals(RankingZone.P10, view.rows().getLast().zone());
    }

    @Test
    void zeroRiskThresholdDisablesP10WithoutMandatoryChallenges() {
        UUID last = enrollTwelve().getFirst();
        RankingSettings disabled = new RankingSettings(RankingVisibility.COMPACT, RankingOrder.XP,
                Set.of(), Set.of(), new Rules(0, 100, 0));

        settingsService.save(cohort, disabled);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), last, null, null);
        assertEquals(12, view.me().position());
        assertEquals(11, view.me().percentile());
        assertEquals(RankingZone.NONE, view.me().zone());
        assertNull(view.cutoffs().p10());
    }

    @Test
    void allMandatoryChallengesPassedExcludesAStudentFromRiskWithDefaultThresholds() {
        UUID last = enrollTwelve().getFirst();
        complete(last, createNodes(cohort, 1, true).getFirst());

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), last, null, null);
        assertEquals(12, view.me().position());
        assertEquals(100, view.me().stats().mandatoryPassedPct());
        assertEquals(11, view.me().percentile());
        assertEquals(RankingZone.NONE, view.me().zone());
        assertNull(view.cutoffs().p10());
    }

    @Test
    void draftAndSavedThresholdsApplyAtTheBoundaryWithoutChangingPositions() {
        List<UUID> required = createNodes(cohort, 2, true);
        List<UUID> students = enrollTwelve();
        UUID last = students.getFirst();
        UUID first = students.getLast();
        complete(first, required.getFirst());
        complete(last, required.getFirst());
        accounting.register(cohort, first, 1);
        XpScope scope = XpScope.ofCourse(cohort);
        Rules proposedRules = new Rules(1, 50, 50);
        RankingSettings proposed = new RankingSettings(RankingVisibility.COMPACT, RankingOrder.XP,
                Set.of(), Set.of(), proposedRules);

        StudentRankingView before = ranking.configuredStudentView(scope, last, null, null);
        assertEquals(Rules.DEFAULT, before.rules());
        assertEquals(RankingZone.P10, before.me().zone());
        assertEquals(12, before.cutoffs().p10().position());
        assertNull(before.cutoffs().p90());

        StudentRankingView preview = ranking.preview(cohort, last, proposed);
        assertEquals(proposedRules, preview.rules());
        assertEquals(11, preview.me().percentile());
        assertEquals(RankingZone.NONE, preview.me().zone());
        assertNull(preview.cutoffs().p10());
        assertEquals(1, preview.cutoffs().p90().position());
        assertEquals(Rules.DEFAULT, ranking.settingsOf(cohort).rules());

        settingsService.save(cohort, proposed);
        StudentRankingView saved = ranking.configuredStudentView(scope, last, null, null);
        assertEquals(proposedRules, saved.rules());
        assertEquals(before.me().position(), saved.me().position());
        assertEquals(preview.me().standing(), saved.me().standing());
        assertEquals(preview.cutoffs(), saved.cutoffs());
        StaffRankingView staff = ranking.staffView(cohort);
        assertEquals(proposedRules, staff.rules());
        assertEquals(1, staff.cutoffs().p90());
        assertEquals(0, staff.cutoffs().p10());
    }

    @Test
    @DisplayName("El P10 empieza en el 20 después de cuatro alumnos empatados en el 16")
    void p10StartsAfterFourTiedRows() {
        for (int index = 0; index < 15; index++) {
            enroll(cohort, 1000 - index, true);
        }
        for (int index = 0; index < 4; index++) {
            enroll(cohort, 100, true);
        }
        UUID firstRisk = enroll(cohort, 1, true);
        enroll(cohort, 0, true);

        StaffRankingView staff = ranking.staffView(cohort);
        List<RankingRow> tail = staff.rows().subList(15, 21);
        StudentRankingView student = ranking.configuredStudentView(XpScope.ofCourse(cohort), firstRisk, null, null);

        assertEquals(List.of(16, 17, 18, 19, 20, 21), tail.stream().map(RankingRow::displayPosition).toList());
        assertEquals(List.of(16, 16, 16, 16, 20, 21), tail.stream().map(RankingRow::position).toList());
        assertTrue(tail.subList(0, 4).stream().allMatch(row -> row.zone() == RankingZone.NONE));
        assertTrue(tail.subList(4, 6).stream().allMatch(row -> row.zone() == RankingZone.P10));
        assertEquals(20, staff.cutoffs().p10());
        assertEquals(20, student.cutoffs().p10().position());
    }

    @Test
    @DisplayName("Quien cumple promoción ocupa P90 aunque tenga menos XP")
    void eligibleStudentPrecedesHigherXpAndDefinesP90() {
        UUID highestXp = enroll(cohort, 1200, true);
        UUID candidate = enroll(cohort, 100, true);
        for (int xp = 200; xp <= 1100; xp += 100) {
            enroll(cohort, xp, true);
        }
        UUID mandatory = createNodes(cohort, 1, true).getFirst();
        complete(candidate, mandatory);
        accounting.register(cohort, candidate, 0);
        accounting.register(cohort, highestXp, 2);

        StaffRankingView staff = ranking.staffView(cohort);
        StudentRankingView student = ranking.configuredStudentView(XpScope.ofCourse(cohort), candidate, null, null);

        assertEquals(candidate, staff.rows().getFirst().studentId());
        assertEquals(RankingZone.P90, staff.rows().getFirst().standing().zone());
        assertEquals(highestXp, staff.rows().get(1).studentId());
        assertEquals(RankingZone.NONE, staff.rows().get(1).standing().zone());
        assertEquals(1, staff.cutoffs().p90());
        assertEquals(candidate, student.me().studentId());
        assertEquals(1, student.cutoffs().p90().position());
    }

    @Test
    @DisplayName("El profesor de una cohorte de 8 no recibe cortes")
    void staffViewBelowTheMinimumHasNoCutoffs() {
        for (int xp = 10; xp <= 80; xp += 10) {
            enroll(cohort, xp, true);
        }

        StaffRankingView view = ranking.staffView(cohort);

        assertNull(view.cutoffs());
        assertEquals(8, view.totalEnrolled());
    }

    @Test
    @DisplayName("Igual XP: va primero quien superó más ejercicios")
    void tiebreakByCompletedExercises() {
        UUID one = enroll(cohort, 300, true);
        UUID two = enroll(cohort, 300, true);
        List<UUID> nodes = createNodes(cohort, 2);
        complete(one, nodes.get(0));
        complete(two, nodes.get(0));
        complete(two, nodes.get(1));

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(List.of(two, one), rows.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2), rows.stream().map(RankingEntry::position).toList());
        assertEquals(2, rows.get(0).tiebreak().completedExercises());
        assertEquals(1, rows.get(1).tiebreak().completedExercises());
    }

    @Test
    @DisplayName("Un ejercicio superado deja de contar cuando su nodo se da de baja")
    void completedExerciseOfARemovedNodeStopsCounting() {
        UUID keeps = enroll(cohort, 300, true);
        UUID other = enroll(cohort, 300, true);
        List<UUID> nodes = createNodes(cohort, 2);
        complete(keeps, nodes.get(0));
        complete(keeps, nodes.get(1));
        complete(other, nodes.get(0));

        graph.deleteNode(nodes.get(1));

        List<RankingEntry> rows = ranking.localRankingOf(cohort);
        // La baja retira el aprobado: a los dos les queda un ejercicio.
        assertTrue(rows.stream().allMatch(row -> row.tiebreak().completedExercises() == 1));
    }

    @Test
    @DisplayName("Los ejercicios de otra cohorte no cuentan")
    void exercisesOfAnotherCohortDoNotCount() {
        UUID student = enroll(cohort, 300, true);
        complete(student, createNodes(UUID.randomUUID(), 1).get(0));

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(0, rows.get(0).tiebreak().completedExercises());
    }

    @Test
    @DisplayName("Iguales en todo: puesto compartido y número consecutivo en ambas vistas")
    void fullTieSharesPositionInTheStudentView() {
        UUID first = enroll(cohort, 300, true);
        UUID second = enroll(cohort, 300, true);
        UUID third = enroll(cohort, 100, true);

        XpScope scope = XpScope.ofCourse(cohort);
        RankingRow firstOwn = ranking.configuredStudentView(scope, first, null, null).me();
        RankingRow secondOwn = ranking.configuredStudentView(scope, second, null, null).me();
        RankingRow thirdOwn = ranking.configuredStudentView(scope, third, null, null).me();
        List<RankingRow> staff = ranking.staffView(cohort).rows();

        assertEquals(1, firstOwn.position());
        assertEquals(firstOwn.standing(), secondOwn.standing());
        assertEquals(3, thirdOwn.position());
        assertEquals(List.of(1, 2, 3), staff.stream().map(RankingRow::displayPosition).toList());
        Map<UUID, Integer> positions = staff.stream()
                .collect(Collectors.toMap(RankingRow::studentId, RankingRow::displayPosition));
        for (RankingRow own : List.of(firstOwn, secondOwn, thirdOwn)) {
            assertEquals(positions.get(own.studentId()), own.displayPosition());
        }
    }

    @Test
    @DisplayName("Numerar un empate en el final de la tabla no lo mueve al P10")
    void displayPositionsDoNotMoveATieAcrossTheRiskCutoff() {
        for (int index = 0; index < 15; index++) {
            enroll(cohort, 1000 - index, true);
        }
        for (int index = 0; index < 5; index++) {
            enroll(cohort, 0, true);
        }

        StaffRankingView staff = ranking.staffView(cohort);
        List<RankingRow> tied = staff.rows().subList(15, 20);

        assertEquals(List.of(16, 17, 18, 19, 20), tied.stream().map(RankingRow::displayPosition).toList());
        assertTrue(tied.stream().allMatch(row -> row.position() == 16
                && row.percentile() == 25 && row.zone() == RankingZone.NONE));
        assertEquals(0, staff.cutoffs().p10());
    }

    @Test
    @DisplayName("Iguales en la cascada: va primero quien llegó antes a su XP, al segundo")
    void tiebreakByXpReachedFirst() {
        UUID late = enroll(cohort, 300, true);
        UUID early = enroll(cohort, 300, true);
        UUID never = enroll(cohort, 300, true);
        recordMovement(cohort, null, late, UUID.randomUUID(), 300, null);
        recordMovement(cohort, null, early, UUID.randomUUID(), 300, null);
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE student_id = ?",
                Timestamp.from(Instant.parse("2026-10-20T14:03:28.200Z")), late);
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE student_id = ?",
                Timestamp.from(Instant.parse("2026-10-20T14:03:27.900Z")), early);

        List<RankingRow> rows = ranking.staffView(cohort).rows();

        assertEquals(List.of(early, late, never), rows.stream().map(RankingRow::studentId).toList());
        assertEquals(List.of(1, 2, 3), rows.stream().map(RankingRow::position).toList());
        assertEquals(RankingTiebreakCriterion.REACHED_FIRST, rows.get(0).stats().tiebreak());
        assertEquals(Instant.parse("2026-10-20T14:03:27Z"), rows.get(0).stats().xpReachedAt());
        assertNull(rows.get(2).stats().xpReachedAt());
    }

    @Test
    @DisplayName("Igual XP: va primero quien tiene más insignias")
    void tiebreakByBadges() {
        UUID oneBadge = enroll(cohort, 300, true);
        UUID twoBadges = enroll(cohort, 300, true);
        award(cohort, oneBadge);
        award(cohort, twoBadges);
        award(cohort, twoBadges);

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(List.of(twoBadges, oneBadge), rows.stream().map(RankingEntry::studentId).toList());
        assertEquals(List.of(1, 2), rows.stream().map(RankingEntry::position).toList());
        assertEquals(2, rows.get(0).tiebreak().badges());
        assertEquals(1, rows.get(1).tiebreak().badges());
    }

    @Test
    @DisplayName("Las insignias pesan antes que los ejercicios superados")
    void badgesComeBeforeCompletedExercises() {
        UUID withBadge = enroll(cohort, 300, true);
        UUID withExercises = enroll(cohort, 300, true);
        award(cohort, withBadge);
        List<UUID> nodes = createNodes(cohort, 2);
        complete(withExercises, nodes.get(0));
        complete(withExercises, nodes.get(1));

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(withBadge, rows.get(0).studentId());
    }

    @Test
    @DisplayName("No cuentan las insignias dadas de baja ni las de otra cohorte")
    void onlyCurrentAwardsOfTheCohortCount() {
        UUID student = enroll(cohort, 300, true);
        BadgeAwardEntity removed = award(cohort, student);
        removed.softDelete();
        badgeAwards.saveAndFlush(removed);
        award(UUID.randomUUID(), student);

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(0, rows.get(0).tiebreak().badges());
    }

    @Test
    void progressRestartsAtEachThresholdAndEndsAtMaxLevel() {
        when(pars.levelCurve()).thenReturn(List.of(new ParLevel(1, 0), new ParLevel(2, 250), new ParLevel(3, 600)));
        enroll(cohort, 250, true);
        enroll(cohort, 425, true);
        enroll(cohort, 600, true);

        List<RankingRow> rows = ranking.staffView(cohort).rows();
        assertNull(rows.get(0).stats().levelProgressPct());
        assertEquals(50, rows.get(1).stats().levelProgressPct());
        assertEquals(0, rows.get(2).stats().levelProgressPct());
    }

    @Test
    @DisplayName("La fila trae nivel, insignias, ejercicios y el criterio que resolvió el empate")
    void rowsCarryStatsAndTheTiebreakCriterion() {
        UUID winner = enroll(cohort, 600, true);
        UUID loser = enroll(cohort, 600, true);
        UUID alone = enroll(cohort, 100, true);
        award(cohort, winner);
        complete(loser, createNodes(cohort, 1).get(0));

        StaffRankingView view = ranking.staffView(cohort);

        RankingRow first = view.rows().get(0);
        assertEquals(winner, first.studentId());
        assertEquals(2, first.stats().level());
        assertEquals(20, first.stats().levelProgressPct());
        assertEquals(1, first.stats().badges());
        assertEquals(0, first.stats().completedExercises());
        assertEquals(RankingTiebreakCriterion.BADGES, first.stats().tiebreak());
        assertEquals(RankingTiebreakCriterion.BADGES, view.rows().get(1).stats().tiebreak());
        assertEquals(1, view.rows().get(1).stats().completedExercises());
        assertEquals(alone, view.rows().get(2).studentId());
        assertEquals(1, view.rows().get(2).stats().level());
        assertEquals(20, view.rows().get(2).stats().levelProgressPct());
        assertNull(view.rows().get(2).stats().tiebreak());
    }

    @Test
    @DisplayName("Las vidas perdidas viajan sin dato, nunca como cero (P-28)")
    void lostLivesTravelAsUnavailable() throws Exception {
        UUID me = enroll(cohort, 300, true);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);

        assertNull(view.me().stats().lostLives());
        assertTrue(objectMapper.writeValueAsString(view).contains("\"lost_lives\":null"));
    }

    @Test
    @DisplayName("Porcentaje de obligatorios: superados sobre los desafíos obligatorios de la cohorte")
    void mandatoryPassedPercentage() {
        UUID half = enroll(cohort, 300, true);
        UUID none = enroll(cohort, 200, true);
        List<UUID> mandatory = createNodes(cohort, 2, true);
        UUID optional = createNodes(cohort, 1, false).get(0);
        complete(half, mandatory.get(0));
        complete(none, optional);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(50, view.rows().get(0).stats().mandatoryPassedPct());
        assertEquals(1, view.rows().get(0).stats().mandatoryPassed());
        assertEquals(2, view.rows().get(0).stats().mandatoryTotal());
        assertEquals(0, view.rows().get(1).stats().mandatoryPassedPct());
        assertEquals(0, view.rows().get(1).stats().mandatoryPassed());
        assertEquals(2, view.rows().get(1).stats().mandatoryTotal());
    }

    @Test
    @DisplayName("Sin desafíos obligatorios en la cohorte, el porcentaje es 100")
    void mandatoryPercentageIsFullWithoutMandatoryChallenges() {
        UUID me = enroll(cohort, 300, true);

        assertEquals(100, ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null).me().stats().mandatoryPassedPct());
        assertEquals(0, ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null).me().stats().mandatoryTotal());
    }

    @Test
    @DisplayName("Si Backoffice no responde, el ranking se arma igual y el nivel queda sin dato")
    void rankingSurvivesWithoutTheLevelCurve() {
        UUID me = enroll(cohort, 300, true);
        when(pars.levelCurve()).thenThrow(new ParUnavailableException("Backoffice caído"));

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);

        assertEquals(1, view.me().position());
        assertNull(view.me().stats().level());
        assertNull(view.me().stats().levelProgressPct());
    }

    @Test
    @DisplayName("Un obligatorio no disponible no cuenta en el porcentaje: no se puede hacer")
    void unavailableMandatoryChallengesDoNotCount() {
        UUID done = enroll(cohort, 300, true);
        UUID pending = enroll(cohort, 200, true);
        List<UUID> mandatory = createNodes(cohort, 2, true);
        complete(done, mandatory.get(0));
        complete(pending, mandatory.get(1));
        graph.updateAvailability(mandatory.get(1), false);

        StaffRankingView view = ranking.staffView(cohort);

        assertTrue(view.availableGroups().isEmpty());
        assertEquals(100, view.rows().get(0).stats().mandatoryPassedPct());
        assertEquals(0, view.rows().get(1).stats().mandatoryPassedPct());
    }

    private BadgeAwardEntity award(UUID courseCohortId, UUID studentId) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(courseCohortId);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(BadgeCriterion.MIN_XP);
        badge.setCriterionValue(500);
        badge.setIconCode("generic_star");
        UUID badgeId = badges.saveAndFlush(badge).getId();
        return badgeAwards.saveAndFlush(BadgeAwardEntity.builder().courseCohortId(courseCohortId)
                .studentId(studentId).badgeId(badgeId).awardedAt(Instant.now()).build());
    }

    private List<UUID> createNodes(UUID courseCohortId, int amount) {
        return createNodes(courseCohortId, amount, false);
    }

    private List<UUID> createNodes(UUID courseCohortId, int amount, boolean mandatory) {
        UUID section = graph.createSection(courseCohortId, new SectionRequest("Unidad " + UUID.randomUUID(), 1)).id();
        List<UUID> nodes = new ArrayList<>();
        for (int order = 1; order <= amount; order++) {
            nodes.add(graph.createNode(section, new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Desafío " + order,order,UUID.randomUUID(),mandatory,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id());
        }
        return nodes;
    }

    private void complete(UUID studentId, UUID nodeId) {
        completedNodes.saveAndFlush(CompletedNodeEntity.builder().studentId(studentId).nodeId(nodeId).build());
    }

    private List<UUID> enrollTwelve() {
        List<UUID> students = new ArrayList<>();
        for (int xp = 100; xp <= 1200; xp += 100) {
            students.add(enroll(cohort, xp, true));
        }
        return students;
    }

    private UUID enroll(UUID courseCohortId, long totalXp, boolean active) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseCohortId);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setActive(active);
        enrollment.setTotalXp(totalXp);
        studentCourses.saveAndFlush(enrollment);
        return enrollment.getStudentId();
    }

    @Test
    @DisplayName("Promedio de mejores notas: dos intentos 40 y 90 del mismo desafío cuentan 90 (T-45.11, D1)")
    void averageOfBestScoresCalculatesMaxPerChallenge() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohortId);
        roadmap.setName("Roadmap-Scores");
        roadmap.setPrimary(true);
        roadmap = roadmaps.saveAndFlush(roadmap);

        UUID studentA = UUID.randomUUID();
        UUID studentB = UUID.randomUUID();
        UUID challenge1 = UUID.randomUUID();
        UUID challenge2 = UUID.randomUUID();

        // Intento 1 de A en challenge1: score 40
        recordMovement(cohortId, roadmap.getId(), studentA, challenge1, 100, 40);
        // Intento 2 de A en challenge1: score 90 (debe tomar 90)
        recordMovement(cohortId, roadmap.getId(), studentA, challenge1, 100, 90);
        // Intento 1 de A en challenge2: score 80 (debe tomar 80)
        recordMovement(cohortId, roadmap.getId(), studentA, challenge2, 100, 80);
        // Intento con score null: se ignora
        recordMovement(cohortId, roadmap.getId(), studentA, UUID.randomUUID(), 100, null);

        // Estudiante B: un solo desafío con score 70
        recordMovement(cohortId, roadmap.getId(), studentB, challenge1, 100, 70);

        List<Object[]> rows = movements.findAverageBestScoresByStudent(List.of(roadmap.getId()));
        assertEquals(2, rows.size());

        Map<UUID, Double> scoreMap = new HashMap<>();
        for (Object[] row : rows) {
            UUID id = row[0] instanceof UUID u ? u : UUID.fromString(String.valueOf(row[0]));
            scoreMap.put(id, ((Number) row[1]).doubleValue());
        }

        // A: (90 + 80) / 2 = 85.0
        assertEquals(85.0, scoreMap.get(studentA), 0.001);
        // B: 70.0
        assertEquals(70.0, scoreMap.get(studentB), 0.001);
    }

    @Test
    @DisplayName("El promedio usa la nota rectificada vigente del mismo intento")
    void averageUsesCurrentRectifiedScorePerAttempt() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setName("Roadmap-Rectification-Score");
        roadmap.setPrimary(true);
        roadmap = roadmaps.saveAndFlush(roadmap);
        UUID student = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID attempt = UUID.randomUUID();
        UUID node = UUID.randomUUID();
        movements.saveAndFlush(scoreRevision(roadmap.getId(), student, challenge, attempt, node, 1, 90));
        movements.saveAndFlush(scoreRevision(roadmap.getId(), student, challenge, attempt, node, 2, 40));

        List<Object[]> rows = movements.findAverageBestScoresByStudent(List.of(roadmap.getId()));

        assertEquals(1, rows.size());
        assertEquals(student.toString(), String.valueOf(rows.getFirst()[0]));
        assertEquals(40.0, ((Number) rows.getFirst()[1]).doubleValue(), 0.001);
    }

    private XpMovementEntity scoreRevision(UUID roadmapId, UUID studentId, UUID challengeId, UUID attemptId,
                                           UUID nodeId, int revision, int score) {
        return XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(cohort)
                .studentId(studentId).challengeId(challengeId).roadmapId(roadmapId)
                .nodeId(nodeId).attemptId(attemptId).resultRevision(revision).status("APPROVED")
                .attemptNumber(1).countedInCourse(true).xp(revision == 1 ? 100 : -60).score(score)
                .postPassRepeat(false).build();
    }

    @Test
    @DisplayName("Ranking en modo SCORE: ordena por promedio desc, alumno sin notas al final (T-45.11, D2, D4)")
    void rankingInScoreModeOrdersByAverageBestScore() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohortId);
        roadmap.setName("Roadmap-Score-Mode");
        roadmap.setPrimary(true);
        roadmap.setRankingOrder(RankingOrder.SCORE);
        roadmap = roadmaps.saveAndFlush(roadmap);

        // Ana: 1000 XP pero promedio 60
        UUID ana = enroll(cohortId, 1000, true);
        recordMovement(cohortId, roadmap.getId(), ana, UUID.randomUUID(), 1000, 60);

        // Beto: 200 XP pero promedio 90
        UUID beto = enroll(cohortId, 200, true);
        recordMovement(cohortId, roadmap.getId(), beto, UUID.randomUUID(), 200, 90);

        // Carlos: 500 XP pero sin ninguna nota (null)
        UUID carlos = enroll(cohortId, 500, true);

        StaffRankingView staffView = ranking.staffView(cohortId);

        assertEquals(RankingOrder.SCORE, staffView.rankingOrder());
        assertEquals(roadmap.getId(), staffView.roadmapId());
        assertEquals(3, staffView.rows().size());

        // 1° puesto: Beto (nota 90.0)
        assertEquals(beto, staffView.rows().get(0).studentId());
        assertEquals(1, staffView.rows().get(0).position());
        assertEquals(90.0, staffView.rows().get(0).stats().avgScore(), 0.001);

        // 2° puesto: Ana (nota 60.0)
        assertEquals(ana, staffView.rows().get(1).studentId());
        assertEquals(2, staffView.rows().get(1).position());
        assertEquals(60.0, staffView.rows().get(1).stats().avgScore(), 0.001);

        // 3° puesto: Carlos (sin nota -> avg_score null, al final)
        assertEquals(carlos, staffView.rows().get(2).studentId());
        assertEquals(3, staffView.rows().get(2).position());
        assertNull(staffView.rows().get(2).stats().avgScore());
    }

    @Test
    @DisplayName("Cambiar ranking_order de XP a SCORE cambia el orden de la misma cohorte (T-45.11)")
    void changingRankingOrderChangesCohortRankingOrder() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohortId);
        roadmap.setName("Roadmap-Dynamic-Order");
        roadmap.setPrimary(true);
        roadmap.setRankingOrder(RankingOrder.XP);
        roadmap = roadmaps.saveAndFlush(roadmap);

        UUID ana = enroll(cohortId, 1000, true);
        recordMovement(cohortId, roadmap.getId(), ana, UUID.randomUUID(), 1000, 50);

        UUID beto = enroll(cohortId, 200, true);
        recordMovement(cohortId, roadmap.getId(), beto, UUID.randomUUID(), 200, 95);

        // En modo XP: Ana 1° (1000 XP), Beto 2° (200 XP)
        StaffRankingView viewXp = ranking.staffView(cohortId);
        assertEquals(RankingOrder.XP, viewXp.rankingOrder());
        assertEquals(ana, viewXp.rows().get(0).studentId());
        assertEquals(beto, viewXp.rows().get(1).studentId());

        // Cambiar ajuste a SCORE
        roadmap.setRankingOrder(RankingOrder.SCORE);
        roadmaps.saveAndFlush(roadmap);

        // En modo SCORE: Beto 1° (promedio 95.0), Ana 2° (promedio 50.0)
        StaffRankingView viewScore = ranking.staffView(cohortId);
        assertEquals(RankingOrder.SCORE, viewScore.rankingOrder());
        assertEquals(beto, viewScore.rows().get(0).studentId());
        assertEquals(ana, viewScore.rows().get(1).studentId());
    }

    @Test
    void dashboardComparisonUsesActiveCourseRosterAndTheExactOwnPercentile() throws Exception {
        UUID course = UUID.randomUUID();
        UUID own = enroll(course, 400, true);
        enroll(course, 100, true);
        enroll(course, 200, true);
        enroll(course, 300, true);
        enroll(course, 0, true);
        enroll(course, 9000, false);
        enroll(UUID.randomUUID(), 8000, true);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(course), own, null, null);
        assertEquals(200.0, view.comparison().courseAverage().xpAverage());
        assertEquals(200.0, view.comparison().courseAverage().xpMedian());
        assertEquals(view.me().percentile(), view.comparison().courseAverage().percentile());
        var json = objectMapper.readTree(objectMapper.writeValueAsString(view));
        assertEquals(200.0, json.path("course_average").path("xp_average").asDouble());
        assertEquals("AVAILABLE", json.path("course_average_status").asText());
        assertFalse(json.has("comparison"));
        StaffRankingView staff = ranking.staffView(course);
        assertEquals(200.0, staff.comparison().courseAverage().xpAverage());
        assertNull(staff.comparison().courseAverage().percentile());
        assertEquals(staff.comparison(), staff.withStatus(com.utn.tpi.roadmap.models.RankingDataStatus.STALE).comparison());
    }

    @Test
    void dashboardSuppressesSmallSamplesAndReportsEmptyCohorts() throws Exception {
        UUID course = UUID.randomUUID();
        UUID own = enroll(course, 100, true);
        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(course), own, null, null);
        assertNull(view.comparison().courseAverage());
        var json = objectMapper.readTree(objectMapper.writeValueAsString(view));
        assertTrue(json.path("course_average").isNull());
        assertEquals("INSUFFICIENT_SAMPLE", json.path("course_average_status").asText());
        assertEquals("NO_DATA", ranking.staffView(UUID.randomUUID()).comparison().status());
    }

    private void recordMovement(UUID courseCohortId, UUID roadmapId, UUID studentId, UUID challengeId,
                                long xp, Integer score) {
        movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(courseCohortId)
                .roadmapId(roadmapId)
                .studentId(studentId)
                .challengeId(challengeId)
                .xp(xp)
                .score(score)
                .countedInCourse(true)
                .build());
    }
}
