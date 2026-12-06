package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CallbackTriggerRequest;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.CorrectionRequest;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

/**
 * The development correction stub queues a submission once, signs the exact bytes it
 * forwards to the Challenge callback, and reports a failed callback without losing the
 * pending request.
 */
class CorrectionStubControllerTest {

    /** Shared secret the callback signature is verified against. */
    private static final String SECRET = "test-secret";
    /** Callback path the local stub server answers. */
    private static final String CALLBACK_PATH = "/api/intentos/%s/resultado";

    /** Local server standing in for the Challenge callback endpoint. */
    private HttpServer server;
    /** Callback URL used by the stub under test. */
    private String callbackUrl;
    /** Status the local server answers with. */
    private final AtomicInteger callbackStatus = new AtomicInteger(200);
    /** Body the local server received. */
    private final AtomicReference<byte[]> callbackBody = new AtomicReference<>();
    /** Signature header the local server received. */
    private final AtomicReference<String> callbackSignature = new AtomicReference<>();

    private CorrectionStubController controller;

    @BeforeEach
    void startCallbackServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/callback", exchange -> {
            callbackBody.set(exchange.getRequestBody().readAllBytes());
            callbackSignature.set(
                    exchange.getRequestHeaders().getFirst("X-Correction-Signature"));
            byte[] response = "handled".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(callbackStatus.get(), response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        callbackUrl = "http://127.0.0.1:" + server.getAddress().getPort()
                + "/callback/" + CALLBACK_PATH;

        controller = new CorrectionStubController(new ObjectMapper());
        ReflectionTestUtils.setField(controller, "callbackUrlTemplate", callbackUrl);
        ReflectionTestUtils.setField(controller, "signatureSecret", SECRET);
    }

    @AfterEach
    void stopCallbackServer() {
        server.stop(0);
    }

    @Test
    void signatureChangesWhenTheCallbackBodyChanges() {
        byte[] firstBody = "{\"nota\":60.0}".getBytes(StandardCharsets.UTF_8);
        byte[] secondBody = "{\"nota\":61.0}".getBytes(StandardCharsets.UTF_8);

        String firstSignature = CorrectionStubController.sign(firstBody, SECRET);
        String secondSignature = CorrectionStubController.sign(secondBody, SECRET);

        assertThat(firstSignature).isNotEqualTo(secondSignature);
    }

    @Test
    void aSecondSubmissionOfTheSameAttemptIsRefusedWhileTheFirstIsPending() {
        UUID attemptId = UUID.randomUUID();

        ResponseEntity<Void> first = controller.submitForCorrection(requestFor(attemptId));
        ResponseEntity<Void> second = controller.submitForCorrection(requestFor(attemptId));

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void triggeringAnAttemptThatWasNeverSubmittedAnswersNotFound() {
        ResponseEntity<String> response =
                controller.triggerCallback(UUID.randomUUID(), trigger(new BigDecimal("80.0")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("No correction request is pending");
    }

    @Test
    void aTriggeredCallbackIsSignedOverTheSentBytesAndClearsThePendingRequest() {
        UUID attemptId = UUID.randomUUID();
        controller.submitForCorrection(requestFor(attemptId));

        ResponseEntity<String> response =
                controller.triggerCallback(attemptId, trigger(new BigDecimal("88.5")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("handled");
        assertThat(callbackBody.get()).isNotNull();
        String body = new String(callbackBody.get(), StandardCharsets.UTF_8);
        assertThat(body).contains("\"nota\":88.5");
        assertThat(body).contains("\"clave_idempotencia\":\"idem-" + attemptId + "\"");
        assertThat(callbackSignature.get())
                .isEqualTo(CorrectionStubController.sign(callbackBody.get(), SECRET));

        ResponseEntity<String> second =
                controller.triggerCallback(attemptId, trigger(new BigDecimal("88.5")));
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aRefusedCallbackKeepsTheRequestPendingForTheNextTrigger() {
        UUID attemptId = UUID.randomUUID();
        controller.submitForCorrection(requestFor(attemptId));
        callbackStatus.set(HttpStatus.CONFLICT.value());

        ResponseEntity<String> refused =
                controller.triggerCallback(attemptId, trigger(new BigDecimal("55.0")));

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        callbackStatus.set(HttpStatus.OK.value());
        ResponseEntity<String> retried =
                controller.triggerCallback(attemptId, trigger(new BigDecimal("55.0")));

        assertThat(retried.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void anUnreachableCallbackAnswersBadGatewayInsteadOfPropagatingTheClientError() throws IOException {
        UUID attemptId = UUID.randomUUID();
        controller.submitForCorrection(requestFor(attemptId));
        ReflectionTestUtils.setField(
                controller, "callbackUrlTemplate", urlOnClosedPort() + "/" + CALLBACK_PATH);

        ResponseEntity<String> response =
                controller.triggerCallback(attemptId, trigger(new BigDecimal("70.0")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody()).contains("has not responded yet");
    }

    private String urlOnClosedPort() throws IOException {
        try (ServerSocket closed = new ServerSocket(0)) {
            return "http://127.0.0.1:" + closed.getLocalPort();
        }
    }

    private CorrectionRequest requestFor(UUID attemptId) {
        return new CorrectionRequest(
                attemptId, "THEORETICAL", "content-ref", "idem-" + attemptId);
    }

    private CallbackTriggerRequest trigger(BigDecimal score) {
        return new CallbackTriggerRequest(score, null, null);
    }
}
