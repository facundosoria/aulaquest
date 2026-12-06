package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.accounting.InMemoryLostLivesClient;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU-25 (T-25.2): las vidas perdidas históricas de Accounting son el segundo
 * criterio de desempate del ranking (RF-RNK-11): a igual XP e insignias,
 * queda arriba quien perdió menos. Sin dato de Accounting el criterio es
 * neutro y nunca se informa un cero inventado.
 */
@SpringBootTest
class RankingLostLivesTest {

    /** XP de los alumnos empatados. */
    private static final long TIED_XP = 600;

    /** Servicio bajo prueba. */
    @Autowired
    private RankingService ranking;

    /** Matrículas reales. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Catálogo de insignias real. */
    @Autowired
    private BadgeRepository badges;

    /** Insignias otorgadas reales. */
    @Autowired
    private BadgeAwardRepository badgeAwards;

    /** Doble del lote de vidas perdidas de Accounting (mode=stub en los tests). */
    @Autowired
    private InMemoryLostLivesClient accounting;

    /** Cohorte del escenario, distinta en cada test. */
    private final UUID cohort = UUID.randomUUID();

    @BeforeEach
    @AfterEach
    void resetAccounting() {
        accounting.reset();
    }

    @Test
    @DisplayName("A igual XP e insignias, queda arriba quien perdió menos vidas")
    void fewerLostLivesRankHigher() {
        UUID careless = enroll(TIED_XP);
        UUID careful = enroll(TIED_XP);
        accounting.register(cohort, careless, 3);
        accounting.register(cohort, careful, 0);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(List.of(careful, careless), view.rows().stream().map(RankingRow::studentId).toList());
        assertEquals(List.of(1, 2), view.rows().stream().map(RankingRow::position).toList());
        assertEquals(0, view.rows().get(0).stats().lostLives());
        assertEquals(3, view.rows().get(1).stats().lostLives());
        assertEquals(RankingTiebreakCriterion.LOST_LIVES, view.rows().get(0).stats().tiebreak());
        assertEquals(RankingTiebreakCriterion.LOST_LIVES, view.rows().get(1).stats().tiebreak());
    }

    @Test
    @DisplayName("Las insignias pesan antes que las vidas perdidas")
    void badgesComeBeforeLostLives() {
        UUID withBadge = enroll(TIED_XP);
        UUID withoutBadge = enroll(TIED_XP);
        award(withBadge);
        accounting.register(cohort, withBadge, 5);
        accounting.register(cohort, withoutBadge, 0);

        List<RankingRow> rows = ranking.staffView(cohort).rows();

        assertEquals(withBadge, rows.get(0).studentId());
        assertEquals(5, rows.get(0).stats().lostLives());
        assertEquals(RankingTiebreakCriterion.BADGES, rows.get(0).stats().tiebreak());
    }

    @Test
    @DisplayName("Con las mismas vidas perdidas el empate sigue: comparten el puesto")
    void sameLostLivesKeepTheTie() {
        UUID first = enroll(TIED_XP);
        UUID second = enroll(TIED_XP);
        accounting.register(cohort, first, 2);
        accounting.register(cohort, second, 2);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(List.of(1, 1), view.rows().stream().map(RankingRow::position).toList());
        assertEquals(RankingTiebreakCriterion.SHARED, view.rows().get(0).stats().tiebreak());
    }

    @Test
    @DisplayName("Con Accounting caído el ranking se ve igual, el criterio queda neutro y el dato viaja sin valor")
    void rankingSurvivesAccountingDown() {
        UUID first = enroll(900);
        UUID tiedA = enroll(TIED_XP);
        UUID tiedB = enroll(TIED_XP);
        accounting.register(cohort, tiedA, 4);
        accounting.setUnavailable(true);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(3, view.totalEnrolled());
        assertEquals(first, view.rows().get(0).studentId());
        assertEquals(List.of(1, 2, 2), view.rows().stream().map(RankingRow::position).toList());
        assertTrue(view.rows().stream().allMatch(row -> row.stats().lostLives() == null));
        assertTrue(List.of(tiedA, tiedB).contains(view.rows().get(1).studentId()));
    }

    @Test
    @DisplayName("Si falta el dato de uno de los empatados, las vidas no desempatan a ese grupo: nadie gana por no tener dato")
    void missingDataNeverWinsTheTie() {
        UUID known = enroll(TIED_XP);
        UUID unknown = enroll(TIED_XP);
        accounting.register(cohort, known, 2);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(List.of(1, 1), view.rows().stream().map(RankingRow::position).toList());
        assertEquals(RankingTiebreakCriterion.SHARED, view.rows().get(0).stats().tiebreak());
        RankingRow knownRow = view.rows().stream().filter(row -> row.studentId().equals(known)).findFirst().orElseThrow();
        RankingRow unknownRow = view.rows().stream().filter(row -> row.studentId().equals(unknown)).findFirst().orElseThrow();
        assertEquals(2, knownRow.stats().lostLives());
        assertNull(unknownRow.stats().lostLives());
    }

    @Test
    @DisplayName("Un solo alumno sin cuenta apaga el criterio para todo su grupo, aunque se conozcan los demás")
    void oneMissingAccountNeutralizesTheWholeTieGroup() {
        UUID careless = enroll(TIED_XP);
        UUID careful = enroll(TIED_XP);
        enroll(TIED_XP);
        accounting.register(cohort, careless, 3);
        accounting.register(cohort, careful, 0);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(List.of(1, 1, 1), view.rows().stream().map(RankingRow::position).toList());
        assertTrue(view.rows().stream()
                .allMatch(row -> row.stats().tiebreak() == RankingTiebreakCriterion.SHARED));
    }

    @Test
    @DisplayName("El dato informado viaja aunque no haya ordenado: lost_lives es del alumno, tiebreak dice qué ordenó")
    void reportedLostLivesTravelEvenWhenTheyDidNotOrder() {
        UUID careless = enroll(TIED_XP);
        UUID careful = enroll(TIED_XP);
        enroll(TIED_XP);
        accounting.register(cohort, careless, 3);
        accounting.register(cohort, careful, 0);

        StaffRankingView view = ranking.staffView(cohort);

        RankingRow carelessRow = view.rows().stream()
                .filter(row -> row.studentId().equals(careless)).findFirst().orElseThrow();
        RankingRow carefulRow = view.rows().stream()
                .filter(row -> row.studentId().equals(careful)).findFirst().orElseThrow();
        assertEquals(3, carelessRow.stats().lostLives());
        assertEquals(0, carefulRow.stats().lostLives());
        assertTrue(carelessRow.stats().tiebreak() != RankingTiebreakCriterion.LOST_LIVES);
    }

    @Test
    @DisplayName("El dato faltante de un grupo no apaga el criterio en los demás grupos de empate")
    void missingDataOnlyNeutralizesItsOwnGroup() {
        UUID topCareless = enroll(900);
        UUID topCareful = enroll(900);
        enroll(TIED_XP);
        UUID lowKnown = enroll(TIED_XP);
        accounting.register(cohort, topCareless, 4);
        accounting.register(cohort, topCareful, 1);
        accounting.register(cohort, lowKnown, 0);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(topCareful, view.rows().get(0).studentId());
        assertEquals(topCareless, view.rows().get(1).studentId());
        assertEquals(List.of(1, 2, 3, 3), view.rows().stream().map(RankingRow::position).toList());
    }

    @Test
    @DisplayName("El ranking local no consulta a Accounting ni desempata por vidas: es el del camino de insignias")
    void localRankingNeverAsksAccounting() {
        UUID careless = enroll(TIED_XP);
        UUID careful = enroll(TIED_XP);
        accounting.register(cohort, careless, 3);
        accounting.register(cohort, careful, 0);

        List<RankingEntry> rows = ranking.localRankingOf(cohort);

        assertEquals(0, accounting.calls());
        assertEquals(List.of(1, 1), rows.stream().map(RankingEntry::position).toList());
    }

    @Test
    @DisplayName("Un alumno sin cuenta en Accounting no tiene dato: no se le inventa un cero")
    void studentWithoutAccountHasNoData() {
        UUID known = enroll(900);
        UUID unknown = enroll(500);
        accounting.register(cohort, known, 1);

        StaffRankingView view = ranking.staffView(cohort);

        assertEquals(1, view.rows().get(0).stats().lostLives());
        assertEquals(unknown, view.rows().get(1).studentId());
        assertNull(view.rows().get(1).stats().lostLives());
    }

    @Test
    @DisplayName("El alumno ve sus vidas perdidas y las de un compañero en la vista compacta")
    void studentViewCarriesLostLives() {
        UUID me = enroll(900);
        UUID other = enroll(500);
        accounting.register(cohort, me, 0);
        accounting.register(cohort, other, 2);

        StudentRankingView view = ranking.configuredStudentView(XpScope.ofCourse(cohort), me, null, null);

        assertEquals(0, view.me().stats().lostLives());
        assertEquals(2, view.list().get(1).stats().lostLives());
        assertEquals(other, view.list().get(1).studentId());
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

    private void award(UUID studentId) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(cohort);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(BadgeCriterion.MIN_XP);
        badge.setCriterionValue(500);
        badge.setIconCode("generic_star");
        UUID badgeId = badges.saveAndFlush(badge).getId();
        badgeAwards.saveAndFlush(BadgeAwardEntity.builder().courseCohortId(cohort)
                .studentId(studentId).badgeId(badgeId).awardedAt(Instant.now()).build());
    }
}
