package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyAnswered;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end integration test for {@link SurveyIngestionService} under PostgreSQL RLS
 * executing with an unprivileged application role.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("SurveyIngestionService under row level security with non-superuser role")
class SurveyIngestionServiceRlsIntegrationTest {

    private static final String APP_ROLE = "survey_ingestion_app_it";
    private static final String COURSE = "CURS-SURVEY-RLS";

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final SurveyIngestionService surveyIngestionService;
    private final SurveySummaryRepository surveySummaryRepository;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate writeTransaction;

    SurveyIngestionServiceRlsIntegrationTest(SurveyIngestionService surveyIngestionService,
                                            SurveySummaryRepository surveySummaryRepository,
                                            JdbcTemplate jdbcTemplate,
                                            PlatformTransactionManager transactionManager) {
        this.surveyIngestionService = surveyIngestionService;
        this.surveySummaryRepository = surveySummaryRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.writeTransaction = new TransactionTemplate(transactionManager);
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DO $$ BEGIN "
                + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + APP_ROLE + "') THEN "
                + "CREATE ROLE " + APP_ROLE + " NOLOGIN NOSUPERUSER NOBYPASSRLS; "
                + "END IF; END $$");
        jdbcTemplate.execute("GRANT USAGE ON SCHEMA reporting, administration TO " + APP_ROLE);
        jdbcTemplate.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES "
                + "IN SCHEMA reporting, administration TO " + APP_ROLE);
        jdbcTemplate.update("DELETE FROM reporting.survey_summary WHERE course_id = ?", COURSE);
    }

    @Test
    @DisplayName("record executes native upsert with SpEL under non-superuser role and persists answer")
    void record_nonSuperuser_persistsAnswerUnderRls() {
        // GIVEN: answer to ingest for a course under RLS
        SurveyAnswered answer = new SurveyAnswered(COURSE, SurveyDimension.COURSE, 5, false)
                .withOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN: recorded inside a transaction switched to non-superuser role
        writeTransaction.executeWithoutResult(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE " + APP_ROLE);
            surveyIngestionService.record(answer);
        });

        // THEN: answer was persisted and five_stars was incremented
        Optional<SurveySummary> summary = surveySummaryRepository.findByCourseIdAndDimension(COURSE,
                SurveyDimension.COURSE);
        assertTrue(summary.isPresent());
        assertEquals(1, summary.get().getFiveStars());
    }

    @Test
    @DisplayName("an answer of another organization never adds to the survey summary of an existing course")
    void record_courseOwnedByAnotherOrganization_leavesTheSummaryUntouched() {
        // GIVEN a summary of the first organization, written without row level security in the way
        surveyIngestionService.record(new SurveyAnswered(COURSE, SurveyDimension.COURSE, 5, false)
                .withOrganizationId(TestOrganizations.ORGANIZATION_ID));

        // WHEN an answer of another organization names the same course
        surveyIngestionService.record(new SurveyAnswered(COURSE, SurveyDimension.COURSE, 5, false)
                .withOrganizationId(TestOrganizations.OTHER_ORGANIZATION_ID));

        // THEN the counters and the owner of the row are those of the first organization
        Optional<SurveySummary> summary = surveySummaryRepository.findByCourseIdAndDimension(COURSE,
                SurveyDimension.COURSE);
        assertTrue(summary.isPresent());
        assertEquals(1, summary.get().getFiveStars());
        assertEquals(TestOrganizations.ORGANIZATION_ID, summary.get().getOrganizationId());
    }
}
