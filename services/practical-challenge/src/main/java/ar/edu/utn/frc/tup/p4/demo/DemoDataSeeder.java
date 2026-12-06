package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.parameters.ParameterCache;
import ar.edu.utn.frc.tup.p4.parameters.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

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
 * Seeds the demo challenge on startup through the regular services, so it goes
 * through the same path a professor's challenge does: the row is created and
 * its template (statement, starter, public tests) is committed to the
 * in-memory Git provider. Running it twice is harmless.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public final class DemoDataSeeder implements ApplicationRunner {

    /**
     * Message of the commit that stores the template.
     */
    private static final String COMMIT_MESSAGE = "Demo challenge template";

    /**
     * Organization of the seeded demo data. It is an explicit demo seed value,
     * never a production default or a fallback for real rows.
     */
    private static final UUID DEMO_ORGANIZATION_ID =
            UUID.fromString(DemoMode.ORGANIZATION_ID);

    /**
     * Creates the challenge row.
     */
    private final PracticalChallengeService challengeService;

    /**
     * Commits the template to the in-memory Git provider.
     */
    private final WorkspaceService workspaceService;

    /**
     * Workspace Git properties, for the editor root.
     */
    private final WorkspaceGitProperties gitProperties;

    /**
     * Reads the provisioning state of the seeded challenge.
     */
    private final PracticalChallengeJpaRepository challenges;

    /** Reads the actual demo branch map before seeding through authoring CAS. */
    private final TemplateRefReader refReader;

    /** Stamps the explicit demo tenant on the seeded challenge. */
    private final JdbcTemplate jdbcTemplate;

    /** Publishes the demo-only organization parameter used by inline answers. */
    private final ParameterCache parameterCache;

    @Override
    public void run(ApplicationArguments args) {
        parameterCache.update(DEMO_ORGANIZATION_ID, ParameterCatalog.MAX_WRITTEN_ANSWER_KEY,
                JsonNodeFactory.instance.numberNode(ParameterCatalog.MAX_WRITTEN_ANSWER_DEFAULT), 1);
        challengeService.create(PracticalChallengeRequest.builder()
                .challengeId(DemoMode.CHALLENGE_ID)
                .title(DemoMode.CHALLENGE_TITLE)
                .statement(DemoChallengeContent.STATEMENT)
                .difficulty(Difficulty.BASIC)
                .type(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS)
                .language(ProgrammingLanguage.JAVA)
                .courseId(DemoMode.COURSE_ID)
                .build(), DemoMode.PROFESSOR_ID);
        jdbcTemplate.update("update practical_challenges set organization_id = ? where practical_challenge_id = ?",
                DEMO_ORGANIZATION_ID, DemoMode.CHALLENGE_ID);
        DemoReadiness.await(challenges, DemoMode.CHALLENGE_ID);
        String editorRoot = gitProperties.getEditorRoot();
        if (editorRoot == null || editorRoot.isBlank()) {
            editorRoot = "template";
        }
        workspaceService.syncTemplate(DemoMode.CHALLENGE_ID, DemoMode.PROFESSOR_ID,
                DemoChallengeContent.templateFiles(editorRoot), List.of(), COMMIT_MESSAGE,
                "demo-seed", refReader.readBranchRefs(DemoMode.CHALLENGE_ID).refs());
        log.info("[demo] Seeded challenge {} for student {} in course {} (cohort {})", DemoMode.CHALLENGE_ID,
                DemoMode.STUDENT_ID, DemoMode.COURSE_ID, DemoMode.COHORT_ID);
    }
}
