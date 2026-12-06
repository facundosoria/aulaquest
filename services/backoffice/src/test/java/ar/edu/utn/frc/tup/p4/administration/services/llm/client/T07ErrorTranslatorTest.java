package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.provider.LlmProviderException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the mapping of T07 problem+json answers to the client exceptions (04-T1).
 */
@Tag("unit")
public class T07ErrorTranslatorTest {

    private T07ErrorTranslator translator;

    @BeforeEach
    void setUp() {
        translator = new T07ErrorTranslator(new ObjectMapper());
    }

    private static MockClientHttpResponse problem(int status, String body) {
        return new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), HttpStatusCode.valueOf(status));
    }

    @ParameterizedTest(name = "T07 {0} -> Backoffice {1}")
    @CsvSource({
        "400, 400", "422, 400", "404, 404", "409, 409",
        "401, 502", "403, 502", "405, 502", "500, 502", "502, 502",
        "429, 503", "503, 503", "504, 503"})
    @DisplayName("mapStatus never answers 500 nor forwards a 401 or 403 of T07")
    void mapStatus_upstreamStatus_mapsToBackofficeStatus(int upstream, int expected) {
        // GIVEN
        HttpStatusCode upstreamStatus = HttpStatusCode.valueOf(upstream);

        // WHEN
        HttpStatus mapped = T07ErrorTranslator.mapStatus(upstreamStatus);

        // THEN
        assertEquals(expected, mapped.value());
        assertNotEquals(HttpStatus.INTERNAL_SERVER_ERROR, mapped);
    }

    @Test
    @DisplayName("fromResponse copies the T07 detail of a 404 into the provider exception")
    void fromResponse_notFoundProblem_returnsProviderExceptionWithDetail() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(404,
                "{\"type\":\"https://llm/errors/credential-not-found\",\"title\":\"Not Found\","
                        + "\"status\":404,\"detail\":\"Credential c-9 does not exist\"}");

        // WHEN
        LlmProviderException failure = translator.fromResponse(response, LlmProviderException::new);

        // THEN
        assertEquals(HttpStatus.NOT_FOUND, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.REJECTED_MESSAGE + ": Credential c-9 does not exist", failure.getReason());
    }

    @Test
    @DisplayName("fromResponse uses the title when a 409 has no detail, with the model exception type")
    void fromResponse_conflictWithoutDetail_returnsModelExceptionWithTitle() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(409, "{\"title\":\"Model not approved\",\"status\":409}");

        // WHEN
        LlmModelException failure = translator.fromResponse(response, LlmModelException::new);

        // THEN
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.REJECTED_MESSAGE + ": Model not approved", failure.getReason());
    }

    @Test
    @DisplayName("fromResponse does not forward the T07 detail of a 401")
    void fromResponse_unauthorized_hidesDetailAndAnswersBadGateway() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(401,
                "{\"type\":\"invalid-audience\",\"status\":401,\"detail\":\"aud=users-service\"}");

        // WHEN
        LlmProviderException failure = translator.fromResponse(response, LlmProviderException::new);

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.CREDENTIALS_MESSAGE, failure.getReason());
    }

    @Test
    @DisplayName("fromResponse answers the unavailable message for a 503")
    void fromResponse_serviceUnavailable_returnsUnavailableMessage() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(503, "");

        // WHEN
        LlmModelException failure = translator.fromResponse(response, LlmModelException::new);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.UNAVAILABLE_MESSAGE, failure.getReason());
    }

    @Test
    @DisplayName("fromResponse answers the unexpected message for a 500")
    void fromResponse_internalError_returnsUnexpectedMessage() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(500, "{\"detail\":\"NullPointerException at line 42\"}");

        // WHEN
        LlmModelException failure = translator.fromResponse(response, LlmModelException::new);

        // THEN
        assertEquals(HttpStatus.BAD_GATEWAY, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.UNEXPECTED_MESSAGE, failure.getReason());
    }

    @Test
    @DisplayName("fromResponse keeps the generic message when the body is not JSON")
    void fromResponse_bodyNotJson_returnsGenericRejectedMessage() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(400, "<html>Bad Request</html>");

        // WHEN
        LlmProviderException failure = translator.fromResponse(response, LlmProviderException::new);

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.REJECTED_MESSAGE, failure.getReason());
    }

    @Test
    @DisplayName("fromResponse keeps the generic message when the body is a JSON array")
    void fromResponse_bodyNotObject_returnsGenericRejectedMessage() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(422, "[\"invalid\"]");

        // WHEN
        LlmProviderException failure = translator.fromResponse(response, LlmProviderException::new);

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.REJECTED_MESSAGE, failure.getReason());
    }

    @Test
    @DisplayName("fromResponse truncates a long detail and removes control characters")
    void fromResponse_longDetailWithControlCharacters_isTruncatedAndCleaned() throws IOException {
        // GIVEN
        String longDetail = "line1\\nline2 " + "x".repeat(T07ErrorTranslator.MAX_DETAIL_LENGTH * 2);
        MockClientHttpResponse response = problem(400, "{\"detail\":\"" + longDetail + "\"}");

        // WHEN
        LlmProviderException failure = translator.fromResponse(response, LlmProviderException::new);

        // THEN
        String detail = failure.getReason().substring(T07ErrorTranslator.REJECTED_MESSAGE.length() + 2);
        assertEquals(T07ErrorTranslator.MAX_DETAIL_LENGTH + "...".length(), detail.length());
        assertFalse(detail.contains("\n"));
        assertTrue(detail.startsWith("line1 line2"));
    }

    @Test
    @DisplayName("fromIoFailure answers 503 and keeps the cause")
    void fromIoFailure_timeout_returnsServiceUnavailableWithCause() {
        // GIVEN
        ResourceAccessException timeout = new ResourceAccessException("Read timed out");

        // WHEN
        LlmModelException failure = translator.fromIoFailure(timeout, LlmModelException::new);

        // THEN
        assertInstanceOf(LlmModelException.class, failure);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, failure.getStatusCode());
        assertSame(timeout, failure.getCause());
    }
    @Test
    @DisplayName("describe logs the stable error code and the request id of T07")
    void describe_problemWithErrorAndRequestId_returnsBoth() throws JsonProcessingException {
        // GIVEN
        String body = """
                {"type":"about:blank","status":409,"error":"provider_credential_not_active","request_id":"req-77"}
                """;

        // WHEN
        String summary = T07ErrorTranslator.describe(new ObjectMapper().readTree(body));

        // THEN
        assertEquals("error=provider_credential_not_active, request_id=req-77", summary);
    }

    @Test
    @DisplayName("describe marks the fields T07 did not send as none")
    void describe_emptyProblem_returnsNoneForEachField() {
        // GIVEN
        ObjectMapper mapper = new ObjectMapper();

        // WHEN
        String summary = T07ErrorTranslator.describe(mapper.createObjectNode());

        // THEN
        assertEquals("error=none, request_id=none", summary);
    }

    @Test
    @DisplayName("A snake_case conflict of T07 keeps its detail for the ADMIN")
    void fromResponse_snakeCaseConflict_keepsTheDetail() throws IOException {
        // GIVEN
        MockClientHttpResponse response = problem(409, """
                {"type":"about:blank","status":409,"error":"deployment_disabled",
                 "detail":"The model candidate is disabled","request_id":"req-9"}
                """);

        // WHEN
        LlmModelException failure = translator.fromResponse(response, LlmModelException::new);

        // THEN
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.REJECTED_MESSAGE + ": The model candidate is disabled", failure.getReason());
    }

    @Test
    @DisplayName("describe of a null body marks both fields as none")
    void describe_nullProblem_returnsNoneForEachField() {
        // GIVEN
        String expected = "error=none, request_id=none";

        // WHEN
        String summary = T07ErrorTranslator.describe(null);

        // THEN
        assertEquals(expected, summary);
    }

    @Test
    @DisplayName("sanitize of a null detail returns an empty text")
    void sanitize_nullDetail_returnsEmpty() {
        // GIVEN
        String detail = null;

        // WHEN
        String cleaned = T07ErrorTranslator.sanitize(detail);

        // THEN
        assertEquals("", cleaned);
    }

    @Test
    @DisplayName("fromResponse swallows a body stream that cannot be read and answers the generic message")
    void fromResponse_unreadableBodyStream_returnsGenericMessage() throws IOException {
        // GIVEN a T07 answer whose body stream throws while reading
        ClientHttpResponse response = mock(ClientHttpResponse.class);
        when(response.getStatusCode()).thenReturn(HttpStatusCode.valueOf(400));
        when(response.getBody()).thenThrow(new IOException("broken stream"));

        // WHEN
        LlmProviderException failure = translator.fromResponse(response, LlmProviderException::new);

        // THEN the unreadable body is treated as an empty object
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        assertEquals(T07ErrorTranslator.REJECTED_MESSAGE, failure.getReason());
    }
}
