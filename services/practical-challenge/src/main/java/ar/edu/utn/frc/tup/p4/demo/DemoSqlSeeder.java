package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Seeds one SQL challenge of each kind (query, data change, definition) and an open attempt of the demo student
 * for each, when both the demo mode and {@code app.sql.enabled} are on. With the SQL switch off it is not even
 * created, so nothing is seeded. The challenges go through the regular services, like a professor's: the row is
 * created and its template, the example folder of the exercise, is committed to the in-memory Git provider. The
 * attempts are inline, so no repository is generated for them and no external service is reached. Running it
 * twice is harmless.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = {"app.demo.enabled", "app.sql.enabled"}, havingValue = "true")
public final class DemoSqlSeeder implements ApplicationRunner {

    /**
     * Message of the commit that stores the template.
     */
    private static final String COMMIT_MESSAGE = "Demo SQL challenge template";

    /**
     * Organization of the seeded demo data. It is an explicit demo seed value,
     * never a production default or a fallback for real rows.
     */
    private static final UUID DEMO_ORGANIZATION_ID =
            UUID.fromString(DemoMode.ORGANIZATION_ID);

    /**
     * Creates the challenge rows.
     */
    private final PracticalChallengeService challengeService;

    /**
     * Commits the templates to the in-memory Git provider.
     */
    private final WorkspaceService workspaceService;

    /**
     * Workspace Git properties, for the editor root.
     */
    private final WorkspaceGitProperties gitProperties;

    /**
     * Reads the provisioning state of the seeded challenges.
     */
    private final PracticalChallengeJpaRepository challenges;

    /**
     * Opens the attempts.
     */
    private final AttemptService attemptService;

    /** Reads the actual demo branch map before seeding through authoring CAS. */
    private final TemplateRefReader refReader;

    /** Stamps the explicit demo tenant on the challenge row created by this seed. */
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        String editorRoot = gitProperties.getEditorRoot();
        for (DemoSqlExercises.Exercise exercise : DemoSqlExercises.ALL) {
            seed(exercise, editorRoot);
        }
    }

    private void seed(DemoSqlExercises.Exercise exercise, String editorRoot) {
        challengeService.create(PracticalChallengeRequest.builder()
                .challengeId(exercise.challengeId())
                .title(exercise.title())
                .statement(exercise.statement())
                .difficulty(Difficulty.BASIC)
                .type(ChallengeType.SQL_QUERY)
                .language(ProgrammingLanguage.SQL)
                .courseId(DemoMode.COURSE_ID)
                .build(), DemoMode.PROFESSOR_ID);
        // Only the row this seed just created is stamped; pre-existing rows are never attributed.
        jdbcTemplate.update("update practical_challenges set organization_id = ? where practical_challenge_id = ?",
                DEMO_ORGANIZATION_ID, exercise.challengeId());
        DemoReadiness.await(challenges, exercise.challengeId());
        workspaceService.syncTemplate(exercise.challengeId(), DemoMode.PROFESSOR_ID,
                exercise.templateFiles(editorRoot), List.of(), COMMIT_MESSAGE,
                "demo-sql-seed", refReader.readBranchRefs(exercise.challengeId()).refs());
        attemptService.start(AttemptCreateRequest.builder()
                .attemptId(exercise.attemptId())
                .practicalChallengeId(exercise.challengeId())
                .studentId(DemoMode.STUDENT_ID)
                .courseCohortId(DemoMode.COHORT_ID)
                .courseId(DemoMode.COURSE_ID)
                .build(), DemoMode.STUDENT_ID);
        log.info("[demo] Seeded SQL challenge {} ({}); open the attempt {} with GET .../attempts/{}/sql",
                exercise.challengeId(), exercise.directory(), exercise.attemptId(), exercise.attemptId());
    }
}
