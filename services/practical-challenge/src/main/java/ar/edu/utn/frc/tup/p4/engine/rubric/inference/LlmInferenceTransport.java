package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

/** Transport-level request/response boundary; no route, scope or credential is prescribed here. */
@SuppressWarnings("PMD.CommentSize")
public interface LlmInferenceTransport {

    /**
     * Sends the exact retained entity body.
     * @param courseCohortId course context of the attempt
     * @param inferenceId idempotency identity
     * @param entityBody exact retained bytes
     * @return transport answer, never a grading decision
     */
    Response post(String courseCohortId, java.util.UUID inferenceId, String entityBody);

    /**
     * Reads the current state of an existing operation without invoking anything.
     * @param courseCohortId course context of the attempt
     * @param inferenceId existing operation
     * @return transport answer, never a grading decision
     */
    Response get(String courseCohortId, java.util.UUID inferenceId);

    /**
     * Cancels an operation that was not dispatched yet.
     * @param courseCohortId course context of the attempt
     * @param inferenceId existing operation
     * @return transport answer, never a grading decision
     */
    Response cancel(String courseCohortId, java.util.UUID inferenceId);

    /**
     * One transport answer.
     * @param status HTTP status
     * @param body response entity, maybe empty
     * @param retryAfterSeconds server guidance when present
     */
    record Response(int status, String body, Long retryAfterSeconds) {
    }
}
