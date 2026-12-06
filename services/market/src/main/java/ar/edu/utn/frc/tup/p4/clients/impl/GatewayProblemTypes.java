package ar.edu.utn.frc.tup.p4.clients.impl;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Problem types the API Gateway itself answers with (its catalog). A
 * {@code 403} or {@code 404} carrying one of them is the Gateway refusing the
 * call, never an answer of Cursos (US-7343 T05).
 */
final class GatewayProblemTypes {

    /**
     * Prefix of every problem type owned by the Gateway.
     */
    private static final String GATEWAY_ERROR_PREFIX = "https://tpi.utn.frc/errors/";

    /**
     * Problem types the Gateway itself answers with.
     */
    private static final Set<String> GATEWAY_TYPES = Stream.of("not-authenticated", "session-closed",
                    "session-superseded", "pending-account", "password-change-required", "onboarding-pending",
                    "invalid-audience", "access-denied", "route-not-found", "method-not-allowed",
                    "too-many-attempts", "unexpected-error", "service-unavailable")
            .map(GATEWAY_ERROR_PREFIX::concat)
            .collect(Collectors.toUnmodifiableSet());

    /**
     * Reader of the problem bodies of error replies.
     */
    private static final JsonMapper PROBLEM_READER = JsonMapper.builder().build();

    private GatewayProblemTypes() {
    }

    /**
     * Reads the problem type of an error body when it is a Gateway type.
     *
     * @param body the raw error body, may be empty or not JSON
     * @return the matched Gateway type, or empty for anything else
     */
    static Optional<String> find(byte[] body) {
        try {
            return PROBLEM_READER.readTree(body).path("type").stringValueOpt().filter(GATEWAY_TYPES::contains);
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }
}
