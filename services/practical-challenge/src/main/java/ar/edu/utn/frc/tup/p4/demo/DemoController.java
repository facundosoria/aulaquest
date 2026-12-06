package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Thin entry points the demo front needs on top of the regular endpoints. The
 * rest of the flow (workspace files, sync, submit, correction, tutor chat)
 * reuses the existing controllers, which answer for the demo student without
 * a gateway thanks to {@link DemoIdentityFilter}.
 */
@RestController
@RequestMapping("${app.api.private-path}/demo")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoController {

    /**
     * Use cases behind the endpoints.
     */
    private final DemoService service;

    /**
     * Describes the demo principal and the seeded ids.
     * @return the demo session
     */
    @GetMapping("/session")
    public DemoSessionResponse session() {
        return service.session();
    }

    /**
     * Reads the demo challenge: statement, starter files and public tests.
     * The reserved tests are never part of the answer.
     * @return the demo challenge
     */
    @GetMapping("/challenge")
    public DemoChallengeResponse challenge() {
        return service.challenge();
    }

    /**
     * Starts a new attempt of the demo student on the demo challenge, with a
     * fake repository and no provisioning on any Git host.
     * @return the attempt started
     */
    @PostMapping("/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    public AttemptResponse startAttempt() {
        return service.startAttempt();
    }

    /**
     * Lists the ready-made solutions, each one written to trigger a kind of feedback.
     * @return the scenarios with the files to submit
     */
    @GetMapping("/scenarios")
    public List<DemoScenarioResponse> scenarios() {
        return service.scenarios();
    }

    /**
     * Runs a scenario: starts an attempt, submits the scenario's solution and
     * leaves the attempt corrected, ready for {@code GET /attempts/{id}/correction}.
     * @param scenarioId id of the scenario, as listed by {@link #scenarios()}
     * @return the attempt created and the path of its correction
     */
    @PostMapping("/scenarios/{scenarioId}/run")
    @ResponseStatus(HttpStatus.CREATED)
    public DemoScenarioRunResponse runScenario(@PathVariable String scenarioId) {
        return service.runScenario(scenarioId);
    }
}
