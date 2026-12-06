package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests de {@code XpHistoryController} como endpoint de producto (issue #349):
 * responde 200 sin perfil dev, verifica reglas de autorización, serialización en snake_case,
 * orden estable con desempate por id y tope de tamaño de página 200.
 */
@SpringBootTest
@Import(XpHistoryControllerTest.FixedOwnershipConfig.class)
@SuppressWarnings("PMD.CommentSize")
class XpHistoryControllerTest {

    private static final String API = "/api/roadmap";

    /** Doble fijo de dueño de cohorte (T-22.1, hallazgo 2), por defecto dueño. */
    @TestConfiguration
    static class FixedOwnershipConfig {

        /** @return el doble fijo, primario sobre el cliente HTTP real */
        @Bean
        @Primary
        CohortOwnershipClient fixedOwnership() {
            return new FixedOwnershipClient();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CohortOwnershipClient ownership;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID otherStudent = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ((FixedOwnershipClient) ownership).setOwner(true);
    }

    @Test
    void studentCanReadOwnHistory() throws Exception {
        mvc.perform(history(course, student).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());
    }

    @Test
    void studentCannotReadAnotherStudentsHistory() throws Exception {
        mvc.perform(history(course, otherStudent).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownSortPropertyIsABadRequest() throws Exception {
        mvc.perform(history(course, student).param("sort", "foo,asc").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("XP_HISTORY_SORT_UNKNOWN"))
                .andExpect(jsonPath("$.params.order").value("foo"));
    }

    @Test
    void ownHistoryReportsTheInvalidSortWithoutChangingStoredXp() throws Exception {
        long before = movements.count();

        mvc.perform(get(API + "/courses/" + course + "/students/me/xp-history")
                        .param("sort", "foo,desc").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("XP_HISTORY_SORT_UNKNOWN"))
                .andExpect(jsonPath("$.params.order").value("foo"));

        assertThat(movements.count()).isEqualTo(before);
    }

    @Test
    void invalidSecondarySortIsAlsoReportedToTheClient() throws Exception {
        mvc.perform(history(course, student).param("sort", "xp,desc", "foo,asc")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("XP_HISTORY_SORT_UNKNOWN"))
                .andExpect(jsonPath("$.params.order").value("foo"));
    }

    @Test
    void whitelistedSortPropertyIsAccepted() throws Exception {
        mvc.perform(history(course, student).param("sort", "xp,asc").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());
    }

    @Test
    void ownerProfessorCanReadTheStudentsHistory() throws Exception {
        mvc.perform(history(course, otherStudent).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk());
    }

    /** T-22.1, hallazgo 2: un profesor ajeno al curso no ve el historial de XP. */
    @Test
    void foreignProfessorCannotReadTheStudentsHistory() throws Exception {
        ((FixedOwnershipClient) ownership).setOwner(false);

        mvc.perform(history(course, otherStudent).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanReadAnyStudentsHistory() throws Exception {
        mvc.perform(history(course, otherStudent).with(actingAs(Roles.ADMIN, professor)))
                .andExpect(status().isOk());
    }

    @Test
    void gestorCanReadAnyStudentsHistoryEvenIfNotOwner() throws Exception {
        ((FixedOwnershipClient) ownership).setOwner(false);

        mvc.perform(history(course, otherStudent).with(actingAs(Roles.GESTOR, UUID.randomUUID())))
                .andExpect(status().isOk());
    }

    @Test
    void studentCanReadOwnHistoryViaMeRoute() throws Exception {
        mvc.perform(get(API + "/courses/" + course + "/students/me/xp-history")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());
    }

    @Test
    void nonStudentCannotAccessMeRoute() throws Exception {
        mvc.perform(get(API + "/courses/" + course + "/students/me/xp-history")
                        .with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void serializesAllNewFieldsInSnakeCase() throws Exception {
        UUID targetStudent = UUID.randomUUID();
        UUID targetCourse = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(targetCourse);
        roadmap.setName("Roadmap Test");
        roadmap.setPrimary(true);
        roadmap = roadmaps.saveAndFlush(roadmap);
        UUID roadmapId = roadmap.getId();

        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad Test");
        section.setSortOrder(1);
        section = sections.saveAndFlush(section);
        UUID sectionId = section.getId();

        movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(targetCourse)
                .studentId(targetStudent)
                .attemptId(attemptId)
                .challengeId(challengeId)
                .nodeId(nodeId)
                .sectionId(sectionId)
                .roadmapId(roadmapId)
                .xp(50L)
                .countedInCourse(true)
                .resultRevision(1)
                .previousResultRevision(null)
                .postPassRepeat(false)
                .status("APPROVED")
                .attemptNumber(2)
                .score(80)
                .maxScore(100)
                .requiredMinimumsMet(true)
                .build());

        mvc.perform(history(targetCourse, targetStudent).with(actingAs(Roles.STUDENT, targetStudent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id_attempt").value(attemptId.toString()))
                .andExpect(jsonPath("$.data[0].challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data[0].node_id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data[0].section_id").value(sectionId.toString()))
                .andExpect(jsonPath("$.data[0].roadmap_id").value(roadmapId.toString()))
                .andExpect(jsonPath("$.data[0].xp").value(50))
                .andExpect(jsonPath("$.data[0].counted_in_course").value(true))
                .andExpect(jsonPath("$.data[0].result_revision").value(1))
                .andExpect(jsonPath("$.data[0].previous_result_revision").value(nullValue()))
                .andExpect(jsonPath("$.data[0].post_pass_repeat").value(false))
                .andExpect(jsonPath("$.data[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.data[0].attempt_number").value(2))
                .andExpect(jsonPath("$.data[0].score").value(80))
                .andExpect(jsonPath("$.data[0].max_score").value(100))
                .andExpect(jsonPath("$.data[0].required_minimums_met").value(true))
                .andExpect(jsonPath("$.data[0].recorded_at").isNotEmpty());
    }

    @Test
    void pageSizeIsClampedToMax200() throws Exception {
        mvc.perform(history(course, student).param("size", "300")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.page_size").value(200));
    }

    @Test
    void stableSortWithIdTiebreaker() throws Exception {
        UUID sortStudent = UUID.randomUUID();
        UUID sortCourse = UUID.randomUUID();

        XpMovementEntity m1 = movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(sortCourse)
                .studentId(sortStudent)
                .challengeId(UUID.randomUUID())
                .xp(10L)
                .countedInCourse(true)
                .build());

        XpMovementEntity m2 = movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(sortCourse)
                .studentId(sortStudent)
                .challengeId(UUID.randomUUID())
                .xp(20L)
                .countedInCourse(true)
                .build());

        Instant fixedInstant = Instant.parse("2026-10-27T10:00:00Z");
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE id IN (?, ?)",
                Timestamp.from(fixedInstant), m1.getId(), m2.getId());

        List<UUID> orderedIds = jdbc.queryForList(
                "SELECT id FROM xp_movement WHERE id IN (?, ?) ORDER BY id DESC",
                UUID.class, m1.getId(), m2.getId());
        UUID higherId = orderedIds.get(0);
        UUID lowerId = orderedIds.get(1);
        long higherXp = higherId.equals(m1.getId()) ? 10L : 20L;
        long lowerXp = lowerId.equals(m1.getId()) ? 10L : 20L;

        // Default sort: recordedAt DESC, id DESC -> higherId comes first
        mvc.perform(history(sortCourse, sortStudent).with(actingAs(Roles.STUDENT, sortStudent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].xp").value(higherXp))
                .andExpect(jsonPath("$.data[1].xp").value(lowerXp));

        // Explicit id ASC sort: lowerId comes first
        mvc.perform(history(sortCourse, sortStudent).param("sort", "id,asc")
                        .with(actingAs(Roles.STUDENT, sortStudent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].xp").value(lowerXp))
                .andExpect(jsonPath("$.data[1].xp").value(higherXp));
    }

    @Test
    void softDeletedMovementsAreExcluded() throws Exception {
        UUID delStudent = UUID.randomUUID();
        UUID delCourse = UUID.randomUUID();

        XpMovementEntity active = movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(delCourse)
                .studentId(delStudent)
                .challengeId(UUID.randomUUID())
                .xp(100L)
                .countedInCourse(true)
                .build());

        XpMovementEntity deleted = movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(delCourse)
                .studentId(delStudent)
                .challengeId(UUID.randomUUID())
                .xp(200L)
                .countedInCourse(true)
                .build());
        deleted.softDelete();
        movements.saveAndFlush(deleted);

        mvc.perform(history(delCourse, delStudent).with(actingAs(Roles.STUDENT, delStudent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].xp").value(100L));
    }

    /** Tres movimientos mensuales; devuelve el alumno y el curso para consultarlos. */
    private UUID[] studentWithMonthlyMovements() {
        UUID periodStudent = UUID.randomUUID();
        UUID periodCourse = UUID.randomUUID();
        movementAt(periodCourse, periodStudent, "2026-08-01T00:00:00Z", 10L);
        movementAt(periodCourse, periodStudent, "2026-09-01T00:00:00Z", 20L);
        movementAt(periodCourse, periodStudent, "2026-10-01T00:00:00Z", 30L);
        return new UUID[] {periodCourse, periodStudent};
    }

    private void movementAt(UUID courseId, UUID studentId, String recordedAt, long xp) {
        XpMovementEntity saved = movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(courseId)
                .studentId(studentId)
                .challengeId(UUID.randomUUID())
                .xp(xp)
                .countedInCourse(true)
                .build());
        jdbc.update("UPDATE xp_movement SET recorded_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse(recordedAt)), saved.getId());
    }

    @Test
    void withoutFromAndToTheWholeHistoryIsReturned() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.pagination.total_items").value(3));
    }

    @Test
    void fromIsInclusiveAndToIsExclusive() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00Z")
                        .param("to", "2026-10-01T00:00:00Z").with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].xp").value(20))
                .andExpect(jsonPath("$.pagination.total_items").value(1));
    }

    @Test
    void eachBoundCanBeUsedAlone() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00Z")
                        .with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.total_items").value(2))
                .andExpect(jsonPath("$.data[0].xp").value(30))
                .andExpect(jsonPath("$.data[1].xp").value(20));

        mvc.perform(history(ids[0], ids[1]).param("to", "2026-10-01T00:00:00Z")
                        .with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.total_items").value(2))
                .andExpect(jsonPath("$.data[0].xp").value(20))
                .andExpect(jsonPath("$.data[1].xp").value(10));
    }

    @Test
    void totalsCountOnlyThePeriodAcrossPages() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00Z").param("size", "1")
                        .with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.pagination.total_items").value(2))
                .andExpect(jsonPath("$.pagination.total_pages").value(2));
    }

    @Test
    void theBoundsAreReadWithTheirOffset() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        // 2026-09-01T00:00-03:00 is 03:00Z: the movement at 00:00Z falls before it.
        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00-03:00")
                        .param("to", "2026-10-01T00:00:00-03:00").with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].xp").value(30));
    }

    @Test
    void ownHistoryRouteAlsoFiltersByPeriod() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(get(API + "/courses/" + ids[0] + "/students/me/xp-history")
                        .param("from", "2026-09-01T00:00:00Z").param("to", "2026-10-01T00:00:00Z")
                        .with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].xp").value(20))
                .andExpect(jsonPath("$.pagination.total_items").value(1));
    }

    @Test
    void staffReadsAStudentsHistoryByPeriod() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("to", "2026-09-01T00:00:00Z")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].xp").value(10));
    }

    @Test
    void aPeriodWithoutMovementsIsAnEmptyPage() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "2027-01-01T00:00:00Z")
                        .with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total_items").value(0));
    }

    @Test
    void fromNotBeforeToIsABadRequest() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-10-01T00:00:00Z")
                        .param("to", "2026-09-01T00:00:00Z").with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("XP_HISTORY_RANGE_INVALID"))
                .andExpect(jsonPath("$.params.from").value("2026-10-01T00:00:00Z"))
                .andExpect(jsonPath("$.params.to").value("2026-09-01T00:00:00Z"));

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00Z")
                        .param("to", "2026-09-01T00:00:00Z").with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("XP_HISTORY_RANGE_INVALID"));
    }

    @Test
    void anUnparseableBoundIsABadRequest() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "ayer").with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isBadRequest());
    }

    @Test
    void thePeriodDoesNotOpenAnotherStudentsHistory() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00Z")
                        .with(actingAs(Roles.STUDENT, otherStudent)))
                .andExpect(status().isForbidden());
    }

    @Test
    void thePeriodIsScopedToTheRequestedStudentAndCohort() throws Exception {
        UUID[] ids = studentWithMonthlyMovements();
        UUID otherStudent = UUID.randomUUID();
        UUID otherCourse = UUID.randomUUID();
        movementAt(ids[0], otherStudent, "2026-09-15T00:00:00Z", 999L);
        movementAt(otherCourse, ids[1], "2026-09-15T00:00:00Z", 888L);

        mvc.perform(history(ids[0], ids[1]).param("from", "2026-09-01T00:00:00Z")
                        .param("to", "2026-10-01T00:00:00Z").with(actingAs(Roles.STUDENT, ids[1])))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].xp").value(20))
                .andExpect(jsonPath("$.pagination.total_items").value(1));
    }

    private static MockHttpServletRequestBuilder history(UUID courseId, UUID studentId) {
        return get(API + "/courses/" + courseId + "/students/" + studentId + "/xp-history");
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
