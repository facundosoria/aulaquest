package ar.edu.utn.frc.tup.p4.services;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStep;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.kafka.KafkaEventPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The creation worker runs on a pool thread with no HTTP request: the actor and the organization
 * must come from the stored import, not from gateway headers that are no longer there.
 */
@SpringBootTest(properties = {
        "app.course-import.jobs.enabled=false",
        "spring.jpa.properties.hibernate.jdbc.time_zone=UTC"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CourseImportWorkerIntegrationTest {

    /** Section members of one LINK material: a plan with a single step Courses owns. */
    private static final String LINK_MATERIAL = ",\"materials\":[{\"ref\":\"m1\",\"type\":\"LINK\","
            + "\"title\":\"Guide\",\"url\":\"https://spring.io\"}]";

    /** A LINK material (Courses' step) and a GITHUB_REPO one (a github: step the client must report). */
    private static final String LINK_AND_GITHUB = ",\"materials\":[{\"ref\":\"m1\",\"type\":\"LINK\","
            + "\"title\":\"Guide\",\"url\":\"https://spring.io\"},{\"ref\":\"g1\",\"type\":\"GITHUB_REPO\","
            + "\"title\":\"Repo\",\"url\":\"https://github.com/a/b\"}]";

    /** Section members of one quiz only: a plan with a single quiz: step. */
    private static final String QUIZ_ONLY = ",\"quizzes\":[{\"ref\":\"qz1\",\"title\":\"Quiz\","
            + "\"questions\":[{\"text\":\"2+2?\",\"options\":[{\"text\":\"4\",\"correct\":true},"
            + "{\"text\":\"5\",\"correct\":false}]}]}]";

    @Autowired
    private CourseImportService service;

    @Autowired
    private CourseImportWorker worker;

    @Autowired
    private InstitutionRepository institutions;

    @Autowired
    private CourseBaseRepository bases;

    @Autowired
    private CohortImportRepository imports;

    @Autowired
    private CohortImportStepRepository importSteps;

    @Autowired
    private CourseCohortRepository cohorts;

    @Autowired
    private CourseSectionRepository sections;

    @Autowired
    private CourseCohortProfessorRepository professors;

    @MockitoBean
    private KafkaEventPublisher eventPublisher;

    @Test
    @Order(1)
    void createsTheCourseOnAPoolThreadWithoutARequest() throws Exception {
        UUID organization = TestOrganization.ID;
        UUID creator = UUID.randomUUID();
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
        UUID importId = UUID.randomUUID();
        String body = body(importId, base.getId());

        enqueueAs(organization, creator, body, List.of());
        SecurityContextHolder.clearContext();

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        CohortImport stored = imports.findById(importId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
        assertThat(stored.getCohortId()).isNotNull();
        assertThat(cohorts.findById(stored.getCohortId())).isPresent();
        assertThat(sections.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(stored.getCohortId()))
                .extracting(section -> section.getTitle())
                .contains("Unit one", "Basics");
    }

    @Test
    @Order(2)
    void keepsTheGestorRoleOfTheCreatorOnThePoolThread() throws Exception {
        UUID organization = TestOrganization.ID;
        UUID creator = UUID.randomUUID();
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
        UUID importId = UUID.randomUUID();
        String body = body(importId, base.getId());

        enqueueAs(organization, creator, body,
                List.of(new SimpleGrantedAuthority("ROLE_GESTOR")));
        SecurityContextHolder.clearContext();
        assertThat(imports.findById(importId).orElseThrow().getCreatorGestor()).isTrue();

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        CohortImport stored = imports.findById(importId).orElseThrow();
        assertThat(professors.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(
                stored.getCohortId(), creator))
                .get()
                .extracting(professor -> professor.getRole())
                .isEqualTo(CohortProfessorRole.GESTOR);
    }

    @Test
    @Order(3)
    void claimsAndRenewsTheLeaseWithTheJvmInUtc() {
        TimeZone previous = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        try {
            UUID organization = TestOrganization.ID;
            UUID creator = UUID.randomUUID();
            Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
            CourseBase base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
            UUID importId = UUID.randomUUID();
            enqueueAs(organization, creator, body(importId, base.getId()), List.of());
            SecurityContextHolder.clearContext();

            // The attendance clock is Cordoba (UTC-3): with the queue on LocalDateTime.now() this
            // import would only become claimable three hours later.
            assertThat(service.claimable(3, 3)).contains(importId);
            assertThat(service.claim(importId, worker.identity(), Duration.ofSeconds(60), 3)).isTrue();
            service.heartbeat(worker.identity(), Duration.ofSeconds(60), List.of(importId));

            CohortImport stored = imports.findById(importId).orElseThrow();
            assertThat(stored.getStatus()).isEqualTo(CohortImport.CREATING);
            assertThat(stored.getLockedBy()).isEqualTo(worker.identity());
            assertThat(stored.getLockedUntil()).isAfter(LocalDateTime.now(Clock.systemUTC()));
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test
    @Order(4)
    void anAgentImportWithOnlyCourseStepsStaysInProgressOnThePoolThread() throws Exception {
        UUID importId = UUID.randomUUID();
        enqueueAsAgent(importId, LINK_MATERIAL);

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        CohortImport stored = imports.findById(importId).orElseThrow();
        assertThat(stored.getCreatedByAgent()).isTrue();
        assertThat(stored.getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
        assertThat(stored.getMaterialIds()).containsKey("m1");
    }

    @Test
    @Order(5)
    void aHumanImportWithOnlyCourseStepsStaysInProgressForTheFrontend() throws Exception {
        UUID importId = UUID.randomUUID();
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
        enqueueAs(TestOrganization.ID, UUID.randomUUID(), body(importId, base.getId(), LINK_MATERIAL), List.of());
        SecurityContextHolder.clearContext();

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        CohortImport stored = imports.findById(importId).orElseThrow();
        assertThat(stored.getCreatedByAgent()).isFalse();
        assertThat(stored.getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
    }

    @Test
    @Order(6)
    void anImportWithPendingFilesIsNeverClosedAtCreation() throws Exception {
        UUID importId = UUID.randomUUID();
        // The agent guard refuses pending files; the service still never closes such an import.
        enqueueAsAgent(importId, LINK_MATERIAL + ",\"pending_files\":[{\"name\":\"notes.pdf\"}]");

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        assertThat(imports.findById(importId).orElseThrow().getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
    }

    @Test
    @Order(7)
    void anAgentImportWithAClientStepStaysInProgress() throws Exception {
        UUID importId = UUID.randomUUID();
        // The agent guard refuses GITHUB_REPO materials; the service still never closes such an import.
        enqueueAsAgent(importId, LINK_AND_GITHUB);

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        assertThat(imports.findById(importId).orElseThrow().getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
        assertThat(importSteps.findAllByImportIdOrderByStepKey(importId))
                .extracting(CohortImportStep::getStepKey, CohortImportStep::getStatus)
                .containsExactly(org.assertj.core.api.Assertions.tuple("github:g1", "PENDING"),
                        org.assertj.core.api.Assertions.tuple("material:m1", CourseImportService.COMPLETED));
    }

    @Test
    @Order(8)
    void anAgentImportWithOnlyQuizStepsStaysInProgress() throws Exception {
        UUID importId = UUID.randomUUID();
        enqueueAsAgent(importId, QUIZ_ONLY);

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        assertThat(imports.findById(importId).orElseThrow().getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
        assertThat(importSteps.findAllByImportIdOrderByStepKey(importId))
                .extracting(CohortImportStep::getStepKey, CohortImportStep::getStatus)
                .containsExactly(org.assertj.core.api.Assertions.tuple("quiz:qz1", CourseImportService.COMPLETED));
    }

    @Test
    @Order(9)
    void anAgentImportWithNoStepsStaysInProgressForTheTeacher() throws Exception {
        UUID importId = UUID.randomUUID();
        // Units and sections only: never closed at creation, the teacher's complete() closes it.
        enqueueAsAgent(importId, "");

        assertThat(service.claim(importId, worker.identity(), Duration.ofMinutes(1), 3)).isTrue();
        runOnAnotherThread(importId);

        CohortImport stored = imports.findById(importId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(CohortImport.IN_PROGRESS);
        assertThat(stored.getSectionIds()).containsKeys("u1", "u1s1");
        assertThat(importSteps.findAllByImportIdOrderByStepKey(importId)).isEmpty();
    }

    private void enqueueAsAgent(UUID importId, String sectionContent) {
        Institution institution = institutions.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = bases.save(TestOrganization.courseBase(institution, "Prog " + UUID.randomUUID(), null));
        AgentContext.set("claude-code");
        try {
            enqueueAs(TestOrganization.ID, UUID.randomUUID(), body(importId, base.getId(), sectionContent),
                    List.of());
        } finally {
            AgentContext.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private void enqueueAs(UUID organization, UUID creator, String body,
            List<SimpleGrantedAuthority> authorities) {
        OrganizationScope.withEventOrganization(organization, () -> {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(creator.toString(), null, authorities));
            service.enqueue(body);
        });
    }

    private void runOnAnotherThread(UUID importId) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            pool.submit(() -> worker.run(importId)).get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private static String body(UUID importId, UUID subjectId) {
        return body(importId, subjectId, "");
    }

    private static String body(UUID importId, UUID subjectId, String sectionContent) {
        String start = LocalDate.now().plusDays(10).toString();
        String end = LocalDate.now().plusDays(90).toString();
        return "{\"import_id\":\"" + importId + "\",\"payload\":{\"format\":\"tpi.course-create/v1\","
                + "\"subject\":{\"id\":\"" + subjectId + "\"},\"cohort\":{\"display_name\":\"Cohort "
                + UUID.randomUUID() + "\",\"start_date\":\"" + start + "\",\"end_date\":\"" + end
                + "\",\"modality\":\"VIRTUAL\"},\"units\":[{\"ref\":\"u1\",\"name\":\"Unit one\","
                + "\"sections\":[{\"ref\":\"u1s1\",\"name\":\"Basics\"" + sectionContent + "}]}]}}";
    }
}
