package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Turns a T07 answer in problem+json into the client's domain exception.
 * A 401/403 of T07 is our credential problem: it maps to 502, never to 500
 * nor to a 401 that would send the ADMIN to log in again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class T07ErrorTranslator {

    /** Longest error body read from T07, in bytes. */
    static final int MAX_BODY_BYTES = 8_192;

    /** Longest T07 detail copied into the Backoffice message. */
    static final int MAX_DETAIL_LENGTH = 200;

    /** T07 client errors by code, whose detail is shown to the ADMIN. */
    private static final Map<Integer, HttpStatus> CLIENT_ERRORS = Map.of(
            HttpStatus.BAD_REQUEST.value(), HttpStatus.BAD_REQUEST,
            HttpStatus.UNPROCESSABLE_CONTENT.value(), HttpStatus.BAD_REQUEST,
            HttpStatus.NOT_FOUND.value(), HttpStatus.NOT_FOUND,
            HttpStatus.CONFLICT.value(), HttpStatus.CONFLICT);

    /** T07 codes meaning it is down or busy. */
    private static final List<HttpStatus> UNAVAILABLE_STATUSES = List.of(
            HttpStatus.TOO_MANY_REQUESTS, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT);

    /** T07 codes meaning it refused the Backoffice service token. */
    private static final List<HttpStatus> CREDENTIAL_STATUSES = List.of(
            HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN);

    /** Message prefix of a request T07 rejected. */
    static final String REJECTED_MESSAGE = "The LLM service (T07) rejected the request";

    /** Message of a T07 refusal of the Backoffice service token. */
    static final String CREDENTIALS_MESSAGE = "The LLM service (T07) rejected the Backoffice service credentials";

    /** Message of a T07 that is down, busy or unreachable. */
    static final String UNAVAILABLE_MESSAGE = "The LLM service (T07) is unavailable; try again later";

    /** Message of an unexpected T07 answer. */
    static final String UNEXPECTED_MESSAGE = "The LLM service (T07) answered with an unexpected error";

    /** Mapper of the problem+json body. */
    private final ObjectMapper objectMapper;

    /**
     * Builds the exception for an error answer; for use in onStatus.
     * @param response the T07 error answer
     * @param factory creates the client's exception type
     * @param <E> exception type of the client
     * @return the exception to throw
     * @throws IOException when the status cannot be read
     */
    public <E extends BackofficeException> E fromResponse(ClientHttpResponse response, T07ExceptionFactory<E> factory)
            throws IOException {
        HttpStatusCode upstream = response.getStatusCode();
        JsonNode problem = readProblem(response);
        HttpStatus status = mapStatus(upstream);
        log.warn("T07 answered {} ({}); mapped to {}", upstream.value(), describe(problem), status.value());
        return factory.create(status, messageFor(upstream, problem), null);
    }

    /**
     * Summarizes a T07 problem for the log: its stable error code and its
     * request id, since T07 always sends type about:blank (C1).
     *
     * @param problem the problem+json body, empty when unreadable
     * @return the summary, with "none" for each missing field or a null body
     */
    static String describe(JsonNode problem) {
        if (problem == null) {
            return "error=none, request_id=none";
        }
        return "error=" + sanitize(problem.path("error").asText("none"))
                + ", request_id=" + sanitize(problem.path("request_id").asText("none"));
    }

    /**
     * Builds the exception for a call that never got an answer.
     *
     * @param failure timeout or connection error raised by the RestClient
     * @param factory creates the client's exception type
     * @param <E> exception type of the client
     * @return a 503 exception that keeps the cause
     */
    public <E extends BackofficeException> E fromIoFailure(RestClientException failure, T07ExceptionFactory<E> factory) {
        log.warn("T07 call failed without an answer: {}", failure.getMessage());
        return factory.create(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE_MESSAGE, failure);
    }

    /**
     * Maps a T07 status to the status the Backoffice answers.
     *
     * @param upstream status answered by T07
     * @return 400, 404 or 409 for client errors, 502 or 503 otherwise
     */
    static HttpStatus mapStatus(HttpStatusCode upstream) {
        HttpStatus clientError = CLIENT_ERRORS.get(upstream.value());
        if (clientError != null) {
            return clientError;
        }
        if (isAnyOf(upstream, UNAVAILABLE_STATUSES)) {
            return HttpStatus.SERVICE_UNAVAILABLE;
        }
        return HttpStatus.BAD_GATEWAY;
    }

    /**
     * Tells whether a status has the code of one of the given ones.
     *
     * @param upstream status answered by T07
     * @param candidates statuses to compare with
     * @return true when a code matches
     */
    private static boolean isAnyOf(HttpStatusCode upstream, List<HttpStatus> candidates) {
        return candidates.stream().anyMatch(candidate -> candidate.isSameCodeAs(upstream));
    }

    /**
     * Message for the ADMIN; T07's detail only for its client errors.
     *
     * @param upstream status answered by T07
     * @param problem the problem+json body, empty when unreadable
     * @return the message
     */
    private static String messageFor(HttpStatusCode upstream, JsonNode problem) {
        if (isAnyOf(upstream, CREDENTIAL_STATUSES)) {
            return CREDENTIALS_MESSAGE;
        }
        if (CLIENT_ERRORS.containsKey(upstream.value())) {
            String detail = sanitize(problem.path("detail").asText(problem.path("title").asText("")));
            return detail.isEmpty() ? REJECTED_MESSAGE : REJECTED_MESSAGE + ": " + detail;
        }
        return mapStatus(upstream) == HttpStatus.SERVICE_UNAVAILABLE ? UNAVAILABLE_MESSAGE : UNEXPECTED_MESSAGE;
    }

    /**
     * Reads the problem+json body, empty when missing or not JSON.
     *
     * @param response the T07 error answer
     * @return the JSON tree, never null
     */
    private JsonNode readProblem(ClientHttpResponse response) {
        try (InputStream body = response.getBody()) {
            String text = new String(body.readNBytes(MAX_BODY_BYTES), StandardCharsets.UTF_8);
            JsonNode tree = text.isBlank() ? null : objectMapper.readTree(text);
            return tree != null && tree.isObject() ? tree : objectMapper.createObjectNode();
        } catch (JsonProcessingException notJson) {
            return objectMapper.createObjectNode();
        } catch (IOException unreadable) {
            log.debug("T07 error body could not be read: {}", unreadable.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    /**
     * Keeps a T07 detail printable and short.
     *
     * @param detail the detail as sent by T07
     * @return the cleaned detail, empty when blank or null
     */
    static String sanitize(String detail) {
        if (detail == null) {
            return "";
        }
        String printable = detail.replaceAll("\\p{Cntrl}", " ").trim();
        return printable.length() > MAX_DETAIL_LENGTH ? printable.substring(0, MAX_DETAIL_LENGTH) + "..." : printable;
    }
}
