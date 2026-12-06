package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #201 - Los dos alcances de la cola de correccion: sin {@code cohortId} solo los contenidos propios sin curso,
 * con {@code cohortId} la cola del curso para quien es docente de el.
 *
 * <p>Fija la decision de no tomar por defecto los cursos del profesor: la cola personal no le pregunta nada a Cursos,
 * y un contenido de curso solo aparece pidiendolo con su curso.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
@Transactional
class PendingQueueScopeIntegrationTest {

    private static final String PENDING = "/api/theoretical-challenge/corrections/pending";
    private static final String PENDING_COUNT = PENDING + "/count";
    private static final String COHORT_ID = "cohortId";
    private static final String INCLUDE_GRADED = "include_graded";
    private static final String TEACHER = "00000000-0000-4000-8000-000000000201";
    private static final String STRANGER = "00000000-0000-4000-8000-000000000202";
    private static final String STUDENT = "00000000-0000-4000-8000-000000000203";
    private static final String PROFESSOR_ROLE = "PROFESSOR";
    private static final UUID COURSE = UUID.fromString("00000000-0000-4000-8000-0000000002c0");
    private static final BigDecimal POINTS = new BigDecimal("100.00");

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ContentRepository contents;
    @Autowired
    private ItemRepository items;
    @Autowired
    private EvaluationRepository evaluations;
    @Autowired
    private EvaluationItemRepository details;
    @Autowired
    private ManualCorrectionRepository corrections;
    @Autowired
    private TestPermissions users;
    @MockitoBean
    private G02Port courses;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("Issue #201: sin cohortId la cola trae lo propio sin curso y no el contenido del curso, sin consultar "
            + "a Cursos")
    void withoutCohortIdTheQueueOnlyHasContentWithoutCourse() throws Exception {
        final ManualCorrectionEntity personal = seed(null);
        final ManualCorrectionEntity inCourse = seed(COURSE);

        as(get(PENDING), TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].correction_id").value(personal.getId().toString()));
        as(get(PENDING).param(INCLUDE_GRADED, "true"), TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].correction_id").value(personal.getId().toString()));
        as(get(PENDING_COUNT), TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].content_id").value(contentOf(personal).toString()));

        verifyNoInteractions(courses);
        assertCourseQueueHas(inCourse);
    }

    @Test
    @DisplayName("Issue #201: con cohortId el docente del curso ve la respuesta del curso en la cola, en la cola con "
            + "corregidas y en el conteo")
    void withCohortIdTheTeacherSeesTheCourseQueue() throws Exception {
        final ManualCorrectionEntity inCourse = seed(COURSE);

        assertCourseQueueHas(inCourse);
        as(get(PENDING_COUNT).param(COHORT_ID, COURSE.toString()), TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].content_id").value(contentOf(inCourse).toString()))
                .andExpect(jsonPath("$[0].pending").value(1));
    }

    @Test
    @DisplayName("Issue #201: con cohortId quien no es docente del curso recibe 403 en la cola y en el conteo; "
            + "sin cohortId, una cola vacia")
    void aStrangerToTheCourseIsRejected() throws Exception {
        seed(COURSE);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(STRANGER)))
                .thenReturn(Optional.empty());

        as(get(PENDING).param(COHORT_ID, COURSE.toString()), STRANGER).andExpect(status().isForbidden())
                .andExpect(content().string(containsString(CourseBankGuard.REJECTION)));
        as(get(PENDING_COUNT).param(COHORT_ID, COURSE.toString()), STRANGER).andExpect(status().isForbidden());
        as(get(PENDING), STRANGER).andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    /**
     * La cola del curso, con y sin las corregidas, trae la respuesta del curso a su docente.
     *
     * @param inCourse la respuesta del contenido del curso
     * @throws Exception si la llamada falla
     */
    private void assertCourseQueueHas(final ManualCorrectionEntity inCourse) throws Exception {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, UUID.fromString(TEACHER)))
                .thenReturn(Optional.of(new CohortMembership(COURSE, CohortRole.PROFESSOR, true, true)));
        as(get(PENDING).param(COHORT_ID, COURSE.toString()), TEACHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].correction_id").value(inCourse.getId().toString()));
        as(get(PENDING).param(COHORT_ID, COURSE.toString()).param(INCLUDE_GRADED, "true"), TEACHER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].correction_id").value(inCourse.getId().toString()));
    }

    private ResultActions as(final MockHttpServletRequestBuilder request, final String userId) throws Exception {
        users.account(UUID.fromString(userId), TestOrganizations.PRIMARY, PROFESSOR_ROLE);
        return mvc.perform(request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, PROFESSOR_ROLE));
    }

    private UUID contentOf(final ManualCorrectionEntity correction) {
        final EvaluationItemEntity detail = details.findById(correction.getEvaluationItemId()).orElseThrow();
        return evaluations.findById(detail.getEvaluationId()).orElseThrow().getContentId();
    }

    /**
     * Arma un contenido del profesor con una respuesta abierta que espera su nota.
     *
     * @param course el curso del contenido, o {@code null} para uno propio sin curso
     * @return la respuesta en la cola
     */
    private ManualCorrectionEntity seed(final UUID course) {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("Enunciado de la cola", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explicar\"}",
                "{\"rubric\":\"Fundamentar\"}", now);
        final var version = items.saveAndFlush(item).getLatestVersion();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, now);
        content.setCourseCohortId(course);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        content.addItem(version, 1, POINTS);
        final ContentEntity saved = contents.saveAndFlush(content);
        final EvaluationEntity evaluation = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(saved.getId()).contentVersion(1).studentId(STUDENT)
                .status(EvaluationStatus.PENDING).correction("DEFERRED").createdAt(now)
                .answersSnapshot("[{\"item_version_id\":" + version.getId()
                        + ",\"response\":{\"answer\":\"Texto respondido\"}}]").build());
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                saved.getItems().getFirst().getId(), POINTS, null));
        return corrections.saveAndFlush(new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), now));
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
