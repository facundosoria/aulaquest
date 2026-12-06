package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.io.IOException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.http.MockHttpInputMessage;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Bounded streaming-body tests for chunked requests without Content-Length. */
class AssessmentBatchBodyLimitAdviceTest {

    private static final long CON204_BATCH_BYTES = 1_048_576L;

    @Test
    void allowsBodyAtTheConfiguredLimit() throws Exception {
        AssessmentBatchBodyLimitAdvice advice = adviceWithLimit(64L);
        MockHttpInputMessage message = new MockHttpInputMessage(new byte[64]);

        assertDoesNotThrow(() -> advice.beforeBodyRead(message, batchBodyParameter(), AssessmentBatch.class, null)
                .getBody().readAllBytes());
    }

    @Test
    void rejectsChunkedBodyAsSoonAsItExceedsTheConfiguredLimit() throws Exception {
        AssessmentBatchBodyLimitAdvice advice = adviceWithLimit(64L);
        MockHttpInputMessage message = new MockHttpInputMessage(new byte[65]);

        assertThrows(AssessmentRequestBodyTooLargeException.class,
                () -> advice.beforeBodyRead(message, batchBodyParameter(), AssessmentBatch.class, null)
                        .getBody().readAllBytes());
    }

    @Test
    void defaultLimitKeepsTheCon204MegabyteContract() throws Exception {
        AssessmentBatchBodyLimitAdvice advice = new AssessmentBatchBodyLimitAdvice(
                new AssessmentIngestionProperties(CON204_BATCH_BYTES, 500, 262_144L));

        MockHttpInputMessage atLimit = new MockHttpInputMessage(new byte[(int) CON204_BATCH_BYTES]);
        assertDoesNotThrow(() -> advice.beforeBodyRead(atLimit, batchBodyParameter(), AssessmentBatch.class, null)
                .getBody().readAllBytes());

        MockHttpInputMessage aboveLimit = new MockHttpInputMessage(new byte[(int) CON204_BATCH_BYTES + 1]);
        assertThrows(AssessmentRequestBodyTooLargeException.class,
                () -> advice.beforeBodyRead(aboveLimit, batchBodyParameter(), AssessmentBatch.class, null)
                        .getBody().readAllBytes());
    }

    private AssessmentBatchBodyLimitAdvice adviceWithLimit(long maxBatchBytes) {
        return new AssessmentBatchBodyLimitAdvice(
                new AssessmentIngestionProperties(maxBatchBytes, 500, maxBatchBytes));
    }

    private MethodParameter batchBodyParameter() throws NoSuchMethodException {
        Method method = AssessmentBatchController.class.getMethod(
                "append", AssessmentBatch.class, SessionPrincipal.class);
        return new MethodParameter(method, 0);
    }
}
