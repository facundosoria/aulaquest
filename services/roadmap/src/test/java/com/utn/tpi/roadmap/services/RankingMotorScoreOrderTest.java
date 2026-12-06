package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.accounting.LostLivesClient;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.motor.MotorGradesUnavailableException;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.RankingMotorScores.ChallengeScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ranking por notas con la nota del Motor ({@code app.ranking.score-source=MOTOR}):
 * el orden, el puesto y la nota de cada fila salen del Motor, cruzados con las
 * matrículas por {@code student_id}; si el Motor no responde, el ranking usa la
 * nota local y sale DEGRADED.
 */
@SpringBootTest(properties = "app.ranking.score-source=MOTOR")
class RankingMotorScoreOrderTest {

    @Autowired
    private RankingService ranking;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private XpMovementRepository movements;

    /** Lector de notas del Motor: su alcance y su cruce se prueban en RankingMotorScoresTest. */
    @MockitoBean
    private RankingMotorScores motorScores;

    /** Vidas perdidas sin falla, para que DEGRADED solo pueda venir del Motor. */
    @MockitoBean
    private LostLivesClient lostLives;

    /** Curva PAR-09 sin falla, por lo mismo. */
    @MockitoBean
    private ParCatalogClient pars;

    /** Perfiles públicos completos para aislar el estado de los datos del Motor. */
    @MockitoBean
    private UserProfilesClient profiles;

    /** Alcance fijo de las notas: el lector está simulado. */
    private static final ChallengeScope SCOPE = new ChallengeScope(Set.of(UUID.randomUUID()), Set.of());

    private final UUID cohort = UUID.randomUUID();

    private UUID ana;
    private UUID beto;
    private UUID carlos;

    @BeforeEach
    void cohortRankedByScore() {
        when(pars.levelCurve()).thenReturn(List.of(new ParLevel(1, 0), new ParLevel(2, 500)));
        when(lostLives.lostLivesOf(any())).thenReturn(Map.of());
        when(motorScores.enabled()).thenReturn(true);
        // Antes de salir a la red (por ámbito) y dentro de la foto (por roadmaps ya leídos).
        when(motorScores.challengeScopeOf(any(XpScope.class), any())).thenReturn(SCOPE);
        lenient().when(motorScores.challengeScopeOf(anyList(), any())).thenReturn(SCOPE);
        RoadmapEntity roadmap = primaryRoadmap(RankingOrder.SCORE);
        // Nota local: Beto 90, Ana 60, Carlos sin nota.
        ana = enroll(1000);
        record(roadmap, ana, 1000, 60);
        beto = enroll(200);
        record(roadmap, beto, 200, 90);
        carlos = enroll(500);
    }

    @Test
    @DisplayName("El profesor ve el orden y la nota del Motor; quien no tiene nota en el Motor va al final")
    void staffRanksByTheMotorGrade() {
        when(motorScores.scoresOf(any(), any())).thenReturn(Map.of(carlos, 95.0, ana, 70.0));

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(List.of(carlos, ana, beto), view.rows().stream().map(RankingRow::studentId).toList());
        assertEquals(List.of(1, 2, 3), view.rows().stream().map(RankingRow::position).toList());
        assertEquals(95.0, view.rows().get(0).stats().avgScore(), 0.001);
        assertEquals(70.0, view.rows().get(1).stats().avgScore(), 0.001);
        assertNull(view.rows().get(2).stats().avgScore());
    }

    @Test
    @DisplayName("El alumno ve el mismo puesto que el profesor, con el dato FRESH")
    void studentSeesTheSamePlace() {
        when(motorScores.scoresOf(any(), any())).thenReturn(Map.of(carlos, 95.0, ana, 70.0));
        when(profiles.profilesOf(anyList())).thenReturn(Map.of(
                carlos, new UserProfile(carlos, "Carlos", null, null, null),
                ana, new UserProfile(ana, "Ana", null, null, null),
                beto, new UserProfile(beto, "Beto", null, null, null)));

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), ana, null, null);

        assertEquals(2, view.me().position());
        assertEquals(70.0, view.me().stats().avgScore(), 0.001);
        assertEquals(RankingDataStatus.FRESH, view.dataStatus());
    }

    @Test
    @DisplayName("Motor caído: orden por la nota local y DEGRADED, nunca 'sin notas'")
    void unavailableMotorFallsBackToTheLocalGrade() {
        when(motorScores.scoresOf(any(), any())).thenThrow(new MotorGradesUnavailableException("caído"));

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), beto, null, null);

        assertEquals(1, view.me().position());
        assertEquals(90.0, view.me().stats().avgScore(), 0.001);
        assertEquals(RankingDataStatus.DEGRADED, view.dataStatus());
    }

    @Test
    @DisplayName("Si el alcance cambia entre el pedido y la foto, se descarta la nota del Motor y sale DEGRADED")
    void changedScopeDiscardsTheMotorGrade() {
        ChallengeScope changed = new ChallengeScope(Set.of(UUID.randomUUID()), Set.of());
        when(motorScores.challengeScopeOf(anyList(), any())).thenReturn(changed);
        when(motorScores.scoresOf(any(), any())).thenReturn(Map.of(carlos, 95.0, ana, 70.0));

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), beto, null, null);

        assertEquals(1, view.me().position());
        assertEquals(90.0, view.me().stats().avgScore(), 0.001);
        assertEquals(RankingDataStatus.DEGRADED, view.dataStatus());
    }

    @Test
    @DisplayName("Un curso que ordena por XP no le pide notas al Motor")
    void xpOrderDoesNotAskTheMotor() {
        UUID xpCohort = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(xpCohort);
        roadmap.setName("Roadmap-XP");
        roadmap.setPrimary(true);
        roadmap.setRankingOrder(RankingOrder.XP);
        roadmaps.saveAndFlush(roadmap);
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(xpCohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setActive(true);
        enrollment.setTotalXp(100);
        studentCourses.saveAndFlush(enrollment);

        ranking.staffView(xpCohort);

        verify(motorScores, never()).scoresOf(any(), any());
    }

    @Test
    void scorePreviewUsesMotorForACourseRankedByXp() {
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(cohort).orElseThrow();
        roadmap.setRankingOrder(RankingOrder.XP);
        roadmaps.saveAndFlush(roadmap);
        when(motorScores.scoresOf(XpScope.ofCourse(cohort), SCOPE)).thenReturn(Map.of(carlos, 95.0, ana, 70.0));

        StudentRankingView view = ranking.preview(cohort, ana, new RankingSettings(RankingVisibility.COMPACT,
                RankingOrder.SCORE));

        verify(motorScores).scoresOf(XpScope.ofCourse(cohort), SCOPE);
        assertEquals(RankingOrder.SCORE, view.rankingOrder());
        assertEquals(2, view.me().position());
        assertEquals(70.0, view.me().stats().avgScore(), 0.001);
        assertEquals(RankingOrder.XP, ranking.settingsOf(cohort).order());
    }

    @Test
    void xpPreviewSkipsMotorForACourseRankedByScore() {
        StudentRankingView view = ranking.preview(cohort, ana, new RankingSettings(RankingVisibility.COMPACT,
                RankingOrder.XP));

        verify(motorScores, never()).scoresOf(any(), any());
        assertEquals(RankingOrder.XP, view.rankingOrder());
        assertEquals(1, view.me().position());
    }

    private RoadmapEntity primaryRoadmap(RankingOrder order) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setName("Roadmap-Motor-Score");
        roadmap.setPrimary(true);
        roadmap.setRankingOrder(order);
        return roadmaps.saveAndFlush(roadmap);
    }

    private UUID enroll(long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(cohort);
        enrollment.setStudentId(UUID.randomUUID());
        enrollment.setActive(true);
        enrollment.setTotalXp(totalXp);
        studentCourses.saveAndFlush(enrollment);
        return enrollment.getStudentId();
    }

    private void record(RoadmapEntity roadmap, UUID studentId, long xp, int score) {
        movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(cohort)
                .roadmapId(roadmap.getId())
                .studentId(studentId)
                .challengeId(UUID.randomUUID())
                .xp(xp)
                .score(score)
                .countedInCourse(true)
                .build());
    }
}
