package ar.edu.utn.frc.tup.p4.challenges.integration;

import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeRequest;
import ar.edu.utn.frc.tup.p4.challenges.model.PracticalIdentity;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalPublicationFreezeRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalPublicationFreezeResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalPublicationFreezeResponse.Diagnostic;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalPublicationFreezeResponse.Publication;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Calls Tema 05 {@code POST /api/practical-challenge/publications/freeze} through the Gateway. Idempotent by
 * {@code operation_id}: Tema 05 answers {@code REPLAYED} for a repeated call, so a retry after an ambiguous
 * failure is the reconciliation read. Only a coherent {@code FROZEN} or {@code REPLAYED} answer for the same
 * challenge and draft revision becomes a confirmable {@link FreezeAnswer}. A {@code REJECTED} whose only diagnostic
 * is {@code COMPOSITION_ABSENT_LEGACY} is a v1 draft Tema 05 never freezes ({@code LEGACY}); everything else is a
 * refusal ({@code CONFLICT}, {@code REJECTED}) or leaves the journal pending (anything unusable, including
 * {@code DISABLED}).
 */
@Component
@ConditionalOnProperty(prefix = "app.challenge.publication-revision", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class GatewayPracticalFreezePort implements PracticalFreezePort {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayPracticalFreezePort.class);
    /** Answered with HTTP 201 when a new publication was appended. */
    private static final String FROZEN = "FROZEN";
    /** Answered with HTTP 200 when the operation or the content was frozen already. */
    private static final String REPLAYED = "REPLAYED";
    /** Answered with HTTP 409 for a conflict that no retry resolves. */
    private static final String CONFLICT = "CONFLICT";
    /** Answered with HTTP 422 for a refusal that stored nothing. */
    private static final String REJECTED = "REJECTED";
    /** Refusal code for a v1 challenge without composition, which Tema 05 never freezes. */
    private static final String COMPOSITION_ABSENT_LEGACY = "COMPOSITION_ABSENT_LEGACY";
    /** Tenant selector Tema 05 requires before it looks anything up. */
    private static final String ORGANIZATION_PARAMETER = "organization_id";
    /** HTTP 201. */
    private static final int CREATED = 201;
    /** HTTP 200. */
    private static final int OK = 200;
    /** HTTP 409. */
    private static final int HTTP_CONFLICT = 409;
    /** HTTP 422. */
    private static final int UNPROCESSABLE = 422;

    /** Shared Gateway HTTP client. */
    private final RestClient client;
    /** Service token provider. */
    private final GatewayServiceTokenProvider tokens;
    /** Tema 05 audience. */
    private final PracticalChallengeGatewayProperties properties;
    /** Freeze route. */
    private final String path;
    /** Scope Tema 05 requires for freezes. */
    private final String scope;

    /**
     * Creates the adapter.
     *
     * @param gatewayClient configured Gateway client
     * @param tokenProvider service token provider
     * @param gatewayProperties Tema 05 audience
     * @param freezePath freeze route
     * @param freezeScope scope Tema 05 requires for freezes
     */
    public GatewayPracticalFreezePort(
            RestClient gatewayClient,
            GatewayServiceTokenProvider tokenProvider,
            PracticalChallengeGatewayProperties gatewayProperties,
            @Value("${app.practical-challenge.publication-freeze-path:/api/practical-challenge/publications/freeze}")
            String freezePath,
            @Value("${app.practical-challenge.publication-freeze-scope:practical-challenge.publication.freeze}")
            String freezeScope) {
        this.client = gatewayClient;
        this.tokens = tokenProvider;
        this.properties = gatewayProperties;
        this.path = freezePath;
        this.scope = freezeScope;
    }

    /** {@inheritDoc} */
    @Override
    public FreezeAnswer freeze(FreezeRequest request) {
        if (request.organizationId() == null) {
            // Tema 05 rejects a freeze without ?organization_id (400), so the doomed call is skipped.
            LOGGER.warn("PUBLICATION_FREEZE_MISSING_ORGANIZATION operationId={}", request.operationId());
            return FreezeAnswer.unavailable("The freeze has no owning organization to send to Tema 05");
        }
        if (request.requestedBy() == null) {
            // Tema 05 compares requested_by with the delegated identity (403), so nothing is sent.
            LOGGER.warn("PUBLICATION_FREEZE_MISSING_EDITOR operationId={}", request.operationId());
            return FreezeAnswer.unavailable("The freeze has no acting editor to delegate to Tema 05");
        }
        try {
            // The actor travels in the token: Users signs it as on_behalf_of and the Gateway
            // injects X-Delegated-User from that claim, because it strips every reserved header.
            String token = tokens.tokenFor(properties.serviceId(), scope,
                    request.organizationId(), request.requestedBy());
            PracticalPublicationFreezeRequest wire = new PracticalPublicationFreezeRequest(
                    request.challengeId(), request.operationId(), request.draftRevision(), request.requestedBy());
            Reply reply = client.post()
                    .uri(builder -> builder.path(path)
                            .queryParam(ORGANIZATION_PARAMETER, request.organizationId())
                            .build())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(wire)
                    .exchange((call, response) -> new Reply(response.getStatusCode().value(), body(response)));
            return answer(request, reply);
        } catch (ServiceTokenUnavailableException failure) {
            LOGGER.warn("PUBLICATION_FREEZE_TOKEN_UNAVAILABLE operationId={}", request.operationId());
            return FreezeAnswer.unavailable("A service token for Tema 05 is unavailable");
        } catch (RestClientException failure) {
            LOGGER.warn("PUBLICATION_FREEZE_UNREACHABLE operationId={} cause={}", request.operationId(),
                    failure.getClass().getSimpleName());
            return FreezeAnswer.unavailable("Tema 05 could not be reached; retry with the same operation");
        }
    }

    private static PracticalPublicationFreezeResponse body(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            return response.bodyTo(PracticalPublicationFreezeResponse.class);
        } catch (RestClientException unreadable) {
            return null;
        }
    }

    private static FreezeAnswer answer(FreezeRequest request, Reply reply) {
        PracticalPublicationFreezeResponse body = reply.body();
        if (body == null || body.status() == null) {
            return FreezeAnswer.unavailable("Tema 05 answered HTTP " + reply.http() + " without a usable body");
        }
        List<String> reasons = reasons(body.diagnostics());
        if (agrees(reply.http(), CREATED, body.status(), FROZEN) || agrees(reply.http(), OK, body.status(), REPLAYED)) {
            return confirmedAnswer(request, body.publication());
        }
        if (agrees(reply.http(), UNPROCESSABLE, body.status(), REJECTED) && legacyOnly(body.diagnostics())) {
            return new FreezeAnswer(FreezeAnswer.Outcome.LEGACY, null, null, null, reasons);
        }
        if (agrees(reply.http(), HTTP_CONFLICT, body.status(), CONFLICT)
                || agrees(reply.http(), UNPROCESSABLE, body.status(), REJECTED)) {
            return new FreezeAnswer(FreezeAnswer.Outcome.REJECTED, null, null, null, reasons);
        }
        return new FreezeAnswer(FreezeAnswer.Outcome.UNAVAILABLE, null, null, null,
                reasons.isEmpty() ? List.of("Tema 05 answered HTTP " + reply.http() + " " + body.status()) : reasons);
    }

    private static boolean agrees(int http, int expectedHttp, String status, String expectedStatus) {
        return http == expectedHttp && expectedStatus.equals(status);
    }

    private static FreezeAnswer confirmedAnswer(FreezeRequest request, Publication publication) {
        if (publication == null || !request.challengeId().equals(publication.challengeId())
                || !request.draftRevision().equals(publication.draftRevision())) {
            return FreezeAnswer.unavailable("Tema 05 froze a publication that does not match the request");
        }
        PracticalIdentity identity = new PracticalIdentity(publication.mainSha(), publication.testsSha(),
                publication.ledgerVersionId(), publication.compositionSha256(), publication.evaluationSha256());
        FreezeAnswer answer = new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, publication.publicationId(),
                publication.publicationRevision(), identity, List.of());
        return answer.confirmable() ? answer
                : FreezeAnswer.unavailable("Tema 05 froze a publication without a complete identity");
    }

    private static boolean legacyOnly(List<Diagnostic> diagnostics) {
        return diagnostics != null && !diagnostics.isEmpty()
                && diagnostics.stream().allMatch(diagnostic -> COMPOSITION_ABSENT_LEGACY.equals(diagnostic.code()));
    }

    private static List<String> reasons(List<Diagnostic> diagnostics) {
        if (diagnostics == null) {
            return List.of();
        }
        return diagnostics.stream()
                .map(diagnostic -> (diagnostic.componentId() == null
                        ? diagnostic.code() : diagnostic.code() + " (" + diagnostic.componentId() + ")")
                        + ": " + diagnostic.message())
                .toList();
    }

    /**
     * One HTTP exchange.
     *
     * @param http response status code
     * @param body parsed body, or null when absent or unreadable
     */
    private record Reply(int http, PracticalPublicationFreezeResponse body) {
    }
}
