package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import lombok.RequiredArgsConstructor;


import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Use cases behind the demo endpoints. The challenge is read from the
 * template the seeder committed to the in-memory provider, and the attempt
 * goes through the regular {@link AttemptService}, which provisions its
 * repository in that same provider.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoService {

    /**
     * Path segment of the public test cases.
     */
    private static final String PUBLIC_TESTS_SEGMENT = "/tests/public/";

    /**
     * Path segment of the starter files.
     */
    private static final String STARTER_SEGMENT = "/starter/";

    /**
     * Path of the statement under the editor root.
     */
    private static final String STATEMENT_FILE = "/consigna.md";

    /**
     * Extension of a JUnit test source, the form the public tests are authored in.
     */
    private static final String TEST_SOURCE_EXTENSION = ".java";

    /**
     * Reads the challenge template.
     */
    private final WorkspaceService workspaceService;

    /**
     * Starts the attempts.
     */
    private final AttemptService attemptService;

    /**
     * Workspace Git properties, for the editor root.
     */
    private final WorkspaceGitProperties gitProperties;

    /**
     * Submits the solution of a scenario, like the front does.
     */
    private final SubmitService submitService;

    /**
     * Private API prefix, to build the path of a correction.
     */
    @Value("${app.api.private-path}")
    private String privatePath;

    /**
     * Describes the demo principal.
     * @return the demo session
     */
    public DemoSessionResponse session() {
        return new DemoSessionResponse(DemoMode.STUDENT_ID, DemoMode.COURSE_ID, DemoMode.COHORT_ID,
                DemoMode.CHALLENGE_ID, "STUDENT");
    }

    /**
     * Reads the demo challenge from its template.
     * @return statement, starter files and public tests
     */
    public DemoChallengeResponse challenge() {
        String editorRoot = editorRoot();
        List<WorkspaceFile> files = workspaceService.getTemplateFiles(
                DemoMode.CHALLENGE_ID, DemoMode.PROFESSOR_ID, null);
        String statement = files.stream()
                .filter(file -> file.path().endsWith(STATEMENT_FILE))
                .map(WorkspaceFile::content)
                .findFirst()
                .orElse("");
        List<DemoChallengeResponse.StarterFile> starterFiles = files.stream()
                .filter(file -> file.path().contains(editorRoot + STARTER_SEGMENT))
                .map(file -> new DemoChallengeResponse.StarterFile(file.path(), file.content()))
                .toList();
        List<DemoChallengeResponse.PublicTest> publicTests = files.stream()
                .filter(file -> file.path().contains(editorRoot + PUBLIC_TESTS_SEGMENT)
                        && file.path().endsWith(TEST_SOURCE_EXTENSION))
                .map(this::toPublicTest)
                .toList();
        return new DemoChallengeResponse(DemoMode.CHALLENGE_ID, DemoMode.CHALLENGE_TITLE, statement,
                starterFiles, publicTests);
    }

    /**
     * Starts an attempt of the demo student on the demo challenge.
     * @return the attempt started
     */
    public AttemptResponse startAttempt() {
        return attemptService.start(AttemptCreateRequest.builder()
                .attemptId(UUID.randomUUID().toString())
                .practicalChallengeId(DemoMode.CHALLENGE_ID)
                .studentId(DemoMode.STUDENT_ID)
                .courseCohortId(DemoMode.COHORT_ID)
                .courseId(DemoMode.COURSE_ID)
                .llmAllowed(true)
                .build(), DemoMode.STUDENT_ID);
    }

    /**
     * Lists the ready-made solutions, each written to trigger a kind of feedback.
     * @return the scenarios with their files
     */
    public List<DemoScenarioResponse> scenarios() {
        return DemoScenarios.all().stream()
                .map(scenario -> new DemoScenarioResponse(scenario.id(), scenario.title(), scenario.description(),
                        scenario.expectedFeedback(), List.of(starterFileOf(scenario))))
                .toList();
    }

    /**
     * Starts an attempt, submits a scenario's solution for it and leaves it corrected.
     * @param scenarioId id of the scenario
     * @return the attempt, ready to read its correction
     * @throws ResponseStatusException 404 when the scenario does not exist
     */
    public DemoScenarioRunResponse runScenario(String scenarioId) {
        DemoScenarios.Scenario scenario = DemoScenarios.find(scenarioId).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown demo scenario " + scenarioId));
        String attemptId = startAttempt().getId();
        submitService.submit(attemptId, DemoMode.STUDENT_ID, List.of(scenario.file(editorRoot())));
        return new DemoScenarioRunResponse(scenario.id(), attemptId, correctionPathOf(attemptId));
    }

    private DemoChallengeResponse.StarterFile starterFileOf(DemoScenarios.Scenario scenario) {
        WorkspaceFile file = scenario.file(editorRoot());
        return new DemoChallengeResponse.StarterFile(file.path(), file.content());
    }

    private String correctionPathOf(String attemptId) {
        return privatePath + "/attempts/" + attemptId + "/correction";
    }

    private String editorRoot() {
        String configured = gitProperties.getEditorRoot();
        return configured == null || configured.isBlank() ? "template" : configured;
    }

    /**
     * Lists a public JUnit test source by its name. The cases are code now, so the
     * input and the expected output are not listed here.
     * @param file the test source
     * @return the public test, named after its file
     */
    private DemoChallengeResponse.PublicTest toPublicTest(WorkspaceFile file) {
        String name = file.path().substring(file.path().lastIndexOf('/') + 1);
        return new DemoChallengeResponse.PublicTest(
                name.substring(0, name.length() - TEST_SOURCE_EXTENSION.length()), "", "");
    }
}
