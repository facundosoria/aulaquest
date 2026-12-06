package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Outbound client to the institutional calibration of T07: the profile, the
 * runs (/api/llm/admin/institutional-calibration/*) and the active evaluator
 * model they point to. The Backoffice keeps and computes nothing: it asks
 * T07. Never returns a fake result: failures raise
 * {@code LlmCalibrationException} with 502 (T07 refused the service token or
 * answered something unreadable) or 503 (unreachable or not configured).
 */
public interface LlmCalibrationClient {

    /**
     * Returns the institutional calibration profile (golden set and rubric).
     * T07 defines its schema as a free object, so it is returned as T07 sent it.
     *
     * @return the profile, or empty when T07 has none configured.
     */
    Optional<Map<String, Object>> findInstitutionalProfile();

    /**
     * Returns the institutional calibration runs. T07 defines each run as a
     * free object, so they are returned as T07 sent them, in its order.
     *
     * @return the runs; empty when T07 has none, never null.
     */
    List<Map<String, Object>> findRuns();

    /**
     * Returns one page of runs, asking T07 for just that page.
     * @param limit  runs per page, 1 to 100.
     * @param offset runs to skip, 0 or more.
     * @return the page runs in T07 order and the total across pages.
     */
    RunsPage findRunsPage(int limit, long offset);

    /**
     * Asks T07 to start an institutional calibration run. The request has no
     * body: T07 chooses the target model. It is never retried.
     *
     * @param idempotencyKey the Idempotency-Key of the ADMIN request; T07
     *                       requires it, so one is generated when missing.
     * @return the answer of T07 as it sent it; empty when it sent no body.
     */
    Map<String, Object> startRun(String idempotencyKey);

    /**
     * Returns one institutional calibration run with its errors by dimension,
     * as T07 sent it. Unlike the profile, a run T07 does not know is an error:
     * it raises {@code LlmCalibrationException} with 404.
     *
     * @param runId the run id in T07.
     * @return the run, never null.
     */
    Map<String, Object> findRun(UUID runId);

    /**
     * Returns the active evaluator model as T07 sent it, with its snake_case
     * keys ({@code id} is the deployment the runs point to).
     *
     * @return the active model, or empty when T07 has none.
     */
    Optional<Map<String, Object>> findActiveEvaluatorModel();

    /**
     * One page of runs as T07 sent them.
     *
     * @param items the runs of the page, never null.
     * @param total the runs across every page.
     */
    record RunsPage(List<Map<String, Object>> items, long total) {
    }
}
